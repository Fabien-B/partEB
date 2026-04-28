package com.eb19.parteb.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SongEntity::class,
        BookEntity::class,
        BookSongEntity::class,
        OriginalBookSongEntity::class,
        InstrumentEntity::class,
        PdfFileEntity::class,
        PartEntity::class,
        UserPartOverrideEntity::class,
        LibraryMetadataEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "parteb.db",
                ).build()
                    .also { instance = it }
            }
    }
}
