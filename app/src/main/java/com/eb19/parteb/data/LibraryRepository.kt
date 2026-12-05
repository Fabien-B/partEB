package com.eb19.parteb.data

import android.content.Context
import android.net.Uri
import com.eb19.parteb.domain.slugId
import com.eb19.parteb.importer.LibraryImporter
import com.eb19.parteb.session.DiscoveredLanSession
import com.eb19.parteb.session.LanCatalogFile
import com.eb19.parteb.session.LanSessionManager
import com.eb19.parteb.session.LanMissingPdfFile
import com.eb19.parteb.session.LanMissingPdfRequest
import com.eb19.parteb.session.LanSessionState
import com.eb19.parteb.session.SessionForegroundService
import com.eb19.parteb.session.hashSessionPassword
import com.eb19.parteb.session.newPasswordSalt
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import org.json.JSONObject

class LibraryRepository(
    private val context: Context,
    private val dao: LibraryDao,
    private val profileStore: ProfileStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _importProgress = MutableStateFlow<ImportProgress?>(null)
    private val _session = MutableStateFlow<SessionState?>(null)
    private val _localSongId = MutableStateFlow<String?>(null)
    private val _discoveredSessions = MutableStateFlow<List<DiscoveredLanSession>>(emptyList())
    private val _remoteOpenSong = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private val _catalogUpgradeEvents = MutableSharedFlow<CatalogUpgradeEvent>(extraBufferCapacity = 8)
    @Volatile
    private var localSessionRole = SessionRole.Musician
    private var pendingSessionSongId: String? = null
    private var automaticLanRoomJob: Job? = null
    private val pendingCatalogUpgrades = mutableSetOf<String>()
    @Volatile
    private var latestMetadata: LibraryMetadataEntity? = null
    private var lan: LanSessionManager? = null

    val songCount: Flow<Int> = dao.observeSongCount()
    val metadata: Flow<LibraryMetadataEntity?> = dao.observeMetadata()
    val books: Flow<List<BookEntity>> = dao.observeBooks()
    val instruments: Flow<List<InstrumentEntity>> = dao.observeInstruments()
    val selectedInstrumentId: Flow<String?> = profileStore.selectedInstrumentId
    val displayName: Flow<String> = profileStore.displayName
    val sessionRole: Flow<SessionRole> = profileStore.sessionRole
    val importProgress: StateFlow<ImportProgress?> = _importProgress
    val session: StateFlow<SessionState?> = _session
    val localSongId: StateFlow<String?> = _localSongId
    val discoveredSessions: StateFlow<List<DiscoveredLanSession>> = _discoveredSessions
    val remoteOpenSong: SharedFlow<String> = _remoteOpenSong
    val catalogUpgradeEvents: SharedFlow<CatalogUpgradeEvent> = _catalogUpgradeEvents

    init {
        scope.launch {
            val deviceId = profileStore.getOrCreateDeviceId()
            localSessionRole = profileStore.sessionRole.first()
            val manager = LanSessionManager(
                context = context,
                deviceId = deviceId,
                onState = { state, connection ->
                    _session.value = state?.toAppState(deviceId, localSessionRole, connection)
                    scope.launch {
                        if (state == null) {
                            profileStore.clearRememberedLanSession()
                        } else {
                            profileStore.setRememberedLanSession(state.toJson().toString())
                        }
                    }
                },
                onOpenSong = ::openSessionSongFromCommand,
                onMissingPdfRequest = ::readPdfForLanRequest,
                onMissingPdfReceived = ::importLanMissingPdf,
                onCatalogRequest = ::exportLanCatalogManifest,
                onCatalogReceived = ::importLanCatalogManifest,
                onCatalogError = ::handleLanCatalogError,
            )
            lan = manager
            launch {
                dao.observeMetadata().collect { metadata ->
                    latestMetadata = metadata
                    manager.updateCatalogMetadata(metadata?.version, metadata?.date)
                }
            }
            profileStore.getRememberedLanSession()
                ?.let { runCatching { LanSessionState.fromJson(JSONObject(it)) }.getOrNull() }
                ?.takeIf { it.sessionId == DEFAULT_LAN_ROOM_ID }
                ?.let {
                    manager.rememberSession(it)
                }
            manager.startDiscovery()
            launch {
                manager.discoveredSessions.collect {
                    _discoveredSessions.value = it
                    joinDiscoveredLanRoomIfNeeded(it)
                }
            }
            startAutomaticLanRoom()
            launch {
                profileStore.sessionRole.collect { applySessionRole(it) }
            }
        }
    }

    fun songsForBook(bookId: String): Flow<List<SongListItem>> = dao.observeSongsForBook(bookId)
    fun originalSongsForBook(bookId: String): Flow<List<SongListItem>> = dao.observeOriginalSongsForBook(bookId)
    fun allSongs(): Flow<List<SongListItem>> = dao.observeAllSongs()
    fun searchSongs(query: String): Flow<List<SongListItem>> = dao.observeSearchSongs(query)
    fun song(songId: String): Flow<SongEntity?> = dao.observeSong(songId)
    fun songListItem(songId: String): Flow<SongListItem?> = dao.observeSongListItem(songId)
    fun partsForSong(songId: String): Flow<List<PartWithInstrument>> = dao.observePartsForSong(songId)
    fun missingParts(instrumentId: String?): Flow<List<PartWithInstrument>> = dao.observeMissingParts(instrumentId)

    suspend fun setSelectedInstrument(id: String) = profileStore.setSelectedInstrument(id)
    suspend fun setDisplayName(name: String) = profileStore.setDisplayName(name)
    suspend fun getPartRotation(partId: String): Int = profileStore.getPartRotation(partId)
    suspend fun setPartRotation(partId: String, rotationDegrees: Int) =
        profileStore.setPartRotation(partId, rotationDegrees)

    fun setLocalSong(songId: String?) {
        _localSongId.value = songId
        _session.value = _session.value?.withLocalParticipant { copy(localSongId = songId) }
    }

    fun syncLocalSessionParticipant(displayName: String, instrumentId: String?) {
        val session = _session.value ?: return
        val updated = session.withLocalParticipant {
            val next = copy(
                displayName = displayName,
                instrumentId = instrumentId,
                localSongId = _localSongId.value,
                isMaster = session.role == SessionRole.Master,
                catalogVersion = latestMetadata?.version,
                catalogDate = latestMetadata?.date,
            )
            if (next == this) this else next
        }
        if (updated != session) _session.value = updated
        val requestedSessionSongId = pendingSessionSongId
        pendingSessionSongId = null
        lan?.updateParticipant(
            displayName = displayName,
            instrumentId = instrumentId,
            localSongId = _localSongId.value,
            isMaster = localSessionRole == SessionRole.Master,
            sessionSongId = requestedSessionSongId,
        )
    }

    fun requestCatalogUpgrade(sourceDeviceId: String) {
        synchronized(pendingCatalogUpgrades) { pendingCatalogUpgrades.add(sourceDeviceId) }
        val sent = lan?.requestCatalog(sourceDeviceId) == true
        if (!sent) {
            synchronized(pendingCatalogUpgrades) { pendingCatalogUpgrades.remove(sourceDeviceId) }
            _catalogUpgradeEvents.tryEmit(CatalogUpgradeEvent.Failed(sourceDeviceId, "Aucun pair LAN connecte"))
            return
        }
        scope.launch {
            kotlinx.coroutines.delay(3_000)
            val timedOut = synchronized(pendingCatalogUpgrades) { pendingCatalogUpgrades.remove(sourceDeviceId) }
            if (timedOut) {
                _catalogUpgradeEvents.emit(CatalogUpgradeEvent.Failed(sourceDeviceId, "Aucune reponse recue"))
            }
        }
    }

    fun createSession(name: String, password: String, displayName: String, instrumentId: String?) {
        lan?.createSession(
            name = name,
            password = password,
            displayName = displayName,
            instrumentId = instrumentId,
            localSongId = _localSongId.value,
            sessionId = DEFAULT_LAN_ROOM_ID,
        ) ?: createLocalSession(name, password, displayName, instrumentId)
    }

    fun joinSession(session: DiscoveredLanSession, displayName: String, instrumentId: String?) {
        lan?.joinSession(session, displayName, instrumentId, _localSongId.value)
    }

    suspend fun setSessionRole(role: SessionRole) {
        profileStore.setSessionRole(role)
        applySessionRole(role)
    }

    private suspend fun applySessionRole(role: SessionRole) {
        localSessionRole = role
        _session.value = _session.value
            ?.copy(role = role)
            ?.withLocalParticipant { copy(isMaster = role == SessionRole.Master) }
    }

    private fun startAutomaticLanRoom() {
        automaticLanRoomJob?.cancel()
        automaticLanRoomJob = scope.launch {
            val displayName = profileStore.displayName.first()
            val instrumentId = profileStore.selectedInstrumentId.first()
            val discovered = _discoveredSessions.value.filter { it.sessionId == DEFAULT_LAN_ROOM_ID }
            if (_session.value == null && discovered.isNotEmpty()) {
                joinSession(discovered.first(), displayName, instrumentId)
                return@launch
            }
            kotlinx.coroutines.delay(2_500)
            if (_session.value != null) return@launch
            _discoveredSessions.value.firstOrNull { it.sessionId == DEFAULT_LAN_ROOM_ID }?.let {
                joinSession(it, displayName, instrumentId)
                return@launch
            }
            runCatching {
                createSession(
                    name = DEFAULT_LAN_ROOM_NAME,
                    password = DEFAULT_LAN_ROOM_PASSWORD,
                    displayName = displayName,
                    instrumentId = instrumentId,
                )
            }
        }
    }

    private fun joinDiscoveredLanRoomIfNeeded(discovered: List<DiscoveredLanSession>) {
        val room = discovered.firstOrNull { it.sessionId == DEFAULT_LAN_ROOM_ID } ?: return
        if (_session.value != null) return
        scope.launch {
            joinSession(
                session = room,
                displayName = profileStore.displayName.first(),
                instrumentId = profileStore.selectedInstrumentId.first(),
            )
        }
    }

    private fun createLocalSession(name: String, password: String, displayName: String, instrumentId: String?) {
        val userId = "local"
        val salt = newPasswordSalt()
        _session.value = SessionState(
            sessionId = UUID.randomUUID().toString(),
            epoch = 1,
            name = name.trim().ifBlank { "Session" },
            password = password,
            passwordHash = hashSessionPassword(password, salt),
            passwordSalt = salt,
            currentSongId = _localSongId.value,
            playedSongIds = _localSongId.value?.let { setOf(it) } ?: emptySet(),
            role = localSessionRole,
            connection = SessionConnectionState.Coordinator,
            localUserId = userId,
            participants = listOf(
                SessionParticipant(
                    id = userId,
                    displayName = displayName,
                    instrumentId = instrumentId,
                    localSongId = _localSongId.value,
                    isMaster = localSessionRole == SessionRole.Master,
                    lastSeenMs = System.currentTimeMillis(),
                    catalogVersion = latestMetadata?.version,
                    catalogDate = latestMetadata?.date,
                ),
            ),
        )
    }

    fun leaveSession() {
        localSessionRole = SessionRole.Musician
        lan?.leaveSession()
        SessionForegroundService.stop(context)
        _session.value = null
        startAutomaticLanRoom()
    }

    fun becomeMaster(password: String): Boolean {
        val session = _session.value ?: return false
        val passwordMatches = if (session.passwordHash.isNotBlank() && session.passwordSalt.isNotBlank()) {
            hashSessionPassword(password, session.passwordSalt) == session.passwordHash
        } else {
            password == session.password
        }
        if (!passwordMatches) return false
        localSessionRole = SessionRole.Master
        _session.value = session.copy(role = SessionRole.Master).withLocalParticipant { copy(isMaster = true) }
        val localParticipant = session.participants.firstOrNull { it.id == session.localUserId }
        lan?.updateParticipant(
            displayName = localParticipant?.displayName ?: "Musicien",
            instrumentId = localParticipant?.instrumentId,
            localSongId = _localSongId.value,
            isMaster = true,
            sessionSongId = null,
        )
        return true
    }

    fun setSessionSong(songId: String) {
        val session = _session.value ?: return
        if (localSessionRole != SessionRole.Master) return
        if (session.connection != SessionConnectionState.Connected && session.connection != SessionConnectionState.Coordinator) return
        val manager = lan
        if (manager == null) pendingSessionSongId = songId
        manager?.setSessionSong(songId)
        _localSongId.value = songId
        _session.value = session.copy(
            currentSongId = songId,
            playedSongIds = session.playedSongIds + songId,
        )
            .withParticipants { copy(localSongId = songId) }
        if (manager == null) _remoteOpenSong.tryEmit(songId)
    }

    fun resetPlayedSongs() {
        val session = _session.value ?: return
        if (localSessionRole != SessionRole.Master) return
        lan?.resetPlayedSongs()
        _session.value = session.copy(playedSongIds = emptySet())
    }

    private fun openSessionSongFromCommand(songId: String) {
        _localSongId.value = songId
        _remoteOpenSong.tryEmit(songId)
    }

    fun setSessionPassword(password: String) {
        val session = _session.value ?: return
        if (localSessionRole != SessionRole.Master) return
        lan?.changePassword(password)
        val salt = newPasswordSalt()
        _session.value = session.copy(password = password, passwordSalt = salt, passwordHash = hashSessionPassword(password, salt))
    }

    fun setSessionName(name: String) {
        val session = _session.value ?: return
        if (localSessionRole != SessionRole.Master) return
        lan?.renameSession(name)
        _session.value = session.copy(name = name.trim().ifBlank { session.name })
    }

    fun endSession() {
        lan?.endSession() ?: leaveSession()
        SessionForegroundService.stop(context)
    }

    fun returnToSessionSong(): String? {
        val songId = _session.value?.currentSongId ?: return null
        setLocalSong(songId)
        return songId
    }

    suspend fun defaultPartForSong(songId: String, instrumentId: String?): String? =
        withContext(Dispatchers.IO) {
            val parts = dao.getPartsForSong(songId)
                .filter { instrumentId == null || it.instrumentId == instrumentId }
            (parts.firstOrNull { it.isAvailable && !it.isOutdated }
                ?: parts.firstOrNull { it.isAvailable })
                ?.id
        }

    suspend fun importLibrary(uri: Uri): ImportSummary {
        return runImport {
            val summary = LibraryImporter(context, dao) { _importProgress.value = it }.importLibrary(uri)
            profileStore.clearSelectedInstrument()
            summary
        }
    }

    suspend fun importMissingPdfs(uri: Uri): ImportSummary =
        runImport { LibraryImporter(context, dao) { _importProgress.value = it }.importMissingPdfs(uri) }

    fun requestMissingPdf(part: PartWithInstrument) {
        lan?.requestMissingPdf(
            partId = part.id,
            archivePath = part.pdfArchivePath,
            expectedSha256 = part.expectedSha256,
        )
    }

    suspend fun resolvePart(partId: String): ResolvedPart? {
        val part = dao.getPart(partId) ?: return null
        val official = part.pdfFileId?.let { dao.getPdfFile(it) }
        val override = dao.getOverride(partId)?.pdfFileId?.let { dao.getPdfFile(it) }
        return ResolvedPart(part, official, override)
    }

    suspend fun replaceOverride(partId: String, uri: Uri): ImportSummary =
        runImport { LibraryImporter(context, dao) { _importProgress.value = it }.replaceOverride(partId, uri) }

    suspend fun removeOverride(partId: String) = dao.deleteOverride(partId)

    suspend fun createBook(name: String): String = withContext(Dispatchers.IO) {
        val base = slugId(name).ifBlank { "book" }
        var id = base
        var suffix = 2
        while (dao.getBook(id) != null) {
            id = "${base}_${suffix++}"
        }
        dao.upsertBooks(listOf(BookEntity(id = id, name = name.trim(), isProtected = false)))
        id
    }

    suspend fun addSongToBook(bookId: String, songId: String) =
        withContext(Dispatchers.IO) { dao.addSongToBook(bookId, songId) }

    suspend fun addSongsToBook(bookId: String, songIds: List<String>) =
        withContext(Dispatchers.IO) { dao.addSongsToBook(bookId, songIds) }

    suspend fun removeSongFromBook(bookId: String, songId: String) =
        withContext(Dispatchers.IO) { dao.removeSongFromBook(bookId, songId) }

    suspend fun moveBookSong(bookId: String, songId: String, direction: Int) =
        withContext(Dispatchers.IO) { dao.moveBookSong(bookId, songId, direction) }

    suspend fun revertBookToOriginal(bookId: String) =
        withContext(Dispatchers.IO) { dao.revertBookToOriginal(bookId) }

    suspend fun deleteBook(bookId: String) =
        withContext(Dispatchers.IO) { dao.deleteBook(bookId) }

    private suspend fun runImport(block: suspend () -> ImportSummary): ImportSummary {
        return try {
            withContext(Dispatchers.IO) { block() }
        } finally {
            _importProgress.value = null
        }
    }

    private suspend fun readPdfForLanRequest(request: LanMissingPdfRequest): ByteArray? =
        withContext(Dispatchers.IO) {
            val part = dao.getPart(request.partId) ?: return@withContext null
            if (part.pdfArchivePath != request.archivePath) return@withContext null
            if (!part.expectedSha256.equals(request.sha256, ignoreCase = true)) return@withContext null
            val pdfId = part.pdfFileId ?: return@withContext null
            val pdf = dao.getPdfFile(pdfId) ?: return@withContext null
            if (!pdf.sha256.equals(request.sha256, ignoreCase = true)) return@withContext null
            val file = File(pdf.localPath)
            if (!file.isFile) return@withContext null
            file.readBytes()
        }

    private suspend fun importLanMissingPdf(file: LanMissingPdfFile): Boolean =
        runCatching {
            runImport {
                LibraryImporter(context, dao) { _importProgress.value = it }
                    .importReceivedMissingPdf(
                        partId = file.partId,
                        archivePath = file.archivePath,
                        expectedSha256 = file.sha256,
                        bytes = file.bytes,
                    )
            }
        }.isSuccess

    private suspend fun exportLanCatalogManifest(): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                LibraryImporter(context, dao) { _importProgress.value = it }.exportManifestJson()
            }.getOrNull()
        }

    private suspend fun importLanCatalogManifest(file: LanCatalogFile): Boolean {
        synchronized(pendingCatalogUpgrades) { pendingCatalogUpgrades.remove(file.sourceDeviceId) }
        val result = runCatching {
            runImport {
                LibraryImporter(context, dao) { _importProgress.value = it }
                    .importManifestJson(file.manifestJson)
            }
        }
        result
            .onSuccess {
                _catalogUpgradeEvents.emit(CatalogUpgradeEvent.Imported(file.sourceDeviceId, it))
            }
            .onFailure {
                _catalogUpgradeEvents.emit(
                    CatalogUpgradeEvent.Failed(
                        file.sourceDeviceId,
                        it.message ?: "Echec de la mise a jour du catalogue",
                    ),
                )
            }
        return result.isSuccess
    }

    private fun handleLanCatalogError(sourceDeviceId: String, message: String) {
        synchronized(pendingCatalogUpgrades) { pendingCatalogUpgrades.remove(sourceDeviceId) }
        _catalogUpgradeEvents.tryEmit(CatalogUpgradeEvent.Failed(sourceDeviceId, message))
    }

    companion object {
        private const val DEFAULT_LAN_ROOM_ID = "parteb-default-lan-room-v1"
        private const val DEFAULT_LAN_ROOM_NAME = "PartEB LAN"
        private const val DEFAULT_LAN_ROOM_PASSWORD = "parteb-default-lan-room-password-v1"
    }
}

