package com.eb19.parteb2.data

import com.eb19.parteb2.model.withLocalSongs
import com.eb19.parteb2.model.LOCAL_SONG
import com.eb19.parteb2.model.LocalSong
import android.content.Context
import android.net.Uri
import com.eb19.parteb2.model.LocalPart
import com.eb19.parteb2.model.LocalState
import com.eb19.parteb2.model.Manifest
import com.eb19.parteb2.model.Part
import com.eb19.parteb2.model.PartChoice
import com.eb19.parteb2.model.json
import com.eb19.parteb2.model.parseManifest
import com.eb19.parteb2.model.partsToSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Everything stored on the tablet, under the app's private files:
 *   catalogue.json   the current library manifest (always the whole catalogue)
 *   pdfs/<sha256>.pdf every downloaded PDF, stored once by content
 *   local/<id>.pdf   local voices added by the user
 *   state.json       preferences, sync choices, source, per-song memory, set lists, played songs
 */
class Library(private val ctx: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dir = ctx.filesDir
    val pdfDir = File(dir, "pdfs").apply { mkdirs() }
    private val localDir = File(dir, "local").apply { mkdirs() }
    private val catalogueFile = File(dir, "catalogue.json")
    private val stateFile = File(dir, "state.json")
    private val saveLock = Mutex()

    private val _manifest = MutableStateFlow(loadManifest())
    val manifest: StateFlow<Manifest?> = _manifest.asStateFlow()

    private val _state = MutableStateFlow(loadState())
    val state: StateFlow<LocalState> = _state.asStateFlow()

    init {
        // A random id for the LAN group, made once.
        if (_state.value.deviceId.isEmpty()) update { it.copy(deviceId = UUID.randomUUID().toString()) }
    }

    /** sha256 of every PDF present in pdfs/. */
    private val _downloaded = MutableStateFlow(scanPdfs())
    val downloaded: StateFlow<Set<String>> = _downloaded.asStateFlow()

    val sync = Sync(this)
    val group = GroupLink(this, ctx)

    private fun loadManifest(): Manifest? =
        runCatching { if (catalogueFile.exists()) parseManifest(catalogueFile.readText()) else null }.getOrNull()

    private fun loadState(): LocalState =
        runCatching { json.decodeFromString(LocalState.serializer(), stateFile.readText()) }.getOrDefault(LocalState())

    private fun scanPdfs(): Set<String> =
        pdfDir.listFiles()?.filter { it.name.endsWith(".pdf") }?.map { it.name.removeSuffix(".pdf") }?.toSet() ?: emptySet()

    fun update(f: (LocalState) -> LocalState) {
        _state.update(f)
        val snapshot = _state.value
        scope.launch {
            saveLock.withLock { atomicWrite(stateFile, json.encodeToString(LocalState.serializer(), snapshot)) }
        }
    }

    /** Replace the catalogue (never with an older library version, unless forced). Returns true if adopted. */
    internal fun adoptManifest(text: String, m: Manifest, force: Boolean = false): Boolean {
        val cur = _manifest.value
        if (!force && cur != null && m.version < cur.version) return false
        atomicWrite(catalogueFile, text)
        _manifest.value = m
        removeUnused(m)
        return true
    }

    /** Delete PDFs no part of the catalogue uses any more (a changed PDF has a new checksum). */
    private fun removeUnused(m: Manifest) {
        val used = m.songs.flatMap { s -> s.parts.mapNotNull { it.sha256 } }.toSet()
        for (sha in _downloaded.value - used) pdfFile(sha).delete()
        _downloaded.value = scanPdfs()
    }

    internal fun ctxResolver() = ctx.contentResolver

    fun pdfFile(sha: String) = File(pdfDir, "$sha.pdf")
    fun localFile(l: LocalPart) = File(localDir, "${l.id}.pdf")

    internal fun stored(sha: String) = _downloaded.update { it + sha }

    fun isDownloaded(p: Part) = p.sha256 != null && p.sha256 in _downloaded.value

    /** The file to show for a choice, or null if not downloaded. */
    fun fileOf(c: PartChoice): File? = when {
        c.local != null -> localFile(c.local).takeIf { it.exists() }
        c.part?.sha256 != null && c.part.sha256 in _downloaded.value -> pdfFile(c.part.sha256)
        else -> null
    }

    /** Parts the sync choices ask for that are not on the tablet yet. */
    fun missingForSync(): List<Part> {
        val m = _manifest.value ?: return emptyList()
        val st = _state.value
        return partsToSync(m, st.prefs, st.sync).filter { !isDownloaded(it) }
    }

    fun usedBytes(): Long = (pdfDir.listFiles()?.sumOf { it.length() } ?: 0) + (localDir.listFiles()?.sumOf { it.length() } ?: 0)

    // ---------------------------------------------------------------- local voices

    fun addLocalPart(uri: Uri, songId: String, instrument: String, voice: String): LocalPart {
        val l = LocalPart(UUID.randomUUID().toString(), songId, instrument, voice.trim())
        val tmp = File(localDir, "${l.id}.tmp")
        ctx.contentResolver.openInputStream(uri)!!.use { input -> tmp.outputStream().use { input.copyTo(it) } }
        tmp.renameTo(localFile(l))
        update { it.copy(localParts = it.localParts + l) }
        return l
    }

    fun removeLocalPart(l: LocalPart) {
        localFile(l).delete()
        update { st -> st.copy(localParts = st.localParts.filter { it.id != l.id }) }
    }

    // ---------------------------------------------------------------- local songs

    /** A new song on this device only, with [uri] as its first part. Returns its id. */
    fun addLocalSong(uri: Uri, title: String, instrument: String, voice: String): String {
        val s = LocalSong(LOCAL_SONG + UUID.randomUUID().toString(), title.trim())
        addLocalPart(uri, s.id, instrument, voice)
        update { it.copy(localSongs = it.localSongs + s) }
        return s.id
    }

    fun renameLocalSong(id: String, title: String) =
        update { st -> st.copy(localSongs = st.localSongs.map { if (it.id == id) it.copy(title = title.trim()) else it }) }

    /** Removes a local song, its PDFs, and its place in this device's set lists. */
    fun removeLocalSong(id: String) {
        _state.value.localParts.filter { it.songId == id }.forEach { localFile(it).delete() }
        update { st ->
            st.copy(
                localSongs = st.localSongs.filter { it.id != id },
                localParts = st.localParts.filter { it.songId != id },
                setlists = st.setlists.map { sl -> sl.copy(songs = sl.songs - id) },
                memory = st.memory - id,
                played = st.played - id,
            )
        }
    }

    // ---------------------------------------------------------------- per song memory and played songs

    fun forgetSong(songId: String) = update { it.copy(memory = it.memory - songId) }

    fun markPlayed(songId: String) {
        if (songId !in _state.value.played) update { it.copy(played = it.played + songId) }
    }

    companion object {
        fun now(): String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))

        fun atomicWrite(f: File, text: String) {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(f)) {
                f.delete()
                tmp.renameTo(f)
            }
        }
    }
}
