package com.example.data.remote

import com.example.BuildConfig
import com.example.util.SyncCursorStore
import com.example.util.SyncProfiler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.util.concurrent.TimeUnit

data class ChatProfileDto(
    val id: String,
    val username: String?,
    val displayName: String,
    val avatarUrl: String? = null
)

data class ExactSearchUserDto(
    val id: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String? = null
)

data class ChatRoomSummaryDto(
    val roomId: String,
    val name: String,
    val otherUserId: String?,
    val otherUsername: String?,
    val otherAvatarUrl: String? = null,
    val otherAvatarLoaded: Boolean = false,
    val isGroup: Boolean,
    val isChannel: Boolean = false,
    val lastMessageId: String,
    val lastMessageBody: String,
    val lastMessageSenderId: String?,
    val lastMessageCreatedAtMillis: Long,
    val lastMessageStatus: String,
    val visibleMessageCount: Int,
    val unreadCount: Int,
    val myLastReadAtMillis: Long? = null,
    val otherPeerDeleted: Boolean = false
)

data class VisibleRoomsSyncResult(
    val rooms: List<ChatRoomSummaryDto>,
    val messagesByRoom: Map<String, List<ChatMessageRowDto>>,
    val peerLastReadByRoom: Map<String, Long> = emptyMap(),
    val selfLastReadByRoom: Map<String, Long> = emptyMap(),
    val isIncremental: Boolean = false,
    val hiddenIds: Set<String> = emptySet(),
    val latestCursorMillis: Long = 0L,
    val hasMoreOlderByRoom: Map<String, Boolean> = emptyMap(),
    val exactUnreadCountsByRoom: Map<String, Int> = emptyMap(),
    val memberIdsByRoom: Map<String, List<String>> = emptyMap(),
    val profilesById: Map<String, ChatProfileDto> = emptyMap()
)

data class ChatMessageRowDto(
    val id: String,
    val roomId: String,
    val senderId: String,
    val body: String,
    val replyTo: String?,
    val createdAtMillis: Long,
    val editedAtMillis: Long?,
    val isEdited: Boolean,
    val isDeleted: Boolean,
    val deliveryStatus: String, // SENT, DELIVERED, READ
    val messageType: String = "TEXT",
    val audioPath: String? = null,
    val voiceDurationSec: Int = 0,
    val waveformCsv: String = "",
    val mediaPath: String? = null,
    val mediaMime: String? = null,
    val mediaName: String? = null,
    val mediaSizeBytes: Long = 0L
)

/**
 * Direct client for the user's existing Supabase chat tables and RPCs.
 * Does NOT create or modify any tables or RLS rules.
 *
 * Exact contracts honored:
 *  - RPC set_username(p_username)
 *  - RPC search_user(p_username)
 *  - RPC start_chat_by_username(p_username)
 *  - INSERT chat_messages: ONLY { room_id, body, reply_to }
 *  - INSERT chat_hidden: ONLY { message_id }
 *  - RPC delete_for_everyone(p_id)
 *  - RPC edit_message(p_id, p_body)
 *  - RPC clear_chat(p_room)
 *  - RPC mark_chat(p_room, p_read)
 *  - INSERT chat_blocks: ONLY { blocked_id }
 */
object SupabaseChatService {

    const val DEFAULT_ROOM_PAGE_SIZE = 30
    const val FIRST_SYNC_RECENT_LIMIT = 150
    const val INCREMENTAL_CHANGES_LIMIT = 300

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    @Volatile
    private var cachedProfileIdCol: String? = null

    @Volatile
    private var cachedMemberUserCol: String? = null

    @Volatile
    private var cachedChangeFilterMode: String? = null

    @Volatile
    private var appContextRef: android.content.Context? = null

    fun hydrateSchemaHints(context: android.content.Context) {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        if (cachedProfileIdCol == null) {
            cachedProfileIdCol = SyncCursorStore.getProfileIdColumn(appCtx)
        }
        if (cachedMemberUserCol == null) {
            cachedMemberUserCol = SyncCursorStore.getMemberUserColumn(appCtx)
        }
        if (cachedChangeFilterMode == null) {
            cachedChangeFilterMode = SyncCursorStore.getMessageChangeFilterMode(appCtx)
        }
    }

    private fun rememberProfileIdCol(col: String) {
        cachedProfileIdCol = col
        appContextRef?.let { SyncCursorStore.setProfileIdColumn(it, col) }
    }

    private fun rememberMemberUserCol(col: String) {
        cachedMemberUserCol = col
        appContextRef?.let { SyncCursorStore.setMemberUserColumn(it, col) }
    }

    private fun rememberChangeFilterMode(mode: String) {
        cachedChangeFilterMode = mode
        appContextRef?.let { SyncCursorStore.setMessageChangeFilterMode(it, mode) }
    }

    private fun profileIdColumnOrder(): List<String> = when (cachedProfileIdCol) {
        "user_id" -> listOf("user_id", "id")
        "id" -> listOf("id", "user_id")
        else -> listOf("user_id", "id")
    }

    private fun memberUserColumnOrder(): List<String> = when (cachedMemberUserCol) {
        "member_id" -> listOf("member_id", "user_id")
        else -> listOf("user_id", "member_id")
    }

    internal fun buildMessagesChangedPath(
        roomId: String?,
        sinceIso: String,
        filterMode: String = "full",
        limit: Int = INCREMENTAL_CHANGES_LIMIT
    ): String {
        val encSince = encodeQueryValue(sinceIso)
        val roomFilter = if (!roomId.isNullOrBlank()) "room_id=eq.${encodeQueryValue(roomId)}&" else ""
        val orFilter = when (filterMode) {
            "full" -> "or=(created_at.gt.$encSince,edited_at.gt.$encSince,updated_at.gt.$encSince,deleted_at.gt.$encSince)"
            "updated" -> "or=(created_at.gt.$encSince,updated_at.gt.$encSince,deleted_at.gt.$encSince)"
            "edited" -> "or=(created_at.gt.$encSince,edited_at.gt.$encSince,deleted_at.gt.$encSince)"
            else -> "created_at=gt.$encSince"
        }
        return "/rest/v1/chat_messages?${roomFilter}${orFilter}&order=created_at.desc&limit=${limit.coerceIn(1, 500)}&select=*"
    }

    internal fun buildOlderMessagesPath(
        roomId: String,
        beforeIso: String,
        limit: Int = DEFAULT_ROOM_PAGE_SIZE
    ): String {
        val encRoom = encodeQueryValue(roomId)
        val encBefore = encodeQueryValue(beforeIso)
        return "/rest/v1/chat_messages?room_id=eq.$encRoom&created_at=lt.$encBefore&order=created_at.desc&limit=${limit.coerceIn(1, 200)}&select=*"
    }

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

    private fun buildRequest(
        pathAndQuery: String,
        method: String = "GET",
        jsonBody: String? = null,
        preferHeader: String? = null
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

        if (!preferHeader.isNullOrBlank()) {
            builder.header("Prefer", preferHeader)
        }

        val body = jsonBody?.toRequestBody(jsonMediaType)
        when (method.uppercase()) {
            "POST" -> builder.post(body ?: "{}".toRequestBody(jsonMediaType))
            "DELETE" -> builder.delete(body)
            "PATCH" -> builder.patch(body ?: "{}".toRequestBody(jsonMediaType))
            else -> builder.get()
        }
        return builder.build()
    }

