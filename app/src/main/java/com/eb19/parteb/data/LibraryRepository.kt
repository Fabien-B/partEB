package com.eb19.parteb.data

import android.content.Context
import android.net.Uri
import com.eb19.parteb.domain.slugId
import com.eb19.parteb.importer.LibraryImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

class LibraryRepository(
    private val context: Context,
    private val dao: LibraryDao,
    private val profileStore: ProfileStore,
) {
    private val _importProgress = MutableStateFlow<ImportProgress?>(null)
    private val _session = MutableStateFlow<SessionState?>(null)
    private val _localSongId = MutableStateFlow<String?>(null)

    val songCount: Flow<Int> = dao.observeSongCount()
    val metadata: Flow<LibraryMetadataEntity?> = dao.observeMetadata()
    val books: Flow<List<BookEntity>> = dao.observeBooks()
    val instruments: Flow<List<InstrumentEntity>> = dao.observeInstruments()
    val selectedInstrumentId: Flow<String?> = profileStore.selectedInstrumentId
    val displayName: Flow<String> = profileStore.displayName
    val importProgress: StateFlow<ImportProgress?> = _importProgress
    val session: StateFlow<SessionState?> = _session
    val localSongId: StateFlow<String?> = _localSongId

    fun songsForBook(bookId: String): Flow<List<SongListItem>> = dao.observeSongsForBook(bookId)
    fun originalSongsForBook(bookId: String): Flow<List<SongListItem>> = dao.observeOriginalSongsForBook(bookId)
    fun allSongs(): Flow<List<SongListItem>> = dao.observeAllSongs()
    fun searchSongs(query: String): Flow<List<SongListItem>> = dao.observeSearchSongs(query)
    fun song(songId: String): Flow<SongEntity?> = dao.observeSong(songId)
    fun partsForSong(songId: String): Flow<List<PartWithInstrument>> = dao.observePartsForSong(songId)
    fun missingParts(instrumentId: String?): Flow<List<PartWithInstrument>> = dao.observeMissingParts(instrumentId)

    suspend fun setSelectedInstrument(id: String) = profileStore.setSelectedInstrument(id)
    suspend fun setDisplayName(name: String) = profileStore.setDisplayName(name)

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
            )
            if (next == this) this else next
        }
        if (updated != session) _session.value = updated
    }

    fun createSession(name: String, password: String, displayName: String, instrumentId: String?) {
        val userId = "local"
        _session.value = SessionState(
            name = name.trim().ifBlank { "Session" },
            password = password,
            currentSongId = _localSongId.value,
            playedSongIds = _localSongId.value?.let { setOf(it) } ?: emptySet(),
            role = SessionRole.Master,
            localUserId = userId,
            participants = listOf(
                SessionParticipant(
                    id = userId,
                    displayName = displayName,
                    instrumentId = instrumentId,
                    localSongId = _localSongId.value,
                    isMaster = true,
                ),
            ),
        )
    }

    fun leaveSession() {
        _session.value = null
    }

    fun becomeMaster(password: String): Boolean {
        val session = _session.value ?: return false
        if (password != session.password) return false
        _session.value = session.copy(role = SessionRole.Master).withLocalParticipant { copy(isMaster = true) }
        return true
    }

    fun setSessionSong(songId: String) {
        val session = _session.value ?: return
        if (session.role != SessionRole.Master) return
        _localSongId.value = songId
        _session.value = session.copy(
            currentSongId = songId,
            playedSongIds = session.playedSongIds + songId,
        )
            .withParticipants { copy(localSongId = songId) }
    }

    fun setSessionPassword(password: String) {
        val session = _session.value ?: return
        if (session.role != SessionRole.Master) return
        _session.value = session.copy(password = password)
    }

    fun setSessionName(name: String) {
        val session = _session.value ?: return
        if (session.role != SessionRole.Master) return
        _session.value = session.copy(name = name.trim().ifBlank { session.name })
    }

    fun returnToSessionSong(): String? {
        val songId = _session.value?.currentSongId ?: return null
        setLocalSong(songId)
        return songId
    }

    suspend fun defaultPartForSong(songId: String, instrumentId: String?): String? =
        withContext(Dispatchers.IO) {
            dao.getPartsForSong(songId)
                .filter { instrumentId == null || it.instrumentId == instrumentId }
                .firstOrNull { it.isAvailable }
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
}

enum class SessionRole { Musician, Master }

data class SessionState(
    val name: String,
    val password: String,
    val currentSongId: String?,
    val playedSongIds: Set<String> = emptySet(),
    val role: SessionRole,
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
