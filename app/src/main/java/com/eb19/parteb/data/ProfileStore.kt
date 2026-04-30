package com.eb19.parteb.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.profileDataStore by preferencesDataStore("profile")

class ProfileStore(private val context: Context) {
    private val selectedInstrumentKey = stringPreferencesKey("selected_instrument_id")
    private val displayNameKey = stringPreferencesKey("display_name")
    private val deviceIdKey = stringPreferencesKey("device_id")

    val selectedInstrumentId: Flow<String?> =
        context.profileDataStore.data.map { it[selectedInstrumentKey] }
    val displayName: Flow<String> =
        context.profileDataStore.data.map { it[displayNameKey]?.takeIf(String::isNotBlank) ?: "Musician" }
    val deviceId: Flow<String> =
        context.profileDataStore.data.map { it[deviceIdKey].orEmpty() }

    suspend fun setSelectedInstrument(id: String) {
        context.profileDataStore.edit { it[selectedInstrumentKey] = id }
    }

    suspend fun setDisplayName(name: String) {
        context.profileDataStore.edit { it[displayNameKey] = name.trim().ifBlank { "Musician" } }
    }

    suspend fun getOrCreateDeviceId(): String {
        val current = context.profileDataStore.data.first()[deviceIdKey]
        if (!current.isNullOrBlank()) return current
        val next = UUID.randomUUID().toString()
        context.profileDataStore.edit { it[deviceIdKey] = next }
        return next
    }

    suspend fun clearSelectedInstrument() {
        context.profileDataStore.edit { it.remove(selectedInstrumentKey) }
    }
}
