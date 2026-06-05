package com.eb19.parteb.importer

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.eb19.parteb.data.BookEntity
import com.eb19.parteb.data.BookSongEntity
import com.eb19.parteb.data.ImportProgress
import com.eb19.parteb.data.ImportSummary
import com.eb19.parteb.data.InstrumentEntity
import com.eb19.parteb.data.LibraryDao
import com.eb19.parteb.data.LibraryMetadataEntity
import com.eb19.parteb.data.PartEntity
import com.eb19.parteb.data.PdfFileEntity
import com.eb19.parteb.data.OriginalBookSongEntity
import com.eb19.parteb.data.SongEntity
import com.eb19.parteb.data.UserPartOverrideEntity
import com.eb19.parteb.domain.normalizeVoice
import com.eb19.parteb.domain.partId
import com.eb19.parteb.domain.slugId
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject

class ImportException(message: String) : IllegalArgumentException(message)

class LibraryImporter(
    private val context: Context,
    private val dao: LibraryDao,
    private val progress: (ImportProgress) -> Unit = {},
) {
    suspend fun importLibrary(uri: Uri): ImportSummary {
        progress(ImportProgress("Reading ZIP"))
        val staged = unzip(uri)
        val manifestFile = staged["manifest.json"] ?: throw ImportException("manifest.json is missing")
        progress(ImportProgress("Parsing manifest"))
        val manifest = parseManifest(manifestFile.readText())
        return importParsedManifest(manifest, staged)
    }

    suspend fun importManifestJson(text: String): ImportSummary {
        progress(ImportProgress("Parsing manifest"))
        return importParsedManifest(parseManifest(text), emptyMap())
    }

    private suspend fun importParsedManifest(
        manifest: ParsedManifest,
        staged: Map<String, File>,
    ): ImportSummary {
        val importDir = File(context.filesDir, "pdfs_import_${UUID.randomUUID()}").also { it.mkdirs() }
        val packagedParts = mutableListOf<PackagedPart>()
        val pdfFiles = mutableListOf<PdfFileEntity>()
        val finalParts = mutableListOf<PartEntity>()
        var fallbackPdfs = 0

        for ((index, part) in manifest.parts.withIndex()) {
            progress(ImportProgress("Validating PDFs", index, manifest.parts.size))
            val stagedPdf = staged["pdfs/${part.pdfArchivePath}"]
            if (stagedPdf == null) {
                val fallback = fallbackPdfFor(part, importDir)
                if (fallback != null) {
                    pdfFiles += fallback.pdf
                    finalParts += fallback.part
                    fallbackPdfs += 1
                } else {
                    finalParts += part.toEntity(pdfFileId = null, pageCount = null, isAvailable = false)
                }
                continue
            }
            val actualSha = sha256(stagedPdf)
            if (!actualSha.equals(part.sha256, ignoreCase = true)) {
                throw ImportException("Hash mismatch for ${part.pdfArchivePath}")
            }
            packagedParts += PackagedPart(part, stagedPdf, actualSha, pageCount(stagedPdf))
        }

        for ((index, packaged) in packagedParts.withIndex()) {
            progress(ImportProgress("Copying PDFs", index, packagedParts.size))
            val stored = copyPdfToInternal(packaged.file, importDir)
            val pdf = PdfFileEntity(
                id = packaged.sha256,
                archivePath = packaged.part.pdfArchivePath,
                sha256 = packaged.sha256,
                localPath = stored.absolutePath,
            )
            pdfFiles += pdf
            finalParts += packaged.part.toEntity(pdfFileId = pdf.id, pageCount = packaged.pageCount, isAvailable = true)
        }

        progress(ImportProgress("Saving catalog"))
        dao.replaceCatalog(
            metadata = LibraryMetadataEntity(version = manifest.version, date = manifest.date),
            songs = manifest.songs,
            books = manifest.books,
            bookSongs = manifest.bookSongs,
            originalBookSongs = manifest.bookSongs.map { OriginalBookSongEntity(it.bookId, it.songId, it.no) },
            instruments = manifest.instruments,
            pdfFiles = pdfFiles.distinctBy { it.id },
            parts = finalParts,
        )
        cleanupOldPdfStorage(keepDir = importDir)
        progress(ImportProgress("Library imported", 1, 1))
        val message = if (fallbackPdfs > 0) {
            "Library imported ($fallbackPdfs fallback PDF(s) kept)"
        } else {
            "Library imported"
        }
        return ImportSummary(
            songs = manifest.songs.size,
            parts = finalParts.size,
            pdfsImported = pdfFiles.size,
            unavailableParts = finalParts.count { !it.isAvailable },
            message = message,
        )
    }

    suspend fun exportManifestJson(): String {
        val metadata = dao.getMetadata() ?: throw ImportException("No catalog to export")
        val booksById = dao.getAllBooks().associateBy { it.id }
        val originalBookSongsBySong = dao.getAllOriginalBookSongs().groupBy { it.songId }
        val partsBySong = dao.getAllParts().groupBy { it.songId }
        val songs = JSONArray()
        dao.getAllSongs().forEach { song ->
            val songJson = JSONObject()
                .put("id", song.id)
                .put("title", song.title)
            songJson.put(
                "books",
                JSONArray().also { array ->
                    originalBookSongsBySong[song.id].orEmpty()
                        .sortedWith(compareBy<OriginalBookSongEntity> { it.no }.thenBy { it.bookId })
                        .forEach { bookSong ->
                            val book = booksById[bookSong.bookId] ?: return@forEach
                            array.put(
                                JSONObject()
                                    .put("bookname", book.name)
                                    .put("no", bookSong.no),
                            )
                        }
                },
            )
            songJson.put(
                "parts",
                JSONArray().also { array ->
                    partsBySong[song.id].orEmpty().forEach { part ->
                        val partJson = JSONObject()
                            .put("instrument", part.instrumentName)
                            .put("pdf", part.pdfArchivePath)
                            .put("sha256", part.expectedSha256)
                        part.voice?.let { partJson.put("voice", it) }
                        array.put(partJson)
                    }
                },
            )
            songs.put(songJson)
        }
        return JSONObject()
            .put("version", metadata.version)
            .put("date", metadata.date)
            .put("songs", songs)
            .toString()
    }

    suspend fun importMissingPdfs(uri: Uri): ImportSummary {
        progress(ImportProgress("Reading ZIP"))
        val staged = unzip(uri).filterKeys { it.startsWith("pdfs/") }
        var imported = 0

        staged.entries.forEachIndexed { index, (zipPath, file) ->
            progress(ImportProgress("Importing missing PDFs", index, staged.size))
            val archivePath = zipPath.removePrefix("pdfs/")
            val actualSha = sha256(file)
            val candidates = dao.getPartsByArchivePath(archivePath).ifEmpty {
                dao.getPartsByExpectedSha(actualSha)
            }
            for (part in candidates) {
                if (!part.expectedSha256.equals(actualSha, ignoreCase = true)) continue
                val stored = copyPdfToInternal(file)
                val pdf = PdfFileEntity(
                    id = actualSha,
                    archivePath = part.pdfArchivePath,
                    sha256 = actualSha,
                    localPath = stored.absolutePath,
                )
                dao.upsertPdfFiles(listOf(pdf))
                dao.markPartAvailable(part.id, pdf.id, pageCount(stored))
                imported += 1
            }
        }

        progress(ImportProgress("Missing PDFs imported", 1, 1))
        return ImportSummary(pdfsImported = imported, message = "$imported PDF(s) imported")
    }

    suspend fun importReceivedMissingPdf(
        partId: String,
        archivePath: String,
        expectedSha256: String,
        bytes: ByteArray,
    ): ImportSummary {
        val part = dao.getPart(partId) ?: throw ImportException("Matching part is missing")
        if (part.pdfArchivePath != archivePath) throw ImportException("PDF path does not match this part")
        if (!part.expectedSha256.equals(expectedSha256, ignoreCase = true)) {
            throw ImportException("PDF hash does not match this part")
        }
        val currentPdf = part.pdfFileId?.let { dao.getPdfFile(it) }
        if (currentPdf?.sha256?.equals(part.expectedSha256, ignoreCase = true) == true) {
            return ImportSummary(message = "PDF already installed")
        }

        progress(ImportProgress("Receiving PDF"))
        val source = File.createTempFile("received", ".pdf", context.cacheDir)
        FileOutputStream(source).use { output -> output.write(bytes) }
        val actualSha = sha256(source)
        if (!actualSha.equals(part.expectedSha256, ignoreCase = true)) {
            source.delete()
            throw ImportException("Received PDF hash is invalid")
        }

        progress(ImportProgress("Saving received PDF"))
        val stored = copyPdfToInternal(source)
        source.delete()
        val pdf = PdfFileEntity(
            id = actualSha,
            archivePath = part.pdfArchivePath,
            sha256 = actualSha,
            localPath = stored.absolutePath,
        )
        dao.upsertPdfFiles(listOf(pdf))
        dao.markPartAvailable(part.id, pdf.id, pageCount(stored))
        progress(ImportProgress("PDF received", 1, 1))
        return ImportSummary(pdfsImported = 1, message = "PDF received")
    }

    suspend fun replaceOverride(partId: String, uri: Uri): ImportSummary {
        progress(ImportProgress("Reading PDF"))
        val source = File.createTempFile("override", ".pdf", context.cacheDir)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(source).use { output -> input.copyTo(output) }
        } ?: throw ImportException("Unable to open selected PDF")
        val hash = sha256(source)
        progress(ImportProgress("Saving personal version"))
        val stored = copyPdfToInternal(source)
        val pdf = PdfFileEntity(
            id = hash,
            archivePath = "override/$hash.pdf",
            sha256 = hash,
            localPath = stored.absolutePath,
        )
        dao.upsertPdfFiles(listOf(pdf))
        dao.upsertOverride(
            UserPartOverrideEntity(
                id = partId,
                partId = partId,
                pdfFileId = pdf.id,
                createdAt = System.currentTimeMillis(),
            )
        )
        progress(ImportProgress("Personal version saved", 1, 1))
        return ImportSummary(pdfsImported = 1, message = "Personal version saved")
    }

    private fun parseManifest(text: String): ParsedManifest {
        val root = runCatching { JSONObject(text) }
            .getOrElse { throw ImportException("manifest.json is invalid JSON") }
        val version = root.optInt("version", -1).takeIf { it >= 0 }
            ?: throw ImportException("Manifest version is missing")
        val date = root.optString("date")
        if (!Regex("\\d{4}-\\d{2}-\\d{2}").matches(date)) {
            throw ImportException("Manifest date must use YYYY-MM-DD")
        }
        val songsJson = root.optJSONArray("songs") ?: throw ImportException("Manifest songs are missing")
        val songs = mutableListOf<SongEntity>()
        val books = linkedMapOf<String, BookEntity>()
        val bookSongs = mutableListOf<BookSongEntity>()
        val instruments = linkedMapOf<String, InstrumentEntity>()
        val parts = mutableListOf<ParsedPart>()

        for (songIndex in 0 until songsJson.length()) {
            val songJson = songsJson.optJSONObject(songIndex) ?: throw ImportException("Song entry is invalid")
            val songId = requiredString(songJson, "id")
            val title = requiredString(songJson, "title")
            songs += SongEntity(songId, title)

            val booksJson = songJson.optJSONArray("books") ?: throw ImportException("Books missing for $title")
            for (bookIndex in 0 until booksJson.length()) {
                val bookJson = booksJson.optJSONObject(bookIndex) ?: throw ImportException("Book entry is invalid")
                val bookName = requiredString(bookJson, "bookname")
                val no = bookJson.optInt("no", Int.MIN_VALUE)
                if (no == Int.MIN_VALUE) throw ImportException("Book number missing for $title")
                val bookId = slugId(bookName)
                books[bookId] = BookEntity(bookId, bookName, isProtected = true)
                bookSongs += BookSongEntity(bookId, songId, no)
            }

            val partsJson = songJson.optJSONArray("parts") ?: throw ImportException("Parts missing for $title")
            for (partIndex in 0 until partsJson.length()) {
                val partJson = partsJson.optJSONObject(partIndex) ?: throw ImportException("Part entry is invalid")
                val instrument = requiredString(partJson, "instrument")
                val instrumentId = slugId(instrument)
                val voice = normalizeVoice(partJson.optString("voice", "")).ifEmpty { null }
                val pdf = requiredString(partJson, "pdf")
                val sha = requiredString(partJson, "sha256").lowercase()
                instruments[instrumentId] = InstrumentEntity(instrumentId, instrument)
                parts += ParsedPart(songId, instrumentId, instrument, voice, pdf, sha)
            }
        }

        return ParsedManifest(version, date, songs, books.values.toList(), bookSongs, instruments.values.toList(), parts)
    }

    private fun requiredString(json: JSONObject, field: String): String {
        val value = json.optString(field, "").trim()
        if (value.isEmpty()) throw ImportException("Required field '$field' is missing")
        return value
    }

    private fun unzip(uri: Uri): Map<String, File> {
        val dir = File.createTempFile("zip", "", context.cacheDir).also { it.delete(); it.mkdirs() }
        val result = mutableMapOf<String, File>()
        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val cleanName = entry.name.trimStart('/')
                    val outFile = File(dir, cleanName.replace('/', '_'))
                    FileOutputStream(outFile).use { zip.copyTo(it) }
                    result[cleanName] = outFile
                }
            }
        } ?: throw ImportException("Unable to open ZIP")
        return result
    }

    private fun copyPdfToInternal(source: File): File {
        return copyPdfToInternal(source, File(context.filesDir, "pdfs").also { it.mkdirs() })
    }

    private fun copyPdfToInternal(source: File, dir: File): File {
        dir.mkdirs()
        val target = File(dir, "${UUID.randomUUID()}.pdf")
        FileInputStream(source).use { input ->
            FileOutputStream(target).use { output -> input.copyTo(output) }
        }
        return target
    }

    private suspend fun fallbackPdfFor(part: ParsedPart, importDir: File): FallbackPdf? {
        val previousPart = dao.getPart(part.id()) ?: return null
        val previousPdf = previousPart.pdfFileId?.let { dao.getPdfFile(it) } ?: return null
        val previousFile = File(previousPdf.localPath).takeIf { it.isFile } ?: return null
        val stored = copyPdfToInternal(previousFile, importDir)
        val pdf = previousPdf.copy(
            archivePath = part.pdfArchivePath,
            localPath = stored.absolutePath,
        )
        return FallbackPdf(
            pdf = pdf,
            part = part.toEntity(
                pdfFileId = pdf.id,
                pageCount = previousPart.pageCount ?: pageCount(stored),
                isAvailable = true,
            ),
        )
    }

    private fun cleanupOldPdfStorage(keepDir: File) {
        context.filesDir.listFiles()
            ?.filter { it.isDirectory && (it.name == "pdfs" || it.name.startsWith("pdfs_import_")) && it != keepDir }
            ?.forEach { it.deleteRecursively() }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun pageCount(file: File): Int? = runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer -> renderer.pageCount }
        }
    }.getOrNull()

    private data class ParsedManifest(
        val version: Int,
        val date: String,
        val songs: List<SongEntity>,
        val books: List<BookEntity>,
        val bookSongs: List<BookSongEntity>,
        val instruments: List<InstrumentEntity>,
        val parts: List<ParsedPart>,
    )

    private data class PackagedPart(
        val part: ParsedPart,
        val file: File,
        val sha256: String,
        val pageCount: Int?,
    )

    private data class FallbackPdf(
        val pdf: PdfFileEntity,
        val part: PartEntity,
    )

    private data class ParsedPart(
        val songId: String,
        val instrumentId: String,
        val instrumentName: String,
        val voice: String?,
        val pdfArchivePath: String,
        val sha256: String,
    ) {
        fun id(): String = partId(songId, instrumentName, voice, pdfArchivePath)

        fun toEntity(pdfFileId: String?, pageCount: Int?, isAvailable: Boolean): PartEntity =
            PartEntity(
                id = id(),
                songId = songId,
                instrumentId = instrumentId,
                instrumentName = instrumentName,
                voice = voice,
                pdfArchivePath = pdfArchivePath,
                expectedSha256 = sha256,
                pdfFileId = pdfFileId,
                pageCount = pageCount,
                isAvailable = isAvailable,
            )
    }
}
