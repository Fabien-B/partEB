package com.eb19.parteb2.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ResolveTest {
    private fun part(i: String, v: String, ver: String = "bw", sha: String = "$i$v$ver") =
        Part(i, v, ver, "x/$i-$v-$ver.pdf", sha)

    private val song = Song(
        "s", "Song", "jaune", 1, true,
        listOf(
            part("Trompette", "2"), part("Trompette", "1"), part("Trompette", "1", "colour"),
            part("Trombone", ""), part("Souba", "TC"), part("Souba", "BC"),
        ),
    )
    private val m = Manifest(
        instruments = listOf("Trompette", "Trombone", "Souba", "Flute"),
        versions = listOf(VersionDef("bw", "N&B"), VersionDef("colour", "Couleur")),
        carnets = listOf(Carnet("jaune", "Jaune"), Carnet("rouge", "Rouge")),
        songs = listOf(song),
    )

    private fun open(r: Resolution) = (r as Resolution.Open).choice

    @Test fun voiceOrder() {
        assertEquals(listOf("", "1", "1_BC", "2", "10", "BC", "TC"),
            listOf("TC", "10", "2", "BC", "", "1_BC", "1").sortedWith(voiceOrder))
    }

    @Test fun firstVoiceWhenNoPreference() {
        val c = open(resolvePart(m, song, Prefs(instrument = "Trompette"), null))
        assertEquals("1", c.voice)
        assertEquals("bw", c.part!!.version)
    }

    @Test fun preferredVoiceAndColour() {
        val c = open(resolvePart(m, song, Prefs(instrument = "Trompette", voice = "1", version = "colour"), null))
        assertEquals("colour", c.part!!.version)
        val c2 = open(resolvePart(m, song, Prefs(instrument = "Trompette", voice = "2", version = "colour"), null))
        assertEquals("2", c2.voice)
        assertEquals("bw", c2.part!!.version)   // no colour for voice 2: black & white
    }

    @Test fun missingPreferredVoiceFallsBackToFirst() {
        assertEquals("1", open(resolvePart(m, song, Prefs(instrument = "Trompette", voice = "3"), null)).voice)
    }

    @Test fun askWhenNoPartForInstrument() {
        assertEquals(Resolution.AskInstrument, resolvePart(m, song, Prefs(instrument = "Flute"), null))
    }

    @Test fun askVoice() {
        assertEquals(Resolution.AskVoice(listOf("1", "2")),
            resolvePart(m, song, Prefs(instrument = "Trompette", voice = Prefs.VOICE_ASK), null))
        // Only one voice: no question.
        assertEquals("", open(resolvePart(m, song, Prefs(instrument = "Trombone", voice = Prefs.VOICE_ASK), null)).voice)
    }

    @Test fun memoryKeepsLastVoiceUnlessPdfChanged() {
        val p = Prefs(instrument = "Trompette")
        val r = resolvePart(m, song, p, SongMemory("Trompette|2|bw", "Trompette2bw"))
        assertEquals("2", open(r).voice)
        assertTrue((r as Resolution.Open).fromMemory)
        val changed = resolvePart(m, song, p, SongMemory("Trompette|2|bw", "old-sha"))
        assertEquals("1", open(changed).voice)
    }

    @Test fun instrumentSettingBeatsMemory() {
        // Last played on Souba, now set to Trompette: Trompette opens.
        val r = resolvePart(m, song, Prefs(instrument = "Trompette"), SongMemory("Souba|BC|bw", "SoubaBCbw"))
        assertEquals("Trompette", open(r).instrument)
        assertTrue(!(r as Resolution.Open).fromMemory)
    }

    @Test fun memoryUsedWhenSongHasNoPartForMyInstrument() {
        // Flute has no part here: the part chosen last time opens instead of asking again.
        val r = resolvePart(m, song, Prefs(instrument = "Flute"), SongMemory("Souba|BC|bw", "SoubaBCbw"))
        assertEquals("Souba", open(r).instrument)
    }

    @Test fun memoryOfLocalVoice() {
        val l = LocalPart("abc", "s", "Trompette", "2e, mon arrangement")
        val c = open(resolvePart(m, song, Prefs(instrument = "Trompette"), SongMemory("local:abc"), listOf(l)))
        assertEquals(l, c.local)
        // A local voice of another instrument does not win over my instrument.
        val other = LocalPart("x", "s", "Trombone", "perso")
        assertEquals(null, open(resolvePart(m, song, Prefs(instrument = "Trompette"), SongMemory("local:x"), listOf(other))).local)
    }

    @Test fun choicesPutMyInstrumentFirst() {
        val l = LocalPart("abc", "s", "Trombone", "perso")
        val keys = choicesOf(m, song, Prefs(instrument = "Souba"), listOf(l)).map { it.key }
        assertEquals(listOf("Souba|BC|bw", "Souba|TC|bw", "Trompette|1|bw", "Trompette|2|bw", "Trombone||bw", "local:abc"), keys)
    }

    @Test fun syncSelection() {
        val dropped = song.copy(id = "d", inCarnets = false)
        val red = song.copy(id = "r", carnet = "rouge", parts = listOf(part("Trompette", "1", sha = "r1").copy(path = "r.pdf")))
        val mm = m.copy(songs = listOf(song, dropped, red))
        val mine = partsToSync(mm, Prefs(instrument = "Trompette", version = "colour"), SyncChoices())
        assertEquals(setOf("x/Trompette-1-colour.pdf", "x/Trompette-2-bw.pdf", "r.pdf"), mine.map { it.path }.toSet())
        val jauneAll = partsToSync(mm, Prefs(instrument = "Trompette"), SyncChoices(setOf("jaune"), allInstruments = true))
        assertEquals(5, jauneAll.size)   // 2 trumpet + trombone + 2 souba, black & white only
    }

    @Test fun outsideCarnetsOnlyWhenAsked() {
        val dropped = song.copy(id = "d", inCarnets = false, parts = listOf(part("Trompette", "1", sha = "d1").copy(path = "d.pdf")))
        val loose = song.copy(id = "l", carnet = null, no = null, inCarnets = false, parts = listOf(part("Trompette", "1", sha = "l1").copy(path = "l.pdf")))
        val mm = m.copy(songs = listOf(song, dropped, loose))
        val prefs = Prefs(instrument = "Trompette")
        val off = partsToSync(mm, prefs, SyncChoices()).map { it.path }
        assertTrue("d.pdf" !in off && "l.pdf" !in off)
        val on = partsToSync(mm, prefs, SyncChoices(outsideCarnets = true)).map { it.path }
        assertTrue("d.pdf" in on && "l.pdf" in on && "x/Trompette-1-bw.pdf" in on)
        // independent of the carnets chosen
        val onlyOutside = partsToSync(mm, prefs, SyncChoices(carnets = emptySet(), outsideCarnets = true)).map { it.path }
        assertEquals(setOf("d.pdf", "l.pdf"), onlyOutside.toSet())
    }

    @Test fun localSongOpensItsOnlyPart() {
        val ls = LocalSong(LOCAL_SONG + "x", "Mon morceau")
        val mm = withLocalSongs(m, listOf(ls))!!
        val song = mm.song(ls.id)!!
        assertTrue(song.isLocal && !song.inCarnets && song.parts.isEmpty())
        // Its only part is for another instrument: opened anyway, no question.
        val other = LocalPart("p", ls.id, "Flute", "")
        assertEquals("local:p", open(resolvePart(mm, song, Prefs(instrument = "Trompette"), null, listOf(other))).key)
        // Several parts: the one for my instrument.
        val mine = LocalPart("q", ls.id, "Trompette", "2")
        assertEquals("local:q", open(resolvePart(mm, song, Prefs(instrument = "Trompette"), null, listOf(other, mine))).key)
        // Not synced, never.
        assertTrue(partsToSync(mm, Prefs(instrument = "Trompette"), SyncChoices(outsideCarnets = true)).none { it.path.contains("local") })
        assertEquals(m, withLocalSongs(m, emptyList()))
    }

    @Test fun normalizeStripsAccents() {
        assertEquals("flute a bec", normalize("Flûte à bec!"))
    }

    /** The real v44 manifest parses and every song resolves for every instrument. */
    @Test fun realManifest() {
        val f = File("../../docs/samples/server_manifest.json")
        if (!f.exists()) return
        val real = parseManifest(f.readText())
        assertEquals(103, real.songs.size)
        for (i in real.instruments) for (s in real.songs) resolvePart(real, s, Prefs(instrument = i), null)
        val mine = partsToSync(real, Prefs(instrument = "Trompette"), SyncChoices())
        assertTrue(mine.isNotEmpty() && mine.all { it.instrument == "Trompette" })
    }
}
