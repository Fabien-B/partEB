package com.eb19.parteb2.model

import java.text.Normalizer

// Which part to open for a song (spec: "Resolution order when opening a song") and which PDFs to sync.
// Pure functions: unit-tested on the JVM.

fun partKey(p: Part) = "${p.instrument}|${p.voiceName}|${p.version}"
fun localKey(l: LocalPart) = "local:${l.id}"

/** "" (single part) first, then numbered voices by number (2 before 10), then other names (BC, TC...). */
val voiceOrder: Comparator<String> = Comparator { a, b ->
    fun rank(v: String) = when {
        v.isEmpty() -> 0
        v[0].isDigit() -> 1
        else -> 2
    }
    fun num(v: String) = v.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
    compareValuesBy(a, b, { rank(it) }, { num(it) }, { it.lowercase() })
}

fun voicesOf(song: Song, instrument: String): List<String> =
    song.parts.filter { it.instrument == instrument }.map { it.voiceName }.distinct().sortedWith(voiceOrder)

/** Among the versions of one instrument + voice: the preferred one, else the default (black & white), else any. */
fun pickVersion(parts: List<Part>, preferred: String, default: String): Part? =
    parts.firstOrNull { it.version == preferred } ?: parts.firstOrNull { it.version == default } ?: parts.firstOrNull()

/** One choice in a part list: an official part (best version for the preferences) or a local voice. */
data class PartChoice(
    val key: String,
    val instrument: String,
    val voice: String,
    val part: Part? = null,
    val local: LocalPart? = null,
) {
    val sha: String? get() = part?.sha256
}

sealed interface Resolution {
    data class Open(val choice: PartChoice, val fromMemory: Boolean, val voices: List<String>) : Resolution
    data class AskVoice(val voices: List<String>) : Resolution
    data object AskInstrument : Resolution
}

fun officialChoice(m: Manifest, song: Song, instrument: String, voice: String, preferredVersion: String): PartChoice? {
    val same = song.parts.filter { it.instrument == instrument && it.voiceName == voice }
    val p = pickVersion(same, preferredVersion, m.defaultVersion) ?: return null
    return PartChoice(partKey(p), p.instrument, p.voiceName, part = p)
}

fun resolvePart(
    m: Manifest,
    song: Song,
    prefs: Prefs,
    memory: SongMemory?,
    localParts: List<LocalPart> = emptyList(),
): Resolution {
    // 1. The part last played for this song on this tablet, if still present (and its PDF unchanged), and only if it
    //    is for my instrument: the instrument setting comes first. Exception: the song has no part for my instrument,
    //    then the part chosen last time is reused instead of asking again.
    val hasMine = song.parts.any { it.instrument == prefs.instrument }
    fun usable(instrument: String) = instrument == prefs.instrument || !hasMine
    if (memory != null && memory.part.isNotEmpty()) {
        val local = localParts.firstOrNull { localKey(it) == memory.part && it.songId == song.id && usable(it.instrument) }
        if (local != null) {
            return Resolution.Open(PartChoice(localKey(local), local.instrument, local.voice, local = local), true,
                voicesOf(song, local.instrument))
        }
        val p = song.parts.firstOrNull { partKey(it) == memory.part }
        if (p != null && usable(p.instrument) && (memory.sha.isEmpty() || memory.sha == p.sha256)) {
            return Resolution.Open(PartChoice(partKey(p), p.instrument, p.voiceName, part = p), true,
                voicesOf(song, p.instrument))
        }
    }
    val voices = voicesOf(song, prefs.instrument)
    // 4. No official part for this instrument: a local voice for it (or the only part of a local song), else the user chooses.
    if (voices.isEmpty()) {
        val locals = localParts.filter { it.songId == song.id }
        val local = locals.firstOrNull { it.instrument == prefs.instrument }
            ?: locals.singleOrNull()?.takeIf { song.parts.isEmpty() }
        if (local != null) return Resolution.Open(PartChoice(localKey(local), local.instrument, local.voice, local = local), false, emptyList())
        return Resolution.AskInstrument
    }
    val voice = when {
        prefs.voice == Prefs.VOICE_ASK && voices.size > 1 -> return Resolution.AskVoice(voices)
        prefs.voice == Prefs.VOICE_ASK -> voices[0]
        // 2. Preferred voice if this song has it, 3. else the 1st voice, then the 2nd...
        prefs.voice in voices -> prefs.voice
        else -> voices[0]
    }
    // 5. Preferred version, colour falling back to black & white.
    val choice = officialChoice(m, song, prefs.instrument, voice, prefs.version)!!
    return Resolution.Open(choice, false, voices)
}

