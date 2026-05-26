package com.eb19.parteb.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import java.util.UUID

private val Context.profileDataStore by preferencesDataStore("profile")

class ProfileStore(private val context: Context) {
    private val selectedInstrumentKey = stringPreferencesKey("selected_instrument_id")
    private val displayNameKey = stringPreferencesKey("display_name")
    private val deviceIdKey = stringPreferencesKey("device_id")
    private val sessionRoleKey = stringPreferencesKey("session_role")
    private val rememberedLanSessionKey = stringPreferencesKey("remembered_lan_session")
    private val partRotationsKey = stringPreferencesKey("part_rotations")

    val selectedInstrumentId: Flow<String?> =
        context.profileDataStore.data.map { it[selectedInstrumentKey] }
    val displayName: Flow<String> =
        context.profileDataStore.data.map { it[displayNameKey]?.takeIf(String::isNotBlank) ?: "Musicien" }
    val sessionRole: Flow<SessionRole> =
        context.profileDataStore.data.map {
            if (it[sessionRoleKey] == SessionRole.Master.name.lowercase()) SessionRole.Master else SessionRole.Musician
        }
    val deviceId: Flow<String> =
        context.profileDataStore.data.map { it[deviceIdKey].orEmpty() }

    suspend fun setSelectedInstrument(id: String) {
        context.profileDataStore.edit { it[selectedInstrumentKey] = id }
    }

    suspend fun setDisplayName(name: String) {
        context.profileDataStore.edit { it[displayNameKey] = name.trim().ifBlank { "Musicien" } }
    }

    suspend fun setSessionRole(role: SessionRole) {
        context.profileDataStore.edit { it[sessionRoleKey] = role.name.lowercase() }
    }

    suspend fun getOrCreateDeviceId(): String {
        val current = context.profileDataStore.data.first()[deviceIdKey]
        if (!current.isNullOrBlank()) return current
        val next = UUID.randomUUID().toString()
        context.profileDataStore.edit { it[deviceIdKey] = next }
        return next
    }

    suspend fun getRememberedLanSession(): String? =
        context.profileDataStore.data.first()[rememberedLanSessionKey]

    suspend fun setRememberedLanSession(json: String) {
        context.profileDataStore.edit { it[rememberedLanSessionKey] = json }
    }

    suspend fun clearRememberedLanSession() {
        context.profileDataStore.edit { it.remove(rememberedLanSessionKey) }
    }

    suspend fun clearSelectedInstrument() {
        context.profileDataStore.edit { it.remove(selectedInstrumentKey) }
    }

    suspend fun getPartRotation(partId: String): Int {
        val json = context.profileDataStore.data.first()[partRotationsKey] ?: return 0
        return runCatching { JSONObject(json).optInt(partId, 0).normalizeRotation() }.getOrDefault(0)
    }

    suspend fun setPartRotation(partId: String, rotationDegrees: Int) {
        context.profileDataStore.edit { preferences ->
            val rotations = runCatching { JSONObject(preferences[partRotationsKey].orEmpty()) }
                .getOrDefault(JSONObject())
            val normalized = rotationDegrees.normalizeRotation()
            if (normalized == 0) {
                rotations.remove(partId)
            } else {
                rotations.put(partId, normalized)
            }
            preferences[partRotationsKey] = rotations.toString()
        }
    }

    private fun Int.normalizeRotation(): Int =
        ((this % 360) + 360) % 360
}
