package com.example.util

import android.content.Context
import com.example.data.local.MessageEntity
import com.example.data.remote.CallRowDto
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.OffsetDateTime

enum class CallDirection {
    OUTGOING,
    INCOMING
}

enum class EffectiveCallStatus {
    COMPLETED,
    MISSED,
    DECLINED,
    RINGING
}

data class CallEntryPresentation(
    val callId: String,
    val peerUserId: String,
    val direction: CallDirection,
    val isVideo: Boolean,
    val effectiveStatus: EffectiveCallStatus,
    val title: String,
    val subtitle: String?,
    val chatListPreview: String,
    val isErrorStyle: Boolean,
    val timestampMillis: Long,
    val isGroupCall: Boolean = false,
    val canJoinGroupCall: Boolean = false
)

sealed class ChatTimelineItem {
    abstract val key: String
    abstract val timestampMillis: Long

    data class Message(val message: MessageEntity) : ChatTimelineItem() {
        override val key: String = "msg_${message.id}"
        override val timestampMillis: Long = message.createdAtMillis
    }

    data class Call(
        val call: CallRowDto,
        val presentation: CallEntryPresentation
    ) : ChatTimelineItem() {
        override val key: String = "call_${call.id}"
        override val timestampMillis: Long = presentation.timestampMillis
    }
}

object CallHistoryHelper {
    const val RINGING_TIMEOUT_MILLIS = 30_000L

    fun parseTimestampMillis(raw: String?): Long {
        if (raw.isNullOrBlank() || raw == "null") return 0L
        raw.trim().toLongOrNull()?.let { num ->
            return if (num < 10_000_000_000L) num * 1000L else num
        }
        return try {
            Instant.parse(raw.trim()).toEpochMilli()
        } catch (_: Exception) {
            try {
                val normalized = raw.trim().replace(" ", "T").let {
                    if (it.endsWith("+00")) "${it}:00" else it
                }
                OffsetDateTime.parse(normalized).toInstant().toEpochMilli()
            } catch (_: Exception) {
                0L
            }
        }
    }

    fun resolveEffectiveStatus(
        rawStatus: String,
        createdAtMillis: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): EffectiveCallStatus {
        return when (rawStatus.trim().lowercase()) {
            "missed", "cancelled", "canceled", "unanswered" -> EffectiveCallStatus.MISSED
            "declined", "rejected" -> EffectiveCallStatus.DECLINED
            "ringing" -> {
                if (createdAtMillis > 0L && (nowMillis - createdAtMillis) > RINGING_TIMEOUT_MILLIS) {
                    EffectiveCallStatus.MISSED
                } else {
                    EffectiveCallStatus.RINGING
                }
            }
            "accepted", "active", "connected", "ended" -> EffectiveCallStatus.COMPLETED
            else -> EffectiveCallStatus.COMPLETED
        }
    }

