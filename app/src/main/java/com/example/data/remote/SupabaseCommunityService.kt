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

data class CommunityDto(
    val id: String,
    val name: String,
    val description: String = "",
    val inviteCode: String = "",
    val createdBy: String = "",
    val announcementRoomId: String? = null,
    val avatarUrl: String? = null,
    val isAdmin: Boolean = false,
    val memberCount: Int? = null,
    val createdAtMillis: Long = 0L
)

data class CommunityRoomDto(
    val roomId: String,
    val communityId: String,
    val name: String,
    val description: String = "",
    val isAnnouncement: Boolean = false,
    val isJoined: Boolean = false,
    val createdAtMillis: Long = 0L
)

data class CommunityDetailPayload(
    val community: CommunityDto,
    val rooms: List<CommunityRoomDto>,
    val memberCount: Int? = null
) {
    val announcementRoom: CommunityRoomDto?
        get() = rooms.firstOrNull { it.isAnnouncement }

    val groupRooms: List<CommunityRoomDto>
        get() = rooms.filterNot { it.isAnnouncement }
}

/**
 * Supabase REST + RPC client for Communities.
 * Uses only the user-provided RPCs and existing tables:
 *  - create_community(p_name, p_description)
 *  - join_community(p_code)
 *  - create_community_group(p_community, p_name)
 *  - join_community_group(p_room)
 *  - leave_community(p_community)
 */
object SupabaseCommunityService {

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

    internal fun parseUuidResponse(rawBody: String, fallbackKeys: List<String> = listOf("id", "community_id", "room_id")): String? {
        val trimmed = rawBody.trim()
        if (trimmed.isBlank() || trimmed.equals("null", ignoreCase = true)) return null

        // Plain UUID string or JSON quoted string
        val unquoted = trimmed.removeSurrounding("\"").trim()
        if (SupabaseChatService.isUuid(unquoted)) return unquoted

        // JSON object
        if (trimmed.startsWith("{")) {
            val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
            for (key in fallbackKeys) {
                val value = obj.optString(key).trim()
                if (value.isNotBlank() && value != "null" && SupabaseChatService.isUuid(value)) {
                    return value
                }
            }
            return null
        }

        // JSON array (e.g. table-returning RPC)
        if (trimmed.startsWith("[")) {
            val arr = runCatching { JSONArray(trimmed) }.getOrNull() ?: return null
            if (arr.length() == 0) return null
            val firstStr = arr.optString(0).trim().removeSurrounding("\"")
            if (SupabaseChatService.isUuid(firstStr)) return firstStr
            val firstObj = arr.optJSONObject(0) ?: return null
            for (key in fallbackKeys) {
                val value = firstObj.optString(key).trim()
                if (value.isNotBlank() && value != "null" && SupabaseChatService.isUuid(value)) {
                    return value
                }
            }
        }
        return null
    }

    internal fun parseCommunityRow(
        obj: JSONObject,
        isAdminOverride: Boolean? = null
    ): CommunityDto? {
        val id = obj.optString("id")
            .ifBlank { obj.optString("community_id") }
            .trim()
            .takeIf { it.isNotBlank() && it != "null" } ?: return null
        val name = obj.optString("name")
            .ifBlank { obj.optString("title") }
            .trim()
            .takeIf { it.isNotBlank() && it != "null" } ?: "Community"
        val description = obj.optString("description")
            .takeIf { it.isNotBlank() && it != "null" }
            .orEmpty()
        val inviteCode = obj.optString("invite_code")
            .ifBlank { obj.optString("code") }
            .trim()
            .takeIf { it.isNotBlank() && it != "null" }
            .orEmpty()
        val createdBy = obj.optString("created_by")
            .ifBlank { obj.optString("owner_id") }
            .trim()
            .takeIf { it.isNotBlank() && it != "null" }
            .orEmpty()
        val announcementRoomId = obj.optString("announcement_room_id")
            .trim()
            .takeIf { it.isNotBlank() && it != "null" }
        val avatarUrl = obj.optString("avatar_url")
            .ifBlank { obj.optString("icon_url") }
            .trim()
            .takeIf { it.isNotBlank() && it != "null" }
        val isAdmin = isAdminOverride ?: obj.optBoolean("is_admin", false)
        val memberCount = if (obj.has("member_count") && !obj.isNull("member_count")) {
            obj.optInt("member_count").takeIf { it >= 0 }
        } else null
        val createdAtMs = parseIsoMillis(obj.optString("created_at"))
        return CommunityDto(
            id = id,
            name = name,
            description = description,
            inviteCode = inviteCode,
            createdBy = createdBy,
            announcementRoomId = announcementRoomId,
            avatarUrl = avatarUrl,
            isAdmin = isAdmin,
            memberCount = memberCount,
            createdAtMillis = createdAtMs
        )
    }

