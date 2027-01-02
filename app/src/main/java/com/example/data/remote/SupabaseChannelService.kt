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

data class ChannelDto(
    val roomId: String,
    val name: String,
    val description: String = "",
    val isChannel: Boolean = true,
    val isFollowing: Boolean = false,
    val isAdmin: Boolean = false,
    val createdAtMillis: Long = 0L
)

/**
 * Supabase REST + RPC client for Channels.
 * Uses only the user-provided RPCs and existing tables:
 *  - create_channel(p_name, p_description)
 *  - search_channels(p_query)
 *  - follow_channel(p_room)
 *  - unfollow_channel(p_room)
 * Channels are chat_rooms with is_channel = true.
 * Admin status comes exclusively from chat_members.is_admin.
 * Never fetches or exposes a follower list.
 */
object SupabaseChannelService {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(SupabaseSessionManager.tokenRefreshInterceptor)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private fun baseUrl(): String {
        val raw = SupabaseClientManager.rawUrl.trimEnd('/')
        return raw.ifBlank { SupabaseClientManager.DEFAULT_ACCESS_POINT_URL }
    }

    private fun encodeQueryValue(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    private fun buildRequest(
        pathAndQuery: String,
        method: String = "GET",
        jsonBody: String? = null
    ): Request {
        val base = baseUrl()
        val normalizedPath = if (pathAndQuery.startsWith("/")) pathAndQuery else "/$pathAndQuery"
        val url = "$base$normalizedPath"

        val builder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("x-target-path", normalizedPath)

        val anonKey = BuildConfig.SUPABASE_ANON_KEY
        if (anonKey.isNotBlank()) {
            builder.header("apikey", anonKey)
        }

        val token = SupabaseClientManager.currentAccessToken
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }

        val body = jsonBody?.toRequestBody(jsonMediaType)
        when (method.uppercase()) {
            "POST" -> builder.post(body ?: "{}".toRequestBody(jsonMediaType))
            "PATCH" -> builder.patch(body ?: "{}".toRequestBody(jsonMediaType))
            "DELETE" -> builder.delete(body)
            else -> builder.get()
        }
        return builder.build()
    }

    private fun execute(request: Request): Pair<Int, String> {
        httpClient.newCall(request).execute().use { resp ->
            return resp.code to resp.body?.string().orEmpty()
        }
    }

    private fun extractError(code: Int, body: String, fallback: String): String {
        if (code == 401 && SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return "Please sign in with your account first."
        }
        return SupabaseClientManager.parseSupabaseErrorMessage(body, "$fallback (HTTP $code)")
    }

    private fun collectSelfUserIds(currentUserId: String): Set<String> {
        val ids = mutableSetOf<String>()
        if (currentUserId.isNotBlank()) ids.add(currentUserId.trim().lowercase())
        val jwtSub = SupabaseClientManager.currentAccessToken
            ?.let { com.example.util.GoogleAuthManager.extractClaimsFromJwt(it)?.userId }
        if (!jwtSub.isNullOrBlank()) ids.add(jwtSub.trim().lowercase())
        return ids
    }

    private fun parseIsoMillis(raw: String?): Long {
        if (raw.isNullOrBlank() || raw == "null") return 0L
        return runCatching { java.time.Instant.parse(raw).toEpochMilli() }
            .getOrElse {
                runCatching { java.time.OffsetDateTime.parse(raw).toInstant().toEpochMilli() }
                    .getOrDefault(0L)
            }
    }

    internal fun parseUuidResponse(rawBody: String): String? =
        SupabaseCommunityService.parseUuidResponse(
            rawBody = rawBody,
            fallbackKeys = listOf("room_id", "id", "channel_id")
        )

