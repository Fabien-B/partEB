package com.eb19.parteb2.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SetListTest {
    private val m = Manifest(setlists = listOf(PublishedSetList("concert", "Concert", listOf("ymca", "uprising"))))

    @Test fun findsPublishedAndLocal() {
        val st = LocalState(setlists = listOf(SetList("mine", "Le mien", listOf("ymca"))))
        assertEquals("Concert", findSetList(m, st, "concert")?.name)
        assertEquals(listOf("ymca", "uprising"), findSetList(m, st, "concert")?.songs)
        assertEquals("Le mien", findSetList(m, st, "mine")?.name)
        assertNull(findSetList(m, st, "other"))
        assertNull(findSetList(null, st, "concert"))
        assertNull(findSetList(m, st, null))
    }

    @Test fun localWinsOverPublishedWithTheSameId() {
        val st = LocalState(setlists = listOf(SetList("concert", "Ma version", emptyList())))
        assertEquals("Ma version", findSetList(m, st, "concert")?.name)
    }
}

class SetTimeTest {
    private val m = Manifest(songs = listOf(
        Song("a", "A", duration = 225), Song("b", "B", duration = 200), Song("c", "C"),
    ))

    @Test fun totals() {
        val t = setTime(m, listOf("a", "b"))
        assertEquals(425, t.music)
        assertEquals(485, t.withGaps)           // one gap between two songs
        assertEquals(false, t.estimated)
    }

    @Test fun missingDurationCountsThreeMinutes() {
        val t = setTime(m, listOf("a", "c", "gone"))   // "gone" is not in the library: skipped
        assertEquals(225 + 180, t.music)
        assertEquals(225 + 180 + 60, t.withGaps)
        assertEquals(1, t.missing)
    }

    @Test fun emptyAndFormat() {
        assertEquals(SetTime(0, 0, 0), setTime(m, emptyList()))
        assertEquals("3:45", formatDuration(225))
        assertEquals("0:05", formatDuration(5))
        assertEquals("1:02:30", formatDuration(3750))
    }
}