    internal fun parseCommunityRoomRow(
        obj: JSONObject,
        communityIdFallback: String,
        announcementRoomIdHint: String? = null,
        joinedRoomIds: Set<String> = emptySet()
    ): CommunityRoomDto? {
        val roomId = obj.optString("id")
            .ifBlank { obj.optString("room_id") }
            .trim()
            .takeIf { it.isNotBlank() && it != "null" } ?: return null
        val communityId = obj.optString("community_id")
            .trim()
            .takeIf { it.isNotBlank() && it != "null" } ?: communityIdFallback
        val name = obj.optString("name")
            .ifBlank { obj.optString("title") }
            .trim()
            .takeIf { it.isNotBlank() && it != "null" } ?: "Group"
        val description = obj.optString("description")
            .takeIf { it.isNotBlank() && it != "null" }
            .orEmpty()
        val isAnnouncement =
            obj.optBoolean("is_announcement", false) ||
                (!announcementRoomIdHint.isNullOrBlank() && roomId.equals(announcementRoomIdHint, ignoreCase = true))
        val createdAtMs = parseIsoMillis(obj.optString("created_at"))
        return CommunityRoomDto(
            roomId = roomId,
            communityId = communityId,
            name = name,
            description = description,
            isAnnouncement = isAnnouncement,
            isJoined = joinedRoomIds.contains(roomId),
            createdAtMillis = createdAtMs
        )
    }

    internal fun sortCommunityRooms(rooms: List<CommunityRoomDto>): List<CommunityRoomDto> =
        rooms.sortedWith(
            compareByDescending<CommunityRoomDto> { it.isAnnouncement }
                .thenBy { it.createdAtMillis }
                .thenBy { it.name.lowercase() }
        )

    private fun parseIsoMillis(raw: String?): Long {
        if (raw.isNullOrBlank() || raw == "null") return 0L
        return runCatching { java.time.Instant.parse(raw).toEpochMilli() }
            .getOrElse {
                runCatching { java.time.OffsetDateTime.parse(raw).toInstant().toEpochMilli() }
                    .getOrDefault(0L)
            }
    }

