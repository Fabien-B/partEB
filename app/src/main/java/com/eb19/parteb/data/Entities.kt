package com.eb19.parteb.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "songs")
data class SongEntity(
    @PrimaryKey val id: String,
    val title: String,
)

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val id: String,
    val name: String,
    val isProtected: Boolean = false,
)

@Entity(
    tableName = "book_songs",
    primaryKeys = ["bookId", "songId"],
    foreignKeys = [
        ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(SongEntity::class, ["id"], ["songId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("songId")],
)
data class BookSongEntity(
    val bookId: String,
    val songId: String,
    val no: Int,
)

@Entity(
    tableName = "original_book_songs",
    primaryKeys = ["bookId", "songId"],
    foreignKeys = [
        ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(SongEntity::class, ["id"], ["songId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("songId")],
)
data class OriginalBookSongEntity(
    val bookId: String,
    val songId: String,
    val no: Int,
)

@Entity(tableName = "instruments")
data class InstrumentEntity(
    @PrimaryKey val id: String,
    val name: String,
)

@Entity(
    tableName = "pdf_files",
    indices = [Index(value = ["sha256"], unique = true)],
)
data class PdfFileEntity(
    @PrimaryKey val id: String,
    val archivePath: String,
    val sha256: String,
    val localPath: String,
)

@Entity(
    tableName = "parts",
    foreignKeys = [
        ForeignKey(SongEntity::class, ["id"], ["songId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(InstrumentEntity::class, ["id"], ["instrumentId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(PdfFileEntity::class, ["id"], ["pdfFileId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("songId"), Index("instrumentId"), Index("pdfFileId"), Index("pdfArchivePath")],
)
data class PartEntity(
    @PrimaryKey val id: String,
    val songId: String,
    val instrumentId: String,
    val instrumentName: String,
    val voice: String?,
    val pdfArchivePath: String,
    val expectedSha256: String,
    val pdfFileId: String?,
    val pageCount: Int?,
    val isAvailable: Boolean,
)

@Entity(
    tableName = "user_part_overrides",
    foreignKeys = [
        ForeignKey(PartEntity::class, ["id"], ["partId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(PdfFileEntity::class, ["id"], ["pdfFileId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index(value = ["partId"], unique = true), Index("pdfFileId")],
)
data class UserPartOverrideEntity(
    @PrimaryKey val id: String,
    val partId: String,
    val pdfFileId: String,
    val createdAt: Long,
)

@Entity(tableName = "library_metadata")
data class LibraryMetadataEntity(
    @PrimaryKey val id: String = "current",
    val version: Int,
    val date: String,
)

data class SongListItem(
    val id: String,
    val title: String,
    val bookName: String?,
    val bookNo: Int?,
    val originalBookName: String?,
    val originalBookNo: Int?,
)

data class PartWithInstrument(
    val id: String,
    val songId: String,
    val instrumentId: String,
    val instrumentName: String,
    val voice: String?,
    val pdfArchivePath: String,
    val expectedSha256: String,
    val pdfFileId: String?,
    val pageCount: Int?,
    val isAvailable: Boolean,
    val isOutdated: Boolean,
    val hasOverride: Boolean,
)

data class ResolvedPart(
    val part: PartEntity,
    val officialPdf: PdfFileEntity?,
    val overridePdf: PdfFileEntity?,
)
