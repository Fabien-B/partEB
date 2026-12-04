package com.eb19.parteb2.data

import android.net.Uri
import android.util.Base64
import com.eb19.parteb2.model.Manifest
import com.eb19.parteb2.model.Part
import com.eb19.parteb2.model.Source
import com.eb19.parteb2.model.parseManifest
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream

/** What the sync is doing, for the UI. */
data class SyncStatus(
    val checking: Boolean = false,
    val queued: Int = 0,
    val done: Int = 0,
    val failed: Int = 0,
    val message: String = "",
    val error: Boolean = false,
) {
    val busy get() = checking || queued > done + failed
}

/**
 * Updates from a source with the library folder layout (base URL + path from the manifest): the Internet
 * server (library.php/) or any static HTTP server on the LAN (a phone serving an unzipped export), and ZIP
 * import. PDFs are verified against their sha256 and stored by it.
 */
class Sync(private val lib: Library) {
    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    private val queue = Channel<Part>(Channel.UNLIMITED)
    private val inQueue = ConcurrentHashMap.newKeySet<String>()   // sha256 queued or downloading
    private val batchQueued = AtomicInteger()
    private val batchDone = AtomicInteger()
    private val batchFailed = AtomicInteger()
    private var checkJob: Job? = null

    init {
        repeat(WORKERS) { lib.scope.launch { for (p in queue) work(p) } }
    }

    // ---------------------------------------------------------------- catalogue

    /** The address that answered last: downloads go there first. */
    private val _activeUrl = MutableStateFlow<String?>(null)
    /** The address that answered last (shared with the group when it is on the local network). */
    val activeUrl: StateFlow<String?> = _activeUrl.asStateFlow()

    /**
     * Fetch the manifest (cheap when unchanged) from the first address, or the second if the first does not
     * answer; then download what the sync choices ask for.
     */
    fun checkForUpdate(downloadAfter: Boolean = true) {
        if (checkJob?.isActive == true) return
        checkJob = lib.scope.launch {
            _status.update { it.copy(checking = true, message = "Recherche de mises à jour…", error = false) }
            val src = lib.state.value.source
            val errors = mutableListOf<String>()
            for ((i, url) in src.urls.withIndex()) {
                try {
                    val msg = fetchManifest(src, url, quick = i < src.urls.lastIndex)
                    _activeUrl.value = url
                    lib.update { it.copy(lastCheck = Library.now()) }
                    val via = if (src.urls.size > 1) " (${hostOf(url)})" else ""
                    _status.update { it.copy(checking = false, message = msg + via) }
                    if (downloadAfter) enqueue(lib.missingForSync())
                    return@launch
                } catch (e: Exception) {
                    android.util.Log.w("partEB", "manifest from $url failed", e)
                    errors += (if (src.urls.size > 1) "${hostOf(url)} : " else "") + errorText(e)
                }
            }
            if (errors.isEmpty()) errors += "Aucune adresse de mise à jour"
            _status.update { it.copy(checking = false, message = errors.joinToString(" ; "), error = true) }
        }
    }

    private fun fetchManifest(src: Source, url: String, quick: Boolean): String {
        checkSource(url)
        val sameSource = lib.manifest.value != null && src.validatorUrl == url
        val conn = open(url, src.password, "manifest.json", quick,
            etag = if (sameSource) src.etag else "", lastModified = if (sameSource) src.lastModified else "")
        try {
            return when (val code = conn.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> "Bibliothèque à jour"
                HttpURLConnection.HTTP_OK -> {
                    val text = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                    val m = parseManifest(text)
                    val etag = conn.getHeaderField("ETag") ?: ""
                    val lastModified = conn.getHeaderField("Last-Modified") ?: ""
                    val before = lib.manifest.value?.version
                    if (lib.adoptManifest(text, m)) {
                        lib.update { it.copy(source = it.source.copy(etag = etag, lastModified = lastModified, validatorUrl = url)) }
                        if (before == null || before != m.version) "Bibliothèque mise à jour : version ${m.version}" else "Bibliothèque à jour"
                    } else "Version plus ancienne (${m.version}) : gardée telle quelle"
                }
                HttpURLConnection.HTTP_UNAUTHORIZED -> throw IOException("Mot de passe refusé")
                else -> throw IOException("Réponse du serveur : $code")
            }
        } finally {
            conn.disconnect()
        }
    }

