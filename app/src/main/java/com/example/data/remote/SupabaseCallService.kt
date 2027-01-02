package com.example.data.remote

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class CallRowDto(
    val id: String,
    val callerId: String,
    val receiverId: String = "",
    val type: String, // "voice" or "video"
    val status: String, // e.g. "ringing", "accepted", "declined", "ended", "missed"
    val roomId: String? = null,
    val createdAt: String? = null
) {
    val isVideo: Boolean
        get() = type.equals("video", ignoreCase = true)

    val isGroupCall: Boolean
        get() = receiverId.isBlank() && !roomId.isNullOrBlank()
}

data class LiveKitCredentials(
    val url: String,
    val token: String
)

/**
 * Direct client for the user's existing Supabase "calls" table and deployed
 * "livekit-token" Edge Function. Always uses the Supabase publishable key
 * (BuildConfig.SUPABASE_ANON_KEY) and the signed-in user's JWT — never a secret key.
 */
object SupabaseCallService {

    const val LIVEKIT_TOKEN_FUNCTION_URL =
        "https://dktdmacqwloszwkvprcy.supabase.co/functions/v1/livekit-token"

    const val STATUS_RINGING = "ringing"
    const val STATUS_ACCEPTED = "accepted"
    const val STATUS_DECLINED = "declined"
    const val STATUS_ENDED = "ended"
    const val STATUS_MISSED = "missed"

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(SupabaseSessionManager.tokenRefreshInterceptor)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private fun projectBaseUrl(): String =
        SupabaseClientManager.getProjectBaseUrl()
            .ifBlank { BuildConfig.SUPABASE_URL }
            .trimEnd('/')

    private fun publishableKey(): String = BuildConfig.SUPABASE_ANON_KEY.trim()

    private fun liveKitTokenUrl(): String {
        val base = projectBaseUrl()
        return if (base.startsWith("https://") || base.startsWith("http://")) {
            "$base/functions/v1/livekit-token"
        } else {
            LIVEKIT_TOKEN_FUNCTION_URL
        }
    }

    private fun attachAuthHeaders(builder: Request.Builder): Request.Builder {
        val pubKey = publishableKey()
        if (pubKey.isNotBlank()) {
            builder.header("apikey", pubKey)
        }
        val jwt = SupabaseClientManager.currentAccessToken?.takeIf { it.isNotBlank() }
        if (jwt != null) {
            builder.header("Authorization", "Bearer $jwt")
        }
        return builder
    }

    private fun parseError(code: Int, body: String, fallback: String): String {
        if (code == 401 && SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return "Please sign in to place or answer calls."
        }
        return SupabaseClientManager.parseSupabaseErrorMessage(body, "$fallback (HTTP $code)")
    }

    fun parseCallRow(obj: JSONObject): CallRowDto? {
        val id = obj.optString("id").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val callerId = obj.optString("caller_id")
            .ifBlank { obj.optString("from_user_id") }
            .takeIf { it.isNotBlank() && it != "null" }
            ?: return null
        val receiverId = obj.optString("receiver_id")
            .ifBlank { obj.optString("callee_id") }
            .takeIf { it.isNotBlank() && it != "null" }
            .orEmpty()
        val roomId = obj.optString("room_id").takeIf { it.isNotBlank() && it != "null" }
        // A call must target either a direct receiver_id (1-to-1) or a group room_id.
        if (receiverId.isBlank() && roomId.isNullOrBlank()) return null
        val type = obj.optString("type").ifBlank { "voice" }.lowercase()
        val status = obj.optString("status").ifBlank { "ringing" }.lowercase()
        val createdAt = obj.optString("created_at").takeIf { it.isNotBlank() && it != "null" }
        return CallRowDto(
            id = id,
            callerId = callerId,
            receiverId = receiverId,
            type = type,
            status = status,
            roomId = roomId,
            createdAt = createdAt
        )
    }

