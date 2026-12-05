package com.eb19.parteb2.model

import kotlinx.serialization.Serializable

// The LAN group (spec: "Network sessions"), without any server or connection: every device broadcasts small
// UDP messages on one port. Pure logic here (unit-tested); sockets, Wi-Fi and app lifecycle are in data/GroupLink.kt.
//
// Broadcasts are unreliable on Wi-Fi (no acknowledgement, missed by devices saving power): a message to everyone is
// also sent directly to each device already known, and the songs and set lists a chef sends are acknowledged.
//
// Messages:
//   hello    "I am here, tell me who you are": others answer with their status (to the sender only)
//   status   who I am and what I do; sent on change and as a slow keep-alive, only while the app is in front.
//            A chef's status also carries the last song it sent (session), so late or waking devices catch up:
//            a device that was following the session opens the newer song; one that joins late is only shown it.
//   song     a chef sends the song to open; each device acknowledges, the chef repeats until all have
//   setlist  a chef sends a set list; devices save a copy and acknowledge
//   ack      "received message <mid>"

const val GROUP_PROTOCOL = 1

@Serializable
data class Msg(
    val v: Int = GROUP_PROTOCOL,
    val t: String,
    val from: String,
    val name: String = "",
    val instrument: String = "",
    val chef: Boolean = false,
    /** status: the song on screen; song: the song to open. */
    val song: String? = null,
    /** song: the set list it was sent from; setlist: its id. */
    val list: String? = null,
    val sync: String = "",
    val lib: Int = 0,
    /** A local-network library address this device updates from (a phone serving the library). */
    val relay: String? = null,
    /** The app went to the background. */
    val away: Boolean = false,
    /** song / setlist / ack: message id. */
    val mid: String? = null,
    val listName: String? = null,
    val songs: List<String>? = null,
    /** status from a chef: the last song it sent. */
    val session: SessionRef? = null,
)

/** A song a chef sent, [age] ms ago (ages, not clock times: device clocks differ). */
@Serializable
data class SessionRef(val song: String, val list: String? = null, val mid: String, val age: Long)

/** What this device tells the others. */
data class MyStatus(
    val name: String = "",
    val instrument: String = "",
    val chef: Boolean = false,
    val song: String? = null,
    val sync: String = "",
    val lib: Int = 0,
    val relay: String? = null,
)

enum class Conn { Connected, Reconnecting, Away, Lost }

data class PeerView(
    val id: String,
    val name: String,
    val instrument: String,
    val chef: Boolean,
    val song: String?,
    val sync: String,
    val lib: Int,
    val relay: String?,
    val conn: Conn,
    val me: Boolean = false,
)

/** The song the session is on: sent by [fromName] at [at] (local clock). */
data class Session(val song: String, val list: String?, val mid: String, val fromName: String, val at: Long)

/** A song or set list this device (a chef) is sending: who has acknowledged it so far. */
data class Sending(val mid: String, val what: String, val acked: Set<String>, val targets: Set<String>, val done: Boolean) {
    val complete get() = targets.all { it in acked }
}