    internal fun parseChannelRow(
        obj: JSONObject,
        followedRoomIds: Set<String> = emptySet(),
        adminRoomIds: Set<String> = emptySet(),
        requireChannelFlag: Boolean = false
    ): ChannelDto? {
        if (requireChannelFlag && !obj.optBoolean("is_channel", false)) return null
        val roomId = obj.optString("room_id")
            .ifBlank { obj.optString("id") }
            .trim()
            .takeIf { it.isNotBlank() && it != "null" } ?: return null
        val name = obj.optString("name")
            .ifBlank { obj.optString("title") }
            .trim()
            .takeIf { it.isNotBlank() && it != "null" } ?: "Channel"
        val description = obj.optString("description")
            .takeIf { it.isNotBlank() && it != "null" }
            .orEmpty()
        val isFollowing = followedRoomIds.contains(roomId) ||
            obj.optBoolean("is_following", false)
        val isAdmin = adminRoomIds.contains(roomId) ||
            obj.optBoolean("is_admin", false)
        return ChannelDto(
            roomId = roomId,
            name = name,
            description = description,
            isChannel = if (obj.has("is_channel")) obj.optBoolean("is_channel", true) else true,
            isFollowing = isFollowing,
            isAdmin = isAdmin,
            createdAtMillis = parseIsoMillis(obj.optString("created_at"))
        )
    }