    fun presentCall(
        call: CallRowDto,
        selfIds: Set<String>,
        nowMillis: Long = System.currentTimeMillis()
    ): CallEntryPresentation? {
        val normalizedSelf = selfIds
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
            .toSet()
        if (normalizedSelf.isEmpty()) return null

        val callerLower = call.callerId.trim().lowercase()
        val receiverLower = call.receiverId.trim().lowercase()
        val timestampMillis = parseTimestampMillis(call.createdAt)
        val effectiveStatus = resolveEffectiveStatus(call.status, timestampMillis, nowMillis)
        val isVideo = call.isVideo

        if (call.isGroupCall) {
            val isStarter = normalizedSelf.contains(callerLower)
            val direction = if (isStarter) CallDirection.OUTGOING else CallDirection.INCOMING
            val rawStatus = call.status.trim().lowercase()
            val canJoin = rawStatus == "accepted" || rawStatus == "active" || rawStatus == "connected" ||
                (rawStatus == "ringing" && effectiveStatus == EffectiveCallStatus.RINGING)
            val title: String
            val subtitle: String?
            val isErrorStyle: Boolean
            when {
                effectiveStatus == EffectiveCallStatus.RINGING -> {
                    title = if (isVideo) "Group video call" else "Group voice call"
                    subtitle = if (isStarter) "Ringing…" else "Tap to join"
                    isErrorStyle = false
                }
                canJoin -> {
                    title = if (isVideo) "Group video call" else "Group voice call"
                    subtitle = "Ongoing · Tap to join"
                    isErrorStyle = false
                }
                effectiveStatus == EffectiveCallStatus.MISSED -> {
                    if (isStarter) {
                        title = if (isVideo) "Group video call" else "Group voice call"
                        subtitle = "No answer"
                        isErrorStyle = false
                    } else {
                        title = if (isVideo) "Missed group video call" else "Missed group voice call"
                        subtitle = null
                        isErrorStyle = true
                    }
                }
                else -> {
                    title = if (isVideo) "Group video call" else "Group voice call"
                    subtitle = "Ended"
                    isErrorStyle = false
                }
            }
            val chatListPreview = if (subtitle != null) "$title · $subtitle" else title
            return CallEntryPresentation(
                callId = call.id,
                peerUserId = call.callerId,
                direction = direction,
                isVideo = isVideo,
                effectiveStatus = effectiveStatus,
                title = title,
                subtitle = subtitle,
                chatListPreview = chatListPreview,
                isErrorStyle = isErrorStyle,
                timestampMillis = timestampMillis,
                isGroupCall = true,
                canJoinGroupCall = canJoin
            )
        }

        val direction = when {
            normalizedSelf.contains(callerLower) -> CallDirection.OUTGOING
            normalizedSelf.contains(receiverLower) -> CallDirection.INCOMING
            else -> return null
        }

        val peerUserId = if (direction == CallDirection.OUTGOING) call.receiverId else call.callerId

        val title: String
        val subtitle: String?
        val isErrorStyle: Boolean
        val chatListPreview: String

        if (direction == CallDirection.OUTGOING) {
            title = if (isVideo) "Video call" else "Voice call"
            subtitle = when (effectiveStatus) {
                EffectiveCallStatus.MISSED, EffectiveCallStatus.DECLINED -> "No answer"
                EffectiveCallStatus.RINGING -> "Ringing…"
                EffectiveCallStatus.COMPLETED -> null
            }
            isErrorStyle = false
            chatListPreview = if (subtitle != null) "$title · $subtitle" else title
        } else {
            when (effectiveStatus) {
                EffectiveCallStatus.MISSED -> {
                    title = if (isVideo) "Missed video call" else "Missed voice call"
                    subtitle = null
                    isErrorStyle = true
                    chatListPreview = title
                }
                EffectiveCallStatus.DECLINED -> {
                    title = "Declined call"
                    subtitle = null
                    isErrorStyle = false
                    chatListPreview = title
                }
                EffectiveCallStatus.RINGING -> {
                    title = if (isVideo) "Video call" else "Voice call"
                    subtitle = "Ringing…"
                    isErrorStyle = false
                    chatListPreview = "$title · Ringing…"
                }
                EffectiveCallStatus.COMPLETED -> {
                    title = if (isVideo) "Video call" else "Voice call"
                    subtitle = null
                    isErrorStyle = false
                    chatListPreview = title
                }
            }
        }

        return CallEntryPresentation(
            callId = call.id,
            peerUserId = peerUserId,
            direction = direction,
            isVideo = isVideo,
            effectiveStatus = effectiveStatus,
            title = title,
            subtitle = subtitle,
            chatListPreview = chatListPreview,
            isErrorStyle = isErrorStyle,
            timestampMillis = timestampMillis
        )
    }

    fun callsForPeer(
        calls: List<CallRowDto>,
        selfIds: Set<String>,
        peerIds: Set<String>
    ): List<CallRowDto> {
        val normalizedSelf = selfIds
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
            .toSet()
        val normalizedPeer = peerIds
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() && !normalizedSelf.contains(it) }
            .toSet()
        if (normalizedSelf.isEmpty() || normalizedPeer.isEmpty()) return emptyList()

