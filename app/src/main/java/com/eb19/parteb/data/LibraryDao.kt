package com.eb19.parteb.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {
    @Query("SELECT COUNT(*) FROM songs")
    fun observeSongCount(): Flow<Int>

    @Query("SELECT * FROM library_metadata WHERE id = 'current'")
    fun observeMetadata(): Flow<LibraryMetadataEntity?>

    @Query("SELECT * FROM library_metadata WHERE id = 'current'")
    suspend fun getMetadata(): LibraryMetadataEntity?

    @Query("SELECT * FROM books ORDER BY isProtected DESC, name COLLATE NOCASE")
    fun observeBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM instruments ORDER BY name COLLATE NOCASE")
    fun observeInstruments(): Flow<List<InstrumentEntity>>

    @Query(
        """
        SELECT
            songs.id,
            songs.title,
            books.name AS bookName,
            book_songs.no AS bookNo,
            (
                SELECT original_books.name
                FROM original_book_songs
                INNER JOIN books AS original_books ON original_books.id = original_book_songs.bookId
                WHERE original_book_songs.songId = songs.id
                ORDER BY original_book_songs.no, original_books.name COLLATE NOCASE
                LIMIT 1
            ) AS originalBookName,
            (
                SELECT original_book_songs.no
                FROM original_book_songs
                INNER JOIN books AS original_books ON original_books.id = original_book_songs.bookId
                WHERE original_book_songs.songId = songs.id
                ORDER BY original_book_songs.no, original_books.name COLLATE NOCASE
                LIMIT 1
            ) AS originalBookNo
        FROM songs
        INNER JOIN book_songs ON songs.id = book_songs.songId
        INNER JOIN books ON books.id = book_songs.bookId
        WHERE book_songs.bookId = :bookId
        ORDER BY book_songs.no, songs.title COLLATE NOCASE
        """
    )
    fun observeSongsForBook(bookId: String): Flow<List<SongListItem>>

    @Query(
        """
        SELECT
            songs.id,
            songs.title,
            books.name AS bookName,
            original_book_songs.no AS bookNo,
            books.name AS originalBookName,
            original_book_songs.no AS originalBookNo
        FROM songs
        INNER JOIN original_book_songs ON songs.id = original_book_songs.songId
        INNER JOIN books ON books.id = original_book_songs.bookId
        WHERE original_book_songs.bookId = :bookId
        ORDER BY original_book_songs.no, songs.title COLLATE NOCASE
        """
    )
    fun observeOriginalSongsForBook(bookId: String): Flow<List<SongListItem>>

    @Query(
        """
        SELECT
            songs.id,
            songs.title,
            books.name AS bookName,
            book_songs.no AS bookNo,
            NULL AS originalBookName,
            NULL AS originalBookNo
        FROM songs
        LEFT JOIN book_songs ON songs.id = book_songs.songId
        LEFT JOIN books ON books.id = book_songs.bookId
        ORDER BY songs.title COLLATE NOCASE, books.name COLLATE NOCASE, book_songs.no
        """
    )
    fun observeAllSongs(): Flow<List<SongListItem>>

    @Query(
        """
        SELECT
            songs.id,
            songs.title,
            books.name AS bookName,
            book_songs.no AS bookNo,
            NULL AS originalBookName,
            NULL AS originalBookNo
        FROM songs
        LEFT JOIN book_songs ON songs.id = book_songs.songId
        LEFT JOIN books ON books.id = book_songs.bookId
        WHERE songs.title LIKE '%' || :query || '%'
        ORDER BY songs.title COLLATE NOCASE, books.name COLLATE NOCASE, book_songs.no
        """
    )
    fun observeSearchSongs(query: String): Flow<List<SongListItem>>

    @Query("SELECT * FROM songs WHERE id = :songId")
    fun observeSong(songId: String): Flow<SongEntity?>

    @Query(
        """
        SELECT
            songs.id,
            songs.title,
            books.name AS bookName,
            book_songs.no AS bookNo,
            (
                SELECT original_books.name
                FROM original_book_songs
                INNER JOIN books AS original_books ON original_books.id = original_book_songs.bookId
                WHERE original_book_songs.songId = songs.id
                ORDER BY original_book_songs.no, original_books.name COLLATE NOCASE
                LIMIT 1
            ) AS originalBookName,
            (
                SELECT original_book_songs.no
                FROM original_book_songs
                INNER JOIN books AS original_books ON original_books.id = original_book_songs.bookId
                WHERE original_book_songs.songId = songs.id
                ORDER BY original_book_songs.no, original_books.name COLLATE NOCASE
                LIMIT 1
            ) AS originalBookNo
        FROM songs
        LEFT JOIN book_songs ON songs.id = book_songs.songId
        LEFT JOIN books ON books.id = book_songs.bookId
        WHERE songs.id = :songId
        ORDER BY book_songs.no, books.name COLLATE NOCASE
        LIMIT 1
        """
    )
    fun observeSongListItem(songId: String): Flow<SongListItem?>

    @Query(
        """
        SELECT parts.*, EXISTS(
            SELECT 1 FROM user_part_overrides WHERE user_part_overrides.partId = parts.id
        ) AS hasOverride,
        EXISTS(
            SELECT 1 FROM pdf_files
            WHERE pdf_files.id = parts.pdfFileId
              AND LOWER(pdf_files.sha256) != LOWER(parts.expectedSha256)
        ) AS isOutdated
        FROM parts
        WHERE songId = :songId
        ORDER BY instrumentName COLLATE NOCASE, voice COLLATE NOCASE
        """
    )
    fun observePartsForSong(songId: String): Flow<List<PartWithInstrument>>

    @Query(
        """
        SELECT parts.*, EXISTS(
            SELECT 1 FROM user_part_overrides WHERE user_part_overrides.partId = parts.id
        ) AS hasOverride,
        EXISTS(
            SELECT 1 FROM pdf_files
            WHERE pdf_files.id = parts.pdfFileId
              AND LOWER(pdf_files.sha256) != LOWER(parts.expectedSha256)
        ) AS isOutdated
        FROM parts
        WHERE songId = :songId
        ORDER BY instrumentName COLLATE NOCASE, voice COLLATE NOCASE
        """
    )
    suspend fun getPartsForSong(songId: String): List<PartWithInstrument>

    @Query(
        """
        SELECT parts.*, EXISTS(
            SELECT 1 FROM user_part_overrides WHERE user_part_overrides.partId = parts.id
        ) AS hasOverride,
        EXISTS(
            SELECT 1 FROM pdf_files
            WHERE pdf_files.id = parts.pdfFileId
              AND LOWER(pdf_files.sha256) != LOWER(parts.expectedSha256)
        ) AS isOutdated
        FROM parts
        WHERE (
            isAvailable = 0 OR EXISTS(
                SELECT 1 FROM pdf_files
                WHERE pdf_files.id = parts.pdfFileId
                  AND LOWER(pdf_files.sha256) != LOWER(parts.expectedSha256)
            )
        )
          AND (:instrumentId IS NULL OR instrumentId = :instrumentId)
        ORDER BY isAvailable DESC, instrumentName COLLATE NOCASE, songId COLLATE NOCASE, voice COLLATE NOCASE
        """
    )
    fun observeMissingParts(instrumentId: String?): Flow<List<PartWithInstrument>>

    @Query("SELECT * FROM parts WHERE id = :partId")
    suspend fun getPart(partId: String): PartEntity?

    @Query("SELECT * FROM pdf_files WHERE id = :id")
    suspend fun getPdfFile(id: String): PdfFileEntity?

    @Query("SELECT * FROM user_part_overrides WHERE partId = :partId")
    suspend fun getOverride(partId: String): UserPartOverrideEntity?

    @Query("SELECT * FROM books WHERE id = :bookId")
    suspend fun getBook(bookId: String): BookEntity?

    @Query("SELECT * FROM book_songs WHERE bookId = :bookId AND songId = :songId")
    suspend fun getBookSong(bookId: String, songId: String): BookSongEntity?

    @Query("SELECT * FROM book_songs WHERE bookId = :bookId ORDER BY no, songId COLLATE NOCASE")
    suspend fun getBookSongsForBook(bookId: String): List<BookSongEntity>

    @Query("SELECT COALESCE(MAX(no), 0) FROM book_songs WHERE bookId = :bookId")
    suspend fun getMaxBookSongNo(bookId: String): Int

    @Query("SELECT * FROM original_book_songs WHERE bookId = :bookId")
    suspend fun getOriginalBookSongs(bookId: String): List<OriginalBookSongEntity>

    @Query("SELECT * FROM songs ORDER BY title COLLATE NOCASE, id")
    suspend fun getAllSongs(): List<SongEntity>

    @Query("SELECT * FROM books ORDER BY name COLLATE NOCASE, id")
    suspend fun getAllBooks(): List<BookEntity>

    @Query("SELECT * FROM original_book_songs ORDER BY bookId, no, songId")
    suspend fun getAllOriginalBookSongs(): List<OriginalBookSongEntity>

    @Query("SELECT * FROM parts ORDER BY songId, instrumentName COLLATE NOCASE, voice COLLATE NOCASE")
    suspend fun getAllParts(): List<PartEntity>

    @Query("SELECT * FROM parts WHERE pdfArchivePath = :archivePath")
    suspend fun getPartsByArchivePath(archivePath: String): List<PartEntity>

    @Query("SELECT * FROM parts WHERE expectedSha256 = :sha256")
    suspend fun getPartsByExpectedSha(sha256: String): List<PartEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSongs(items: List<SongEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBooks(items: List<BookEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookSongs(items: List<BookSongEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOriginalBookSongs(items: List<OriginalBookSongEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBookSong(item: BookSongEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInstruments(items: List<InstrumentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertParts(items: List<PartEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPdfFiles(items: List<PdfFileEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMetadata(item: LibraryMetadataEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOverride(item: UserPartOverrideEntity)

    @Query("DELETE FROM user_part_overrides WHERE partId = :partId")
    suspend fun deleteOverride(partId: String)

    @Query("UPDATE parts SET pdfFileId = :pdfFileId, pageCount = :pageCount, isAvailable = 1 WHERE id = :partId")
    suspend fun markPartAvailable(partId: String, pdfFileId: String, pageCount: Int?)

    @Query("DELETE FROM library_metadata")
    suspend fun clearMetadata()

    @Query("DELETE FROM user_part_overrides")
    suspend fun clearOverrides()

    @Query("DELETE FROM parts")
    suspend fun clearParts()

    @Query("DELETE FROM pdf_files")
    suspend fun clearPdfFiles()

    @Query("DELETE FROM book_songs")
    suspend fun clearBookSongs()

    @Query("DELETE FROM original_book_songs")
    suspend fun clearOriginalBookSongs()

    @Query("DELETE FROM book_songs WHERE bookId = :bookId")
    suspend fun clearBookSongsForBook(bookId: String)

    @Query("DELETE FROM book_songs WHERE bookId = :bookId AND songId = :songId")
    suspend fun deleteBookSong(bookId: String, songId: String)

    @Query("DELETE FROM books WHERE id = :bookId")
    suspend fun deleteBook(bookId: String)

    @Query("DELETE FROM books")
    suspend fun clearBooks()

    @Query("DELETE FROM instruments")
    suspend fun clearInstruments()

    @Query("DELETE FROM songs")
    suspend fun clearSongs()

    @Transaction
    suspend fun replaceCatalog(
        metadata: LibraryMetadataEntity,
        songs: List<SongEntity>,
        books: List<BookEntity>,
        bookSongs: List<BookSongEntity>,
        originalBookSongs: List<OriginalBookSongEntity>,
        instruments: List<InstrumentEntity>,
        pdfFiles: List<PdfFileEntity>,
        parts: List<PartEntity>,
    ) {
        clearOverrides()
        clearParts()
        clearPdfFiles()
        clearOriginalBookSongs()
        clearBookSongs()
        clearBooks()
        clearInstruments()
        clearSongs()
        clearMetadata()
        upsertMetadata(metadata)
        upsertSongs(songs)
        upsertBooks(books)
        upsertBookSongs(bookSongs)
        upsertOriginalBookSongs(originalBookSongs)
        upsertInstruments(instruments)
        upsertPdfFiles(pdfFiles)
        upsertParts(parts)
    }

    @Transaction
    suspend fun addSongToBook(bookId: String, songId: String) {
        if (getBookSong(bookId, songId) != null) return
        insertBookSong(BookSongEntity(bookId, songId, getMaxBookSongNo(bookId) + 1))
    }

    @Transaction
    suspend fun addSongsToBook(bookId: String, songIds: List<String>) {
        var nextNo = getMaxBookSongNo(bookId) + 1
        songIds.distinct().forEach { songId ->
            if (getBookSong(bookId, songId) == null) {
                insertBookSong(BookSongEntity(bookId, songId, nextNo++))
            }
        }
    }

    @Transaction
    suspend fun removeSongFromBook(bookId: String, songId: String) {
        deleteBookSong(bookId, songId)
        renumberBookSongs(bookId)
    }

    @Transaction
    suspend fun moveBookSong(bookId: String, songId: String, direction: Int) {
        val current = getBookSongsForBook(bookId).toMutableList()
        val from = current.indexOfFirst { it.songId == songId }
        if (from == -1) return
        val to = (from + direction).coerceIn(current.indices)
        if (from == to) return
        val item = current.removeAt(from)
        current.add(to, item)
        upsertBookSongs(current.mapIndexed { index, song -> song.copy(no = index + 1) })
    }

    @Transaction
    suspend fun revertBookToOriginal(bookId: String) {
        val originals = getOriginalBookSongs(bookId)
        clearBookSongsForBook(bookId)
        upsertBookSongs(originals.map { BookSongEntity(it.bookId, it.songId, it.no) })
    }

    private suspend fun renumberBookSongs(bookId: String) {
        val songs = getBookSongsForBook(bookId)
        upsertBookSongs(songs.mapIndexed { index, song -> song.copy(no = index + 1) })
    }
}