/** Every part of a song a user can switch to: official parts (one per instrument + voice) and local voices. */
fun choicesOf(m: Manifest, song: Song, prefs: Prefs, localParts: List<LocalPart>): List<PartChoice> {
    val order = m.instruments.withIndex().associate { it.value to it.index }
    val instruments = song.parts.map { it.instrument }.distinct()
        .sortedWith(compareBy({ if (it == prefs.instrument) -1 else 0 }, { order[it] ?: Int.MAX_VALUE }, { it }))
    val out = mutableListOf<PartChoice>()
    for (i in instruments) {
        for (v in voicesOf(song, i)) officialChoice(m, song, i, v, prefs.version)?.let { out += it }
        localParts.filter { it.songId == song.id && it.instrument == i }
            .forEach { out += PartChoice(localKey(it), it.instrument, it.voice, local = it) }
    }
    localParts.filter { it.songId == song.id && it.instrument !in instruments }
        .forEach { out += PartChoice(localKey(it), it.instrument, it.voice, local = it) }
    return out
}

/** Is a song covered by the sync choices? A song in a carnet if that carnet is chosen; one outside the carnets if asked. */
fun songSynced(song: Song, sync: SyncChoices): Boolean =
    if (song.inCarnets && song.carnet != null) sync.carnets == null || song.carnet in sync.carnets
    else sync.outsideCarnets

/** The parts the sync choices ask for: chosen carnets, my instrument (or all), preferred version. */
fun partsToSync(m: Manifest, prefs: Prefs, sync: SyncChoices): List<Part> {
    val out = LinkedHashMap<String, Part>()   // by path: a PDF shared by several parts is listed once
    for (s in m.songs) {
        if (!songSynced(s, sync)) continue
        val groups = s.parts.filter { sync.allInstruments || it.instrument == prefs.instrument }
            .groupBy { it.instrument to it.voiceName }
        for (g in groups.values) pickVersion(g, prefs.version, m.defaultVersion)?.let { out.putIfAbsent(it.path, it) }
    }
    return out.values.toList()
}

/** The parts of one song to download on request: my instrument or all, preferred version. */
fun partsOfSong(m: Manifest, song: Song, prefs: Prefs, allInstruments: Boolean): List<Part> =
    song.parts.filter { allInstruments || it.instrument == prefs.instrument }
        .groupBy { it.instrument to it.voiceName }.values
        .mapNotNull { pickVersion(it, prefs.version, m.defaultVersion) }

fun voiceLabel(voice: String) = when {
    voice.isEmpty() -> ""
    voice.all { it.isDigit() } -> if (voice == "1") "1re voix" else "${voice}e voix"
    else -> voice
}

fun partLabel(c: PartChoice): String {
    val v = voiceLabel(c.voice)
    return buildString {
        append(c.instrument)
        if (v.isNotEmpty()) append(" · ").append(v)
        if (c.local != null) append(" (locale)")
    }
}

/** Lower case, no accents, single spaces: for search. */
fun normalize(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        .lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

/** Songs in carnet order, then by number. Songs without carnet last. */
fun carnetOrder(m: Manifest): Comparator<Song> {
    val order = m.carnets.withIndex().associate { it.value.id to it.index }
    return compareBy<Song>({ order[it.carnet] ?: Int.MAX_VALUE }, { it.no ?: Int.MAX_VALUE }, { normalize(it.title) })
}
