package com.eb19.parteb2.model

import kotlinx.serialization.Serializable

/** Everything this tablet keeps besides the catalogue and the PDFs. One small JSON file. */
@Serializable
data class LocalState(
    val prefs: Prefs = Prefs(),
    val sync: SyncChoices = SyncChoices(),
    val source: Source = Source(),
    /** Per song: what was played and how it was shown. */
    val memory: Map<String, SongMemory> = emptyMap(),
    val setlists: List<SetList> = emptyList(),
    val localParts: List<LocalPart> = emptyList(),
    /** Songs already played, shown in the lists until reset. */
    val played: Set<String> = emptySet(),
    val lastCheck: String = "",
    /** Random id of this device in the LAN group. */
    val deviceId: String = "",
    /** This device is a chef of the LAN group. */
    val chef: Boolean = false,
)

@Serializable
data class Prefs(
    val displayName: String = "",
    val instrument: String = "",
    /** VOICE_AUTO (1st voice, then 2nd...), VOICE_ASK, or a voice name. */
    val voice: String = VOICE_AUTO,
    val version: String = "bw",
) {
    companion object {
        const val VOICE_AUTO = ""
        const val VOICE_ASK = "?ask"
    }
}

@Serializable
data class SyncChoices(
    /** Carnet ids to sync; null = all carnets (also the ones added later). */
    val carnets: Set<String>? = null,
    val allInstruments: Boolean = false,
    /** Also the songs outside the carnets ("Hors carnets"). Off by default: they are rarely played. */
    val outsideCarnets: Boolean = false,
)

@Serializable
data class Source(
    /** Tried first. */
    val url: String = DEFAULT_URL,
    /** Tried when the first does not answer (empty: none). */
    val url2: String = "",
    val password: String = "",
    /** Validators of the last manifest received, and the address they came from. */
    val etag: String = "",
    val lastModified: String = "",
    val validatorUrl: String = "",
) {
    val urls get() = listOf(url, url2).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    companion object {
        const val DEFAULT_URL = "https://parteb.etincellebranceillaise.fr/library.php/"
    }
}

@Serializable
data class SongMemory(
    /** partKey() of the part played, "local:<id>" for a local voice. */
    val part: String = "",
    /** sha256 of that part's PDF when it was played: if it changed, the memory is dropped. */
    val sha: String = "",
    /** Quarter turns, 0..3. */
    val rotation: Int = 0,
    val zoom: Float = 1f,
)

@Serializable
data class SetList(val id: String, val name: String, val songs: List<String> = emptyList())

/** The set lists published with the library (made in the authoring tool): read-only on the devices. */
fun publishedSetLists(m: Manifest?): List<SetList> = m?.setlists.orEmpty().map { SetList(it.id, it.name, it.songs) }

/** A set list by id: one of this device's, or one published with the library. */
fun findSetList(m: Manifest?, st: LocalState, id: String?): SetList? =
    id?.let { i -> st.setlists.firstOrNull { it.id == i } ?: publishedSetLists(m).firstOrNull { it.id == i } }

/** A PDF the user added as an extra part of a song. Stored in local/<id>.pdf, never synced. */
@Serializable
data class LocalPart(
    val id: String,
    val songId: String,
    val instrument: String,
    val voice: String,
)
