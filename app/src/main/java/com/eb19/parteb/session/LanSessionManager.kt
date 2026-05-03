package com.eb19.parteb.session

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.eb19.parteb.data.SessionConnectionState
import com.eb19.parteb.data.SessionRole
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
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
    private val onState: (LanSessionState?, SessionConnectionState) -> Unit,
    private val onOpenSong: (String) -> Unit,
    private val onMissingPdfRequest: suspend (LanMissingPdfRequest) -> ByteArray?,
    private val onMissingPdfReceived: suspend (LanMissingPdfFile) -> Boolean,
) : Closeable {
    private val appContext = context.applicationContext
    private val nsd = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val clients = mutableMapOf<String, PeerConnection>()
    private val discoveredServiceIds = mutableMapOf<String, String>()
    private val _discoveredSessions = MutableStateFlow<List<DiscoveredLanSession>>(emptyList())

    val discoveredSessions: StateFlow<List<DiscoveredLanSession>> = _discoveredSessions

    private var state: LanSessionState? = null
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var heartbeatJob: Job? = null
    private var recoveryJob: Job? = null
    private var clientConnection: PeerConnection? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var isCoordinator = false
    private var sessionClosing = false
    private var latestDisplayName = "Musician"
    private var latestInstrumentId: String? = null
    private var latestLocalSongId: String? = null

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
                    ?: synchronized(discoveredServiceIds) { discoveredServiceIds.remove(serviceInfo.serviceName) }
                if (sessionId != null) {
                    _discoveredSessions.value = _discoveredSessions.value.filterNot { it.sessionId == sessionId }
                }
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType != SERVICE_TYPE) return
                runCatching {
                    nsd.resolveService(
                    serviceInfo,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
                        override fun onServiceResolved(resolved: NsdServiceInfo) {
                            val sessionId = resolved.attributes["sessionId"]?.decodeToString() ?: return
                            val sessionName = resolved.attributes["sessionName"]?.decodeToString() ?: resolved.serviceName
                            val coordinatorId = resolved.attributes["coordinatorId"]?.decodeToString().orEmpty()
                            val host = resolved.host?.hostAddress ?: return
                            val epoch = resolved.attributes["epoch"]?.decodeToString()?.toIntOrNull() ?: 0
                            val revision = resolved.attributes["revision"]?.decodeToString()?.toLongOrNull() ?: 0L
                            synchronized(discoveredServiceIds) { discoveredServiceIds[resolved.serviceName] = sessionId }
                            val item = DiscoveredLanSession(
                                sessionId = sessionId,
                                sessionName = sessionName,
                                coordinatorId = coordinatorId,
                                host = host,
                                port = resolved.port,
                                epoch = epoch,
                                revision = revision,
                            )
                            _discoveredSessions.value = (_discoveredSessions.value.filterNot { it.sessionId == sessionId } + item)
                                .sortedBy { it.sessionName.lowercase() }
                            handleResolvedSession(item)
                        }
                    },
                    )
                }
            }
        }
        discoveryListener = listener
        runCatching {
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            discoveryListener = null
        }
    }

    fun stopDiscovery() {
        discoveryListener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        discoveryListener = null
        synchronized(discoveredServiceIds) { discoveredServiceIds.clear() }
        _discoveredSessions.value = emptyList()
    }

    fun rememberSession(rememberedState: LanSessionState) {
        if (state != null || rememberedState.sessionId.isBlank()) return
        sessionClosing = false
        state = rememberedState
        onState(rememberedState, SessionConnectionState.Offline)
        enterReconnecting()
    }

    fun createSession(
        name: String,
        password: String,
        displayName: String,
        instrumentId: String?,
        localSongId: String?,
        sessionId: String = UUID.randomUUID().toString(),
    ) {
        leaveSession()
        sessionClosing = false
        latestDisplayName = displayName
        latestInstrumentId = instrumentId
        latestLocalSongId = localSongId
        val salt = newPasswordSalt()
        state = LanSessionState(
            sessionId = sessionId,
            epoch = 1,
            revision = 1,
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
                    role = SessionRole.Musician,
                    lastSeenMs = now(),
                ),
            ),
        )
        isCoordinator = true
        startServer()
        publishState()
    }

    fun joinSession(
        session: DiscoveredLanSession,
        displayName: String,
        instrumentId: String?,
        localSongId: String?,
    ) {
        leaveSession()
        sessionClosing = false
        latestDisplayName = displayName
        latestInstrumentId = instrumentId
        latestLocalSongId = localSongId
        state = LanSessionState(
            sessionId = session.sessionId,
            epoch = session.epoch,
            revision = session.revision,
            sessionName = session.sessionName,
            passwordHash = "",
            passwordSalt = "",
            currentSongId = localSongId,
            playedSongIds = localSongId?.let { setOf(it) }.orEmpty(),
            participants = listOf(
                LanParticipant(
                    deviceId = deviceId,
                    displayName = displayName,
                    instrumentId = instrumentId,
                    localSongId = localSongId,
                    role = SessionRole.Musician,
                    lastSeenMs = now(),
                ),
            ),
        )
        onState(state, SessionConnectionState.Reconnecting)
        connectToSession(session)
    }

    private fun connectToSession(session: DiscoveredLanSession) {
        recoveryJob?.cancel()
        scope.launch {
            val socket = runCatching { Socket(session.host, session.port) }.getOrNull()
                ?: run {
                    removeDiscoveredSession(session.sessionId)
                    enterReconnecting()
                    return@launch
                }
            val connection = PeerConnection(deviceId, socket)
            clientConnection = connection
            connection.send(
                LanMessage(
                    type = "join",
                    sessionId = session.sessionId,
                    deviceId = deviceId,
                    requestId = newRequestId(),
                    payload = JSONObject()
                        .put("displayName", latestDisplayName)
                        .putNullable("instrumentId", latestInstrumentId)
                        .putNullable("localSongId", latestLocalSongId),
                ),
            )
            readLoop(connection)
        }
    }

    fun updateParticipant(
        displayName: String,
        instrumentId: String?,
        localSongId: String?,
        isMaster: Boolean,
        sessionSongId: String?,
    ) {
        latestDisplayName = displayName
        latestInstrumentId = instrumentId
        latestLocalSongId = localSongId
        if (isCoordinator) {
            mutateState {
                copy(
                    currentSongId = sessionSongId ?: currentSongId,
                    playedSongIds = sessionSongId?.let { playedSongIds + it } ?: playedSongIds,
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
                    .putNullable("localSongId", localSongId)
                    .putNullable("sessionSongId", sessionSongId),
            )
        }
    }

    fun setSessionSong(songId: String) {
        if (isCoordinator) {
            applySessionSong(songId, sourceDeviceId = deviceId, openLocally = true)
        } else {
            sendToCoordinator("session.set_song", JSONObject().put("songId", songId))
        }
    }

    fun requestMissingPdf(partId: String, archivePath: String, expectedSha256: String) {
        val payload = JSONObject()
            .put("partId", partId)
            .put("archivePath", archivePath)
            .put("sha256", expectedSha256)
            .put("targetDeviceId", deviceId)
        if (isCoordinator) {
            scope.launch { handleMissingPdfRequest(deviceId, payload) }
        } else {
            sendToCoordinator("pdf.request", payload)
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
        sessionClosing = true
        registrationListener?.let { runCatching { nsd.unregisterService(it) } }
        registrationListener = null
        acceptJob?.cancel()
        heartbeatJob?.cancel()
        recoveryJob?.cancel()
        state = null
        onState(null, SessionConnectionState.Ended)
        val connections = synchronized(clients) {
            clients.values.toList().also { clients.clear() }
        }
        connections.forEach { it.close() }
        clientConnection?.close()
        clientConnection = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        isCoordinator = false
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
                val line = try {
                    connection.reader.readLine()
                } catch (_: IOException) {
                    break
                } ?: break
                val message = try {
                    LanMessage.parse(line)
                } catch (_: Exception) {
                    continue
                }
                try {
                    handleMessage(connection, message)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    continue
                }
            }
        } finally {
            if (isCoordinator && !sessionClosing && connection.deviceId.isNotBlank()) {
                synchronized(clients) { clients.remove(connection.deviceId) }
                mutateState { copy(participants = participants.filterNot { it.deviceId == connection.deviceId }) }
            } else if (!isCoordinator && !sessionClosing && clientConnection === connection) {
                clientConnection = null
                enterReconnecting()
            }
            connection.close()
        }
    }

    private suspend fun handleMessage(connection: PeerConnection, message: LanMessage) {
        when (message.type) {
            "join" -> handleJoin(connection, message)
            "state.full" -> receiveState(message.payload.getJSONObject("state"))
            "participant.update" -> handleParticipantUpdate(message)
            "session.set_song" -> handleSetSong(message)
            "session.rename" -> renameSession(message.payload.getString("sessionName"))
            "session.change_password" -> changePassword(message.payload.getString("newPassword"))
            "session.end" -> endSession()
            "command.open_song" -> {
                val songId = message.payload.getString("songId")
                onOpenSong(songId)
            }
            "pdf.request" -> handleMissingPdfRequest(message.deviceId, message.payload)
            "pdf.file" -> handleMissingPdfFile(message.payload)
            "session.ended" -> leaveSession()
            "ping" -> connection.send(reply("pong", message.requestId, JSONObject().put("timeMs", now())))
            "pong" -> handlePong(message.deviceId)
        }
    }

    private fun handlePong(remoteDeviceId: String) {
        if (!isCoordinator || remoteDeviceId.isBlank()) return
        val current = state ?: return
        state = current.copy(
            participants = current.participants.map {
                if (it.deviceId == remoteDeviceId) it.copy(lastSeenMs = now()) else it
            },
        )
        publishState()
    }

    private fun handleJoin(connection: PeerConnection, message: LanMessage) {
        val current = state
        if (current == null || sessionClosing) {
            connection.send(reply("session.ended", message.requestId, JSONObject().put("reason", "ended")))
            connection.close()
            return
        }
        connection.deviceId = message.deviceId
        synchronized(clients) { clients[message.deviceId] = connection }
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
        val localSongId = message.payload.optNullableString("localSongId")
        val sessionSongId = message.payload.optNullableString("sessionSongId")
        mutateState {
            copy(
                currentSongId = sessionSongId ?: currentSongId,
                playedSongIds = sessionSongId?.let { playedSongIds + it } ?: playedSongIds,
                participants = participants.map {
                    if (it.deviceId == message.deviceId) {
                        it.copy(
                            displayName = message.payload.optString("displayName", it.displayName),
                            instrumentId = message.payload.optNullableString("instrumentId"),
                            localSongId = localSongId,
                            lastSeenMs = now(),
                        )
                    } else {
                        it
                    }
                },
            )
        }
        if (sessionSongId != null) {
            broadcast("command.open_song", JSONObject().put("songId", sessionSongId).put("sourceDeviceId", message.deviceId))
            onOpenSong(sessionSongId)
        }
    }

    private fun handleSetSong(message: LanMessage) {
        val songId = message.payload.getString("songId")
        applySessionSong(songId, sourceDeviceId = message.deviceId, openLocally = true)
    }

    private suspend fun handleMissingPdfRequest(requesterDeviceId: String, payload: JSONObject) {
        val request = LanMissingPdfRequest(
            partId = payload.getString("partId"),
            archivePath = payload.getString("archivePath"),
            sha256 = payload.getString("sha256"),
        )
        val targetDeviceId = payload.optString("targetDeviceId", requesterDeviceId)
        val bytes = onMissingPdfRequest(request)
        if (bytes != null) {
            sendMissingPdfFile(targetDeviceId, request, bytes)
            return
        }
        if (isCoordinator) {
            broadcastExcept(
                "pdf.request",
                payload.put("targetDeviceId", targetDeviceId),
                excludedDeviceId = requesterDeviceId,
            )
        }
    }

    private suspend fun handleMissingPdfFile(payload: JSONObject) {
        val targetDeviceId = payload.getString("targetDeviceId")
        if (targetDeviceId != deviceId) {
            if (isCoordinator) {
                synchronized(clients) { clients[targetDeviceId] }
                    ?.send(LanMessage(type = "pdf.file", sessionId = state?.sessionId, deviceId = deviceId, requestId = null, payload = payload))
            }
            return
        }
        val file = LanMissingPdfFile(
            partId = payload.getString("partId"),
            archivePath = payload.getString("archivePath"),
            sha256 = payload.getString("sha256"),
            bytes = Base64.getDecoder().decode(payload.getString("dataBase64")),
        )
        onMissingPdfReceived(file)
    }

    private fun sendMissingPdfFile(targetDeviceId: String, request: LanMissingPdfRequest, bytes: ByteArray) {
        val payload = JSONObject()
            .put("targetDeviceId", targetDeviceId)
            .put("partId", request.partId)
            .put("archivePath", request.archivePath)
            .put("sha256", request.sha256)
            .put("dataBase64", Base64.getEncoder().encodeToString(bytes))
        if (targetDeviceId == deviceId) {
            scope.launch { handleMissingPdfFile(payload) }
        } else if (isCoordinator) {
            synchronized(clients) { clients[targetDeviceId] }
                ?.send(LanMessage(type = "pdf.file", sessionId = state?.sessionId, deviceId = deviceId, requestId = null, payload = payload))
        } else {
            sendToCoordinator("pdf.file", payload)
        }
    }

    private fun applySessionSong(songId: String, sourceDeviceId: String, openLocally: Boolean) {
        if (!isCoordinator) return
        mutateState {
            copy(
                currentSongId = songId,
                playedSongIds = playedSongIds + songId,
                participants = participants.map {
                    it.copy(
                        localSongId = songId,
                        lastSeenMs = if (it.deviceId == sourceDeviceId) now() else it.lastSeenMs,
                    )
                },
            )
        }
        broadcast("command.open_song", JSONObject().put("songId", songId).put("sourceDeviceId", sourceDeviceId))
        if (openLocally) onOpenSong(songId)
    }

    private fun receiveState(json: JSONObject) {
        state = LanSessionState.fromJson(json)
        publishState(broadcastToClients = false)
    }

    private fun handleResolvedSession(session: DiscoveredLanSession) {
        val current = state ?: return
        if (session.sessionId != current.sessionId || session.coordinatorId == deviceId) return
        if (isCoordinator) {
            val remoteWins = session.epoch > current.epoch ||
                (session.epoch == current.epoch && session.revision > current.revision) ||
                (session.epoch == current.epoch && session.revision == current.revision && session.coordinatorId < deviceId)
            if (!remoteWins) return
            stopCoordinatorNetwork()
            enterReconnecting(scheduleElection = false)
            connectToSession(session)
            return
        }
        if (clientConnection == null && !sessionClosing) {
            connectToSession(session)
        }
    }

    private fun enterReconnecting(scheduleElection: Boolean = true) {
        val current = state ?: return
        onState(current, SessionConnectionState.Reconnecting)
        startDiscovery()
        if (!scheduleElection) return
        recoveryJob?.cancel()
        recoveryJob = scope.launch {
            delay(4_000)
            if (sessionClosing || isCoordinator || clientConnection != null || state == null) return@launch
            becomeCoordinatorFromRememberedState()
        }
    }

    private fun becomeCoordinatorFromRememberedState() {
        val current = state ?: return
        clientConnection?.close()
        clientConnection = null
        isCoordinator = true
        state = current.copy(
            epoch = current.epoch + 1,
            revision = current.revision + 1,
            participants = current.participants.filterNot { it.deviceId == deviceId } + LanParticipant(
                deviceId = deviceId,
                displayName = latestDisplayName,
                instrumentId = latestInstrumentId,
                localSongId = latestLocalSongId,
                role = SessionRole.Musician,
                lastSeenMs = now(),
            ),
        )
        startServer()
        publishState()
    }

    private fun stopCoordinatorNetwork() {
        registrationListener?.let { runCatching { nsd.unregisterService(it) } }
        registrationListener = null
        acceptJob?.cancel()
        heartbeatJob?.cancel()
        val connections = synchronized(clients) {
            clients.values.toList().also { clients.clear() }
        }
        connections.forEach { it.close() }
        runCatching { serverSocket?.close() }
        serverSocket = null
        isCoordinator = false
    }

    private fun mutateState(block: LanSessionState.() -> LanSessionState) {
        state = state?.block()?.let { it.copy(revision = it.revision + 1) }
        publishState()
    }

    private fun publishState(broadcastToClients: Boolean = true) {
        val current = state ?: return
        onState(current, if (isCoordinator) SessionConnectionState.Coordinator else SessionConnectionState.Connected)
        if (isCoordinator && broadcastToClients) {
            broadcast("state.full", JSONObject().put("state", current.toJson()))
        }
    }

    private fun broadcast(type: String, payload: JSONObject) {
        val current = state
        val connections = synchronized(clients) { clients.values.toList() }
        connections.forEach {
            it.send(LanMessage(type = type, sessionId = current?.sessionId, deviceId = deviceId, requestId = null, payload = payload))
        }
    }

    private fun broadcastExcept(type: String, payload: JSONObject, excludedDeviceId: String) {
        val current = state
        val connections = synchronized(clients) {
            clients.filterKeys { it != excludedDeviceId }.values.toList()
        }
        connections.forEach {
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
            setAttribute("epoch", state.epoch.toString())
            setAttribute("revision", state.revision.toString())
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        registrationListener = listener
        runCatching {
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            registrationListener = null
        }
    }

    private fun now(): Long = System.currentTimeMillis()

    private fun removeDiscoveredSession(sessionId: String) {
        synchronized(discoveredServiceIds) {
            discoveredServiceIds.entries.removeAll { it.value == sessionId }
        }
        _discoveredSessions.value = _discoveredSessions.value.filterNot { it.sessionId == sessionId }
    }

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
