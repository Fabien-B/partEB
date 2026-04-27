package com.eb19.parteb.data

import android.content.Context
import android.net.Uri
import com.eb19.parteb.importer.LibraryImporter
import kotlinx.coroutines.flow.Flow

class LibraryRepository(
    private val context: Context,
    private val dao: LibraryDao,
    private val profileStore: ProfileStore,
) {
    val songCount: Flow<Int> = dao.observeSongCount()
    val metadata: Flow<LibraryMetadataEntity?> = dao.observeMetadata()
    val books: Flow<List<BookEntity>> = dao.observeBooks()
    val instruments: Flow<List<InstrumentEntity>> = dao.observeInstruments()
    val selectedInstrumentId: Flow<String?> = profileStore.selectedInstrumentId

    fun songsForBook(bookId: String): Flow<List<SongListItem>> = dao.observeSongsForBook(bookId)
    fun allSongs(): Flow<List<SongListItem>> = dao.observeAllSongs()
    fun searchSongs(query: String): Flow<List<SongListItem>> = dao.observeSearchSongs(query)
    fun song(songId: String): Flow<SongEntity?> = dao.observeSong(songId)
    fun partsForSong(songId: String): Flow<List<PartWithInstrument>> = dao.observePartsForSong(songId)
    fun missingParts(instrumentId: String?): Flow<List<PartWithInstrument>> = dao.observeMissingParts(instrumentId)

    suspend fun setSelectedInstrument(id: String) = profileStore.setSelectedInstrument(id)

    suspend fun importLibrary(uri: Uri): ImportSummary {
        val summary = LibraryImporter(context, dao).importLibrary(uri)
        profileStore.clearSelectedInstrument()
        return summary
    }

    suspend fun importMissingPdfs(uri: Uri): ImportSummary =
        LibraryImporter(context, dao).importMissingPdfs(uri)

    suspend fun resolvePart(partId: String): ResolvedPart? {
        val part = dao.getPart(partId) ?: return null
        val official = part.pdfFileId?.let { dao.getPdfFile(it) }
        val override = dao.getOverride(partId)?.pdfFileId?.let { dao.getPdfFile(it) }
        return ResolvedPart(part, official, override)
    }

    suspend fun replaceOverride(partId: String, uri: Uri): ImportSummary =
        LibraryImporter(context, dao).replaceOverride(partId, uri)

    suspend fun removeOverride(partId: String) = dao.deleteOverride(partId)
}

data class ImportSummary(
    val songs: Int = 0,
    val parts: Int = 0,
    val pdfsImported: Int = 0,
    val unavailableParts: Int = 0,
    val message: String = "",
)