enum class SessionRole { Musician, Master }

enum class SessionConnectionState { Connected, Coordinator, Reconnecting, Offline, Ended }

data class SessionState(
    val sessionId: String = "",
    val epoch: Int = 0,
    val revision: Long = 0,
    val name: String,
    val password: String,
    val passwordHash: String = "",
    val passwordSalt: String = "",
    val currentSongId: String?,
    val playedSongIds: Set<String> = emptySet(),
    val role: SessionRole,
    val connection: SessionConnectionState = SessionConnectionState.Connected,
    val localUserId: String,
    val participants: List<SessionParticipant>,
) {
    fun withLocalParticipant(update: SessionParticipant.() -> SessionParticipant): SessionState =
        copy(participants = participants.map { if (it.id == localUserId) it.update() else it })

    fun withParticipants(update: SessionParticipant.() -> SessionParticipant): SessionState =
        copy(participants = participants.map { it.update() })
}

data class SessionParticipant(
    val id: String,
    val displayName: String,
    val instrumentId: String?,
    val localSongId: String?,
    val isMaster: Boolean,
    val lastSeenMs: Long = System.currentTimeMillis(),
    val catalogVersion: Int? = null,
    val catalogDate: String? = null,
)

data class ImportSummary(
    val songs: Int = 0,
    val parts: Int = 0,
    val pdfsImported: Int = 0,
    val unavailableParts: Int = 0,
    val message: String = "",
)

data class ImportProgress(
    val label: String,
    val completed: Int = 0,
    val total: Int = 0,
) {
    val fraction: Float?
        get() = if (total > 0) completed.toFloat() / total.toFloat() else null
}

sealed class CatalogUpgradeEvent {
    data class Imported(val sourceDeviceId: String, val summary: ImportSummary) : CatalogUpgradeEvent()
    data class Failed(val sourceDeviceId: String, val message: String) : CatalogUpgradeEvent()
}
