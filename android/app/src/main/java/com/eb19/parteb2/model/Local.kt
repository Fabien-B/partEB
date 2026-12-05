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
    /** Songs added on this device (not in the library); their PDFs are local parts. */
    val localSongs: List<LocalSong> = emptyList(),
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

/** Durations of a set list, in seconds (as in the authoring tool). */
data class SetTime(val music: Int, val withGaps: Int, val missing: Int) {
    /** Some songs had no duration: the totals are estimates. */
    val estimated get() = missing > 0

    companion object {
        /** A song with no duration counts as 3 minutes. */
        const val GUESS = 180
        /** Time between two songs. */
        const val GAP = 60
    }
}

/** The total time of a set list: songs alone, and with [SetTime.GAP] between two songs. Unknown songs are skipped. */
fun setTime(m: Manifest, songIds: List<String>): SetTime {
    val songs = songIds.mapNotNull { m.song(it) }
    val music = songs.sumOf { it.duration ?: SetTime.GUESS }
    return SetTime(music, music + (songs.size - 1).coerceAtLeast(0) * SetTime.GAP, songs.count { it.duration == null })
}

/** 3:45, or 1:02:30 past an hour. */
fun formatDuration(sec: Int): String {
    val h = sec / 3600; val m = sec % 3600 / 60; val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** The set lists published with the library (made in the authoring tool): read-only on the devices. */
fun publishedSetLists(m: Manifest?): List<SetList> = m?.setlists.orEmpty().map { SetList(it.id, it.name, it.songs) }

/** A set list by id: one of this device's, or one published with the library. */
fun findSetList(m: Manifest?, st: LocalState, id: String?): SetList? =
    id?.let { i -> st.setlists.firstOrNull { it.id == i } ?: publishedSetLists(m).firstOrNull { it.id == i } }

/** A song added on this device, outside the library. Its parts are [LocalPart]s with its id. */
@Serializable
data class LocalSong(val id: String, val title: String)

/** Ids of local songs start with this, so they never meet a library song id. */
const val LOCAL_SONG = "local-"

val Song.isLocal get() = id.startsWith(LOCAL_SONG)

/** The library with this device's local songs added (no carnet, no official part). */
fun withLocalSongs(m: Manifest?, songs: List<LocalSong>): Manifest? =
    if (m == null || songs.isEmpty()) m
    else m.copy(songs = m.songs + songs.map { Song(it.id, it.title, carnet = null, no = null, inCarnets = false) })

/** A PDF the user added as an extra part of a song. Stored in local/<id>.pdf, never synced. */
@Serializable
data class LocalPart(
    val id: String,
    val songId: String,
    val instrument: String,
    val voice: String,
)
