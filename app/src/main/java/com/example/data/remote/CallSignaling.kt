package com.example.data.remote

import org.json.JSONObject

enum class CallSignalType {
    OFFER,
    ANSWER,
    ICE,
    RINGING,
    ACCEPT,
    DECLINE,
    END,
    BUSY,
    MEDIA_STATE;

    companion object {
        fun fromString(raw: String): CallSignalType? =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }
}

/**
 * WebRTC call signaling packet transmitted over Supabase Realtime Broadcast.
 * Requires zero extra database tables or schema changes.
 */
data class CallSignal(
    val type: CallSignalType,
    val callId: String,
    val roomId: String,
    val fromUserId: String,
    val fromName: String,
    val fromAvatarColor: String = "#0066E6",
    val fromAvatarUri: String? = null,
    val targetUserId: String,
    val isVideo: Boolean = false,
    val sdp: String? = null,
    val iceCandidate: String? = null,
    val sdpMid: String? = null,
    val sdpMLineIndex: Int = 0,
    val micMuted: Boolean = false,
    val cameraOff: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type.name)
        put("call_id", callId)
        put("room_id", roomId)
        put("from_user_id", fromUserId)
        put("from_name", fromName)
        put("from_avatar_color", fromAvatarColor)
        if (!fromAvatarUri.isNullOrBlank()) put("from_avatar_uri", fromAvatarUri)
        put("target_user_id", targetUserId)
        put("is_video", isVideo)
        if (!sdp.isNullOrBlank()) put("sdp", sdp)
        if (!iceCandidate.isNullOrBlank()) put("ice_candidate", iceCandidate)
        if (!sdpMid.isNullOrBlank()) put("sdp_mid", sdpMid)
        put("sdp_mline_index", sdpMLineIndex)
        put("mic_muted", micMuted)
        put("camera_off", cameraOff)
        put("ts", timestampMs)
    }

    companion object {
        fun fromJson(obj: JSONObject): CallSignal? {
            val type = CallSignalType.fromString(obj.optString("type")) ?: return null
            val callId = obj.optString("call_id").takeIf { it.isNotBlank() } ?: return null
            val fromUserId = obj.optString("from_user_id").takeIf { it.isNotBlank() } ?: return null
            val targetUserId = obj.optString("target_user_id").takeIf { it.isNotBlank() } ?: return null
            return CallSignal(
                type = type,
                callId = callId,
                roomId = obj.optString("room_id"),
                fromUserId = fromUserId,
                fromName = obj.optString("from_name").ifBlank { "VibeChat User" },
                fromAvatarColor = obj.optString("from_avatar_color").ifBlank { "#0066E6" },
                fromAvatarUri = obj.optString("from_avatar_uri").takeIf { it.isNotBlank() && it != "null" },
                targetUserId = targetUserId,
                isVideo = obj.optBoolean("is_video", false),
                sdp = obj.optString("sdp").takeIf { it.isNotBlank() && it != "null" },
                iceCandidate = obj.optString("ice_candidate").takeIf { it.isNotBlank() && it != "null" },
                sdpMid = obj.optString("sdp_mid").takeIf { it.isNotBlank() && it != "null" },
                sdpMLineIndex = obj.optInt("sdp_mline_index", 0),
                micMuted = obj.optBoolean("mic_muted", false),
                cameraOff = obj.optBoolean("camera_off", false),
                timestampMs = obj.optLong("ts", System.currentTimeMillis())
            )
        }
    }
}
