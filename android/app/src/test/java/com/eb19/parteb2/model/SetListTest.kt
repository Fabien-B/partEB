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