    // ---------------------------------------------------------------- downloads

    /** Queue parts for download (one part, a song, a carnet, the sync choices). Already there: skipped. */
    fun enqueue(parts: List<Part>) {
        val todo = parts.filter { it.sha256 != null && !lib.isDownloaded(it) && inQueue.add(it.sha256) }
        if (todo.isEmpty()) {
            if (!_status.value.busy && parts.isNotEmpty()) _status.update { it.copy(message = "Déjà téléchargé", error = false) }
            return
        }
        if (!_status.value.busy) { batchQueued.set(0); batchDone.set(0); batchFailed.set(0) }
        batchQueued.addAndGet(todo.size)
        publish()
        todo.forEach { queue.trySend(it) }
    }

    private suspend fun work(p: Part) {
        val sha = p.sha256!!
        try {
            val src = lib.state.value.source
            // The address that answered last first, then the others.
            val urls = src.urls.sortedBy { if (it == _activeUrl.value) 0 else 1 }
            if (urls.isEmpty()) throw IOException("Aucune adresse de mise à jour")
            var error: Exception? = null
            for ((i, url) in urls.withIndex()) {
                try {
                    checkSource(url)
                    val conn = open(url, src.password, p.path, quick = i < urls.lastIndex)
                    try {
                        when (conn.responseCode) {
                            HttpURLConnection.HTTP_OK -> conn.inputStream.use { store(it, sha) }
                            HttpURLConnection.HTTP_UNAUTHORIZED -> throw IOException("Mot de passe refusé")
                            HttpURLConnection.HTTP_NOT_FOUND -> throw IOException("Absent du serveur : ${p.path.substringAfterLast('/')}")
                            else -> throw IOException("Réponse du serveur : ${conn.responseCode}")
                        }
                    } finally {
                        conn.disconnect()
                    }
                    _activeUrl.value = url
                    error = null
                    break
                } catch (e: Exception) {
                    error = e
                }
            }
            error?.let { throw it }
            batchDone.incrementAndGet()
        } catch (e: Exception) {
            android.util.Log.w("partEB", "download failed: ${p.path}", e)
            batchFailed.incrementAndGet()
            _status.update { it.copy(message = errorText(e), error = true) }
        } finally {
            inQueue.remove(sha)
            publish()
        }
    }

    private fun publish() {
        val q = batchQueued.get(); val d = batchDone.get(); val f = batchFailed.get()
        _status.update {
            val running = q > d + f
            it.copy(
                queued = q, done = d, failed = f,
                message = when {
                    running -> "Téléchargement : ${d + f + 1}/$q"
                    f > 0 -> "$d PDF téléchargé(s), $f échec(s)" + if (it.error && it.message.isNotEmpty() && !it.message.startsWith("Téléchargement")) " — ${it.message}" else ""
                    else -> "$d PDF téléchargé(s)"
                },
                error = !running && f > 0,
            )
        }
    }