    private fun execute(request: Request): Pair<Int, String> {
        httpClient.newCall(request).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            return resp.code to bodyStr
        }
    }

    private fun extractError(code: Int, body: String, fallback: String): String {
        if (code == 401 && SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return "Please sign in with your account first."
        }
        return SupabaseClientManager.parseSupabaseErrorMessage(body, "$fallback (HTTP $code)")
    }

    private fun encodeQueryValue(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    private val UUID_REGEX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    fun isUuid(value: String?): Boolean =
        !value.isNullOrBlank() && UUID_REGEX.matches(value.trim())

    /**
     * Returns the signed-in user's UUID from [currentUserId] or the active Supabase JWT `sub` claim.
     * Never returns a username or placeholder like "user_me".
     */
    fun resolveSelfUuid(currentUserId: String?): String? {
        if (isUuid(currentUserId)) return currentUserId!!.trim()
        val jwtSub = SupabaseClientManager.currentAccessToken
            ?.let { com.example.util.GoogleAuthManager.extractClaimsFromJwt(it)?.userId }
            ?.trim()
        return jwtSub?.takeIf { isUuid(it) }
    }

    private fun extractProfileUuid(obj: JSONObject): String? {
        val candidateUserId = obj.optString("user_id").trim()
        if (isUuid(candidateUserId)) return candidateUserId
        val candidateId = obj.optString("id").trim()
        if (isUuid(candidateId)) return candidateId
        return null
    }

    // --- 1. Username ---

    /**
     * Checks the current user's row in chat_profiles to see if username is already set.
     */
    suspend fun fetchMyProfile(userId: String): Result<ChatProfileDto?> = withContext(Dispatchers.IO) {
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Not signed in"))
        }
        try {
            val encodedId = encodeQueryValue(userId)
            var code = 0
            var body = ""
            for (col in profileIdColumnOrder()) {
                val resp = execute(buildRequest("/rest/v1/chat_profiles?$col=eq.$encodedId&select=*&limit=1"))
                code = resp.first
                body = resp.second
                if (code in 200..299) {
                    rememberProfileIdCol(col)
                    break
                }
                if (!(code == 400 && body.contains("column", ignoreCase = true))) {
                    break
                }
            }
            if (code !in 200..299) {
                return@withContext Result.failure(Exception(extractError(code, body, "Failed to load profile")))
            }
            val arr = JSONArray(body.ifBlank { "[]" })
            if (arr.length() == 0) return@withContext Result.success(null)
            val obj = arr.getJSONObject(0)
            val id = extractProfileUuid(obj)
                ?: obj.optString("user_id").ifBlank { obj.optString("id", userId) }.trim()
            val username = obj.optString("username").takeIf { it.isNotBlank() && it != "null" }
            val displayName = obj.optString("display_name")
                .ifBlank { obj.optString("full_name") }
                .ifBlank { username.orEmpty() }
            val avatarUrl = parseAvatarUrl(obj)
            Result.success(ChatProfileDto(id = id, username = username, displayName = displayName, avatarUrl = avatarUrl))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Resolves a user's UUID from public.chat_profiles.user_id (falling back to id) by username.
     * Never returns a username string.
     */
    suspend fun resolveProfileUserIdByUsername(username: String): Result<String?> =
        withContext(Dispatchers.IO) {
            val clean = username.trim().removePrefix("@")
            if (clean.isBlank()) return@withContext Result.success(null)
            if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                return@withContext Result.failure(Exception("Not signed in"))
            }
            try {
                val encoded = encodeQueryValue(clean)
                var (code, body) = execute(
                    buildRequest("/rest/v1/chat_profiles?username=eq.$encoded&select=*&limit=1")
                )
                var arr = if (code in 200..299) JSONArray(body.ifBlank { "[]" }) else JSONArray()
                if (arr.length() == 0) {
                    val alt = execute(
                        buildRequest("/rest/v1/chat_profiles?username=ilike.$encoded&select=*&limit=1")
                    )
                    code = alt.first
                    body = alt.second
                    if (code in 200..299) {
                        arr = JSONArray(body.ifBlank { "[]" })
                    }
                }
                if (code !in 200..299) {
                    return@withContext Result.failure(Exception(extractError(code, body, "Failed to look up user ID")))
                }
                if (arr.length() == 0) return@withContext Result.success(null)
                val obj = arr.optJSONObject(0) ?: return@withContext Result.success(null)
                Result.success(extractProfileUuid(obj))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Returns the other participant's user_id UUID from chat_members for an open direct room.
     */
    suspend fun fetchRoomPeerUserId(roomId: String, currentUserId: String): Result<String?> =
        withContext(Dispatchers.IO) {
            val cleanRoom = roomId.trim()
            if (!isUuid(cleanRoom)) return@withContext Result.success(null)
            if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                return@withContext Result.failure(Exception("Not signed in"))
            }
            try {
                val selfIds = collectSelfUserIds(currentUserId)
                val encodedRoom = encodeQueryValue(cleanRoom)
                var (code, body) = execute(
                    buildRequest("/rest/v1/chat_members?room_id=eq.$encodedRoom&select=user_id,member_id")
                )
                if (code == 400 && body.contains("column", ignoreCase = true)) {
                    val alt = execute(buildRequest("/rest/v1/chat_members?room_id=eq.$encodedRoom&select=*"))
                    code = alt.first
                    body = alt.second
                }
                if (code !in 200..299) {
                    return@withContext Result.failure(Exception(extractError(code, body, "Failed to load room members")))
                }
                val arr = JSONArray(body.ifBlank { "[]" })
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val candidate = obj.optString("user_id")
                        .ifBlank { obj.optString("member_id") }
                        .trim()
                    if (isUuid(candidate) && !selfIds.contains(candidate.lowercase())) {
                        return@withContext Result.success(candidate)
                    }
                }
                Result.success(null)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Fetches peer profiles (including avatar_url, which may be null when removed) from public.chat_profiles.
     */
    suspend fun fetchProfilesByIds(userIds: Set<String>): Result<Map<String, ChatProfileDto>> =
        withContext(Dispatchers.IO) {
            val cleaned = userIds.map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }
            if (cleaned.isEmpty()) return@withContext Result.success(emptyMap())
            if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                return@withContext Result.failure(Exception("Not signed in"))
            }
            try {
                val resultMap = mutableMapOf<String, ChatProfileDto>()
                var lastError: String? = null
                cleaned.chunked(50).forEach { chunk ->
                    val inList = chunk.joinToString(",") { encodeQueryValue(it) }
                    var code = 0
                    var body = ""
                    for (col in profileIdColumnOrder()) {
                        val resp = execute(buildRequest("/rest/v1/chat_profiles?$col=in.($inList)&select=*"))
                        code = resp.first
                        body = resp.second
                        if (code in 200..299) {
                            rememberProfileIdCol(col)
                            break
                        }
                        if (!(code == 400 && body.contains("column", ignoreCase = true))) {
                            break
                        }
                    }
                    if (code !in 200..299) {
                        lastError = extractError(code, body, "Failed to load chat profiles")
                        return@forEach
                    }
                    val arr = JSONArray(body.ifBlank { "[]" })
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val pid = extractProfileUuid(obj)
                            ?: obj.optString("user_id").ifBlank { obj.optString("id") }.trim()
                        if (pid.isBlank()) continue
                        val uname = obj.optString("username").takeIf { it.isNotBlank() && it != "null" }
                        val dName = obj.optString("display_name")
                            .ifBlank { obj.optString("full_name") }
                            .ifBlank { uname.orEmpty() }
                        resultMap[pid] = ChatProfileDto(
                            id = pid,
                            username = uname,
                            displayName = dName,
                            avatarUrl = parseAvatarUrl(obj)
                        )
                    }
                }
                if (resultMap.isEmpty() && lastError != null) {
                    Result.failure(Exception(lastError))
                } else {
                    Result.success(resultMap)
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Fetches selectable users from public.chat_profiles using their user_id UUID.
     */
    suspend fun fetchAllChatProfiles(
        excludeSelfIds: Set<String> = emptySet(),
        limit: Int = 200
    ): Result<List<ChatProfileDto>> = withContext(Dispatchers.IO) {
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Not signed in"))
        }
        try {
            val safeLimit = limit.coerceIn(1, 500)
            val (code, body) = execute(buildRequest("/rest/v1/chat_profiles?select=*&limit=$safeLimit"))
            if (code !in 200..299) {
                return@withContext Result.failure(Exception(extractError(code, body, "Failed to load profiles")))
            }
            val normalizedExclude = excludeSelfIds
                .map { it.trim().lowercase() }
                .filter { it.isNotBlank() }
                .toSet()
            val arr = JSONArray(body.ifBlank { "[]" })
            val profiles = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val uid = extractProfileUuid(obj)
                        ?: obj.optString("user_id").ifBlank { obj.optString("id") }.trim()
                    if (!isUuid(uid)) continue
                    if (normalizedExclude.contains(uid.lowercase())) continue
                    val uname = obj.optString("username").takeIf { it.isNotBlank() && it != "null" }
                    val dName = obj.optString("display_name")
                        .ifBlank { obj.optString("full_name") }
                        .ifBlank { uname ?: "User" }
                    add(
                        ChatProfileDto(
                            id = uid,
                            username = uname,
                            displayName = dName,
                            avatarUrl = parseAvatarUrl(obj)
                        )
                    )
                }
            }.distinctBy { it.id.lowercase() }
                .sortedBy { it.displayName.lowercase() }
            Result.success(profiles)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseAvatarUrl(obj: JSONObject): String? {
        if (!obj.has("avatar_url") || obj.isNull("avatar_url")) return null
        val raw = obj.optString("avatar_url").trim()
        return raw.takeIf {
            it.isNotBlank() &&
                !it.equals("null", ignoreCase = true) &&
                (it.startsWith("http://") || it.startsWith("https://"))
        }
    }

    /**
     * Calls RPC set_username(p_username).
     */
    suspend fun setUsername(username: String): Result<String> = withContext(Dispatchers.IO) {
        val clean = username.trim().removePrefix("@").lowercase()
        if (clean.isBlank()) {
            return@withContext Result.failure(Exception("Please enter a username"))
        }
        try {
            val payload = JSONObject().put("p_username", clean).toString()
            val (code, body) = execute(buildRequest("/rest/v1/rpc/set_username", method = "POST", jsonBody = payload))
            if (code in 200..299) {
                Result.success(clean)
            } else {
                Result.failure(Exception(extractError(code, body, "Could not set username")))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // --- 2. Strict exact username search & start chat ---

    /**
     * Calls RPC search_user(p_username) ONLY when user taps Search with a full username.
     * Never lists or suggests users.
     */
    suspend fun searchUserExact(username: String): Result<ExactSearchUserDto?> = withContext(Dispatchers.IO) {
        val clean = username.trim().removePrefix("@")
        if (clean.isBlank()) {
            return@withContext Result.success(null)
        }
        try {
            val payload = JSONObject().put("p_username", clean).toString()
            val (code, body) = execute(buildRequest("/rest/v1/rpc/search_user", method = "POST", jsonBody = payload))
            if (code !in 200..299) {
                return@withContext Result.failure(Exception(extractError(code, body, "User search failed")))
            }
            val trimmed = body.trim()
            if (trimmed.isBlank() || trimmed == "null" || trimmed == "[]") {
                return@withContext Result.success(null)
            }
            val obj: JSONObject? = when {
                trimmed.startsWith("[") -> {
                    val arr = JSONArray(trimmed)
                    if (arr.length() > 0) arr.optJSONObject(0) else null
                }
                trimmed.startsWith("{") -> JSONObject(trimmed)
                else -> null
            }
            if (obj == null) return@withContext Result.success(null)
            val rawId = obj.optString("user_id").ifBlank { obj.optString("id") }.trim()
            val foundUsername = obj.optString("username").ifBlank { clean }
            if (rawId.isBlank() && foundUsername.isBlank()) return@withContext Result.success(null)
            val resolvedUuid = if (isUuid(rawId)) {
                rawId
            } else {
                resolveProfileUserIdByUsername(foundUsername).getOrNull().orEmpty()
            }
            val displayName = obj.optString("display_name")
                .ifBlank { obj.optString("full_name") }
                .ifBlank { foundUsername }
            val avatarUrl = parseAvatarUrl(obj)
            Result.success(
                ExactSearchUserDto(
                    id = resolvedUuid,
                    username = foundUsername,
                    displayName = displayName,
                    avatarUrl = avatarUrl
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Calls RPC start_chat_by_username(p_username) and returns the created/existing room ID.
     */
    suspend fun startChatByUsername(username: String): Result<String> = withContext(Dispatchers.IO) {
        val clean = username.trim().removePrefix("@")
        if (clean.isBlank()) {
            return@withContext Result.failure(Exception("Username is required"))
        }
        try {
            val payload = JSONObject().put("p_username", clean).toString()
            val (code, body) = execute(buildRequest("/rest/v1/rpc/start_chat_by_username", method = "POST", jsonBody = payload))
            if (code !in 200..299) {
                return@withContext Result.failure(Exception(extractError(code, body, "Could not start chat")))
            }
            val roomId = parseRoomIdResponse(body)
            if (roomId.isNullOrBlank()) {
                Result.failure(Exception("Chat room was created, but no room ID was returned by the database."))
            } else {
                Result.success(roomId)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Calls RPC create_group_chat(p_name, p_member_ids) using member user_id UUIDs from chat_profiles
     * and returns the created group room UUID.
     */
    suspend fun createGroupChat(
        name: String,
        memberIds: List<String>
    ): Result<String> = withContext(Dispatchers.IO) {
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to create a group"))
        }
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            return@withContext Result.failure(Exception("Group name is required"))
        }
        val validMembers = memberIds
            .map { it.trim() }
            .filter { isUuid(it) }
            .distinctBy { it.lowercase() }
        if (validMembers.isEmpty()) {
            return@withContext Result.failure(Exception("Please select at least one member with a valid profile"))
        }
        try {
            val idsArray = JSONArray().apply { validMembers.forEach { put(it) } }
            val payload = JSONObject()
                .put("p_name", cleanName)
                .put("p_member_ids", idsArray)
                .toString()
            val (code, body) = execute(
                buildRequest("/rest/v1/rpc/create_group_chat", method = "POST", jsonBody = payload)
            )
            if (code !in 200..299) {
                return@withContext Result.failure(Exception(extractError(code, body, "Could not create group")))
            }
            val roomId = parseRoomIdResponse(body)
            if (roomId.isNullOrBlank() || !isUuid(roomId)) {
                Result.failure(Exception("Group was created, but no valid room UUID was returned by create_group_chat."))
            } else {
                Result.success(roomId)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseRoomIdResponse(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank() || trimmed == "null") return null
        if (trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            return trimmed.removeSurrounding("\"").takeIf { it.isNotBlank() }
        }
        if (trimmed.startsWith("{")) {
            val obj = JSONObject(trimmed)
            return obj.optString("room_id")
                .ifBlank { obj.optString("id") }
                .ifBlank { obj.optString("start_chat_by_username") }
                .ifBlank { obj.optString("create_group_chat") }
                .takeIf { it.isNotBlank() && it != "null" }
        }
        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            if (arr.length() == 0) return null
            val first = arr.get(0)
            return when (first) {
                is String -> first.takeIf { it.isNotBlank() }
                is JSONObject -> first.optString("room_id")
                    .ifBlank { first.optString("id") }
                    .ifBlank { first.optString("create_group_chat") }
                    .takeIf { it.isNotBlank() && it != "null" }
                else -> first.toString().takeIf { it.isNotBlank() }
            }
        }
        return trimmed.takeIf { it.isNotBlank() }
    }

    // --- 3. Send Message (ONLY room_id, body, reply_to) ---

    suspend fun sendMessage(
        roomId: String,
        messageBody: String,
        replyTo: String? = null
    ): Result<ChatMessageRowDto?> = withContext(Dispatchers.IO) {
        val cleanBody = messageBody.trim()
        if (cleanBody.isBlank()) {
            return@withContext Result.failure(Exception("Message cannot be empty"))
        }
        try {
            // Strictly insert ONLY room_id, body, and reply_to into chat_messages
            val payload = JSONObject().apply {
                put("room_id", roomId)
                put("body", cleanBody)
                if (replyTo.isNullOrBlank()) {
                    put("reply_to", JSONObject.NULL)
                } else {
                    put("reply_to", replyTo)
                }
            }.toString()

            val (code, body) = execute(
                buildRequest(
                    pathAndQuery = "/rest/v1/chat_messages",
                    method = "POST",
                    jsonBody = payload,
                    preferHeader = "return=representation"
                )
            )
            if (code !in 200..299) {
                return@withContext Result.failure(Exception(extractError(code, body, "Failed to send message")))
            }
            val parsed = parseMessagesArray(body, emptySet()).firstOrNull()
            Result.success(parsed)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun sendVoiceMessage(
        roomId: String,
        audioPath: String,
        durationSec: Int,
        waveformCsv: String = "",
        replyTo: String? = null
    ): Result<ChatMessageRowDto?> = withContext(Dispatchers.IO) {
        val cleanRoom = roomId.trim()
        if (!isUuid(cleanRoom)) {
            return@withContext Result.failure(Exception("Cannot send voice note: invalid chat room ID."))
        }
        val cleanPath = audioPath.trim()
        if (cleanPath.isBlank()) {
            return@withContext Result.failure(Exception("Voice note file path cannot be empty"))
        }
        try {
            val payload = JSONObject().apply {
                put("room_id", cleanRoom)
                put("body", "Voice message")
                put("message_type", "VOICE")
                put("audio_path", cleanPath)
                put("voice_duration_sec", durationSec.coerceAtLeast(1))
                if (waveformCsv.isNotBlank()) {
                    put("waveform_csv", waveformCsv)
                }
                if (replyTo.isNullOrBlank() || !isUuid(replyTo)) {
                    put("reply_to", JSONObject.NULL)
                } else {
                    put("reply_to", replyTo.trim())
                }
            }.toString()

            val (code, body) = execute(
                buildRequest(
                    pathAndQuery = "/rest/v1/chat_messages",
                    method = "POST",
                    jsonBody = payload,
                    preferHeader = "return=representation"
                )
            )
            if (code !in 200..299) {
                return@withContext Result.failure(Exception(extractError(code, body, "Failed to send voice note")))
            }
            val parsed = parseMessagesArray(body, emptySet()).firstOrNull()
            Result.success(parsed)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun sendMediaMessage(
        roomId: String,
        messageType: String,
        messageBody: String,
        mediaPath: String,
        mediaMime: String? = null,
        mediaName: String? = null,
        mediaSizeBytes: Long = 0L,
        replyTo: String? = null
    ): Result<ChatMessageRowDto?> = withContext(Dispatchers.IO) {
        val cleanRoom = roomId.trim()
        if (!isUuid(cleanRoom)) {
            return@withContext Result.failure(Exception("Cannot send attachment: invalid chat room ID."))
        }
        val cleanType = messageType.trim().uppercase()
        if (cleanType != "IMAGE" && cleanType != "FILE") {
            return@withContext Result.failure(Exception("Unsupported attachment type: $messageType"))
        }
        val cleanPath = mediaPath.trim()
        if (cleanPath.isBlank()) {
            return@withContext Result.failure(Exception("Attachment storage path cannot be empty."))
        }
        val fallbackBody = if (cleanType == "IMAGE") "Photo" else (mediaName?.ifBlank { "File" } ?: "File")
        val cleanBody = messageBody.trim().ifBlank { fallbackBody }
        try {
            val payload = JSONObject().apply {
                put("room_id", cleanRoom)
                put("body", cleanBody)
                put("message_type", cleanType)
                put("attachment_path", cleanPath)
                if (!mediaMime.isNullOrBlank()) {
                    put("media_mime", mediaMime.trim())
                }
                if (!mediaName.isNullOrBlank()) {
                    put("media_name", mediaName.trim())
                }
                if (mediaSizeBytes > 0L) {
                    put("media_size", mediaSizeBytes)
                }
                if (replyTo.isNullOrBlank() || !isUuid(replyTo)) {
                    put("reply_to", JSONObject.NULL)
                } else {
                    put("reply_to", replyTo.trim())
                }
            }.toString()

            val (code, body) = execute(
                buildRequest(
                    pathAndQuery = "/rest/v1/chat_messages",
                    method = "POST",
                    jsonBody = payload,
                    preferHeader = "return=representation"
                )
            )
            if (code !in 200..299) {
                return@withContext Result.failure(Exception(extractError(code, body, "Failed to send attachment")))
            }
            val parsed = parseMessagesArray(body, emptySet()).firstOrNull()
            Result.success(parsed)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // --- 4. Delete for me, Delete for everyone, Edit, Clear chat ---

    /**
     * Delete for me: inserts ONLY { message_id } into chat_hidden.
     */
    suspend fun deleteForMe(messageId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().put("message_id", messageId).toString()
            val (code, body) = execute(
                buildRequest(
                    pathAndQuery = "/rest/v1/chat_hidden",
                    method = "POST",
                    jsonBody = payload,
                    preferHeader = "return=minimal"
                )
            )
            if (code in 200..299 || code == 409) {
                Result.success(Unit)
            } else {
                Result.failure(Exception(extractError(code, body, "Could not hide message")))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Delete for everyone: RPC delete_for_everyone(p_id).
     */
    suspend fun deleteForEveryone(messageId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().put("p_id", messageId).toString()
            val (code, body) = execute(buildRequest("/rest/v1/rpc/delete_for_everyone", method = "POST", jsonBody = payload))
            if (code in 200..299) {
                Result.success(Unit)
            } else {
                Result.failure(Exception(extractError(code, body, "Could not delete message for everyone")))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Edit message: RPC edit_message(p_id, p_body).
     */
    suspend fun editMessage(messageId: String, newBody: String): Result<Unit> = withContext(Dispatchers.IO) {
        val clean = newBody.trim()
        if (clean.isBlank()) {
            return@withContext Result.failure(Exception("Edited message cannot be empty"))
        }
        try {
            val payload = JSONObject()
                .put("p_id", messageId)
                .put("p_body", clean)
                .toString()
            val (code, body) = execute(buildRequest("/rest/v1/rpc/edit_message", method = "POST", jsonBody = payload))
            if (code in 200..299) {
                Result.success(Unit)
            } else {
                Result.failure(Exception(extractError(code, body, "Could not edit message")))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Clear or delete chat: RPC clear_chat(p_room).
     */
    suspend fun clearChat(roomId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().put("p_room", roomId).toString()
            val (code, body) = execute(buildRequest("/rest/v1/rpc/clear_chat", method = "POST", jsonBody = payload))
            if (code in 200..299) {
                Result.success(Unit)
            } else {
                Result.failure(Exception(extractError(code, body, "Could not clear chat")))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // --- 5. Ticks & Block ---

    /**
     * Marks a chat as read for the signed-in user via the SECURITY DEFINER RPC
     * public.mark_chat_read(p_room uuid), updating chat_members.last_read_at.
     * Returns the confirmed server timestamp in epoch millis when available.
     */
    suspend fun markChatRead(roomId: String): Result<Long?> = withContext(Dispatchers.IO) {
        val cleanRoom = roomId.trim()
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to mark chats as read."))
        }
        if (!isUuid(cleanRoom)) {
            return@withContext Result.failure(Exception("Cannot mark chat as read: invalid room ID."))
        }
        try {
            val payload = JSONObject()
                .put("p_room", cleanRoom)
                .toString()
            val (code, body) = execute(buildRequest("/rest/v1/rpc/mark_chat_read", method = "POST", jsonBody = payload))
            if (code in 200..299) {
                Result.success(parseMarkChatReadTimestamp(body))
            } else {
                Result.failure(Exception(extractError(code, body, "Could not mark chat as read")))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseMarkChatReadTimestamp(rawBody: String): Long? {
        val trimmed = rawBody.trim()
        if (trimmed.isBlank() || trimmed == "null") return null
        val candidate = when {
            trimmed.startsWith("\"") && trimmed.endsWith("\"") && trimmed.length >= 2 ->
                trimmed.substring(1, trimmed.length - 1)
            trimmed.startsWith("{") -> {
                val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
                parseMemberReadTimestampMillis(obj)?.let { return it }
                obj.optString("mark_chat_read").takeIf { it.isNotBlank() && it != "null" }
            }
            trimmed.startsWith("[") -> {
                val arr = runCatching { JSONArray(trimmed) }.getOrNull() ?: return null
                val firstObj = arr.optJSONObject(0)
                if (firstObj != null) return parseMemberReadTimestampMillis(firstObj)
                arr.optString(0).takeIf { it.isNotBlank() && it != "null" }
            }
            else -> trimmed
        } ?: return null
        return parseTimestampMillisOrNull(candidate)
    }

    private fun parseTimestampMillisOrNull(raw: String?): Long? {
        if (raw.isNullOrBlank() || raw == "null") return null
        raw.toLongOrNull()?.let { num ->
            return if (num < 10_000_000_000L) num * 1000L else num
        }
        return try {
            Instant.parse(raw).toEpochMilli()
        } catch (_: Exception) {
            try {
                val normalized = raw.replace(" ", "T").let {
                    if (it.endsWith("+00")) "${it}:00" else it
                }
                java.time.OffsetDateTime.parse(normalized).toInstant().toEpochMilli()
            } catch (_: Exception) {
                null
            }
        }
    }

    /**
     * Counts only other people's non-deleted visible messages strictly newer than
     * the signed-in user's last_read_at timestamp. If last_read_at is null (never read),
     * every visible non-deleted message from other people counts as unread.
     */
    fun computeUnreadCount(
        messages: List<ChatMessageRowDto>,
        selfIds: Set<String>,
        myLastReadAtMillis: Long?
    ): Int {
        val normalizedSelf = selfIds
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
            .toSet()
        val readCutoff = myLastReadAtMillis ?: Long.MIN_VALUE
        return messages.count { msg ->
            val hasVisibleContent = msg.isDeleted ||
                msg.body.isNotBlank() ||
                msg.messageType == "VOICE" ||
                msg.messageType == "IMAGE" ||
                msg.messageType == "FILE" ||
                !msg.mediaPath.isNullOrBlank()
            val isOtherSender = msg.senderId.isNotBlank() && !normalizedSelf.contains(msg.senderId.trim().lowercase())
            hasVisibleContent && !msg.isDeleted && isOtherSender && msg.createdAtMillis > readCutoff
        }
    }

    /**
     * Ticks: RPC mark_chat(p_room, p_read).
     */
    suspend fun markChat(roomId: String, read: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject()
                .put("p_room", roomId)
                .put("p_read", read)
                .toString()
            val (code, body) = execute(buildRequest("/rest/v1/rpc/mark_chat", method = "POST", jsonBody = payload))
            if (code in 200..299) {
                Result.success(Unit)
            } else {
                Result.failure(Exception(extractError(code, body, "Could not update chat ticks")))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Block user: inserts ONLY { blocked_id } into chat_blocks.
     */
    suspend fun blockUser(blockedId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanId = blockedId.trim()
        if (!isUuid(cleanId)) {
            return@withContext Result.failure(Exception("Cannot block user: valid user ID is unavailable."))
        }
        try {
            val payload = JSONObject().put("blocked_id", cleanId).toString()
            val (code, body) = execute(
                buildRequest(
                    pathAndQuery = "/rest/v1/chat_blocks",
                    method = "POST",
                    jsonBody = payload,
                    preferHeader = "return=minimal"
                )
            )
            if (code in 200..299 || code == 409) {
                Result.success(Unit)
            } else {
                Result.failure(Exception(extractError(code, body, "Could not block user")))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun unblockUser(blockedId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanId = blockedId.trim()
        if (!isUuid(cleanId)) {
            return@withContext Result.failure(Exception("Cannot unblock user: valid user ID is unavailable."))
        }
        try {
            val encoded = encodeQueryValue(cleanId)
            val (code, body) = execute(buildRequest("/rest/v1/chat_blocks?blocked_id=eq.$encoded", method = "DELETE"))
            if (code in 200..299) {
                Result.success(Unit)
            } else {
                Result.failure(Exception(extractError(code, body, "Could not unblock user")))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchBlockedUserIds(): Result<Set<String>> = withContext(Dispatchers.IO) {
        try {
            val (code, body) = execute(buildRequest("/rest/v1/chat_blocks?select=blocked_id"))
            if (code !in 200..299) {
                return@withContext Result.failure(Exception(extractError(code, body, "Failed to load blocked users")))
            }
            val arr = JSONArray(body.ifBlank { "[]" })
            val set = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val id = arr.optJSONObject(i)?.optString("blocked_id")
                if (!id.isNullOrBlank()) set.add(id)
            }
            Result.success(set)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchHiddenMessageIds(): Result<Set<String>> = withContext(Dispatchers.IO) {
        try {
            val (code, body) = execute(buildRequest("/rest/v1/chat_hidden?select=message_id"))
            if (code !in 200..299) {
                return@withContext Result.failure(Exception(extractError(code, body, "Failed to load hidden messages")))
            }
            val arr = JSONArray(body.ifBlank { "[]" })
            val set = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val id = arr.optJSONObject(i)?.optString("message_id")
                if (!id.isNullOrBlank()) set.add(id)
            }
            Result.success(set)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // --- 6. Fetch messages & rooms (hiding chats with no visible messages) ---

    suspend fun fetchChangedMessages(
        roomId: String? = null,
        sinceIso: String,
        hiddenIds: Set<String> = emptySet(),
        limit: Int = INCREMENTAL_CHANGES_LIMIT
    ): Result<List<ChatMessageRowDto>> = withContext(Dispatchers.IO) {
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Not signed in"))
        }
        val modes = buildList {
            val cached = cachedChangeFilterMode
            if (cached != null) add(cached)
            listOf("full", "updated", "edited", "created").forEach {
                if (it != cached) add(it)
            }
        }
        try {
            var lastCode = 0
            var lastBody = ""
            for (mode in modes) {
                val path = buildMessagesChangedPath(roomId = roomId, sinceIso = sinceIso, filterMode = mode, limit = limit)
                val (code, body) = execute(buildRequest(path))
                lastCode = code
                lastBody = body
                if (code in 200..299) {
                    rememberChangeFilterMode(mode)
                    return@withContext Result.success(parseMessagesArray(body, hiddenIds).sortedBy { it.createdAtMillis })
                }
                if (!(code == 400 && body.contains("column", ignoreCase = true))) {
                    break
                }
            }
            Result.failure(Exception(extractError(lastCode, lastBody, "Failed to load message changes")))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchOlderRoomMessages(
        roomId: String,
        beforeIso: String,
        limit: Int = DEFAULT_ROOM_PAGE_SIZE,
        hiddenIds: Set<String>? = null
    ): Result<List<ChatMessageRowDto>> = withContext(Dispatchers.IO) {
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Not signed in"))
        }
        try {
            val hidden = hiddenIds ?: fetchHiddenMessageIds().getOrDefault(emptySet())
            val path = buildOlderMessagesPath(roomId = roomId, beforeIso = beforeIso, limit = limit)
            val (code, body) = execute(buildRequest(path))
            if (code !in 200..299) {
                return@withContext Result.failure(Exception(extractError(code, body, "Failed to load older messages")))
            }
            Result.success(parseMessagesArray(body, hidden).sortedBy { it.createdAtMillis })
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchRoomMessages(
        roomId: String,
        hiddenIds: Set<String>? = null,
        limit: Int = DEFAULT_ROOM_PAGE_SIZE,
        sinceIso: String? = null
    ): Result<List<ChatMessageRowDto>> =
        withContext(Dispatchers.IO) {
            try {
                val hidden = hiddenIds ?: fetchHiddenMessageIds().getOrDefault(emptySet())
                if (!sinceIso.isNullOrBlank()) {
                    return@withContext fetchChangedMessages(
                        roomId = roomId,
                        sinceIso = sinceIso,
                        hiddenIds = hidden,
                        limit = INCREMENTAL_CHANGES_LIMIT
                    )
                }
                val encodedRoom = encodeQueryValue(roomId)
                val safeLimit = limit.coerceIn(1, 500)
                val (code, body) = execute(
                    buildRequest("/rest/v1/chat_messages?room_id=eq.$encodedRoom&order=created_at.desc&limit=$safeLimit&select=*")
                )
                if (code !in 200..299) {
                    return@withContext Result.failure(Exception(extractError(code, body, "Failed to load messages")))
                }
                Result.success(parseMessagesArray(body, hidden).sortedBy { it.createdAtMillis })
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Fetches the user's rooms from chat_rooms / chat_members / chat_messages,
     * filters out hidden messages from chat_hidden, and strictly EXCLUDES any room
     * that has zero visible messages.
     */
    suspend fun fetchVisibleRooms(
        currentUserId: String,
        selfLabels: Set<String> = emptySet()
    ): Result<List<ChatRoomSummaryDto>> =
        fetchVisibleRoomsWithMessages(currentUserId, selfLabels).map { it.rooms }

    private data class MyMemberLookup(
        val roomIds: Set<String>,
        val selfLastReadByRoom: Map<String, Long>,
        val succeeded: Boolean = false
    )

    /**
     * Discovers room IDs the current user belongs to via chat_members and captures
     * their own last_read_at timestamps in the same single pass.
     */
    private fun fetchMyMemberRows(selfIds: Set<String>): MyMemberLookup {
        val roomIds = linkedSetOf<String>()
        val selfLastReadByRoom = mutableMapOf<String, Long>()
        var anySucceeded = false

        val primaryIds = selfIds.filter { isUuid(it) }.ifEmpty { selfIds.toList() }
        for (uid in primaryIds) {
            val encodedUid = encodeQueryValue(uid)
            var code = 0
            var body = ""
            for (col in memberUserColumnOrder()) {
                val resp = execute(buildRequest("/rest/v1/chat_members?$col=eq.$encodedUid&select=*"))
                code = resp.first
                body = resp.second
                if (code in 200..299) {
                    rememberMemberUserCol(col)
                    break
                }
                if (!(code == 400 && body.contains("column", ignoreCase = true))) {
                    break
                }
            }
            if (code in 200..299) {
                anySucceeded = true
                runCatching {
                    val arr = JSONArray(body.ifBlank { "[]" })
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val roomId = obj.optString("room_id").takeIf { it.isNotBlank() && it != "null" } ?: continue
                        val memberId = obj.optString("user_id")
                            .ifBlank { obj.optString("member_id") }
                            .trim()
                            .lowercase()
                        if (memberId.isBlank() || selfIds.contains(memberId)) {
                            roomIds.add(roomId)
                            parseMemberReadTimestampMillis(obj)?.let { readMs ->
                                val prev = selfLastReadByRoom[roomId]
                                if (prev == null || readMs > prev) selfLastReadByRoom[roomId] = readMs
                            }
                        }
                    }
                }
            }
        }

        // Only fall back to unfiltered RLS-scoped read if the filtered lookup failed completely
        if (!anySucceeded) {
            runCatching {
                val (code, body) = execute(buildRequest("/rest/v1/chat_members?select=*"))
                if (code in 200..299) {
                    anySucceeded = true
                    val arr = JSONArray(body.ifBlank { "[]" })
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val roomId = obj.optString("room_id").takeIf { it.isNotBlank() && it != "null" } ?: continue
                        val memberId = obj.optString("user_id")
                            .ifBlank { obj.optString("member_id") }
                            .trim()
                            .lowercase()
                        if (selfIds.isEmpty() || memberId.isBlank() || selfIds.contains(memberId)) {
                            roomIds.add(roomId)
                            parseMemberReadTimestampMillis(obj)?.let { readMs ->
                                val prev = selfLastReadByRoom[roomId]
                                if (prev == null || readMs > prev) selfLastReadByRoom[roomId] = readMs
                            }
                        }
                    }
                }
            }
        }

        return MyMemberLookup(roomIds = roomIds, selfLastReadByRoom = selfLastReadByRoom, succeeded = anySucceeded)
    }

    private fun fetchExactUnreadCount(roomId: String, selfIds: Set<String>, lastReadAtMillis: Long?): Int? {
        if (roomId.isBlank() || selfIds.isEmpty()) return null
        return try {
            val encodedRoom = encodeQueryValue(roomId)
            val selfUuid = selfIds.firstOrNull { isUuid(it) } ?: selfIds.first()
            val encSelf = encodeQueryValue(selfUuid)
            val readFilter = if (lastReadAtMillis != null && lastReadAtMillis > 0L) {
                "&created_at=gt.${encodeQueryValue(Instant.ofEpochMilli(lastReadAtMillis).toString())}"
            } else ""
            val deleteFilters = listOf("&is_deleted=eq.false", "&deleted_at=is.null", "")
            for (delFilter in deleteFilters) {
                val req = Request.Builder()
                    .url("${baseUrl()}/rest/v1/chat_messages?room_id=eq.$encodedRoom&sender_id=neq.$encSelf$delFilter$readFilter&select=id")
                    .apply {
                        val pubKey = BuildConfig.SUPABASE_ANON_KEY.trim()
                        if (pubKey.isNotBlank()) header("apikey", pubKey)
                        val jwt = SupabaseClientManager.currentAccessToken?.takeIf { it.isNotBlank() }
                        if (jwt != null) header("Authorization", "Bearer $jwt")
                        header("Prefer", "count=exact")
                        header("Range", "0-0")
                    }
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.code in 200..299 || resp.code == 206) {
                        val contentRange = resp.header("Content-Range") ?: return null
                        return contentRange.substringAfter("/", "").toIntOrNull()
                    }
                    val errBody = resp.body?.string().orEmpty()
                    if (!(resp.code == 400 && errBody.contains("column", ignoreCase = true))) {
                        return null
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    fun formatMessagePreview(latest: ChatMessageRowDto): String = when {
        latest.isDeleted -> "This message was deleted"
        latest.messageType == "VOICE" -> "🎙️ Voice message (${com.example.util.DateUtils.formatDurationSeconds(latest.voiceDurationSec)})"
        latest.messageType == "IMAGE" -> "📷 ${latest.body.ifBlank { "Photo" }}"
        latest.messageType == "FILE" -> "📎 ${latest.mediaName?.ifBlank { latest.body } ?: latest.body.ifBlank { "File" }}"
        else -> latest.body.ifBlank { "Message" }
    }

    /**
     * Fast two-mode chat-list sync:
     *  - First sync (`sinceIso == null`): runs hidden + member lookup + recent slice in parallel,
     *    fetches only 1 latest preview for any missing older rooms in parallel, and avoids
     *    downloading 1,000 full message rows.
     *  - Subsequent sync (`sinceIso != null`): fetches only changed messages (new, edited, deleted)
     *    since the previous cursor, keeping payloads tiny and fast.
     */
    suspend fun fetchVisibleRoomsWithMessages(
        currentUserId: String,
        selfLabels: Set<String> = emptySet(),
        sinceIso: String? = null
    ): Result<VisibleRoomsSyncResult> =
        withContext(Dispatchers.IO) {
            if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                return@withContext Result.failure(Exception("Not signed in"))
            }
            val syncStartedAtMs = System.currentTimeMillis()
            val isIncremental = !sinceIso.isNullOrBlank()
            try {
                val selfIds = collectSelfUserIds(currentUserId)

                // Step 1: Run hidden IDs, my member rows, and message slice ALL in parallel
                val (hiddenIds, memberLookup, msgResult) = coroutineScope {
                    val hiddenDeferred = async {
                        SyncProfiler.measure("chat_hidden") { fetchHiddenMessageIds().getOrDefault(emptySet()) }
                    }
                    val membersDeferred = async {
                        SyncProfiler.measure("chat_members_self") { runCatching { fetchMyMemberRows(selfIds) }.getOrDefault(MyMemberLookup(emptySet(), emptyMap(), succeeded = false)) }
                    }
                    val msgsDeferred = async {
                        if (isIncremental) {
                            SyncProfiler.measure("chat_messages_delta") {
                                fetchChangedMessages(roomId = null, sinceIso = sinceIso!!, hiddenIds = emptySet(), limit = INCREMENTAL_CHANGES_LIMIT)
                            }
                        } else {
                            SyncProfiler.measure("chat_messages_recent") {
                                val (code, body) = execute(
                                    buildRequest("/rest/v1/chat_messages?select=*&order=created_at.desc&limit=$FIRST_SYNC_RECENT_LIMIT")
                                )
                                if (code in 200..299) {
                                    Result.success(parseMessagesArray(body, emptySet()))
                                } else {
                                    Result.failure(Exception(extractError(code, body, "Failed to load chats")))
                                }
                            }
                        }
                    }
                    Triple(hiddenDeferred.await(), membersDeferred.await(), msgsDeferred.await())
                }

                val groupedByRoom = linkedMapOf<String, List<ChatMessageRowDto>>()
                val hasMoreOlderByRoom = mutableMapOf<String, Boolean>()
                var bulkError: String? = null
                var bulkSucceeded = msgResult.isSuccess
                val rawRecentRows = msgResult.getOrNull().orEmpty()
                if (msgResult.isSuccess) {
                    val visibleMessages = rawRecentRows.filterNot { hiddenIds.contains(it.id) }
                    visibleMessages.groupBy { it.roomId }.forEach { (roomId, msgs) ->
                        groupedByRoom[roomId] = msgs.sortedBy { it.createdAtMillis }
                        if (!isIncremental && rawRecentRows.size >= FIRST_SYNC_RECENT_LIMIT) {
                            hasMoreOlderByRoom[roomId] = true
                        }
                    }
                } else {
                    bulkError = msgResult.exceptionOrNull()?.localizedMessage ?: "Failed to load chats"
                }

                // On first sync, fetch only the single latest message for any older member room not in the recent slice (in parallel!)
                val memberRoomIds = memberLookup.roomIds
                var perRoomRecoveredAny = false
                if (!isIncremental) {
                    val missingRoomIds = memberRoomIds.filter { it !in groupedByRoom }
                    if (missingRoomIds.isNotEmpty()) {
                        val missingResults = SyncProfiler.measure("chat_missing_room_previews") {
                            coroutineScope {
                                missingRoomIds.map { roomId ->
                                    async {
                                        roomId to fetchRoomMessages(roomId, hiddenIds, limit = 1).getOrNull().orEmpty()
                                    }
                                }.awaitAll()
                            }
                        }
                        missingResults.forEach { (roomId, roomMsgs) ->
                            if (roomMsgs.isNotEmpty()) {
                                groupedByRoom[roomId] = roomMsgs
                                hasMoreOlderByRoom[roomId] = true
                                perRoomRecoveredAny = true
                            }
                        }
                    }
                }

                if (!bulkSucceeded && !perRoomRecoveredAny && memberRoomIds.isEmpty()) {
                    return@withContext Result.failure(Exception(bulkError ?: "Failed to load chats"))
                }

                // Only include rooms the current user has actually joined when chat_members lookup succeeded.
                val targetRoomIds = if (memberLookup.succeeded) {
                    memberRoomIds.toSet()
                } else {
                    (groupedByRoom.keys + memberRoomIds).toSet()
                }
                if (targetRoomIds.isEmpty()) {
                    return@withContext Result.success(
                        VisibleRoomsSyncResult(
                            rooms = emptyList(),
                            messagesByRoom = emptyMap(),
                            isIncremental = isIncremental,
                            hiddenIds = hiddenIds,
                            latestCursorMillis = syncStartedAtMs
                        )
                    )
                }

                // Step 2: Fetch room metadata and peer/member metadata in parallel (reusing selfLastReadByRoom!)
                val roomsToInspect = targetRoomIds
                val (roomMeta, peerMeta) = if (roomsToInspect.isEmpty()) {
                    emptyMap<String, RoomMetaDto>() to PeerRoomsMetadata(
                        profilesByRoom = emptyMap(),
                        lastReadAtByRoom = emptyMap(),
                        selfLastReadAtByRoom = memberLookup.selfLastReadByRoom
                    )
                } else {
                    coroutineScope {
                        val namesDeferred = async {
                            SyncProfiler.measure("chat_rooms_meta") { fetchRoomNames(roomsToInspect) }
                        }
                        val peersDeferred = async {
                            SyncProfiler.measure("chat_peers_and_profiles") {
                                fetchPeerMetadataForRooms(
                                    roomIds = roomsToInspect,
                                    currentUserId = currentUserId,
                                    messagesByRoom = groupedByRoom,
                                    initialSelfLastReadByRoom = memberLookup.selfLastReadByRoom
                                )
                            }
                        }
                        namesDeferred.await() to peersDeferred.await()
                    }
                }

                val peerInfoByRoom = peerMeta.profilesByRoom
                val peerLastReadByRoom = peerMeta.lastReadAtByRoom
                val selfLastReadByRoom = memberLookup.selfLastReadByRoom + peerMeta.selfLastReadAtByRoom
                val loadedProfileIds = peerMeta.loadedProfileIds

                // On first sync, verify exact unread counts only for rooms where the lean slice may have truncated unread rows
                val exactUnreadCountsByRoom = mutableMapOf<String, Int>()
                if (!isIncremental && rawRecentRows.size >= FIRST_SYNC_RECENT_LIMIT) {
                    val oldestFetchedMs = rawRecentRows.minOfOrNull { it.createdAtMillis } ?: Long.MAX_VALUE
                    val roomsNeedingExactCount = groupedByRoom.keys.filter { rid ->
                        val myRead = selfLastReadByRoom[rid]
                        myRead == null || myRead < oldestFetchedMs
                    }
                    if (roomsNeedingExactCount.isNotEmpty()) {
                        val countResults = SyncProfiler.measure("chat_exact_unread_counts") {
                            coroutineScope {
                                roomsNeedingExactCount.map { rid ->
                                    async {
                                        rid to fetchExactUnreadCount(rid, selfIds, selfLastReadByRoom[rid])
                                    }
                                }.awaitAll()
                            }
                        }
                        countResults.forEach { (rid, count) ->
                            if (count != null) exactUnreadCountsByRoom[rid] = count
                        }
                    }
                }

                val normalizedSelfLabels = selfLabels
                    .map { it.trim().removePrefix("@").lowercase() }
                    .filter { it.isNotBlank() }
                    .toSet()

                val allSummaryRoomIds = if (isIncremental) {
                    val changedJoined = if (memberLookup.succeeded) {
                        groupedByRoom.keys.filter { memberRoomIds.contains(it) }
                    } else {
                        groupedByRoom.keys
                    }
                    (changedJoined + memberRoomIds.filter { roomMeta[it]?.isGroup == true || roomMeta[it]?.isChannel == true }).toSet()
                } else {
                    targetRoomIds
                }

                val summaries = allSummaryRoomIds.mapNotNull { roomId ->
                    val msgs = groupedByRoom[roomId].orEmpty()
                    val nonEmpty = msgs.filter {
                        it.isDeleted ||
                            it.body.isNotBlank() ||
                            it.messageType == "VOICE" ||
                            it.messageType == "IMAGE" ||
                            it.messageType == "FILE" ||
                            !it.mediaPath.isNullOrBlank()
                    }
                    val meta = roomMeta[roomId]
                    val isChannel = meta?.isChannel ?: false
                    val isGroup = (meta?.isGroup ?: false) && !isChannel
                    val isGroupOrChannel = isGroup || isChannel
                    if (nonEmpty.isEmpty() && !isGroupOrChannel) return@mapNotNull null

                    val latest = nonEmpty.maxByOrNull { it.createdAtMillis }
                    val peer = peerInfoByRoom[roomId]
                    val peerLabel = peer?.displayName
                        ?.takeIf { it.isNotBlank() && !it.equals("Chat", ignoreCase = true) }
                        ?: peer?.username?.takeIf { it.isNotBlank() }
                    val safeRoomMetaName = meta?.name
                        ?.takeIf {
                            it.isNotBlank() &&
                                (isGroupOrChannel || !normalizedSelfLabels.contains(it.trim().removePrefix("@").lowercase()))
                        }
                    val peerId = peer?.id
                    val isPeerDeleted = isDeletedPeer(
                        isGroup = isGroupOrChannel,
                        profileQuerySucceeded = peerMeta.profileQuerySucceeded,
                        peerId = peerId,
                        selfIds = selfIds,
                        loadedProfileIds = loadedProfileIds
                    )
                    val displayName = if (isChannel) {
                        safeRoomMetaName ?: "Channel"
                    } else if (isGroup) {
                        safeRoomMetaName ?: "Group Chat"
                    } else if (isPeerDeleted) {
                        DELETED_ACCOUNT_LABEL
                    } else {
                        peerLabel ?: safeRoomMetaName ?: "Chat"
                    }
                    val myLastReadAt = selfLastReadByRoom[roomId]
                    val unread = exactUnreadCountsByRoom[roomId]
                        ?: if (nonEmpty.isNotEmpty()) computeUnreadCount(nonEmpty, selfIds, myLastReadAt) else 0
                    val fallbackPeerId = if (isGroupOrChannel) null else (
                        peer?.id
                            ?: nonEmpty.firstOrNull {
                                it.senderId.isNotBlank() && !selfIds.contains(it.senderId.trim().lowercase())
                            }?.senderId
                        )

                    ChatRoomSummaryDto(
                        roomId = roomId,
                        name = displayName,
                        otherUserId = fallbackPeerId,
                        otherUsername = if (isGroupOrChannel || isPeerDeleted) null else peer?.username,
                        otherAvatarUrl = if (isGroupOrChannel || isPeerDeleted) null else peer?.avatarUrl,
                        otherAvatarLoaded = if (isGroupOrChannel) false else if (isPeerDeleted) true else (peer?.id?.lowercase()?.let { loadedProfileIds.contains(it) } == true),
                        isGroup = isGroup,
                        isChannel = isChannel,
                        lastMessageId = latest?.id.orEmpty(),
                        lastMessageBody = if (latest != null) formatMessagePreview(latest) else if (isChannel) "Channel created" else "Group created",
                        lastMessageSenderId = latest?.senderId,
                        lastMessageCreatedAtMillis = latest?.createdAtMillis ?: meta?.createdAtMillis ?: syncStartedAtMs,
                        lastMessageStatus = latest?.deliveryStatus ?: "SENT",
                        visibleMessageCount = nonEmpty.size,
                        unreadCount = unread,
                        myLastReadAtMillis = myLastReadAt,
                        otherPeerDeleted = isPeerDeleted
                    )
                }.sortedByDescending { it.lastMessageCreatedAtMillis }

                val latestServerMs = rawRecentRows.maxOfOrNull {
                    maxOf(it.createdAtMillis, it.editedAtMillis ?: 0L)
                } ?: 0L

                Result.success(
                    VisibleRoomsSyncResult(
                        rooms = summaries,
                        messagesByRoom = groupedByRoom,
                        peerLastReadByRoom = peerLastReadByRoom,
                        selfLastReadByRoom = selfLastReadByRoom,
                        isIncremental = isIncremental,
                        hiddenIds = hiddenIds,
                        latestCursorMillis = maxOf(syncStartedAtMs, latestServerMs),
                        hasMoreOlderByRoom = hasMoreOlderByRoom,
                        exactUnreadCountsByRoom = exactUnreadCountsByRoom,
                        memberIdsByRoom = peerMeta.memberIdsByRoom,
                        profilesById = peerMeta.profilesById
                    )
                )
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun collectSelfUserIds(currentUserId: String): Set<String> {
        val ids = mutableSetOf<String>()
        if (currentUserId.isNotBlank()) ids.add(currentUserId.trim().lowercase())
        val jwtSub = SupabaseClientManager.currentAccessToken
            ?.let { com.example.util.GoogleAuthManager.extractClaimsFromJwt(it)?.userId }
        if (!jwtSub.isNullOrBlank()) ids.add(jwtSub.trim().lowercase())
        return ids
    }

    private data class RoomMetaDto(
        val name: String?,
        val isGroup: Boolean,
        val isChannel: Boolean = false,
        val createdAtMillis: Long? = null
    )

    private fun fetchRoomNames(roomIds: Set<String>): Map<String, RoomMetaDto> {
        if (roomIds.isEmpty()) return emptyMap()
        return try {
            val inList = roomIds.joinToString(",") { encodeQueryValue(it) }
            val (code, body) = execute(buildRequest("/rest/v1/chat_rooms?id=in.($inList)&select=*"))
            if (code !in 200..299) return emptyMap()
            val arr = JSONArray(body.ifBlank { "[]" })
            buildMap {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val name = obj.optString("name")
                        .ifBlank { obj.optString("title") }
                        .takeIf { it.isNotBlank() && it != "null" }
                    val isChannel = obj.optBoolean("is_channel", false)
                    val isGroup = obj.optBoolean("is_group", false) && !isChannel
                    val createdMs = parseTimestampMillisOrNull(obj.optString("created_at"))
                    put(id, RoomMetaDto(name = name, isGroup = isGroup, isChannel = isChannel, createdAtMillis = createdMs))
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private data class PeerRoomsMetadata(
        val profilesByRoom: Map<String, ChatProfileDto>,
        val lastReadAtByRoom: Map<String, Long>,
        val selfLastReadAtByRoom: Map<String, Long> = emptyMap(),
        val loadedProfileIds: Set<String> = emptySet(),
        val profileQuerySucceeded: Boolean = false,
        val memberIdsByRoom: Map<String, List<String>> = emptyMap(),
        val profilesById: Map<String, ChatProfileDto> = emptyMap()
    )

    internal const val DELETED_ACCOUNT_LABEL = "Deleted account"

    internal fun isDeletedPeer(
        isGroup: Boolean,
        profileQuerySucceeded: Boolean,
        peerId: String?,
        selfIds: Set<String>,
        loadedProfileIds: Set<String>
    ): Boolean {
        if (isGroup || !profileQuerySucceeded) return false
        val normalized = peerId?.trim()?.lowercase().orEmpty()
        if (normalized.isBlank() || selfIds.contains(normalized)) return false
        return !loadedProfileIds.contains(normalized)
    }

    suspend fun fetchPeerLastReadAt(roomId: String, currentUserId: String): Long? =
        withContext(Dispatchers.IO) {
            if (roomId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) return@withContext null
            try {
                val selfIds = collectSelfUserIds(currentUserId)
                val encodedRoom = encodeQueryValue(roomId)
                val (code, body) = execute(buildRequest("/rest/v1/chat_members?room_id=eq.$encodedRoom&select=*"))
                if (code !in 200..299) return@withContext null
                val arr = JSONArray(body.ifBlank { "[]" })
                var maxRead: Long? = null
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val memberId = obj.optString("user_id").ifBlank { obj.optString("member_id") }
                    if (memberId.isNotBlank() && !selfIds.contains(memberId.trim().lowercase())) {
                        val readMs = parseMemberReadTimestampMillis(obj)
                        if (readMs != null && (maxRead == null || readMs > maxRead)) {
                            maxRead = readMs
                        }
                    }
                }
                maxRead
            } catch (_: Exception) {
                null
            }
        }

    private fun parseMemberReadTimestampMillis(obj: JSONObject): Long? {
        val candidates = listOf("last_read_at", "read_at", "seen_at", "last_viewed_at", "last_seen_at")
        for (key in candidates) {
            if (obj.has(key) && !obj.isNull(key)) {
                val raw = obj.optString(key)
                if (raw.isNotBlank() && raw != "null") {
                    return parseTimestampMillisOrNull(raw)
                }
            }
        }
        return null
    }

    private fun fetchPeerMetadataForRooms(
        roomIds: Set<String>,
        currentUserId: String,
        messagesByRoom: Map<String, List<ChatMessageRowDto>> = emptyMap(),
        initialSelfLastReadByRoom: Map<String, Long> = emptyMap()
    ): PeerRoomsMetadata {
        if (roomIds.isEmpty()) return PeerRoomsMetadata(emptyMap(), emptyMap(), initialSelfLastReadByRoom)
        val selfIds = collectSelfUserIds(currentUserId)
        return try {
            val peerIdByRoom = mutableMapOf<String, String>()
            val memberIdsSetByRoom = mutableMapOf<String, LinkedHashSet<String>>()
            val lastReadByRoom = mutableMapOf<String, Long>()
            val selfLastReadByRoom = initialSelfLastReadByRoom.toMutableMap()
            val inList = roomIds.joinToString(",") { encodeQueryValue(it) }
            val (code, body) = execute(buildRequest("/rest/v1/chat_members?room_id=in.($inList)&select=*"))
            if (code in 200..299) {
                val arr = JSONArray(body.ifBlank { "[]" })
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val roomId = obj.optString("room_id")
                    val memberId = obj.optString("user_id").ifBlank { obj.optString("member_id") }
                    if (roomId.isNotBlank() && memberId.isNotBlank()) {
                        memberIdsSetByRoom.getOrPut(roomId) { linkedSetOf() }.add(memberId)
                        val readMs = parseMemberReadTimestampMillis(obj)
                        if (selfIds.contains(memberId.trim().lowercase())) {
                            if (readMs != null) {
                                val prev = selfLastReadByRoom[roomId]
                                if (prev == null || readMs > prev) {
                                    selfLastReadByRoom[roomId] = readMs
                                }
                            }
                        } else {
                            peerIdByRoom[roomId] = memberId
                            if (readMs != null) {
                                val prev = lastReadByRoom[roomId]
                                if (prev == null || readMs > prev) {
                                    lastReadByRoom[roomId] = readMs
                                }
                            }
                        }
                    }
                }
            }
            // Fallback: if chat_members RLS omitted peer row, infer members from message senders in the room
            for (roomId in roomIds) {
                val sendersInRoom = messagesByRoom[roomId]
                    ?.map { it.senderId }
                    ?.filter { it.isNotBlank() }
                    .orEmpty()
                sendersInRoom.forEach { senderId ->
                    memberIdsSetByRoom.getOrPut(roomId) { linkedSetOf() }.add(senderId)
                }
                if (!peerIdByRoom.containsKey(roomId)) {
                    val senderPeer = sendersInRoom.firstOrNull { !selfIds.contains(it.trim().lowercase()) }
                    if (!senderPeer.isNullOrBlank()) {
                        peerIdByRoom[roomId] = senderPeer
                    }
                }
            }
            val memberIdsByRoom = memberIdsSetByRoom.mapValues { (_, set) ->
                set.distinctBy { it.lowercase() }
            }
            val uniqueNonSelfIds = (peerIdByRoom.values + memberIdsByRoom.values.flatten())
                .filter { it.isNotBlank() && !selfIds.contains(it.trim().lowercase()) }
                .distinctBy { it.lowercase() }
                .toSet()
            if (uniqueNonSelfIds.isEmpty()) {
                return PeerRoomsMetadata(
                    profilesByRoom = emptyMap(),
                    lastReadAtByRoom = lastReadByRoom,
                    selfLastReadAtByRoom = selfLastReadByRoom,
                    memberIdsByRoom = memberIdsByRoom
                )
            }

            val peerIn = uniqueNonSelfIds.joinToString(",") { encodeQueryValue(it) }
            var pCode = 0
            var pBody = ""
            for (col in profileIdColumnOrder()) {
                val resp = execute(buildRequest("/rest/v1/chat_profiles?$col=in.($peerIn)&select=*"))
                pCode = resp.first
                pBody = resp.second
                if (pCode in 200..299) {
                    rememberProfileIdCol(col)
                    break
                }
                if (!(pCode == 400 && pBody.contains("column", ignoreCase = true))) {
                    break
                }
            }
            if (pCode !in 200..299) {
                return PeerRoomsMetadata(
                    profilesByRoom = peerIdByRoom.mapValues { (_, uid) ->
                        ChatProfileDto(id = uid, username = null, displayName = "Chat")
                    },
                    lastReadAtByRoom = lastReadByRoom,
                    selfLastReadAtByRoom = selfLastReadByRoom,
                    memberIdsByRoom = memberIdsByRoom
                )
            }
            val profilesArr = JSONArray(pBody.ifBlank { "[]" })
            val profileMap = mutableMapOf<String, ChatProfileDto>()
            val loadedIds = mutableSetOf<String>()
            for (i in 0 until profilesArr.length()) {
                val obj = profilesArr.optJSONObject(i) ?: continue
                val pid = extractProfileUuid(obj)
                    ?: obj.optString("user_id").ifBlank { obj.optString("id") }.trim()
                if (pid.isBlank()) continue
                val uname = obj.optString("username").takeIf { it.isNotBlank() && it != "null" }
                val dName = obj.optString("display_name")
                    .ifBlank { obj.optString("full_name") }
                    .ifBlank { uname ?: "Chat" }
                val avatar = parseAvatarUrl(obj)
                profileMap[pid.lowercase()] = ChatProfileDto(id = pid, username = uname, displayName = dName, avatarUrl = avatar)
                loadedIds.add(pid.lowercase())
            }
            PeerRoomsMetadata(
                profilesByRoom = peerIdByRoom.mapValues { (_, uid) ->
                    profileMap[uid.lowercase()] ?: ChatProfileDto(id = uid, username = null, displayName = "Chat")
                },
                lastReadAtByRoom = lastReadByRoom,
                selfLastReadAtByRoom = selfLastReadByRoom,
                loadedProfileIds = loadedIds,
                profileQuerySucceeded = true,
                memberIdsByRoom = memberIdsByRoom,
                profilesById = profileMap
            )
        } catch (_: Exception) {
            PeerRoomsMetadata(emptyMap(), emptyMap())
        }
    }

    fun parseMessageRow(obj: JSONObject): ChatMessageRowDto? {
        val id = obj.optString("id").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val roomId = obj.optString("room_id").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val senderId = obj.optString("sender_id")
            .ifBlank { obj.optString("user_id") }
            .ifBlank { obj.optString("author_id") }
        val isDeleted = obj.optBoolean("is_deleted", false) ||
            (obj.has("deleted_at") && !obj.isNull("deleted_at") && obj.optString("deleted_at").isNotBlank())
        val rawBody = obj.optString("body").ifBlank { obj.optString("content") }
        val body = if (isDeleted) "This message was deleted" else rawBody
        val replyTo = obj.optString("reply_to").takeIf { it.isNotBlank() && it != "null" }

        val createdAtMillis = parseTimestampMillis(
            obj.optString("created_at")
                .ifBlank { obj.optString("inserted_at") }
        )
        val editedRaw = obj.optString("edited_at")
            .ifBlank { obj.optString("updated_at") }
            .takeIf { it.isNotBlank() && it != "null" }
        val editedMillis = editedRaw?.let { parseTimestampMillis(it) }
        val isEdited = obj.optBoolean("is_edited", false) ||
            (editedMillis != null && editedMillis > createdAtMillis + 1500L && !isDeleted)

        val readByOther = obj.optJSONArray("read_by")?.let { arr ->
            (0 until arr.length()).any { idx ->
                val uid = arr.optString(idx)
                uid.isNotBlank() && !uid.equals(senderId, ignoreCase = true)
            }
        } ?: false
        val status = when {
            readByOther -> "READ"
            obj.optBoolean("is_read", false) || obj.optBoolean("read", false) || obj.optBoolean("seen", false) -> "READ"
            !obj.isNull("read_at") && obj.optString("read_at").isNotBlank() -> "READ"
            !obj.isNull("seen_at") && obj.optString("seen_at").isNotBlank() -> "READ"
            obj.optString("status").equals("read", ignoreCase = true) -> "READ"
            obj.optString("delivery_status").equals("READ", ignoreCase = true) -> "READ"
            obj.optBoolean("is_delivered", false) || obj.optBoolean("delivered", false) -> "DELIVERED"
            !obj.isNull("delivered_at") && obj.optString("delivered_at").isNotBlank() -> "DELIVERED"
            obj.optString("status").equals("delivered", ignoreCase = true) -> "DELIVERED"
            obj.optString("delivery_status").equals("DELIVERED", ignoreCase = true) -> "DELIVERED"
            else -> "SENT"
        }

        val audioPath = obj.optString("audio_path")
            .takeIf { it.isNotBlank() && it != "null" }
        val mediaPath = obj.optString("attachment_path")
            .takeIf { it.isNotBlank() && it != "null" }
        val mediaMime = obj.optString("media_mime")
            .takeIf { it.isNotBlank() && it != "null" }
        val mediaName = obj.optString("media_name")
            .takeIf { it.isNotBlank() && it != "null" }
        val mediaSizeBytes = obj.optLong("media_size", 0L).coerceAtLeast(0L)
        val rawType = obj.optString("message_type")
            .ifBlank {
                when {
                    !audioPath.isNullOrBlank() -> "VOICE"
                    !mediaPath.isNullOrBlank() && mediaMime?.startsWith("image/", ignoreCase = true) == true -> "IMAGE"
                    !mediaPath.isNullOrBlank() -> "FILE"
                    else -> "TEXT"
                }
            }
            .uppercase()
        val voiceDurationSec = obj.optInt("voice_duration_sec", 0).coerceAtLeast(0)
        val waveformCsv = obj.optString("waveform_csv")
            .takeIf { it.isNotBlank() && it != "null" }
            .orEmpty()

        return ChatMessageRowDto(
            id = id,
            roomId = roomId,
            senderId = senderId,
            body = body,
            replyTo = replyTo,
            createdAtMillis = createdAtMillis,
            editedAtMillis = editedMillis,
            isEdited = isEdited,
            isDeleted = isDeleted,
            deliveryStatus = status,
            messageType = rawType,
            audioPath = audioPath,
            voiceDurationSec = voiceDurationSec,
            waveformCsv = waveformCsv,
            mediaPath = mediaPath,
            mediaMime = mediaMime,
            mediaName = mediaName,
            mediaSizeBytes = mediaSizeBytes
        )
    }

    private fun parseMessagesArray(rawJson: String, hiddenIds: Set<String>): List<ChatMessageRowDto> {
        val trimmed = rawJson.trim()
        if (trimmed.isBlank() || trimmed == "null") return emptyList()
        val arr = if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONArray().put(JSONObject(trimmed))
        val out = mutableListOf<ChatMessageRowDto>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val dto = parseMessageRow(obj) ?: continue
            if (!hiddenIds.contains(dto.id)) {
                out.add(dto)
            }
        }
        return out
    }

    private fun parseTimestampMillis(raw: String?): Long {
        if (raw.isNullOrBlank() || raw == "null") return System.currentTimeMillis()
        raw.toLongOrNull()?.let { num ->
            return if (num < 10_000_000_000L) num * 1000L else num
        }
        return try {
            Instant.parse(raw).toEpochMilli()
        } catch (_: Exception) {
            try {
                // Handle Postgres "+00:00" or space-separated timestamps
                val normalized = raw.replace(" ", "T").let {
                    if (it.endsWith("+00")) "${it}:00" else it
                }
                Instant.parse(normalized).toEpochMilli()
            } catch (_: Exception) {
                System.currentTimeMillis()
            }
        }
    }
}