    fun parseCallRowResponse(rawBody: String): CallRowDto? {
        val trimmed = rawBody.trim()
        if (trimmed.isBlank() || trimmed == "null") return null
        return try {
            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                if (arr.length() == 0) null else arr.optJSONObject(0)?.let(::parseCallRow)
            } else if (trimmed.startsWith("{")) {
                parseCallRow(JSONObject(trimmed))
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun parseCallListResponse(rawBody: String): List<CallRowDto> {
        val trimmed = rawBody.trim()
        if (trimmed.isBlank() || trimmed == "null" || !trimmed.startsWith("[")) return emptyList()
        return try {
            val arr = JSONArray(trimmed)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseCallRow(obj)?.let(::add)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun parseLiveKitCredentials(rawBody: String): LiveKitCredentials? {
        val trimmed = rawBody.trim()
        if (trimmed.isBlank() || !trimmed.startsWith("{")) return null
        return try {
            val obj = JSONObject(trimmed)
            val url = obj.optString("url")
                .ifBlank { obj.optString("livekitUrl") }
                .ifBlank { obj.optString("livekit_url") }
                .ifBlank { obj.optString("serverUrl") }
                .ifBlank { obj.optString("server_url") }
                .ifBlank { obj.optString("wsUrl") }
                .takeIf { it.isNotBlank() && it != "null" }
                ?: return null
            val token = obj.optString("token")
                .ifBlank { obj.optString("accessToken") }
                .ifBlank { obj.optString("access_token") }
                .takeIf { it.isNotBlank() && it != "null" }
                ?: return null
            LiveKitCredentials(url = url, token = token)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Inserts a new call row into public.calls with ONLY receiver_id and type ("voice" or "video").
     */
    suspend fun createCall(
        receiverId: String,
        isVideo: Boolean
    ): Result<CallRowDto> = withContext(Dispatchers.IO) {
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to place calls."))
        }
        val cleanReceiver = receiverId.trim()
        if (!SupabaseChatService.isUuid(cleanReceiver)) {
            return@withContext Result.failure(Exception("Cannot place call: valid recipient user ID is unavailable."))
        }
        try {
            val payload = JSONObject()
                .put("receiver_id", cleanReceiver)
                .put("type", if (isVideo) "video" else "voice")
                .toString()

            val request = attachAuthHeaders(
                Request.Builder()
                    .url("${projectBaseUrl()}/rest/v1/calls")
                    .header("Content-Type", "application/json")
                    .header("Prefer", "return=representation")
                    .post(payload.toRequestBody(jsonMediaType))
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(parseError(resp.code, body, "Could not start call"))
                    )
                }
                val row = parseCallRowResponse(body)
                    ?: return@withContext Result.failure(
                        Exception("Call was created, but no call record was returned.")
                    )
                Result.success(row)
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to start call."))
        }
    }

    /**
     * Inserts a new group call row into public.calls with ONLY room_id and type ("voice" or "video"),
     * intentionally omitting receiver_id.
     */
    suspend fun createGroupCall(
        roomId: String,
        isVideo: Boolean
    ): Result<CallRowDto> = withContext(Dispatchers.IO) {
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to start group calls."))
        }
        val cleanRoom = roomId.trim()
        if (!SupabaseChatService.isUuid(cleanRoom)) {
            return@withContext Result.failure(Exception("Cannot start group call: valid group room ID is unavailable."))
        }
        try {
            val payload = JSONObject()
                .put("room_id", cleanRoom)
                .put("type", if (isVideo) "video" else "voice")
                .toString()

            val request = attachAuthHeaders(
                Request.Builder()
                    .url("${projectBaseUrl()}/rest/v1/calls")
                    .header("Content-Type", "application/json")
                    .header("Prefer", "return=representation")
                    .post(payload.toRequestBody(jsonMediaType))
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(parseError(resp.code, body, "Could not start group call"))
                    )
                }
                val row = parseCallRowResponse(body)
                    ?: return@withContext Result.failure(
                        Exception("Group call was created, but no call record was returned.")
                    )
                Result.success(row)
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to start group call."))
        }
    }

    /**
     * Updates a call row's status ("accepted", "declined", "ended", or "missed").
     */
    suspend fun updateCallStatus(
        callId: String,
        status: String
    ): Result<CallRowDto?> = withContext(Dispatchers.IO) {
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to update call status."))
        }
        val cleanId = callId.trim()
        val cleanStatus = status.trim().lowercase()
        if (!SupabaseChatService.isUuid(cleanId) || cleanStatus.isBlank()) {
            return@withContext Result.failure(Exception("A valid call ID and status are required."))
        }
        try {
            val encodedId = URLEncoder.encode(cleanId, "UTF-8")
            val payload = JSONObject()
                .put("status", cleanStatus)
                .toString()

            val request = attachAuthHeaders(
                Request.Builder()
                    .url("${projectBaseUrl()}/rest/v1/calls?id=eq.$encodedId")
                    .header("Content-Type", "application/json")
                    .header("Prefer", "return=representation")
                    .patch(payload.toRequestBody(jsonMediaType))
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(parseError(resp.code, body, "Could not update call status"))
                    )
                }
                Result.success(parseCallRowResponse(body))
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to update call status."))
        }
    }