    /** Copy a stream to pdfs/<sha>.pdf if its checksum is right. Returns false (and keeps nothing) otherwise. */
    private fun store(input: InputStream, expectedSha: String?): Boolean {
        val tmp = File.createTempFile("download", ".tmp", lib.pdfDir)
        try {
            val md = MessageDigest.getInstance("SHA-256")
            tmp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                    out.write(buf, 0, n)
                }
            }
            val sha = md.digest().joinToString("") { "%02x".format(it) }
            if (expectedSha != null && sha != expectedSha) {
                throw IOException("Fichier différent de celui attendu (mise à jour en cours sur le serveur ?)")
            }
            if (!tmp.renameTo(lib.pdfFile(sha))) throw IOException("Écriture impossible")
            lib.stored(sha)
            return true
        } finally {
            tmp.delete()
        }
    }

    // ---------------------------------------------------------------- ZIP import (offline)

    /**
     * Import a ZIP export: its manifest replaces the catalogue unless older, and its PDFs that the catalogue
     * lists are copied (only the ones not already here). Two passes, since manifest.json may not come first.
     */
    fun importZip(uri: Uri) {
        lib.scope.launch {
            _status.update { it.copy(checking = true, message = "Lecture du ZIP…", error = false) }
            try {
                val cr = lib.ctxResolver()
                var zipManifest: Pair<String, Manifest>? = null
                cr.openInputStream(uri)!!.use { raw ->
                    ZipInputStream(raw.buffered()).use { zin ->
                        while (true) {
                            val e = zin.nextEntry ?: break
                            if (e.name == "manifest.json") {
                                val text = zin.readBytes().toString(Charsets.UTF_8)
                                zipManifest = text to parseManifest(text)
                                break
                            }
                        }
                    }
                }
                var note = ""
                zipManifest?.let { (text, m) ->
                    note = if (lib.adoptManifest(text, m)) "catalogue version ${m.version}, "
                    else "catalogue du ZIP plus ancien (${m.version}) ignoré, "
                }
                val m = lib.manifest.value ?: throw IOException("Ce ZIP n’a pas de manifest.json")
                val wanted = HashMap<String, String>()   // path -> sha
                for (s in m.songs) for (p in s.parts) if (p.sha256 != null) wanted[p.path] = p.sha256
                zipManifest?.second?.songs?.forEach { s -> s.parts.forEach { p -> if (p.sha256 != null) wanted.putIfAbsent(p.path, p.sha256) } }
                var copied = 0; var bad = 0; var n = 0
                cr.openInputStream(uri)!!.use { raw ->
                    ZipInputStream(raw.buffered()).use { zin ->
                        while (true) {
                            val e = zin.nextEntry ?: break
                            val sha = wanted[e.name] ?: continue
                            n++
                            if (sha in lib.downloaded.value) continue
                            _status.update { it.copy(message = "Import du ZIP : $n PDF lus") }
                            try { if (store(zin, sha)) copied++ } catch (_: IOException) { bad++ }
                        }
                    }
                }
                val msg = "ZIP importé : ${note}$copied PDF copié(s)" + if (bad > 0) ", $bad illisible(s)" else ""
                _status.update { it.copy(checking = false, message = msg, error = bad > 0) }
            } catch (e: Exception) {
                _status.update { it.copy(checking = false, message = "Import impossible : ${errorText(e)}", error = true) }
            }
        }
    }

    // ---------------------------------------------------------------- HTTP

    /** [quick]: another address can be tried after this one, so give up sooner if it does not answer. */
    private fun open(url: String, password: String, path: String, quick: Boolean = false,
                     etag: String = "", lastModified: String = ""): HttpURLConnection {
        val base = url.let { if (it.endsWith("/")) it else "$it/" }
        val encoded = path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val conn = URL(base + encoded).openConnection() as HttpURLConnection
        conn.connectTimeout = if (quick) 4_000 else 10_000
        conn.readTimeout = if (quick) 10_000 else 30_000
        conn.useCaches = false
        if (password.isNotEmpty()) {
            val token = Base64.encodeToString(":$password".toByteArray(), Base64.NO_WRAP)
            conn.setRequestProperty("Authorization", "Basic $token")
        }
        if (etag.isNotEmpty()) conn.setRequestProperty("If-None-Match", etag)
        if (lastModified.isNotEmpty()) conn.setRequestProperty("If-Modified-Since", lastModified)
        return conn
    }

    /** Plain http only on the local network (a phone at rehearsal); https on the Internet. */
    private fun checkSource(url: String) {
        val uri = runCatching { URI(url) }.getOrNull()
        if (uri?.host == null || uri.scheme !in setOf("http", "https")) throw IOException("Adresse de mise à jour invalide")
        if (uri.scheme == "http") {
            val addr = runCatching { InetAddress.getByName(uri.host) }.getOrNull()
            val local = addr != null && (addr.isSiteLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress)
            if (!local) throw IOException("http seulement sur le réseau local : utiliser https")
        }
    }

    private fun hostOf(url: String) = runCatching { URI(url).host }.getOrNull() ?: url

    private fun errorText(e: Exception): String = when (e) {
        is java.net.UnknownHostException -> "Pas de connexion au serveur"
        is java.net.SocketTimeoutException -> "Le serveur ne répond pas"
        is java.net.ConnectException -> "Connexion impossible"
        else -> e.message ?: e.javaClass.simpleName
    }

    companion object {
        const val WORKERS = 3
    }
}
