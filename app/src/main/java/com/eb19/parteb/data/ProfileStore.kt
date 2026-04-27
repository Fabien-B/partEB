package com.eb19.parteb.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.profileDataStore by preferencesDataStore("profile")

class ProfileStore(private val context: Context) {
    private val selectedInstrumentKey = stringPreferencesKey("selected_instrument_id")

    val selectedInstrumentId: Flow<String?> =
        context.profileDataStore.data.map { it[selectedInstrumentKey] }

    suspend fun setSelectedInstrument(id: String) {
        context.profileDataStore.edit { it[selectedInstrumentKey] = id }
    }

    suspend fun clearSelectedInstrument() {
        context.profileDataStore.edit { it.remove(selectedInstrumentKey) }
    }
}
