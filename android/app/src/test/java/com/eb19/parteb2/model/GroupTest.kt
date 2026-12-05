package com.eb19.parteb2.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Several devices on a fake broadcast network (messages go through JSON, like the real thing). */
class GroupTest {
    private var clock = 1_000_000L
    private val queue = ArrayDeque<Triple<String, Msg, String?>>()   // sender, message, recipient (null = all)
    private val devices = LinkedHashMap<String, GroupCore>()
    private val opened = mutableMapOf<String, MutableList<String>>()
    private val lists = mutableMapOf<String, MutableList<String>>()
    /** Drop messages to these devices (radio off). */
    private val deaf = mutableSetOf<String>()
    /** Drop the first n broadcasts of a song message (lossy Wi-Fi). */
    private var dropSongs = 0

    private fun device(id: String, name: String, instrument: String = "Trompette", chef: Boolean = false): GroupCore {
        val core = GroupCore(id, { clock }, { m, to -> queue += Triple(id, m, to) },
            onOpen = { song, _ -> opened.getOrPut(id) { mutableListOf() } += song },
            onSetList = { _, n, _, _ -> lists.getOrPut(id) { mutableListOf() } += n })
        core.setMe(MyStatus(name = name, instrument = instrument, chef = chef), running = false)
        devices[id] = core
        return core
    }

    private fun deliver() {
        var n = 0
        while (queue.isNotEmpty()) {
            check(n++ < 10_000)
            val (from, m, to) = queue.removeFirst()
            val wire = json.decodeFromString(Msg.serializer(), json.encodeToString(Msg.serializer(), m))
            if (m.t == "song" && to == null && dropSongs > 0) { dropSongs--; continue }
            for ((id, d) in devices) if (id != from && (to == null || to == id) && id !in deaf) d.receive(wire)
        }
    }

    @Test fun devicesFindEachOther() {
        val a = device("a", "Alice"); val b = device("b", "Bob", "Souba"); val c = device("c", "Chloé", chef = true)
        a.hello(); b.hello(); c.hello(); deliver()
        val v = a.view()
        assertEquals(listOf("a", "c", "b"), v.map { it.id })   // me, then chefs, then by name
        assertTrue(v.all { it.conn == Conn.Connected })
        assertEquals("Souba", v.last().instrument)
    }

    @Test fun chefSendsSongEveryoneOpensItAndAcks() {
        val chef = device("c", "Chef", chef = true); device("a", "A"); device("b", "B")
        devices.values.forEach { it.hello() }; deliver()
        dropSongs = 2   // the first two broadcasts are lost
        chef.sendSong("ymca", null, "m1"); deliver()
        while (chef.retry()) deliver()
        assertEquals(listOf("ymca"), opened["a"])   // opened once despite repeats
        assertEquals(listOf("ymca"), opened["b"])
        assertTrue(chef.sending!!.complete)
        assertNull(opened["c"])
    }

    @Test fun retriesStopWhenADeviceNeverAnswers() {
        val chef = device("c", "Chef", chef = true); device("a", "A")
        devices.values.forEach { it.hello() }; deliver()
        deaf += "a"
        chef.sendSong("ymca", null, "m1"); deliver()
        var tries = 0
        while (chef.retry()) { deliver(); tries++ }
        assertEquals(GroupCore.MAX_TRIES - 1, tries)
        assertTrue(chef.sending!!.done && !chef.sending!!.complete)
    }

    @Test fun lateDeviceCatchesUpWithoutBeingForced() {
        val chef = device("c", "Chef", chef = true); device("a", "A")
        devices.values.forEach { it.hello() }; deliver()
        chef.sendSong("ymca", null, "m1"); deliver()
        clock += 60_000
        val late = device("z", "Zoé")   // was asleep: joins later
        late.hello(); deliver()
        assertEquals("ymca", late.session?.song)
        assertNull(opened["z"])          // shown as the session song, not opened by force
        assertEquals("Chef", late.session?.fromName)
    }