    internal fun parseSearchChannelsResponse(
        rawBody: String,
        followedRoomIds: Set<String> = emptySet(),
        adminRoomIds: Set<String> = emptySet()
    ): List<ChannelDto> {
        val trimmed = rawBody.trim()
        if (trimmed.isBlank() || trimmed == "null" || !trimmed.startsWith("[")) return emptyList()
        val arr = runCatching { JSONArray(trimmed) }.getOrNull() ?: return emptyList()
        val list = mutableListOf<ChannelDto>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            parseChannelRow(
                obj = obj,
                followedRoomIds = followedRoomIds,
                adminRoomIds = adminRoomIds,
                requireChannelFlag = false
            )?.let(list::add)
        }
        return list
    }

    /**
     * RPC: create_channel(p_name, p_description) -> room UUID
     */
    suspend fun createChannel(name: String, description: String): Result<String> =
        withContext(Dispatchers.IO) {
            val cleanName = name.trim()
            if (cleanName.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Please enter a channel name"))
            }
            if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                return@withContext Result.failure(IllegalStateException("Please sign in first"))
            }
            try {
                val payload = JSONObject()
                    .put("p_name", cleanName)
                    .put("p_description", description.trim())
                val (code, body) = execute(
                    buildRequest(
                        pathAndQuery = "/rest/v1/rpc/create_channel",
                        method = "POST",
                        jsonBody = payload.toString()
                    )
                )
                if (code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(code, body, "Failed to create channel"))
                    )
                }
                val roomId = parseUuidResponse(body)
                    ?: return@withContext Result.failure(
                        Exception("Channel created but no room ID was returned")
                    )
                Result.success(roomId)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * RPC: search_channels(p_query) -> list of channels
     */
    suspend fun searchChannels(
        query: String,
        followedRoomIds: Set<String> = emptySet(),
        adminRoomIds: Set<String> = emptySet()
    ): Result<List<ChannelDto>> =
        withContext(Dispatchers.IO) {
            if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                return@withContext Result.failure(IllegalStateException("Please sign in first"))
            }
            try {
                val payload = JSONObject().put("p_query", query.trim())
                val (code, body) = execute(
                    buildRequest(
                        pathAndQuery = "/rest/v1/rpc/search_channels",
                        method = "POST",
                        jsonBody = payload.toString()
                    )
                )
                if (code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(code, body, "Failed to search channels"))
                    )
                }
                Result.success(
                    parseSearchChannelsResponse(
                        rawBody = body,
                        followedRoomIds = followedRoomIds,
                        adminRoomIds = adminRoomIds
                    )
                )
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * RPC: follow_channel(p_room)
     */
    suspend fun followChannel(roomId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val cleanRoom = roomId.trim()
            if (!SupabaseChatService.isUuid(cleanRoom)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid channel room ID"))
            }
            if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                return@withContext Result.failure(IllegalStateException("Please sign in first"))
            }
            try {
                val payload = JSONObject().put("p_room", cleanRoom)
                val (code, body) = execute(
                    buildRequest(
                        pathAndQuery = "/rest/v1/rpc/follow_channel",
                        method = "POST",
                        jsonBody = payload.toString()
                    )
                )
                if (code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(code, body, "Could not follow channel"))
                    )
                }
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * RPC: unfollow_channel(p_room)
     */
    suspend fun unfollowChannel(roomId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val cleanRoom = roomId.trim()
            if (!SupabaseChatService.isUuid(cleanRoom)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid channel room ID"))
            }
            if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                return@withContext Result.failure(IllegalStateException("Please sign in first"))
            }
            try {
                val payload = JSONObject().put("p_room", cleanRoom)
                val (code, body) = execute(
                    buildRequest(
                        pathAndQuery = "/rest/v1/rpc/unfollow_channel",
                        method = "POST",
                        jsonBody = payload.toString()
                    )
                )
                if (code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(code, body, "Could not unfollow channel"))
                    )
                }
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Loads channels the current user follows/manages using chat_members (including chat_members.is_admin)
     * and chat_rooms (is_channel = true). Never loads follower lists.
     */
    suspend fun fetchMyChannels(currentUserId: String): Result<List<ChannelDto>> =
        withContext(Dispatchers.IO) {
            if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                return@withContext Result.failure(Exception("Not signed in"))
            }
            try {
                val selfIds = collectSelfUserIds(currentUserId)
                val selfUuid = selfIds.firstOrNull { SupabaseChatService.isUuid(it) } ?: currentUserId
                val myRoomIds = linkedSetOf<String>()
                val adminRoomIds = mutableSetOf<String>()

                var memberLookupOk = false
                if (selfUuid.isNotBlank()) {
                    val encSelf = encodeQueryValue(selfUuid)
                    for (col in listOf("user_id", "member_id")) {
                        val (code, body) = execute(
                            buildRequest("/rest/v1/chat_members?$col=eq.$encSelf&select=*")
                        )
                        if (code in 200..299) {
                            memberLookupOk = true
                            val arr = JSONArray(body.ifBlank { "[]" })
                            for (i in 0 until arr.length()) {
                                val obj = arr.optJSONObject(i) ?: continue
                                val rid = obj.optString("room_id").trim()
                                    .takeIf { it.isNotBlank() && it != "null" } ?: continue
                                myRoomIds.add(rid)
                                if (obj.optBoolean("is_admin", false)) {
                                    adminRoomIds.add(rid)
                                }
                            }
                            break
                        }
                        if (!(code == 400 && body.contains("column", ignoreCase = true))) {
                            break
                        }
                    }
                }
                if (!memberLookupOk) {
                    val (code, body) = execute(buildRequest("/rest/v1/chat_members?select=*"))
                    if (code in 200..299) {
                        memberLookupOk = true
                        val arr = JSONArray(body.ifBlank { "[]" })
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val uid = obj.optString("user_id")
                                .ifBlank { obj.optString("member_id") }
                                .trim().lowercase()
                            if (uid.isNotBlank() && selfIds.isNotEmpty() && !selfIds.contains(uid)) continue
                            val rid = obj.optString("room_id").trim()
                                .takeIf { it.isNotBlank() && it != "null" } ?: continue
                            myRoomIds.add(rid)
                            if (obj.optBoolean("is_admin", false)) {
                                adminRoomIds.add(rid)
                            }
                        }
                    }
                }

                if (myRoomIds.isEmpty()) {
                    return@withContext Result.success(emptyList())
                }

                val inList = myRoomIds.joinToString(",") { encodeQueryValue(it) }
                val (rCode, rBody) = execute(
                    buildRequest("/rest/v1/chat_rooms?id=in.($inList)&is_channel=eq.true&select=*&order=created_at.desc")
                )
                if (rCode !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(rCode, rBody, "Failed to load channels"))
                    )
                }

                val arr = JSONArray(rBody.ifBlank { "[]" })
                val list = mutableListOf<ChannelDto>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseChannelRow(
                        obj = obj,
                        followedRoomIds = myRoomIds,
                        adminRoomIds = adminRoomIds,
                        requireChannelFlag = true
                    )?.let(list::add)
                }
                Result.success(list)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
}