class GroupCore(
    val myId: String,
    private val now: () -> Long,
    /** Send a message: to everyone (null) or to one device. */
    private val out: (Msg, toId: String?) -> Unit,
    /** A chef asked to open a song (a new message, not a repeat). */
    private val onOpen: (song: String, list: String?) -> Unit = { _, _ -> },
    /** A chef sent a set list (new message). */
    private val onSetList: (id: String, name: String, songs: List<String>, fromName: String) -> Unit = { _, _, _, _ -> },
) {
    private class Peer(var msg: Msg, var lastSeen: Long)

    private val peers = LinkedHashMap<String, Peer>()
    private val seen = LinkedHashSet<String>()   // message ids already acted on
    var me = MyStatus(); private set
    var session: Session? = null; private set
    /** The last song this device sent as chef: repeated in its status for catch-up. */
    private var sent: Session? = null
    private var pendingMsg: Msg? = null
    private var triesLeft = 0
    var sending: Sending? = null; private set
    /** When a message from another device was last received (local clock). */
    var lastHeard = 0L; private set

    // ------------------------------------------------------------ outgoing

    fun setMe(s: MyStatus, running: Boolean) {
        if (s == me) return
        me = s
        if (running) out(statusMsg("status"), null)
    }

    fun hello() = out(statusMsg("hello"), null)

    /** The app goes to the background: tell the others, then stay silent. */
    fun leave() = out(statusMsg("status").copy(away = true), null)

    /** Foreground keep-alive. If everyone went silent, the group looks lost: ask again with a hello. */
    fun keepAlive() {
        val lost = peers.isNotEmpty() && peers.values.none { !it.msg.away && now() - it.lastSeen < CONNECTED_MS }
        out(statusMsg(if (lost) "hello" else "status"), null)
    }

    fun sendSong(song: String, list: String?, mid: String) {
        val s = Session(song, list, mid, me.name, now())
        sent = s
        session = s
        seen += mid
        start(Msg(t = "song", from = myId, name = me.name, song = song, list = list, mid = mid), mid, "song")
    }

    fun sendSetList(id: String, name: String, songs: List<String>, mid: String) {
        seen += mid
        start(Msg(t = "setlist", from = myId, name = me.name, list = id, listName = name, songs = songs, mid = mid), mid, "setlist")
    }

    private fun start(m: Msg, mid: String, what: String) {
        pendingMsg = m
        triesLeft = MAX_TRIES
        sending = Sending(mid, what, emptySet(), connectedPeers(), false)
        out(m, null)
        triesLeft--
    }

    /** Called every [RETRY_MS] while sending: repeats the message until every device has acknowledged it. */
    fun retry(): Boolean {
        val s = sending ?: return false
        val m = pendingMsg ?: return false
        if (s.complete || triesLeft <= 0) {
            sending = s.copy(done = true); pendingMsg = null
            return false
        }
        out(m, null)
        triesLeft--
        return true
    }

    private fun statusMsg(t: String) = Msg(
        t = t, from = myId, name = me.name, instrument = me.instrument, chef = me.chef, song = me.song,
        sync = me.sync, lib = me.lib, relay = me.relay,
        session = if (me.chef) sent?.let { SessionRef(it.song, it.list, it.mid, now() - it.at) } else null,
    )

    // ------------------------------------------------------------ incoming

    /** Handle a received message. Returns true if what the UI shows may have changed. */
    fun receive(m: Msg): Boolean {
        if (m.from == myId || m.v != GROUP_PROTOCOL) return false
        val t = now()
        lastHeard = t
        val p = peers[m.from]
        when (m.t) {
            "hello", "status" -> {
                if (p == null) peers[m.from] = Peer(m, t) else { p.msg = m; p.lastSeen = t }
                // Answer a hello, and a device heard for the first time: its broadcast reached us, ours may not have reached it.
                if (m.t == "hello" || p == null) out(statusMsg("status"), m.from)
                m.session?.let { r -> if (m.chef) catchUp(r, m.name.ifEmpty { m.instrument }, t) }
                return true
            }
            "song" -> {
                touch(m, t)
                val mid = m.mid ?: return false
                val song = m.song ?: return false
                out(ack(mid), m.from)
                if (!seen.add(mid)) return false
                trimSeen()
                session = Session(song, m.list, mid, m.name, t)
                onOpen(song, m.list)
                return true
            }
            "setlist" -> {
                touch(m, t)
                val mid = m.mid ?: return false
                out(ack(mid), m.from)
                if (!seen.add(mid)) return false
                trimSeen()
                onSetList(m.list ?: mid, m.listName ?: "Programme", m.songs ?: emptyList(), m.name)
                return true
            }
            "ack" -> {
                touch(m, t)
                val s = sending ?: return false
                if (m.mid != s.mid) return false
                sending = s.copy(acked = s.acked + m.from)
                return true
            }
        }
        return false
    }

    /** A message other than a status still proves the sender is there. */
    private fun touch(m: Msg, t: Long) {
        peers[m.from]?.let { it.lastSeen = t; if (it.msg.away) it.msg = it.msg.copy(away = false) }
    }

    /**
     * Adopt a chef's session song if it is newer than ours. A device that was already following the session (it
     * missed the song while asleep or out of range) opens it, as if received; a device joining late is not forced:
     * the song is offered ("↩ Session").
     */
    private fun catchUp(r: SessionRef, fromName: String, t: Long) {
        val at = t - r.age
        val cur = session
        if (cur?.mid == r.mid || r.mid in seen && cur != null) return
        if (cur != null && at <= cur.at) return
        session = Session(r.song, r.list, r.mid, fromName, at)
        if (cur != null && seen.add(r.mid)) { trimSeen(); onOpen(r.song, r.list) }
    }

    private fun ack(mid: String) = Msg(t = "ack", from = myId, mid = mid)

    private fun trimSeen() {
        while (seen.size > 500) seen.remove(seen.first())
    }

    // ------------------------------------------------------------ view

    private fun connOf(p: Peer, t: Long): Conn = when {
        p.msg.away -> Conn.Away
        t - p.lastSeen < CONNECTED_MS -> Conn.Connected
        t - p.lastSeen < RECONNECTING_MS -> Conn.Reconnecting
        else -> Conn.Lost
    }

    private fun connectedPeers(): Set<String> {
        val t = now()
        return peers.filter { connOf(it.value, t) == Conn.Connected }.keys.toSet()
    }

    /** Me first, then chefs, then by name. Forgets devices not heard of for a long time. */
    fun view(): List<PeerView> {
        val t = now()
        peers.entries.removeIf { t - it.value.lastSeen > if (it.value.msg.away) FORGET_AWAY_MS else FORGET_MS }
        val others = peers.map { (id, p) ->
            val m = p.msg
            PeerView(id, m.name, m.instrument, m.chef, m.song, m.sync, m.lib, m.relay, connOf(p, t))
        }.sortedWith(compareBy({ !it.chef }, { it.name.lowercase() }, { it.instrument }))
        val mine = PeerView(myId, me.name, me.instrument, me.chef, me.song, me.sync, me.lib, me.relay, Conn.Connected, me = true)
        return listOf(mine) + others
    }

    companion object {
        const val PORT = 47319
        const val KEEPALIVE_MS = 30_000L
        const val CONNECTED_MS = 75_000L
        const val RECONNECTING_MS = 5 * 60_000L
        const val FORGET_MS = 30 * 60_000L
        const val FORGET_AWAY_MS = 3 * 60 * 60_000L
        const val RETRY_MS = 700L
        const val MAX_TRIES = 8
    }
}
