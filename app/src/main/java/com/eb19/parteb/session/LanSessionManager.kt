package com.eb19.parteb.session

import android.content.Context
import android.util.Log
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

class LanSessionManager(
    context: Context,
    private val deviceId: String,
    private val onState: (LanSessionState?, SessionConnectionState) -> Unit,
    private val onOpenSong: (String) -> Unit,
    private val onMissingPdfRequest: suspend (LanMissingPdfRequest) -> ByteArray?,
    private val onMissingPdfReceived: suspend (LanMissingPdfFile) -> Boolean,
    private val onCatalogRequest: suspend () -> String?,
    private val onCatalogReceived: suspend (LanCatalogFile) -> Boolean,
    private val onCatalogError: (sourceDeviceId: String, message: String) -> Unit,
) : Closeable {
    private val appContext = context.applicationContext
    private val nsd = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val peers = mutableMapOf<String, PeerConnection>()
    private val connectingPeerIds = mutableSetOf<String>()
    private val discoveredServiceIds = mutableMapOf<String, String>()
    private val seenMessageIds = mutableSetOf<String>()
    private val _discoveredSessions = MutableStateFlow<List<DiscoveredLanSession>>(emptyList())

    val discoveredSessions: StateFlow<List<DiscoveredLanSession>> = _discoveredSessions

    private var state: LanSessionState? = null
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var heartbeatJob: Job? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var sessionClosing = false
    private var latestDisplayName = "Musician"
    private var latestInstrumentId: String? = null
    private var latestLocalSongId: String? = null
    private var latestRole = SessionRole.Musician
    private var latestCatalogVersion: Int? = null
    private var latestCatalogDate: String? = null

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
                    _discoveredSessions.value = _discoveredSessions.value.filterNot {
                        it.sessionId == sessionId && it.coordinatorId == serviceInfo.attributes["deviceId"]?.decodeToString()
                    }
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
                                val peerId = resolved.attributes["deviceId"]?.decodeToString()
                                    ?: resolved.attributes["coordinatorId"]?.decodeToString().orEmpty()
                                if (peerId == deviceId) return
                                val host = resolved.host?.hostAddress ?: return
                                val epoch = resolved.attributes["epoch"]?.decodeToString()?.toIntOrNull() ?: 0
                                val revision = resolved.attributes["revision"]?.decodeToString()?.toLongOrNull() ?: 0L
                                synchronized(discoveredServiceIds) { discoveredServiceIds[resolved.serviceName] = sessionId }
                                val item = DiscoveredLanSession(
                                    sessionId = sessionId,
                                    sessionName = sessionName,
                                    coordinatorId = peerId,
                                    host = host,
                                    port = resolved.port,
                                    epoch = epoch,
                                    revision = revision,
                                )
                                _discoveredSessions.value = (_discoveredSessions.value
                                    .filterNot { it.sessionId == sessionId && it.coordinatorId == peerId } + item)
                                    .sortedWith(compareBy<DiscoveredLanSession> { it.sessionName.lowercase() }.thenBy { it.coordinatorId })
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
        state = mergeLocalParticipant(rememberedState, incrementRevision = false)
        ensureServer()
        publishState(broadcast = false)
        startDiscovery()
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
        latestRole = SessionRole.Musician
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
            participants = listOf(localParticipant()),
        )
        ensureServer()
        publishState()
        startDiscovery()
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
        latestRole = SessionRole.Musician
        state = LanSessionState(
            sessionId = session.sessionId,
            epoch = session.epoch,
            revision = session.revision,
            sessionName = session.sessionName,
            passwordHash = "",
            passwordSalt = "",
            currentSongId = localSongId,
            playedSongIds = localSongId?.let { setOf(it) }.orEmpty(),
            participants = listOf(localParticipant()),
        )
        ensureServer()
        publishState(broadcast = false)
        startDiscovery()
        connectToPeer(session)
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
        latestRole = if (isMaster) SessionRole.Master else SessionRole.Musician
        if (sessionSongId != null) {
            mutateState {
                copy(
                    currentSongId = sessionSongId,
                    playedSongIds = playedSongIds + sessionSongId,
                    participants = participants.filterNot { it.deviceId == deviceId } + localParticipant(),
                )
            }
            onOpenSong(sessionSongId)
        } else {
            state = state?.let { current ->
                current.copy(participants = current.participants.filterNot { it.deviceId == deviceId } + localParticipant())
            }
            publishState()
        }
    }

    fun setSessionSong(songId: String) {
        Log.d(TAG, "Set session song $songId")
        applySessionSong(songId, sourceDeviceId = deviceId, openLocally = true)
    }

    fun resetPlayedSongs() {
        mutateState { copy(playedSongIds = emptySet()) }
        broadcast("session.reset_played", JSONObject().put("revision", state?.revision ?: 0L))
    }

    fun requestMissingPdf(partId: String, archivePath: String, expectedSha256: String) {
        val requestId = newRequestId()
        val payload = JSONObject()
            .put("partId", partId)
            .put("archivePath", archivePath)
            .put("sha256", expectedSha256)
            .put("targetDeviceId", deviceId)
        rememberMessage(requestId)
        scope.launch { handleMissingPdfRequest(deviceId, requestId, payload) }
    }

    fun requestCatalog(targetDeviceId: String): Boolean {
        val discoveredTarget = _discoveredSessions.value.firstOrNull {
            it.coordinatorId == targetDeviceId && it.sessionId == state?.sessionId
        }
        val hasTargetPeer = synchronized(peers) { peers.containsKey(targetDeviceId) }
        Log.d(
            TAG,
            "Catalog request target=$targetDeviceId hasPeer=$hasTargetPeer hasDiscovery=${discoveredTarget != null}",
        )
        if (!hasTargetPeer && discoveredTarget == null) return false
        val requestId = newRequestId()
        val payload = JSONObject()
            .put("targetDeviceId", targetDeviceId)
            .put("requesterDeviceId", deviceId)
        rememberMessage(requestId)
        val message = LanMessage(
            type = "catalog.request",
            sessionId = state?.sessionId,
            deviceId = deviceId,
            requestId = requestId,
            payload = payload,
        )
        if (hasTargetPeer) {
            Log.d(TAG, "Requesting catalog from $targetDeviceId via existing peers=${synchronized(peers) { peers.keys.joinToString() }}")
            broadcast("catalog.request", payload, requestId)
        }
        if (discoveredTarget != null) {
            connectToPeer(discoveredTarget, forceReconnect = true) { connection ->
                Log.d(TAG, "Requesting catalog from $targetDeviceId via fresh peer")
                connection.send(message)
            }
        }
        return true
    }

    fun updateCatalogMetadata(version: Int?, date: String?) {
        latestCatalogVersion = version
        latestCatalogDate = date
        state = state?.let { current ->
            current.copy(participants = current.participants.filterNot { it.deviceId == deviceId } + localParticipant())
        }
        publishState()
    }

    fun renameSession(name: String) {
        mutateState { copy(sessionName = name.trim().ifBlank { sessionName }) }
        state?.let { advertise(it, serverSocket?.localPort ?: return) }
    }

    fun changePassword(password: String) {
        val salt = newPasswordSalt()
        mutateState { copy(passwordSalt = salt, passwordHash = hashSessionPassword(password, salt)) }
    }

    fun endSession() {
        broadcast("session.ended", JSONObject().put("reason", "ended_by_master"))
        leaveSession()
    }

    fun leaveSession() {
        sessionClosing = true
        registrationListener?.let { runCatching { nsd.unregisterService(it) } }
        registrationListener = null
        acceptJob?.cancel()
        heartbeatJob?.cancel()
        state = null
        onState(null, SessionConnectionState.Ended)
        val connections = synchronized(peers) {
            peers.values.toList().also { peers.clear() }
        }
        synchronized(connectingPeerIds) { connectingPeerIds.clear() }
        connections.forEach { it.close() }
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    override fun close() {
        stopDiscovery()
        leaveSession()
    }

    private fun ensureServer() {
        if (serverSocket != null) {
            state?.let { advertise(it, serverSocket?.localPort ?: return) }
            return
        }
        serverSocket = ServerSocket(0)
        val port = serverSocket?.localPort ?: return
        state?.let { advertise(it, port) }
        acceptJob = scope.launch {
            val server = serverSocket ?: return@launch
            while (isActive) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                val connection = PeerConnection("", socket)
                Log.d(TAG, "Accepted peer socket")
                launch {
                    sendHello(connection)
                    readLoop(connection)
                }
            }
        }
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(HEARTBEAT_INTERVAL_MS)
                touchLocalParticipant(broadcast = false)
                broadcast("ping", JSONObject().put("timeMs", now()), requestId = newRequestId())
            }
        }
    }

    private fun connectToPeer(
        session: DiscoveredLanSession,
        forceReconnect: Boolean = false,
        afterConnect: (PeerConnection) -> Unit = {},
    ) {
        if (session.coordinatorId.isBlank() || session.coordinatorId == deviceId) return
        val current = state ?: return
        if (session.sessionId != current.sessionId) return
        synchronized(peers) {
            if (peers.containsKey(session.coordinatorId) && !forceReconnect) return
        }
        synchronized(connectingPeerIds) {
            if (!connectingPeerIds.add(session.coordinatorId)) return
        }
        scope.launch {
            val connection = try {
                runCatching { Socket(session.host, session.port) }.getOrNull()
                    ?.let { socket ->
                        PeerConnection(session.coordinatorId, socket).also { connection ->
                            Log.d(TAG, "Connected to peer ${session.coordinatorId} at ${session.host}:${session.port}")
                            registerPeer(session.coordinatorId, connection)
                            sendHello(connection)
                            afterConnect(connection)
                        }
                    }
            } finally {
                synchronized(connectingPeerIds) {
                    connectingPeerIds.remove(session.coordinatorId)
                }
            }
            if (connection == null) {
                removeDiscoveredPeer(session.sessionId, session.coordinatorId)
                return@launch
            }
            readLoop(connection)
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
                if (message.sessionId != null && message.sessionId != state?.sessionId) continue
                if (message.type != "pong" && message.requestId != null && !rememberMessage(message.requestId)) continue
                try {
                    handleMessage(connection, message)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    continue
                }
            }
        } finally {
            if (!sessionClosing && connection.deviceId.isNotBlank()) {
                synchronized(peers) {
                    if (peers[connection.deviceId] === connection) peers.remove(connection.deviceId)
                }
                publishState(broadcast = false)
            }
            connection.close()
        }
    }

    private suspend fun handleMessage(connection: PeerConnection, message: LanMessage) {
        if (connection.deviceId.isBlank() || connection.deviceId != message.deviceId) {
            connection.deviceId = message.deviceId
            registerPeer(message.deviceId, connection)
        }
        if (message.type.startsWith("catalog.")) {
            Log.d(TAG, "Handling ${message.type} from ${message.deviceId}")
        }
        when (message.type) {
            "hello", "join" -> {
                message.payload.optJSONObject("state")?.let { receiveState(it) }
                sendState(connection, message.requestId)
            }
            "state.full" -> receiveState(message.payload.getJSONObject("state"))
            "participant.update" -> handleParticipantUpdate(message)
            "session.set_song" -> handleSetSong(message)
            "session.rename" -> renameSession(message.payload.getString("sessionName"))
            "session.change_password" -> changePassword(message.payload.getString("newPassword"))
            "session.end" -> endSession()
            "session.reset_played" -> {
                applyResetPlayedSongs(message.payload.optLong("revision", 0L))
                forward(message)
            }
            "command.open_song" -> {
                val songId = message.payload.getString("songId")
                Log.d(TAG, "Received open song $songId from ${message.deviceId}")
                applyRemoteSessionSong(
                    songId = songId,
                    sourceDeviceId = message.payload.optString("sourceDeviceId", message.deviceId),
                    revision = message.payload.optLong("revision", 0L),
                )
                forward(message)
            }
            "pdf.request" -> handleMissingPdfRequest(message.deviceId, message.requestId, message.payload)
            "pdf.file" -> handleMissingPdfFile(message.payload, message)
            "catalog.request" -> handleCatalogRequest(message.deviceId, message.requestId, message.payload)
            "catalog.file" -> handleCatalogFile(message.payload, message)
            "catalog.error" -> handleCatalogError(message.payload, message)
            "session.ended" -> leaveSession()
            "ping" -> {
                touchRemoteParticipant(message.deviceId)
                connection.send(reply("pong", message.requestId, JSONObject().put("timeMs", now())))
            }
            "pong" -> handlePong(message.deviceId)
        }
    }

    private fun handlePong(remoteDeviceId: String) {
        if (remoteDeviceId.isBlank()) return
        val current = state ?: return
        val seenAt = now()
        var changed = false
        state = current.copy(
            participants = current.participants.map {
                if (it.deviceId == remoteDeviceId && seenAt - it.lastSeenMs >= MIN_LAST_SEEN_UPDATE_MS) {
                    changed = true
                    it.copy(lastSeenMs = seenAt)
                } else {
                    it
                }
            },
        )
        if (changed) publishState(broadcast = false)
    }

    private fun handleParticipantUpdate(message: LanMessage) {
        val participant = LanParticipant(
            deviceId = message.deviceId,
            displayName = message.payload.optString("displayName", "Musician"),
            instrumentId = message.payload.optNullableString("instrumentId"),
            localSongId = message.payload.optNullableString("localSongId"),
            role = if (message.payload.optString("role") == "master") SessionRole.Master else SessionRole.Musician,
            lastSeenMs = message.payload.optLong("lastSeenMs", now()),
            catalogVersion = message.payload.optNullableInt("catalogVersion"),
            catalogDate = message.payload.optNullableString("catalogDate"),
        )
        val sessionSongId = message.payload.optNullableString("sessionSongId")
        mergeParticipant(participant, sessionSongId)
        if (sessionSongId != null) {
            onOpenSong(sessionSongId)
            forward(message)
        } else {
            forward(message)
        }
    }

    private fun handleSetSong(message: LanMessage) {
        val songId = message.payload.getString("songId")
        applySessionSong(songId, sourceDeviceId = message.deviceId, openLocally = true)
        forward(message)
    }

    private suspend fun handleMissingPdfRequest(requesterDeviceId: String, requestId: String?, payload: JSONObject) {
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
        broadcastExcept(
            "pdf.request",
            payload.put("targetDeviceId", targetDeviceId),
            excludedDeviceId = requesterDeviceId,
            requestId = requestId,
        )
    }

    private suspend fun handleMissingPdfFile(payload: JSONObject, originalMessage: LanMessage? = null) {
        val targetDeviceId = payload.getString("targetDeviceId")
        if (targetDeviceId != deviceId) {
            originalMessage?.let { forward(it) }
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
        } else {
            broadcast("pdf.file", payload, requestId = newRequestId())
        }
    }

    private suspend fun handleCatalogRequest(requesterDeviceId: String, requestId: String?, payload: JSONObject) {
        val targetDeviceId = payload.getString("targetDeviceId")
        if (targetDeviceId != deviceId) {
            broadcastExcept("catalog.request", payload, excludedDeviceId = requesterDeviceId, requestId = requestId)
            return
        }
        Log.d(TAG, "Received catalog request from $requesterDeviceId")
        val requester = payload.optString("requesterDeviceId", requesterDeviceId)
        val manifest = onCatalogRequest()
        if (manifest == null) {
            Log.d(TAG, "Catalog export unavailable")
            broadcast(
                "catalog.error",
                JSONObject()
                    .put("targetDeviceId", requester)
                    .put("sourceDeviceId", deviceId)
                    .put("message", "Catalogue indisponible"),
                requestId = newRequestId(),
            )
            return
        }
        val response = JSONObject()
            .put("targetDeviceId", requester)
            .put("sourceDeviceId", deviceId)
            .put("version", latestCatalogVersion ?: 0)
            .put("date", latestCatalogDate.orEmpty())
            .put("manifestBase64", Base64.getEncoder().encodeToString(manifest.toByteArray(Charsets.UTF_8)))
        Log.d(TAG, "Sending catalog to $requester")
        broadcast("catalog.file", response, requestId = newRequestId())
    }

    private suspend fun handleCatalogFile(payload: JSONObject, originalMessage: LanMessage? = null) {
        val targetDeviceId = payload.getString("targetDeviceId")
        if (targetDeviceId != deviceId) {
            originalMessage?.let { forward(it) }
            return
        }
        val file = LanCatalogFile(
            sourceDeviceId = payload.getString("sourceDeviceId"),
            version = payload.optInt("version", 0),
            date = payload.optString("date"),
            manifestJson = Base64.getDecoder().decode(payload.getString("manifestBase64")).toString(Charsets.UTF_8),
        )
        Log.d(TAG, "Received catalog from ${file.sourceDeviceId}")
        onCatalogReceived(file)
    }

    private fun handleCatalogError(payload: JSONObject, originalMessage: LanMessage? = null) {
        val targetDeviceId = payload.getString("targetDeviceId")
        if (targetDeviceId != deviceId) {
            originalMessage?.let { forward(it) }
            return
        }
        onCatalogError(
            payload.getString("sourceDeviceId"),
            payload.optString("message", "Echec de la mise a jour du catalogue"),
        )
    }

    private fun applySessionSong(songId: String, sourceDeviceId: String, openLocally: Boolean) {
        mutateState {
            copy(
                currentSongId = songId,
                playedSongIds = playedSongIds + songId,
                participants = participants.map {
                    if (it.deviceId == sourceDeviceId) {
                        it.copy(localSongId = songId, lastSeenMs = now())
                    } else {
                        it
                    }
                },
            )
        }
        Log.d(TAG, "Broadcast open song $songId to ${synchronized(peers) { peers.size }} peer(s)")
        broadcast(
            "command.open_song",
            JSONObject()
                .put("songId", songId)
                .put("sourceDeviceId", sourceDeviceId)
                .put("revision", state?.revision ?: 0L),
        )
        if (openLocally) onOpenSong(songId)
    }

    private fun applyRemoteSessionSong(songId: String, sourceDeviceId: String, revision: Long) {
        val current = state ?: return
        if (revision > 0L && revision < current.revision && songId == current.currentSongId) return
        state = current.copy(
            revision = maxOf(current.revision, revision),
            currentSongId = songId,
            playedSongIds = current.playedSongIds + songId,
            participants = current.participants.map {
                if (it.deviceId == deviceId) {
                    it.copy(localSongId = songId, lastSeenMs = now())
                } else {
                    it
                }
            }.let { participants ->
                if (participants.any { it.deviceId == deviceId }) {
                    participants
                } else {
                    participants + localParticipant().copy(localSongId = songId)
                }
            },
        )
        latestLocalSongId = songId
        publishState()
        onOpenSong(songId)
    }

    private fun applyResetPlayedSongs(revision: Long) {
        val current = state ?: return
        if (revision > 0L && revision < current.revision) return
        state = current.copy(
            revision = maxOf(current.revision, revision),
            playedSongIds = emptySet(),
        )
        publishState()
    }

    private fun receiveState(json: JSONObject) {
        val incoming = LanSessionState.fromJson(json)
        val current = state
        val next = when {
            current == null -> mergeLocalParticipant(incoming, incrementRevision = false)
            incoming.sessionId != current.sessionId -> current
            else -> mergeStates(current, incoming)
        }
        state = next
        publishState(broadcast = current == null || next != current)
        val nextSong = next.currentSongId
        if (nextSong != null && nextSong != current?.currentSongId) {
            Log.d(TAG, "Opening song $nextSong from received state")
            onOpenSong(nextSong)
        }
    }

    private fun handleResolvedSession(session: DiscoveredLanSession) {
        val current = state ?: return
        if (session.sessionId != current.sessionId) return
        connectToPeer(session)
    }

    private fun mutateState(block: LanSessionState.() -> LanSessionState) {
        state = state?.block()?.let { it.copy(revision = it.revision + 1) }
        publishState()
    }

    private fun publishState(broadcast: Boolean = true) {
        val current = state?.withoutStaleParticipants() ?: return
        state = current
        onState(current, SessionConnectionState.Connected)
        if (broadcast) {
            broadcast("state.full", JSONObject().put("state", current.toJson()))
        }
    }

    private fun sendHello(connection: PeerConnection) {
        val current = state ?: return
        connection.send(
            LanMessage(
                type = "hello",
                sessionId = current.sessionId,
                deviceId = deviceId,
                requestId = newRequestId(),
                payload = JSONObject()
                    .put("state", current.toJson())
                    .put("displayName", latestDisplayName)
                    .putNullable("instrumentId", latestInstrumentId)
                    .putNullable("localSongId", latestLocalSongId)
                    .putNullable("catalogVersion", latestCatalogVersion)
                    .putNullable("catalogDate", latestCatalogDate),
            ),
        )
    }

    private fun sendState(connection: PeerConnection, requestId: String?) {
        val current = state ?: return
        connection.send(reply("state.full", requestId, JSONObject().put("state", current.toJson())))
    }

    private fun broadcast(type: String, payload: JSONObject, requestId: String? = null) {
        val current = state
        val id = requestId ?: newRequestId()
        rememberMessage(id)
        val connections = synchronized(peers) { peers.values.toList() }
        connections.forEach {
            it.send(LanMessage(type = type, sessionId = current?.sessionId, deviceId = deviceId, requestId = id, payload = payload))
        }
    }

    private fun broadcastExcept(type: String, payload: JSONObject, excludedDeviceId: String, requestId: String? = null) {
        val current = state
        val id = requestId ?: newRequestId()
        rememberMessage(id)
        val connections = synchronized(peers) {
            peers.filterKeys { it != excludedDeviceId }.values.toList()
        }
        connections.forEach {
            it.send(LanMessage(type = type, sessionId = current?.sessionId, deviceId = deviceId, requestId = id, payload = payload))
        }
    }

    private fun forward(message: LanMessage) {
        val requestId = message.requestId ?: return
        val connections = synchronized(peers) {
            peers.filterKeys { it != message.deviceId }.values.toList()
        }
        connections.forEach {
            it.send(message.copy(deviceId = deviceId, requestId = requestId))
        }
    }

    private fun reply(type: String, requestId: String?, payload: JSONObject): LanMessage =
        LanMessage(type = type, sessionId = state?.sessionId, deviceId = deviceId, requestId = requestId, payload = payload)

    private fun registerPeer(peerId: String, connection: PeerConnection) {
        if (peerId.isBlank() || peerId == deviceId) return
        val previous = synchronized(peers) {
            val old = peers[peerId]
            peers[peerId] = connection
            old?.takeIf { it !== connection }
        }
        previous?.close()
        Log.d(TAG, "Registered peer $peerId peers=${synchronized(peers) { peers.keys.joinToString() }}")
        publishState(broadcast = false)
    }

    private fun mergeStates(current: LanSessionState, incoming: LanSessionState): LanSessionState {
        val winner = if (incoming.revision >= current.revision) incoming else current
        val participants = (current.participants + incoming.participants)
            .groupBy { it.deviceId }
            .map { (_, entries) -> entries.maxBy { it.lastSeenMs } }
            .filterNotStaleParticipants()
            .sortedBy { it.displayName.lowercase() }
        return winner.copy(
            epoch = maxOf(current.epoch, incoming.epoch),
            revision = maxOf(current.revision, incoming.revision),
            participants = participants,
        )
    }

    private fun mergeParticipant(participant: LanParticipant, sessionSongId: String?) {
        if (sessionSongId != null) {
            mutateState {
                copy(
                    currentSongId = sessionSongId,
                    playedSongIds = playedSongIds + sessionSongId,
                    participants = participants.filterNot { it.deviceId == participant.deviceId } + participant,
                )
            }
        } else {
            state = state?.let { current ->
                current.copy(participants = current.participants.filterNot { it.deviceId == participant.deviceId } + participant)
            }
            publishState()
        }
    }

    private fun mergeLocalParticipant(base: LanSessionState, incrementRevision: Boolean): LanSessionState {
        val next = base.copy(
            revision = base.revision + if (incrementRevision) 1 else 0,
            participants = base.participants.filterNot { it.deviceId == deviceId } + localParticipant(),
        )
        return next
    }

    private fun touchLocalParticipant(broadcast: Boolean = true) {
        state = state?.let { current ->
            current.copy(participants = current.participants.filterNot { it.deviceId == deviceId } + localParticipant())
        }
        publishState(broadcast = broadcast)
    }

    private fun touchRemoteParticipant(remoteDeviceId: String) {
        if (remoteDeviceId.isBlank()) return
        val current = state ?: return
        val seenAt = now()
        var changed = false
        state = current.copy(
            participants = current.participants.map {
                if (it.deviceId == remoteDeviceId && seenAt - it.lastSeenMs >= MIN_LAST_SEEN_UPDATE_MS) {
                    changed = true
                    it.copy(lastSeenMs = seenAt)
                } else {
                    it
                }
            },
        )
        if (changed) publishState(broadcast = false)
    }

    private fun LanSessionState.withoutStaleParticipants(): LanSessionState =
        copy(participants = participants.filterNotStaleParticipants())

    private fun List<LanParticipant>.filterNotStaleParticipants(): List<LanParticipant> {
        val cutoffMs = now() - STALE_DISCONNECTED_PARTICIPANT_MS
        val connectedPeerIds = synchronized(peers) { peers.keys.toSet() }
        return filter {
            it.deviceId == deviceId ||
                it.deviceId in connectedPeerIds ||
                it.lastSeenMs >= cutoffMs
        }
    }

    private fun localParticipant(): LanParticipant =
        LanParticipant(
            deviceId = deviceId,
            displayName = latestDisplayName,
            instrumentId = latestInstrumentId,
            localSongId = latestLocalSongId,
            role = latestRole,
            lastSeenMs = now(),
            catalogVersion = latestCatalogVersion,
            catalogDate = latestCatalogDate,
        )

    private fun advertise(state: LanSessionState, port: Int) {
        registrationListener?.let { runCatching { nsd.unregisterService(it) } }
        val info = NsdServiceInfo().apply {
            serviceName = "PartEB - ${state.sessionName} - ${deviceId.take(8)}"
            serviceType = SERVICE_TYPE
            setPort(port)
            setAttribute("protocol", PROTOCOL_VERSION.toString())
            setAttribute("sessionId", state.sessionId)
            setAttribute("sessionName", state.sessionName)
            setAttribute("coordinatorId", deviceId)
            setAttribute("deviceId", deviceId)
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

    private fun rememberMessage(requestId: String): Boolean =
        synchronized(seenMessageIds) {
            if (seenMessageIds.contains(requestId)) return@synchronized false
            seenMessageIds.add(requestId)
            if (seenMessageIds.size > 512) {
                seenMessageIds.iterator().also { iterator ->
                    repeat(128) {
                        if (iterator.hasNext()) {
                            iterator.next()
                            iterator.remove()
                        }
                    }
                }
            }
            true
        }

    private fun now(): Long = System.currentTimeMillis()

    private companion object {
        const val TAG = "PartEbLanSession"
        const val HEARTBEAT_INTERVAL_MS = 15_000L
        const val MIN_LAST_SEEN_UPDATE_MS = 5_000L
        const val STALE_DISCONNECTED_PARTICIPANT_MS = 2 * 60 * 60 * 1_000L
    }

    private fun removeDiscoveredPeer(sessionId: String, peerId: String) {
        synchronized(discoveredServiceIds) {
            discoveredServiceIds.entries.removeAll { it.value == sessionId }
        }
        _discoveredSessions.value = _discoveredSessions.value.filterNot {
            it.sessionId == sessionId && it.coordinatorId == peerId
        }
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