    @Test fun followerThatSleptOpensTheSongItMissed() {
        val chef = device("c", "Chef", chef = true); val b = device("b", "B")
        devices.values.forEach { it.hello() }; deliver()
        chef.sendSong("song1", null, "m1"); deliver()
        assertEquals(listOf("song1"), opened["b"])
        deaf += "b"                                   // B is locked: hears nothing
        clock += 5_000
        chef.sendSong("song2", null, "m2"); deliver()
        while (chef.retry()) deliver()
        assertEquals(listOf("song1"), opened["b"])
        clock += 60_000
        deaf -= "b"; b.hello(); deliver()             // B is unlocked: says hello, the chef answers with its session
        assertEquals(listOf("song1", "song2"), opened["b"])
        assertEquals("song2", b.session?.song)
        chef.keepAlive(); deliver()                   // the same session again: not reopened
        assertEquals(listOf("song1", "song2"), opened["b"])
    }

    @Test fun newestChefWins() {
        val c1 = device("c1", "Chef 1", chef = true); val c2 = device("c2", "Chef 2", chef = true); val a = device("a", "A")
        devices.values.forEach { it.hello() }; deliver()
        c1.sendSong("old", null, "m1"); deliver()
        clock += 5_000
        c2.sendSong("new", null, "m2"); deliver()
        assertEquals("new", a.session?.song)
        // A keep-alive from chef 1 (older session) does not take the session back.
        clock += 30_000
        c1.keepAlive(); deliver()
        assertEquals("new", a.session?.song)
    }

    @Test fun connectionStates() {
        val a = device("a", "A"); val b = device("b", "B"); val c = device("c", "C")
        devices.values.forEach { it.hello() }; deliver()
        c.leave(); deliver()
        clock += 2 * 60_000
        b.keepAlive(); deliver()
        val v = a.view().associateBy { it.id }
        assertEquals(Conn.Connected, v["b"]!!.conn)
        assertEquals(Conn.Away, v["c"]!!.conn)
        clock += 10 * 60_000
        assertEquals(Conn.Lost, a.view().first { it.id == "b" }.conn)
        clock += 30 * 60_000
        assertEquals(listOf("a", "c"), a.view().map { it.id })   // b forgotten, c (away) still listed
    }

    @Test fun groupLooksLostSoKeepAliveBecomesHello() {
        val a = device("a", "A"); device("b", "B")
        devices.values.forEach { it.hello() }; deliver()
        clock += 2 * 60_000
        a.keepAlive()
        assertEquals("hello", queue.last().second.t)
    }

    @Test fun setListIsSavedOnce() {
        val chef = device("c", "Chef", chef = true); device("a", "A")
        devices.values.forEach { it.hello() }; deliver()
        chef.sendSetList("l1", "Concert", listOf("ymca", "uprising"), "m9"); deliver()
        while (chef.retry()) deliver()
        chef.sendSetList("l1", "Concert", listOf("ymca", "uprising"), "m9"); deliver()
        assertEquals(listOf("Concert"), lists["a"])
    }

    @Test fun oneWayBroadcastStillFindsEachOther() {
        val a = device("a", "A"); val b = device("b", "B")
        deaf += "b"; a.hello(); deliver(); deaf.clear()     // a's broadcast is lost
        b.keepAlive(); deliver()                           // b's reaches a, which answers b directly
        assertEquals(listOf("a", "b"), a.view().map { it.id })
        assertEquals(listOf("b", "a"), b.view().map { it.id })
    }

    @Test fun messageFitsInOnePacket() {
        val m = Msg(t = "setlist", from = "x".repeat(36), name = "Quelqu’un avec un long nom", list = "l".repeat(36),
            listName = "Concert de printemps", songs = List(40) { "chanson_numero_$it" }, mid = "m".repeat(36))
        assertTrue(json.encodeToString(Msg.serializer(), m).toByteArray().size < 1400)
    }
}
