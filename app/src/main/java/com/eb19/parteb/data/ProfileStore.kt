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
    private val displayNameKey = stringPreferencesKey("display_name")

    val selectedInstrumentId: Flow<String?> =
        context.profileDataStore.data.map { it[selectedInstrumentKey] }
    val displayName: Flow<String> =
        context.profileDataStore.data.map { it[displayNameKey]?.takeIf(String::isNotBlank) ?: "Musician" }

    suspend fun setSelectedInstrument(id: String) {
        context.profileDataStore.edit { it[selectedInstrumentKey] = id }
    }

    suspend fun setDisplayName(name: String) {
        context.profileDataStore.edit { it[displayNameKey] = name.trim().ifBlank { "Musician" } }
    }

    suspend fun clearSelectedInstrument() {
        context.profileDataStore.edit { it.remove(selectedInstrumentKey) }
    }
}