    /**
     * RPC: create_community(p_name, p_description) -> community UUID
     */
    suspend fun createCommunity(name: String, description: String): Result<String> =
        withContext(Dispatchers.IO) {
            val cleanName = name.trim()
            if (cleanName.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Please enter a community name"))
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
                        pathAndQuery = "/rest/v1/rpc/create_community",
                        method = "POST",
                        jsonBody = payload.toString()
                    )
                )
                if (code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(code, body, "Failed to create community"))
                    )
                }
                val communityId = parseUuidResponse(body, listOf("id", "community_id"))
                    ?: return@withContext Result.failure(
                        Exception("Community created but no community ID was returned")
                    )
                Result.success(communityId)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * RPC: join_community(p_code) -> community UUID (or null if RPC returns boolean/void)
     */
    suspend fun joinCommunity(inviteCode: String): Result<String?> =
        withContext(Dispatchers.IO) {
            val cleanCode = inviteCode.trim()
            if (cleanCode.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Please enter an invite code"))
            }
            if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                return@withContext Result.failure(IllegalStateException("Please sign in first"))
            }
            try {
                val payload = JSONObject().put("p_code", cleanCode)
                val (code, body) = execute(
                    buildRequest(
                        pathAndQuery = "/rest/v1/rpc/join_community",
                        method = "POST",
                        jsonBody = payload.toString()
                    )
                )
                if (code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(code, body, "Could not join community"))
                    )
                }
                val communityId = parseUuidResponse(body, listOf("id", "community_id"))
                Result.success(communityId)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * RPC: create_community_group(p_community, p_name) -> room UUID
     */
    suspend fun createCommunityGroup(communityId: String, name: String): Result<String> =
        withContext(Dispatchers.IO) {
            val cleanCommunity = communityId.trim()
            val cleanName = name.trim()
            if (!SupabaseChatService.isUuid(cleanCommunity)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid community ID"))
            }
            if (cleanName.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Please enter a group name"))
            }
            if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                return@withContext Result.failure(IllegalStateException("Please sign in first"))
            }
            try {
                val payload = JSONObject()
                    .put("p_community", cleanCommunity)
                    .put("p_name", cleanName)
                val (code, body) = execute(
                    buildRequest(
                        pathAndQuery = "/rest/v1/rpc/create_community_group",
                        method = "POST",
                        jsonBody = payload.toString()
                    )
                )
                if (code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(code, body, "Failed to create community group"))
                    )
                }
                val roomId = parseUuidResponse(body, listOf("id", "room_id"))
                    ?: return@withContext Result.failure(
                        Exception("Group created but no room ID was returned")
                    )
                Result.success(roomId)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * RPC: join_community_group(p_room)
     */
    suspend fun joinCommunityGroup(roomId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val cleanRoom = roomId.trim()
            if (!SupabaseChatService.isUuid(cleanRoom)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid group room ID"))
            }
            if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                return@withContext Result.failure(IllegalStateException("Please sign in first"))
            }
            try {
                val payload = JSONObject().put("p_room", cleanRoom)
                val (code, body) = execute(
                    buildRequest(
                        pathAndQuery = "/rest/v1/rpc/join_community_group",
                        method = "POST",
                        jsonBody = payload.toString()
                    )
                )
                if (code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(code, body, "Could not join group"))
                    )
                }
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * RPC: leave_community(p_community)
     */
    suspend fun leaveCommunity(communityId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val cleanCommunity = communityId.trim()
            if (!SupabaseChatService.isUuid(cleanCommunity)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid community ID"))
            }
            if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                return@withContext Result.failure(IllegalStateException("Please sign in first"))
            }
            try {
                val payload = JSONObject().put("p_community", cleanCommunity)
                val (code, body) = execute(
                    buildRequest(
                        pathAndQuery = "/rest/v1/rpc/leave_community",
                        method = "POST",
                        jsonBody = payload.toString()
                    )
                )
                if (code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(code, body, "Could not leave community"))
                    )
                }
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Loads all communities the current user is a member of, along with their role/admin status.
     */
    suspend fun fetchMyCommunities(currentUserId: String): Result<List<CommunityDto>> =
        withContext(Dispatchers.IO) {
            if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                return@withContext Result.failure(Exception("Not signed in"))
            }
            try {
                val selfIds = collectSelfUserIds(currentUserId)
                val selfUuid = selfIds.firstOrNull { SupabaseChatService.isUuid(it) } ?: currentUserId
                val isAdminByCommunity = mutableMapOf<String, Boolean>()
                val memberCommunityIds = linkedSetOf<String>()

                // Try community_members filtered by user_id, fallback to member_id, then RLS-scoped read
                var memberLookupOk = false
                if (selfUuid.isNotBlank()) {
                    val encSelf = encodeQueryValue(selfUuid)
                    for (col in listOf("user_id", "member_id")) {
                        val (code, body) = execute(buildRequest("/rest/v1/community_members?$col=eq.$encSelf&select=*"))
                        if (code in 200..299) {
                            memberLookupOk = true
                            val arr = JSONArray(body.ifBlank { "[]" })
                            for (i in 0 until arr.length()) {
                                val obj = arr.optJSONObject(i) ?: continue
                                val cid = obj.optString("community_id").trim()
                                    .takeIf { it.isNotBlank() && it != "null" } ?: continue
                                memberCommunityIds.add(cid)
                                isAdminByCommunity[cid] = obj.optBoolean("is_admin", false)
                            }
                            break
                        }
                        if (!(code == 400 && body.contains("column", ignoreCase = true))) {
                            break
                        }
                    }
                }
                if (!memberLookupOk) {
                    val (code, body) = execute(buildRequest("/rest/v1/community_members?select=*"))
                    if (code in 200..299) {
                        memberLookupOk = true
                        val arr = JSONArray(body.ifBlank { "[]" })
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val uid = obj.optString("user_id")
                                .ifBlank { obj.optString("member_id") }
                                .trim().lowercase()
                            if (uid.isNotBlank() && selfIds.isNotEmpty() && !selfIds.contains(uid)) continue
                            val cid = obj.optString("community_id").trim()
                                .takeIf { it.isNotBlank() && it != "null" } ?: continue
                            memberCommunityIds.add(cid)
                            isAdminByCommunity[cid] = obj.optBoolean("is_admin", false)
                        }
                    }
                }

                val path = if (memberCommunityIds.isNotEmpty()) {
                    val inList = memberCommunityIds.joinToString(",") { encodeQueryValue(it) }
                    "/rest/v1/communities?id=in.($inList)&select=*&order=created_at.desc"
                } else if (memberLookupOk) {
                    return@withContext Result.success(emptyList())
                } else {
                    "/rest/v1/communities?select=*&order=created_at.desc"
                }

                val (code, body) = execute(buildRequest(path))
                if (code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(code, body, "Failed to load communities"))
                    )
                }
                val arr = JSONArray(body.ifBlank { "[]" })
                val list = mutableListOf<CommunityDto>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val cid = obj.optString("id").trim()
                    val dto = parseCommunityRow(
                        obj = obj,
                        isAdminOverride = isAdminByCommunity[cid]
                    ) ?: continue
                    if (memberCommunityIds.isEmpty() || memberCommunityIds.contains(dto.id)) {
                        list.add(dto)
                    }
                }
                Result.success(list)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Loads a single community, its Announcement + group rooms, and which rooms the current user has joined.
     */
    suspend fun fetchCommunityDetail(
        communityId: String,
        currentUserId: String,
        knownCommunity: CommunityDto? = null
    ): Result<CommunityDetailPayload> =
        withContext(Dispatchers.IO) {
            if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                return@withContext Result.failure(Exception("Not signed in"))
            }
            val cleanCommunity = communityId.trim()
            if (!SupabaseChatService.isUuid(cleanCommunity)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid community ID"))
            }
            try {
                val selfIds = collectSelfUserIds(currentUserId)
                val encCid = encodeQueryValue(cleanCommunity)

                // Fetch community row
                var isAdminOverride: Boolean? = knownCommunity?.isAdmin
                var memberCount: Int? = knownCommunity?.memberCount

                // Check membership + is_admin + member count
                val (memCode, memBody) = execute(
                    buildRequest("/rest/v1/community_members?community_id=eq.$encCid&select=*")
                )
                if (memCode in 200..299) {
                    val memArr = JSONArray(memBody.ifBlank { "[]" })
                    memberCount = memArr.length()
                    for (i in 0 until memArr.length()) {
                        val obj = memArr.optJSONObject(i) ?: continue
                        val uid = obj.optString("user_id")
                            .ifBlank { obj.optString("member_id") }
                            .trim().lowercase()
                        if (selfIds.contains(uid)) {
                            isAdminOverride = obj.optBoolean("is_admin", false)
                        }
                    }
                }

                val (cCode, cBody) = execute(
                    buildRequest("/rest/v1/communities?id=eq.$encCid&select=*&limit=1")
                )
                val community = if (cCode in 200..299) {
                    val arr = JSONArray(cBody.ifBlank { "[]" })
                    val obj = arr.optJSONObject(0)
                    if (obj != null) {
                        parseCommunityRow(
                            obj = obj,
                            isAdminOverride = isAdminOverride
                        )
                    } else null
                } else {
                    knownCommunity
                } ?: knownCommunity ?: return@withContext Result.failure(
                    Exception(extractError(cCode, cBody, "Community not found"))
                )

                // Fetch community rooms from chat_rooms
                val (rCode, rBody) = execute(
                    buildRequest("/rest/v1/chat_rooms?community_id=eq.$encCid&select=*&order=created_at.asc")
                )
                if (rCode !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(rCode, rBody, "Failed to load community groups"))
                    )
                }
                val roomsArr = JSONArray(rBody.ifBlank { "[]" })
                val roomIds = mutableListOf<String>()
                for (i in 0 until roomsArr.length()) {
                    val obj = roomsArr.optJSONObject(i) ?: continue
                    val rid = obj.optString("id").trim()
                    if (rid.isNotBlank() && rid != "null") roomIds.add(rid)
                }

                // Determine which of these rooms I've joined via chat_members
                val joinedRoomIds = mutableSetOf<String>()
                if (roomIds.isNotEmpty()) {
                    val inList = roomIds.joinToString(",") { encodeQueryValue(it) }
                    val (jmCode, jmBody) = execute(
                        buildRequest("/rest/v1/chat_members?room_id=in.($inList)&select=room_id,user_id")
                    )
                    if (jmCode in 200..299) {
                        val jmArr = JSONArray(jmBody.ifBlank { "[]" })
                        for (i in 0 until jmArr.length()) {
                            val obj = jmArr.optJSONObject(i) ?: continue
                            val rid = obj.optString("room_id").trim()
                            val uid = obj.optString("user_id")
                                .ifBlank { obj.optString("member_id") }
                                .trim().lowercase()
                            if (rid.isNotBlank() && (uid.isBlank() || selfIds.contains(uid))) {
                                joinedRoomIds.add(rid)
                            }
                        }
                    } else if (jmCode == 400 && jmBody.contains("column", ignoreCase = true)) {
                        val (fbCode, fbBody) = execute(
                            buildRequest("/rest/v1/chat_members?room_id=in.($inList)&select=*")
                        )
                        if (fbCode in 200..299) {
                            val jmArr = JSONArray(fbBody.ifBlank { "[]" })
                            for (i in 0 until jmArr.length()) {
                                val obj = jmArr.optJSONObject(i) ?: continue
                                val rid = obj.optString("room_id").trim()
                                val uid = obj.optString("user_id")
                                    .ifBlank { obj.optString("member_id") }
                                    .trim().lowercase()
                                if (rid.isNotBlank() && (uid.isBlank() || selfIds.contains(uid))) {
                                    joinedRoomIds.add(rid)
                                }
                            }
                        }
                    }
                }

                val parsedRooms = mutableListOf<CommunityRoomDto>()
                for (i in 0 until roomsArr.length()) {
                    val obj = roomsArr.optJSONObject(i) ?: continue
                    val dto = parseCommunityRoomRow(
                        obj = obj,
                        communityIdFallback = cleanCommunity,
                        announcementRoomIdHint = community.announcementRoomId,
                        joinedRoomIds = joinedRoomIds
                    ) ?: continue
                    parsedRooms.add(dto)
                }

                val sortedRooms = sortCommunityRooms(parsedRooms)
                val updatedCommunity = community.copy(
                    memberCount = memberCount ?: community.memberCount,
                    announcementRoomId = community.announcementRoomId
                        ?: sortedRooms.firstOrNull { it.isAnnouncement }?.roomId
                )

                Result.success(
                    CommunityDetailPayload(
                        community = updatedCommunity,
                        rooms = sortedRooms,
                        memberCount = updatedCommunity.memberCount
                    )
                )
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Fetches announcement room IDs and whether the current user is an admin of their owning communities.
     * Returns (allAnnouncementRoomIds, adminAnnouncementRoomIds).
     */
    suspend fun fetchAnnouncementAccessMap(
        currentUserId: String,
        communities: List<CommunityDto>
    ): Pair<Set<String>, Set<String>> = withContext(Dispatchers.IO) {
        if (communities.isEmpty() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext emptySet<String>() to emptySet()
        }
        val allAnnouncementIds = mutableSetOf<String>()
        val adminAnnouncementIds = mutableSetOf<String>()
        val adminCommunityIds = communities.filter { it.isAdmin }.map { it.id }.toSet()

        communities.forEach { c ->
            val aid = c.announcementRoomId
            if (!aid.isNullOrBlank()) {
                allAnnouncementIds.add(aid)
                if (c.isAdmin) adminAnnouncementIds.add(aid)
            }
        }

        runCatching {
            val inList = communities.joinToString(",") { encodeQueryValue(it.id) }
            val (code, body) = execute(
                buildRequest("/rest/v1/chat_rooms?community_id=in.($inList)&select=*")
            )
            if (code in 200..299) {
                val arr = JSONArray(body.ifBlank { "[]" })
                val hintByCid = communities.associate { it.id to it.announcementRoomId }
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val cid = obj.optString("community_id").trim()
                    val dto = parseCommunityRoomRow(
                        obj = obj,
                        communityIdFallback = cid,
                        announcementRoomIdHint = hintByCid[cid]
                    ) ?: continue
                    if (dto.isAnnouncement) {
                        allAnnouncementIds.add(dto.roomId)
                        if (adminCommunityIds.contains(dto.communityId)) {
                            adminAnnouncementIds.add(dto.roomId)
                        }
                    }
                }
            }
        }

        allAnnouncementIds to adminAnnouncementIds
    }
}
