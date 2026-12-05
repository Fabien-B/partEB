package com.eb19.parteb2.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.eb19.parteb2.model.GroupCore
import com.eb19.parteb2.model.Msg
import com.eb19.parteb2.model.MyStatus
import com.eb19.parteb2.model.PeerView
import com.eb19.parteb2.model.Sending
import com.eb19.parteb2.model.Session
import com.eb19.parteb2.model.SetList
import com.eb19.parteb2.model.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.random.Random

sealed interface GroupEvent {
    data class Open(val song: String, val list: String?) : GroupEvent
    data class SetListReceived(val name: String, val fromName: String) : GroupEvent
}

/**
 * The LAN group on Android: one UDP socket, open only while the app is in front ([start] / [stop]).
 * Nothing runs in the background: no wake lock, no service. Coming back to the front sends a hello, and the
 * others answer with their status (chefs with the session song), which is how a device catches up.
 */
class GroupLink(private val lib: Library, private val ctx: Context) {
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "partEB-group") }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + thread)   // GroupCore is only touched on this thread

    private val _peers = MutableStateFlow<List<PeerView>>(emptyList())
    /** This device first, then chefs, then the others. */
    val peers: StateFlow<List<PeerView>> = _peers.asStateFlow()
    private val _session = MutableStateFlow<Session?>(null)
    /** The song a chef sent last (live or caught up). */
    val session: StateFlow<Session?> = _session.asStateFlow()
    private val _sending = MutableStateFlow<Sending?>(null)
    /** What this device (a chef) sent last, and who has acknowledged it. */
    val sending: StateFlow<Sending?> = _sending.asStateFlow()
    private val _events = MutableSharedFlow<GroupEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<GroupEvent> = _events
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val currentSong = MutableStateFlow<String?>(null)
    private val addresses = ConcurrentHashMap<String, InetAddress>()
    @Volatile private var socket: DatagramSocket? = null
    @Volatile private var broadcast: InetAddress = InetAddress.getByName("255.255.255.255")
    private val jobs = mutableListOf<Job>()
    private var multicastLock: WifiManager.MulticastLock? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null

    private val core = GroupCore(
        lib.state.value.deviceId,
        now = { SystemClock.elapsedRealtime() },
        out = ::send,
        onOpen = { song, list -> _events.tryEmit(GroupEvent.Open(song, list)) },
        onSetList = { id, name, songs, from ->
            lib.update { st ->
                val copy = SetList(id, name, songs)
                st.copy(setlists = if (st.setlists.any { it.id == id }) st.setlists.map { if (it.id == id) copy else it } else st.setlists + copy)
            }
            _events.tryEmit(GroupEvent.SetListReceived(name, from))
        },
    )

    /** The song on screen (null: none), shown to the others. */
    fun setCurrentSong(id: String?) { currentSong.value = id }

    fun setChef(on: Boolean) = lib.update { it.copy(chef = on) }

    fun sendSong(song: String, list: String?) = scope.launch {
        if (!_running.value) return@launch
        core.sendSong(song, list, UUID.randomUUID().toString())
        repeatUntilAcked()
    }

    fun sendSetList(sl: SetList) = scope.launch {
        if (!_running.value) return@launch
        core.sendSetList(sl.id, sl.name, sl.songs, UUID.randomUUID().toString())
        repeatUntilAcked()
    }

    private suspend fun repeatUntilAcked() {
        publish()
        do { delay(GroupCore.RETRY_MS); val again = core.retry(); publish() } while (again)
    }

    // ------------------------------------------------------------ lifecycle

    /** The app came to the front: open the socket and say hello. */
    fun start() = scope.launch {
        if (_running.value) return@launch
        val s = runCatching {
            DatagramSocket(null).apply { reuseAddress = true; broadcast = true; bind(InetSocketAddress(GroupCore.PORT)) }
        }.getOrElse { Log.w("partEB", "group socket", it); return@launch }
        socket = s
        _running.value = true
        acquireNetwork()
        core.setMe(myStatus(), running = false)
        core.hello()
        publish()
        jobs += scope.launch(Dispatchers.IO) { receiveLoop(s) }
        val startedAt = SystemClock.elapsedRealtime()
        jobs += scope.launch {   // broadcasts get lost (also the first ones after waking up): say hello again until someone answers
            for (wait in longArrayOf(1_000, 2_000, 4_000, 8_000)) {
                delay(wait)
                if (core.lastHeard < startedAt) core.hello()
            }
        }
        jobs += scope.launch {   // slow keep-alive, and connection labels refreshed only when they change
            var next = SystemClock.elapsedRealtime() + GroupCore.KEEPALIVE_MS
            while (isActive) {
                delay(15_000)
                if (SystemClock.elapsedRealtime() >= next) {
                    core.keepAlive()
                    next = SystemClock.elapsedRealtime() + GroupCore.KEEPALIVE_MS + Random.nextLong(5_000)
                }
                publish()
            }
        }
        jobs += scope.launch {   // my status: sent when it changes, at most every 3 s
            combine(lib.state, lib.manifest, currentSong, lib.sync.status, lib.sync.activeUrl) { _, _, _, _, _ -> myStatus() }
                .distinctUntilChanged().conflate()
                .collect { core.setMe(it, running = true); publish(); delay(3_000) }
        }
    }

    /** The app went to the background: say so, then stay silent until [start]. */
    fun stop() = scope.launch {
        if (!_running.value) return@launch
        core.leave()
        _running.value = false
        jobs.forEach { it.cancel() }; jobs.clear()
        socket?.close(); socket = null
        releaseNetwork()
    }

    private suspend fun receiveLoop(s: DatagramSocket) {
        val buf = ByteArray(4096)
        while (!s.isClosed) {
            val p = DatagramPacket(buf, buf.size)
            try { s.receive(p) } catch (_: Exception) { break }
            val m = runCatching { json.decodeFromString(Msg.serializer(), String(p.data, 0, p.length, Charsets.UTF_8)) }.getOrNull() ?: continue
            val from = p.address
            withContext(thread) {
                if (m.from != core.myId) addresses[m.from] = from
                if (core.receive(m)) publish()
            }
        }
    }

    /**
     * To one device, or to all: then broadcast (finds new devices) and also directly to each known device, because
     * Wi-Fi broadcasts are not acknowledged nor repeated, and devices saving power often miss them.
     */
    private fun send(m: Msg, toId: String?) {
        val s = socket ?: return
        val bytes = json.encodeToString(Msg.serializer(), m).toByteArray(Charsets.UTF_8)
        val targets = if (toId != null) listOfNotNull(addresses[toId]) else listOf(broadcast) + addresses.values.toSet()
        for (to in targets) runCatching { s.send(DatagramPacket(bytes, bytes.size, to, GroupCore.PORT)) }
            .onFailure { Log.w("partEB", "group send to $to", it) }
    }

    private fun publish() {
        _peers.value = core.view()
        _session.value = core.session
        _sending.value = core.sending
    }

    private fun myStatus(): MyStatus {
        val st = lib.state.value
        val sync = lib.sync.status.value
        return MyStatus(
            name = st.prefs.displayName.ifEmpty { Build.MODEL },
            instrument = st.prefs.instrument,
            chef = st.chef,
            song = currentSong.value,
            sync = if (sync.busy) sync.message else "",
            lib = lib.manifest.value?.version ?: 0,
            relay = lib.sync.activeUrl.value?.takeIf { isLocalHttp(it) },
        )
    }

    // ------------------------------------------------------------ Wi-Fi

    private fun acquireNetwork() {
        val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        // Some devices drop broadcast packets unless an app holds this lock (only while in front).
        multicastLock = wifi.createMulticastLock("partEB").apply { setReferenceCounted(false); runCatching { acquire() } }
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        cm.getLinkProperties(cm.activeNetwork)?.let { broadcast = broadcastOf(it) ?: broadcast }
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
                val b = broadcastOf(lp) ?: return
                scope.launch {
                    if (b == broadcast) return@launch
                    broadcast = b
                    if (_running.value) { core.hello(); publish() }   // new network: introduce ourselves again
                }
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(cb) }.onSuccess { netCallback = cb }
    }

    private fun releaseNetwork() {
        runCatching { multicastLock?.release() }; multicastLock = null
        netCallback?.let { cb -> runCatching { ctx.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(cb) } }
        netCallback = null
    }

    companion object {
        /** The broadcast address of the network's IPv4 subnet (e.g. 192.168.1.255). */
        fun broadcastOf(lp: LinkProperties): InetAddress? {
            val la = lp.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return null
            val ip = la.address.address
            val bits = la.prefixLength
            val v = ((ip[0].toInt() and 0xff) shl 24) or ((ip[1].toInt() and 0xff) shl 16) or ((ip[2].toInt() and 0xff) shl 8) or (ip[3].toInt() and 0xff)
            val mask = if (bits == 0) 0 else -1 shl (32 - bits)
            val b = v or mask.inv()
            return InetAddress.getByAddress(byteArrayOf((b ushr 24).toByte(), (b ushr 16).toByte(), (b ushr 8).toByte(), b.toByte()))
        }

        fun isLocalHttp(url: String): Boolean {
            val u = runCatching { URI(url) }.getOrNull() ?: return false
            if (u.scheme != "http" || u.host == null) return false
            val h = u.host
            return h.startsWith("192.168.") || h.startsWith("10.") || Regex("^172\\.(1[6-9]|2\\d|3[01])\\.").containsMatchIn(h)
        }
    }
}
