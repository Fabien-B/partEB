package com.eb19.parteb2.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The library manifest, as published by the authoring tool (library folder, server, unzipped export, ZIP).
 * Fields the tablet does not use (carnet folder, retired numbers, mtime...) are ignored.
 */
@Serializable
data class Manifest(
    val format: Int = 2,
    val version: Int = 0,
    val date: String = "",
    val carnets: List<Carnet> = emptyList(),
    val instruments: List<String> = emptyList(),
    val versions: List<VersionDef> = emptyList(),
    val setlists: List<PublishedSetList> = emptyList(),
    val songs: List<Song> = emptyList(),
) {
    val defaultVersion: String get() = versions.firstOrNull()?.id ?: "bw"
    fun song(id: String) = songs.firstOrNull { it.id == id }
    fun carnet(id: String?) = carnets.firstOrNull { it.id == id }
    fun versionName(id: String) = versions.firstOrNull { it.id == id }?.name ?: id
}

@Serializable
data class Carnet(val id: String, val name: String)

@Serializable
data class VersionDef(val id: String, val name: String)

@Serializable
data class PublishedSetList(val id: String = "", val name: String = "", val songs: List<String> = emptyList())

@Serializable
data class Song(
    val id: String,
    val title: String,
    val carnet: String? = null,
    val no: Int? = null,
    @SerialName("in_carnets") val inCarnets: Boolean = true,
    val parts: List<Part> = emptyList(),
    /** Seconds; null when not known. */
    val duration: Int? = null,
)

@Serializable
data class Part(
    val instrument: String,
    val voice: String? = "",
    val version: String = "bw",
    val path: String,
    val sha256: String? = null,
    val size: Long? = null,
) {
    /** "" when the instrument has a single part. */
    val voiceName: String get() = voice ?: ""
}

val json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

fun parseManifest(text: String): Manifest = json.decodeFromString(Manifest.serializer(), text)