    /**
     * Fetches call history rows involving the signed-in user from public.calls.
     */
    suspend fun fetchCallsForUser(
        userId: String,
        limit: Int = 200
    ): Result<List<CallRowDto>> = withContext(Dispatchers.IO) {
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to load call history."))
        }
        val cleanUid = userId.trim()
        if (!SupabaseChatService.isUuid(cleanUid)) {
            return@withContext Result.failure(Exception("A valid user ID is required to load call history."))
        }
        try {
            val encodedUid = URLEncoder.encode(cleanUid, "UTF-8")
            val safeLimit = limit.coerceIn(1, 500)
            val request = attachAuthHeaders(
                Request.Builder()
                    .url("${projectBaseUrl()}/rest/v1/calls?select=*&or=(caller_id.eq.$encodedUid,receiver_id.eq.$encodedUid)&order=created_at.desc&limit=$safeLimit")
                    .get()
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(parseError(resp.code, body, "Could not load call history"))
                    )
                }
                Result.success(parseCallListResponse(body))
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to load call history."))
        }
    }

    /**
     * Fetches call history rows strictly between two users from public.calls.
     */
    suspend fun fetchCallsBetween(
        selfId: String,
        peerId: String,
        limit: Int = 100
    ): Result<List<CallRowDto>> = withContext(Dispatchers.IO) {
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to load call history."))
        }
        val cleanSelf = selfId.trim()
        val cleanPeer = peerId.trim()
        if (!SupabaseChatService.isUuid(cleanSelf) || !SupabaseChatService.isUuid(cleanPeer)) {
            return@withContext Result.failure(Exception("Valid participant user IDs are required."))
        }
        try {
            val encodedSelf = URLEncoder.encode(cleanSelf, "UTF-8")
            val encodedPeer = URLEncoder.encode(cleanPeer, "UTF-8")
            val safeLimit = limit.coerceIn(1, 500)
            val url = "${projectBaseUrl()}/rest/v1/calls?select=*" +
                "&or=(and(caller_id.eq.$encodedSelf,receiver_id.eq.$encodedPeer),and(caller_id.eq.$encodedPeer,receiver_id.eq.$encodedSelf))" +
                "&order=created_at.asc&limit=$safeLimit"
            val request = attachAuthHeaders(
                Request.Builder()
                    .url(url)
                    .get()
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(parseError(resp.code, body, "Could not load call history"))
                    )
                }
                Result.success(parseCallListResponse(body))
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to load call history."))
        }
    }

    /**
     * Fetches group call history rows for the specified room UUIDs.
     */
    suspend fun fetchCallsForRooms(
        roomIds: Set<String>,
        limit: Int = 200
    ): Result<List<CallRowDto>> = withContext(Dispatchers.IO) {
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to load group call history."))
        }
        val cleanRooms = roomIds.map { it.trim() }.filter { SupabaseChatService.isUuid(it) }.distinctBy { it.lowercase() }
        if (cleanRooms.isEmpty()) return@withContext Result.success(emptyList())
        try {
            val inList = cleanRooms.joinToString(",") { URLEncoder.encode(it, "UTF-8") }
            val safeLimit = limit.coerceIn(1, 500)
            val url = "${projectBaseUrl()}/rest/v1/calls?select=*&room_id=in.($inList)&receiver_id=is.null&order=created_at.desc&limit=$safeLimit"
            val request = attachAuthHeaders(
                Request.Builder()
                    .url(url)
                    .get()
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(parseError(resp.code, body, "Could not load group call history"))
                    )
                }
                Result.success(parseCallListResponse(body))
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to load group call history."))
        }
    }

    /**
     * Fetches group call history rows for a single group room UUID.
     */
    suspend fun fetchCallsForRoom(
        roomId: String,
        limit: Int = 100
    ): Result<List<CallRowDto>> = withContext(Dispatchers.IO) {
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to load group call history."))
        }
        val cleanRoom = roomId.trim()
        if (!SupabaseChatService.isUuid(cleanRoom)) {
            return@withContext Result.success(emptyList())
        }
        try {
            val encodedRoom = URLEncoder.encode(cleanRoom, "UTF-8")
            val safeLimit = limit.coerceIn(1, 500)
            val url = "${projectBaseUrl()}/rest/v1/calls?select=*&room_id=eq.$encodedRoom&receiver_id=is.null&order=created_at.asc&limit=$safeLimit"
            val request = attachAuthHeaders(
                Request.Builder()
                    .url(url)
                    .get()
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(parseError(resp.code, body, "Could not load group call history"))
                    )
                }
                Result.success(parseCallListResponse(body))
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to load group call history."))
        }
    }

    /**
     * Invokes the deployed Supabase Edge Function "livekit-token" with {"callId": "..."}
     * and returns the LiveKit server URL and participant token.
     */
    suspend fun fetchLiveKitToken(callId: String): Result<LiveKitCredentials> =
        withContext(Dispatchers.IO) {
            if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                return@withContext Result.failure(Exception("Please sign in to join this call."))
            }
            val cleanId = callId.trim()
            if (!SupabaseChatService.isUuid(cleanId)) {
                return@withContext Result.failure(Exception("Missing or invalid call ID for LiveKit token."))
            }
            try {
                val payload = JSONObject()
                    .put("callId", cleanId)
                    .toString()

                val request = attachAuthHeaders(
                    Request.Builder()
                        .url(liveKitTokenUrl())
                        .header("Content-Type", "application/json")
                        .post(payload.toRequestBody(jsonMediaType))
                ).build()

                httpClient.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.code !in 200..299) {
                        return@withContext Result.failure(
                            Exception(parseError(resp.code, body, "Could not get call token"))
                        )
                    }
                    val creds = parseLiveKitCredentials(body)
                        ?: return@withContext Result.failure(
                            Exception("LiveKit token response did not include url and token.")
                        )
                    Result.success(creds)
                }
            } catch (e: Exception) {
                Result.failure(Exception(e.localizedMessage ?: "Failed to connect to call server."))
            }
        }
}
