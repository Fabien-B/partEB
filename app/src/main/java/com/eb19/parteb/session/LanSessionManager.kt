package com.eb19.parteb.session

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.eb19.parteb.data.SessionRole
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class LanSessionManager(
    context: Context,
    private val deviceId: String,
    private val onState: (LanSessionState?) -> Unit,
    private val onOpenSong: (String) -> Unit,
) : Closeable {
    private val appContext = context.applicationContext
    private val nsd = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val clients = mutableMapOf<String, PeerConnection>()
    private val _discoveredSessions = MutableStateFlow<List<DiscoveredLanSession>>(emptyList())

    val discoveredSessions: StateFlow<List<DiscoveredLanSession>> = _discoveredSessions

    private var state: LanSessionState? = null
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var heartbeatJob: Job? = null
    private var clientConnection: PeerConnection? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var isCoordinator = false

    fun startDiscovery() {
        if (discoveryListener != null) return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                stopDiscovery()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                stopDiscovery()
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val sessionId = serviceInfo.attributes["sessionId"]?.decodeToString()
                if (sessionId != null) {
                    _discoveredSessions.value = _discoveredSessions.value.filterNot { it.sessionId == sessionId }
                }
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType != SERVICE_TYPE) return
                nsd.resolveService(
                    serviceInfo,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
                        override fun onServiceResolved(resolved: NsdServiceInfo) {
                            val sessionId = resolved.attributes["sessionId"]?.decodeToString() ?: return
                            val sessionName = resolved.attributes["sessionName"]?.decodeToString() ?: resolved.serviceName
                            val coordinatorId = resolved.attributes["coordinatorId"]?.decodeToString().orEmpty()
                            val host = resolved.host?.hostAddress ?: return
                            val item = DiscoveredLanSession(
                                sessionId = sessionId,
                                sessionName = sessionName,
                                coordinatorId = coordinatorId,
                                host = host,
                                port = resolved.port,
                            )
                            _discoveredSessions.value = (_discoveredSessions.value.filterNot { it.sessionId == sessionId } + item)
                                .sortedBy { it.sessionName.lowercase() }
                        }
                    },
                )
            }
        }
        discoveryListener = listener
        nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    fun stopDiscovery() {
        discoveryListener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        discoveryListener = null
    }

    fun createSession(
        name: String,
        password: String,
        displayName: String,
        instrumentId: String?,
        localSongId: String?,
    ) {
        leaveSession()
        val salt = newPasswordSalt()
        state = LanSessionState(
            sessionId = UUID.randomUUID().toString(),
            epoch = 1,
            sessionName = name.trim().ifBlank { "Session" },
            passwordHash = hashSessionPassword(password, salt),
            passwordSalt = salt,
            currentSongId = localSongId,
            playedSongIds = localSongId?.let { setOf(it) }.orEmpty(),
            participants = listOf(
                LanParticipant(
                    deviceId = deviceId,
                    displayName = displayName,
                    instrumentId = instrumentId,
                    localSongId = localSongId,
                    role = SessionRole.Master,
                    lastSeenMs = now(),
                ),
            ),
        )
        isCoordinator = true
        startServer()
        publishState()
    }

    fun joinSession(session: DiscoveredLanSession, displayName: String, instrumentId: String?, localSongId: String?) {
        leaveSession()
        scope.launch {
            val socket = Socket(session.host, session.port)
            val connection = PeerConnection(deviceId, socket)
            clientConnection = connection
            connection.send(
                LanMessage(
                    type = "join",
                    sessionId = session.sessionId,
                    deviceId = deviceId,
                    requestId = newRequestId(),
                    payload = JSONObject()
                        .put("displayName", displayName)
                        .putNullable("instrumentId", instrumentId)
                        .putNullable("localSongId", localSongId),
                ),
            )
            readLoop(connection)
        }
    }

    fun updateParticipant(displayName: String, instrumentId: String?, localSongId: String?) {
        if (isCoordinator) {
            mutateState {
                copy(
                    participants = participants.map {
                        if (it.deviceId == deviceId) {
                            it.copy(
                                displayName = displayName,
                                instrumentId = instrumentId,
                                localSongId = localSongId,
                                lastSeenMs = now(),
                            )
                        } else {
                            it
                        }
                    },
                )
            }
        } else {
            sendToCoordinator(
                "participant.update",
                JSONObject()
                    .put("displayName", displayName)
                    .putNullable("instrumentId", instrumentId)
                    .putNullable("localSongId", localSongId),
            )
        }
    }

    fun becomeMaster(password: String) {
        val current = state ?: return
        if (isCoordinator) {
            if (hashSessionPassword(password, current.passwordSalt) == current.passwordHash) {
                mutateState {
                    copy(participants = participants.map {
                        if (it.deviceId == deviceId) it.copy(role = SessionRole.Master) else it
                    })
                }
            }
        } else {
            sendToCoordinator("master.elevate", JSONObject().put("password", password), requestId = newRequestId())
        }
    }

    fun setSessionSong(songId: String) {
        if (isCoordinator) {
            mutateState {
                copy(
                    currentSongId = songId,
                    playedSongIds = playedSongIds + songId,
                    participants = participants.map { it.copy(localSongId = songId, lastSeenMs = if (it.deviceId == deviceId) now() else it.lastSeenMs) },
                )
            }
            broadcast("command.open_song", JSONObject().put("songId", songId).put("sourceDeviceId", deviceId))
            onOpenSong(songId)
        } else {
            sendToCoordinator("session.set_song", JSONObject().put("songId", songId))
        }
    }

    fun renameSession(name: String) {
        if (isCoordinator) {
            mutateState { copy(sessionName = name.trim().ifBlank { sessionName }) }
            state?.let { advertise(it, serverSocket?.localPort ?: return) }
        } else {
            sendToCoordinator("session.rename", JSONObject().put("sessionName", name))
        }
    }

    fun changePassword(password: String) {
        if (isCoordinator) {
            val salt = newPasswordSalt()
            mutateState { copy(passwordSalt = salt, passwordHash = hashSessionPassword(password, salt)) }
        } else {
            sendToCoordinator("session.change_password", JSONObject().put("newPassword", password))
        }
    }

    fun endSession() {
        if (isCoordinator) {
            broadcast("session.ended", JSONObject().put("reason", "ended_by_master"))
            leaveSession()
        } else {
            sendToCoordinator("session.end", JSONObject())
        }
    }

    fun leaveSession() {
        registrationListener?.let { runCatching { nsd.unregisterService(it) } }
        registrationListener = null
        acceptJob?.cancel()
        heartbeatJob?.cancel()
        clients.values.forEach { it.close() }
        clients.clear()
        clientConnection?.close()
        clientConnection = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        isCoordinator = false
        state = null
        onState(null)
    }

    override fun close() {
        stopDiscovery()
        leaveSession()
    }

    private fun startServer() {
        serverSocket = ServerSocket(0)
        val port = serverSocket?.localPort ?: return
        state?.let { advertise(it, port) }
        acceptJob = scope.launch {
            val server = serverSocket ?: return@launch
            while (isActive) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                val connection = PeerConnection("", socket)
                launch { readLoop(connection) }
            }
        }
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(5_000)
                val cutoff = now() - 15_000
                mutateState {
                    copy(participants = participants.filter { it.deviceId == deviceId || it.lastSeenMs >= cutoff })
                }
                broadcast("ping", JSONObject().put("timeMs", now()))
            }
        }
    }

    private suspend fun readLoop(connection: PeerConnection) {
        try {
            while (scope.coroutineContext.isActive) {
                val line = connection.reader.readLine() ?: break
                handleMessage(connection, LanMessage.parse(line))
            }
        } finally {
            if (isCoordinator && connection.deviceId.isNotBlank()) {
                clients.remove(connection.deviceId)
                mutateState { copy(participants = participants.filterNot { it.deviceId == connection.deviceId }) }
            }
            connection.close()
        }
    }

    private suspend fun handleMessage(connection: PeerConnection, message: LanMessage) {
        when (message.type) {
            "join" -> handleJoin(connection, message)
            "state.full" -> receiveState(message.payload.getJSONObject("state"))
            "participant.update" -> handleParticipantUpdate(message)
            "master.elevate" -> handleMasterElevate(message)
            "session.set_song" -> handleSetSong(message)
            "session.rename" -> ifMaster(message.deviceId) { renameSession(message.payload.getString("sessionName")) }
            "session.change_password" -> ifMaster(message.deviceId) { changePassword(message.payload.getString("newPassword")) }
            "session.end" -> ifMaster(message.deviceId) { endSession() }
            "command.open_song" -> {
                val songId = message.payload.getString("songId")
                onOpenSong(songId)
            }
            "session.ended" -> leaveSession()
            "ping" -> connection.send(reply("pong", message.requestId, JSONObject().put("timeMs", now())))
            "pong" -> Unit
        }
    }

    private fun handleJoin(connection: PeerConnection, message: LanMessage) {
        val current = state ?: return
        connection.deviceId = message.deviceId
        clients[message.deviceId] = connection
        val participant = LanParticipant(
            deviceId = message.deviceId,
            displayName = message.payload.optString("displayName", "Musician"),
            instrumentId = message.payload.optNullableString("instrumentId"),
            localSongId = message.payload.optNullableString("localSongId"),
            role = SessionRole.Musician,
            lastSeenMs = now(),
        )
        state = current.copy(participants = current.participants.filterNot { it.deviceId == participant.deviceId } + participant)
        connection.send(reply("state.full", message.requestId, JSONObject().put("state", state!!.toJson())))
        publishState()
    }

    private fun handleParticipantUpdate(message: LanMessage) {
        mutateState {
            copy(
                participants = participants.map {
                    if (it.deviceId == message.deviceId) {
                        it.copy(
                            displayName = message.payload.optString("displayName", it.displayName),
                            instrumentId = message.payload.optNullableString("instrumentId"),
                            localSongId = message.payload.optNullableString("localSongId"),
                            lastSeenMs = now(),
                        )
                    } else {
                        it
                    }
                },
            )
        }
    }

    private fun handleMasterElevate(message: LanMessage) {
        val current = state ?: return
        val ok = hashSessionPassword(message.payload.getString("password"), current.passwordSalt) == current.passwordHash
        if (!ok) {
            clients[message.deviceId]?.send(reply("error", message.requestId, JSONObject().put("code", "bad_password").put("message", "Wrong password")))
            return
        }
        mutateState {
            copy(participants = participants.map {
                if (it.deviceId == message.deviceId) it.copy(role = SessionRole.Master) else it
            })
        }
        clients[message.deviceId]?.send(reply("master.elevate.ok", message.requestId, JSONObject().put("role", "master")))
    }

    private fun handleSetSong(message: LanMessage) {
        ifMaster(message.deviceId) {
            val songId = message.payload.getString("songId")
            setSessionSong(songId)
        }
    }

    private fun receiveState(json: JSONObject) {
        state = LanSessionState.fromJson(json)
        publishState(broadcastToClients = false)
    }

    private fun mutateState(block: LanSessionState.() -> LanSessionState) {
        state = state?.block()
        publishState()
    }

    private fun publishState(broadcastToClients: Boolean = true) {
        val current = state ?: return
        onState(current)
        if (isCoordinator && broadcastToClients) {
            broadcast("state.full", JSONObject().put("state", current.toJson()))
        }
    }

    private fun ifMaster(deviceId: String, block: () -> Unit) {
        if (state?.participants?.firstOrNull { it.deviceId == deviceId }?.role == SessionRole.Master) block()
    }

    private fun broadcast(type: String, payload: JSONObject) {
        val current = state
        clients.values.forEach {
            it.send(LanMessage(type = type, sessionId = current?.sessionId, deviceId = deviceId, requestId = null, payload = payload))
        }
    }

    private fun sendToCoordinator(type: String, payload: JSONObject, requestId: String? = null) {
        val current = state
        clientConnection?.send(LanMessage(type = type, sessionId = current?.sessionId, deviceId = deviceId, requestId = requestId, payload = payload))
    }

    private fun reply(type: String, requestId: String?, payload: JSONObject): LanMessage =
        LanMessage(type = type, sessionId = state?.sessionId, deviceId = deviceId, requestId = requestId, payload = payload)

    private fun advertise(state: LanSessionState, port: Int) {
        registrationListener?.let { runCatching { nsd.unregisterService(it) } }
        val info = NsdServiceInfo().apply {
            serviceName = "PartEB - ${state.sessionName}"
            serviceType = SERVICE_TYPE
            setPort(port)
            setAttribute("protocol", PROTOCOL_VERSION.toString())
            setAttribute("sessionId", state.sessionId)
            setAttribute("sessionName", state.sessionName)
            setAttribute("coordinatorId", deviceId)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        registrationListener = listener
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    private fun now(): Long = System.currentTimeMillis()

    private class PeerConnection(var deviceId: String, private val socket: Socket) : Closeable {
        val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
        private val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))

        fun send(message: LanMessage) {
            runCatching {
                synchronized(writer) {
                    writer.write(message.toJsonLine())
                    writer.newLine()
                    writer.flush()
                }
            }
        }

        override fun close() {
            runCatching { socket.close() }
        }
    }
}
