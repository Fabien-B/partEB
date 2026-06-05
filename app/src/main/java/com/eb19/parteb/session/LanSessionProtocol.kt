package com.eb19.parteb.session

import com.eb19.parteb.data.SessionParticipant
import com.eb19.parteb.data.SessionConnectionState
import com.eb19.parteb.data.SessionRole
import com.eb19.parteb.data.SessionState
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import org.json.JSONArray
import org.json.JSONObject

const val PROTOCOL_VERSION = 1
const val SERVICE_TYPE = "_parteb-session._tcp."

data class DiscoveredLanSession(
    val sessionId: String,
    val sessionName: String,
    val coordinatorId: String,
    val host: String,
    val port: Int,
    val epoch: Int = 0,
    val revision: Long = 0,
)

data class LanParticipant(
    val deviceId: String,
    val displayName: String,
    val instrumentId: String?,
    val localSongId: String?,
    val role: SessionRole,
    val lastSeenMs: Long,
    val catalogVersion: Int?,
    val catalogDate: String?,
)

data class LanMissingPdfRequest(
    val partId: String,
    val archivePath: String,
    val sha256: String,
)

data class LanMissingPdfFile(
    val partId: String,
    val archivePath: String,
    val sha256: String,
    val bytes: ByteArray,
)

data class LanCatalogFile(
    val sourceDeviceId: String,
    val version: Int,
    val date: String,
    val manifestJson: String,
)

data class LanSessionState(
    val sessionId: String,
    val epoch: Int,
    val revision: Long = 0,
    val sessionName: String,
    val passwordHash: String,
    val passwordSalt: String,
    val currentSongId: String?,
    val playedSongIds: Set<String>,
    val participants: List<LanParticipant>,
) {
    fun toAppState(
        localDeviceId: String,
        localRole: SessionRole,
        connection: SessionConnectionState = SessionConnectionState.Connected,
    ): SessionState {
        return SessionState(
            sessionId = sessionId,
            epoch = epoch,
            revision = revision,
            name = sessionName,
            password = "",
            passwordHash = passwordHash,
            passwordSalt = passwordSalt,
            currentSongId = currentSongId,
            playedSongIds = playedSongIds,
            role = localRole,
            connection = connection,
            localUserId = localDeviceId,
            participants = participants.map {
                SessionParticipant(
                    id = it.deviceId,
                    displayName = it.displayName,
                    instrumentId = it.instrumentId,
                    localSongId = it.localSongId,
                    isMaster = it.role == SessionRole.Master,
                    lastSeenMs = it.lastSeenMs,
                    catalogVersion = it.catalogVersion,
                    catalogDate = it.catalogDate,
                )
            },
        )
    }

    fun toJson(): JSONObject = JSONObject()
        .put("sessionId", sessionId)
        .put("epoch", epoch)
        .put("revision", revision)
        .put("sessionName", sessionName)
        .put("passwordHash", passwordHash)
        .put("passwordSalt", passwordSalt)
        .putNullable("currentSongId", currentSongId)
        .put("playedSongIds", JSONArray().also { array -> playedSongIds.forEach { array.put(it) } })
        .put(
            "participants",
            JSONArray().also { array ->
                participants.forEach { participant ->
                    array.put(
                        JSONObject()
                            .put("deviceId", participant.deviceId)
                            .put("displayName", participant.displayName)
                            .putNullable("instrumentId", participant.instrumentId)
                            .putNullable("localSongId", participant.localSongId)
                            .put("role", participant.role.name.lowercase())
                            .put("lastSeenMs", participant.lastSeenMs)
                            .putNullable("catalogVersion", participant.catalogVersion)
                            .putNullable("catalogDate", participant.catalogDate),
                    )
                }
            },
        )

    companion object {
        fun fromJson(json: JSONObject): LanSessionState =
            LanSessionState(
                sessionId = json.getString("sessionId"),
                epoch = json.getInt("epoch"),
                revision = json.optLong("revision", 0),
                sessionName = json.getString("sessionName"),
                passwordHash = json.getString("passwordHash"),
                passwordSalt = json.getString("passwordSalt"),
                currentSongId = json.optNullableString("currentSongId"),
                playedSongIds = json.optJSONArray("playedSongIds")?.toStringSet().orEmpty(),
                participants = json.getJSONArray("participants").let { array ->
                    List(array.length()) { index ->
                        val item = array.getJSONObject(index)
                        LanParticipant(
                            deviceId = item.getString("deviceId"),
                            displayName = item.getString("displayName"),
                            instrumentId = item.optNullableString("instrumentId"),
                            localSongId = item.optNullableString("localSongId"),
                            role = if (item.optString("role") == "master") SessionRole.Master else SessionRole.Musician,
                            lastSeenMs = item.optLong("lastSeenMs", System.currentTimeMillis()),
                            catalogVersion = item.optNullableInt("catalogVersion"),
                            catalogDate = item.optNullableString("catalogDate"),
                        )
                    }
                },
            )
    }
}

data class LanMessage(
    val type: String,
    val sessionId: String?,
    val deviceId: String,
    val requestId: String?,
    val payload: JSONObject,
) {
    fun toJsonLine(): String = JSONObject()
        .put("type", type)
        .put("protocol", PROTOCOL_VERSION)
        .putNullable("sessionId", sessionId)
        .put("deviceId", deviceId)
        .putNullable("requestId", requestId)
        .put("payload", payload)
        .toString()

    companion object {
        fun parse(line: String): LanMessage {
            val json = JSONObject(line)
            val protocol = json.optInt("protocol", -1)
            if (protocol != PROTOCOL_VERSION) error("Unsupported protocol version $protocol")
            return LanMessage(
                type = json.getString("type"),
                sessionId = json.optNullableString("sessionId"),
                deviceId = json.getString("deviceId"),
                requestId = json.optNullableString("requestId"),
                payload = json.optJSONObject("payload") ?: JSONObject(),
            )
        }
    }
}

fun newRequestId(): String = UUID.randomUUID().toString()

fun newPasswordSalt(): String {
    val bytes = ByteArray(16)
    SecureRandom().nextBytes(bytes)
    return Base64.getEncoder().encodeToString(bytes)
}

fun hashSessionPassword(password: String, saltBase64: String): String {
    val salt = Base64.getDecoder().decode(saltBase64)
    val spec = PBEKeySpec(password.toCharArray(), salt, 20_000, 256)
    val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    return Base64.getEncoder().encodeToString(bytes)
}

fun JSONObject.putNullable(name: String, value: String?): JSONObject =
    if (value == null) put(name, JSONObject.NULL) else put(name, value)

fun JSONObject.putNullable(name: String, value: Int?): JSONObject =
    if (value == null) put(name, JSONObject.NULL) else put(name, value)

fun JSONObject.optNullableString(name: String): String? =
    if (!has(name) || isNull(name)) null else optString(name)

fun JSONObject.optNullableInt(name: String): Int? =
    if (!has(name) || isNull(name)) null else optInt(name)

fun JSONArray.toStringSet(): Set<String> =
    buildSet {
        for (index in 0 until length()) add(getString(index))
    }