        return calls.filter { call ->
            if (call.isGroupCall) return@filter false
            val caller = call.callerId.trim().lowercase()
            val receiver = call.receiverId.trim().lowercase()
            (normalizedSelf.contains(caller) && normalizedPeer.contains(receiver)) ||
                (normalizedPeer.contains(caller) && normalizedSelf.contains(receiver))
        }
    }

    fun callsForRoom(
        calls: List<CallRowDto>,
        roomId: String?
    ): List<CallRowDto> {
        val cleanRoom = roomId?.trim()?.lowercase().orEmpty()
        if (cleanRoom.isBlank()) return emptyList()
        return calls.filter { call ->
            call.isGroupCall && call.roomId?.trim()?.lowercase() == cleanRoom
        }
    }

    fun activeGroupCallForRoom(
        calls: List<CallRowDto>,
        roomId: String?,
        nowMillis: Long = System.currentTimeMillis()
    ): CallRowDto? {
        return callsForRoom(calls, roomId)
            .filter { call ->
                val rawStatus = call.status.trim().lowercase()
                val createdMs = parseTimestampMillis(call.createdAt)
                when (rawStatus) {
                    "accepted", "active", "connected" -> true
                    "ringing" -> createdMs == 0L || (nowMillis - createdMs) <= RINGING_TIMEOUT_MILLIS
                    else -> false
                }
            }
            .maxWithOrNull(compareBy<CallRowDto> { parseTimestampMillis(it.createdAt) }.thenBy { it.id })
    }

    fun latestCallForPeer(
        calls: List<CallRowDto>,
        selfIds: Set<String>,
        peerIds: Set<String>,
        nowMillis: Long = System.currentTimeMillis()
    ): CallEntryPresentation? {
        return callsForPeer(calls, selfIds, peerIds)
            .mapNotNull { presentCall(it, selfIds, nowMillis) }
            .maxWithOrNull(compareBy<CallEntryPresentation> { it.timestampMillis }.thenBy { it.callId })
    }

    fun buildChatTimeline(
        messages: List<MessageEntity>,
        calls: List<CallRowDto>,
        selfIds: Set<String>,
        peerIds: Set<String>,
        isGroup: Boolean,
        isSelfChat: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
        roomId: String? = null
    ): List<ChatTimelineItem> {
        val messageItems = messages.map { ChatTimelineItem.Message(it) }
        if (isSelfChat) {
            return messageItems.sortedWith(compareBy<ChatTimelineItem> { it.timestampMillis }.thenBy { it.key })
        }
        val matchingCalls = if (isGroup) {
            callsForRoom(calls, roomId)
        } else {
            callsForPeer(calls, selfIds, peerIds)
        }
        val callItems = matchingCalls
            .mapNotNull { call ->
                presentCall(call, selfIds, nowMillis)?.let { presentation ->
                    ChatTimelineItem.Call(call = call, presentation = presentation)
                }
            }
        return (messageItems + callItems)
            .sortedWith(compareBy<ChatTimelineItem> { it.timestampMillis }.thenBy { it.key })
    }

    /**
     * Returns the smallest positive delay (ms) until an actively ringing call crosses the 30s
     * missed threshold, or null if no call is currently waiting to expire.
     */
    fun nextRingingExpiryDelayMillis(
        calls: List<CallRowDto>,
        nowMillis: Long = System.currentTimeMillis()
    ): Long? {
        return calls.mapNotNull { call ->
            if (!call.status.equals("ringing", ignoreCase = true)) return@mapNotNull null
            val createdMs = parseTimestampMillis(call.createdAt)
            if (createdMs <= 0L) return@mapNotNull null
            val remaining = (createdMs + RINGING_TIMEOUT_MILLIS + 100L) - nowMillis
            if (remaining > 0L) remaining else null
        }.minOrNull()
    }
}

/**
 * Lightweight local JSON cache for the signed-in user's public.calls rows so call history
 * remains visible immediately when reopening the app (even before Realtime/network sync finishes).
 */
object CallHistoryCache {
    private const val PREFS_NAME = "vibechat_calls_cache"

    private fun keyForUser(userId: String): String = "calls_${userId.trim().lowercase()}"

    fun load(context: Context, userId: String): List<CallRowDto> {
        if (userId.isBlank()) return emptyList()
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(keyForUser(userId), null) ?: return emptyList()
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val callerId = obj.optString("caller_id").takeIf { it.isNotBlank() } ?: continue
                    val receiverId = obj.optString("receiver_id")
                        .takeIf { it.isNotBlank() && it != "null" }
                        .orEmpty()
                    val type = obj.optString("type").ifBlank { "voice" }
                    val status = obj.optString("status").ifBlank { "ended" }
                    val roomId = obj.optString("room_id").takeIf { it.isNotBlank() && it != "null" }
                    if (receiverId.isBlank() && roomId.isNullOrBlank()) continue
                    val createdAt = obj.optString("created_at").takeIf { it.isNotBlank() && it != "null" }
                    add(
                        CallRowDto(
                            id = id,
                            callerId = callerId,
                            receiverId = receiverId,
                            type = type,
                            status = status,
                            roomId = roomId,
                            createdAt = createdAt
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun save(context: Context, userId: String, calls: List<CallRowDto>) {
        if (userId.isBlank()) return
        try {
            val arr = JSONArray()
            calls
                .sortedByDescending { CallHistoryHelper.parseTimestampMillis(it.createdAt) }
                .take(300)
                .forEach { call ->
                    val obj = JSONObject()
                        .put("id", call.id)
                        .put("caller_id", call.callerId)
                        .put("receiver_id", call.receiverId)
                        .put("type", call.type)
                        .put("status", call.status)
                    if (!call.roomId.isNullOrBlank()) obj.put("room_id", call.roomId)
                    if (!call.createdAt.isNullOrBlank()) obj.put("created_at", call.createdAt)
                    arr.put(obj)
                }
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putString(keyForUser(userId), arr.toString()).apply()
        } catch (_: Exception) {
        }
    }

    fun clear(context: Context, userId: String? = null) {
        try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (userId.isNullOrBlank()) {
                prefs.edit().clear().apply()
            } else {
                prefs.edit().remove(keyForUser(userId)).apply()
            }
        } catch (_: Exception) {
        }
    }
}
