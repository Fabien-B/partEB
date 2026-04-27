package com.eb19.parteb

import android.content.Context
import com.eb19.parteb.data.AppDatabase
import com.eb19.parteb.data.LibraryRepository
import com.eb19.parteb.data.ProfileStore

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val database = AppDatabase.get(appContext)
    private val profileStore = ProfileStore(appContext)

    val repository = LibraryRepository(appContext, database.libraryDao(), profileStore)
}
