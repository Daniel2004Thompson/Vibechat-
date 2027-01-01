package com.example.data.remote

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URLEncoder
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class StatusRowDto(
    val id: String,
    val userId: String,
    val userName: String,
    val userHandle: String,
    val userAvatarColor: String,
    val content: String,
    val caption: String = "",
    val mediaPath: String? = null,
    val mediaType: String = "text", // "text", "image", or "video"
    val backgroundColor: String = "#065F46",
    val fontStyle: String = "DISPLAY",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val expiresAtMillis: Long = System.currentTimeMillis() + 86_400_000L,
    val reactionsCsv: String = ""
)

data class StatusViewDto(
    val statusId: String,
    val viewerId: String,
    val viewerName: String,
    val viewerHandle: String,
    val viewedAtMillis: Long
)

data class StatusReactionDto(
    val statusId: String,
    val userId: String,
    val emoji: String,
    val createdAtMillis: Long
)

data class UploadedStatusMedia(
    val objectPath: String,
    val mediaType: String // "image" or "video"
)

/**
 * Direct client for Supabase Statuses, Status Views, and private Storage ("status-media").
 * Uses the Supabase publishable key (BuildConfig.SUPABASE_ANON_KEY) and the signed-in user's JWT.
 * Enforces the 40 MB image/video limit on upload and caches signed URLs for playback/viewing.
 */
object SupabaseStatusService {

    const val STATUS_MEDIA_BUCKET = "status-media"
    const val MAX_STATUS_MEDIA_BYTES = 40L * 1024L * 1024L // 40 MB
    const val SIGNED_URL_EXPIRES_SEC = 3600 // 1 hour
    const val STATUS_TTL_MILLIS = 24L * 60L * 60L * 1000L // 24 hours

    const val MEDIA_TYPE_TEXT = "text"
    const val MEDIA_TYPE_IMAGE = "image"
    const val MEDIA_TYPE_VIDEO = "video"

    private data class CachedSignedUrl(val url: String, val expiresAtMillis: Long)

    private val signedUrlCache = ConcurrentHashMap<String, CachedSignedUrl>()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val VIDEO_EXTENSIONS = setOf("mp4", "webm", "mov", "3gp", "mkv", "m4v")
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif")

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(SupabaseSessionManager.tokenRefreshInterceptor)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .build()
    }

    private fun projectBaseUrl(): String =
        SupabaseClientManager.getProjectBaseUrl()
            .ifBlank { BuildConfig.SUPABASE_URL }
            .trimEnd('/')

    private fun sanitizeSegment(raw: String): String =
        raw.trim().replace("[^a-zA-Z0-9_-]".toRegex(), "_")

    private fun attachAuthHeaders(builder: Request.Builder): Request.Builder {
        val anonKey = BuildConfig.SUPABASE_ANON_KEY.trim()
        if (anonKey.isNotBlank()) {
            builder.header("apikey", anonKey)
        }
        SupabaseClientManager.currentAccessToken?.takeIf { it.isNotBlank() }?.let { jwt ->
            builder.header("Authorization", "Bearer $jwt")
        }
        return builder
    }

    private fun extractError(code: Int, body: String, fallback: String): String {
        if (code == 401 && SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return "Please sign in with your account first."
        }
        return SupabaseClientManager.parseSupabaseErrorMessage(body, "$fallback (HTTP $code)")
    }

    fun isStoragePath(pathOrUrl: String?): Boolean {
        if (pathOrUrl.isNullOrBlank()) return false
        val trimmed = pathOrUrl.trim()
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("file://", ignoreCase = true) ||
            trimmed.startsWith("content://", ignoreCase = true) ||
            trimmed.startsWith("data:", ignoreCase = true) ||
            trimmed.startsWith("/")
        ) {
            return false
        }
        return trimmed.contains("/")
    }

    fun isVideoUriOrPath(pathOrUrl: String?, mimeType: String? = null): Boolean {
        if (!mimeType.isNullOrBlank() && mimeType.startsWith("video/", ignoreCase = true)) {
            return true
        }
        val raw = pathOrUrl?.trim()?.substringBefore("?")?.substringBefore("#") ?: return false
        val ext = raw.substringAfterLast(".", "").lowercase()
        return ext in VIDEO_EXTENSIONS
    }

    fun buildObjectPath(userId: String, extension: String): String {
        val safeUser = sanitizeSegment(userId).ifBlank { "user" }
        val ext = extension.trimStart('.').lowercase().ifBlank { "jpg" }
        return "$safeUser/${UUID.randomUUID()}.$ext"
    }

    fun resolveSignedUrlFromResponse(rawJson: String, baseUrl: String = projectBaseUrl()): String? {
        if (rawJson.isBlank()) return null
        val obj = try {
            JSONObject(rawJson)
        } catch (_: Exception) {
            return null
        }
        val rawSigned = obj.optString("signedURL")
            .ifBlank { obj.optString("signedUrl") }
            .takeIf { it.isNotBlank() && it != "null" }
            ?: return null
        if (rawSigned.startsWith("http://") || rawSigned.startsWith("https://")) {
            return rawSigned
        }
        val normalizedBase = baseUrl.trimEnd('/')
        val normalizedPath = if (rawSigned.startsWith("/")) rawSigned else "/$rawSigned"
        return if (normalizedPath.startsWith("/storage/v1/")) {
            "$normalizedBase$normalizedPath"
        } else {
            "$normalizedBase/storage/v1$normalizedPath"
        }
    }

    private fun parseEpochMillis(obj: JSONObject, millisKey: String, isoKey: String, fallback: Long): Long {
        val millis = obj.optLong(millisKey, -1L)
        if (millis > 0L) return millis
        val iso = obj.optString(isoKey).takeIf { it.isNotBlank() && it != "null" } ?: return fallback
        return try {
            Instant.parse(iso).toEpochMilli()
        } catch (_: Exception) {
            fallback
        }
    }

    fun parseStatusRow(obj: JSONObject): StatusRowDto? {
        val id = obj.optString("id").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val userId = obj.optString("user_id").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val now = System.currentTimeMillis()
        val createdAtMillis = parseEpochMillis(obj, "created_at_millis", "created_at", now)
        val expiresAtMillis = parseEpochMillis(obj, "expires_at_millis", "expires_at", createdAtMillis + STATUS_TTL_MILLIS)
        val rawMedia = obj.optString("media_path")
            .ifBlank { obj.optString("media_uri") }
            .takeIf { it.isNotBlank() && it != "null" }
        val explicitType = obj.optString("media_type").lowercase().trim()
        val mediaType = when {
            explicitType == MEDIA_TYPE_VIDEO || explicitType == MEDIA_TYPE_IMAGE || explicitType == MEDIA_TYPE_TEXT -> explicitType
            rawMedia != null && isVideoUriOrPath(rawMedia) -> MEDIA_TYPE_VIDEO
            rawMedia != null -> MEDIA_TYPE_IMAGE
            else -> MEDIA_TYPE_TEXT
        }
        return StatusRowDto(
            id = id,
            userId = userId,
            userName = obj.optString("user_name").ifBlank { "VibeChat User" },
            userHandle = obj.optString("user_handle").ifBlank { "user" },
            userAvatarColor = obj.optString("user_avatar_color").ifBlank { "#065F46" },
            content = obj.optString("content"),
            caption = obj.optString("caption"),
            mediaPath = rawMedia,
            mediaType = mediaType,
            backgroundColor = obj.optString("background_color").ifBlank { "#065F46" },
            fontStyle = obj.optString("font_style").ifBlank { "DISPLAY" },
            createdAtMillis = createdAtMillis,
            expiresAtMillis = expiresAtMillis,
            reactionsCsv = obj.optString("reactions_csv")
        )
    }

    fun parseStatusViewRow(obj: JSONObject): StatusViewDto? {
        val statusId = obj.optString("status_id").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val viewerId = obj.optString("viewer_id").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val viewedAtMillis = parseEpochMillis(obj, "viewed_at_millis", "viewed_at", System.currentTimeMillis())
        return StatusViewDto(
            statusId = statusId,
            viewerId = viewerId,
            viewerName = obj.optString("viewer_name").ifBlank { "VibeChat User" },
            viewerHandle = obj.optString("viewer_handle"),
            viewedAtMillis = viewedAtMillis
        )
    }

    fun parseStatusReactionRow(obj: JSONObject): StatusReactionDto? {
        val statusId = obj.optString("status_id").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val userId = obj.optString("user_id").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val emoji = obj.optString("emoji").trim().takeIf { it.isNotBlank() && it != "null" } ?: return null
        val createdAtMillis = parseEpochMillis(obj, "created_at_millis", "created_at", System.currentTimeMillis())
        return StatusReactionDto(
            statusId = statusId,
            userId = userId,
            emoji = emoji,
            createdAtMillis = createdAtMillis
        )
    }

    private fun readBytesWithLimit(inputStream: InputStream, maxBytes: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = inputStream.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun resolveMimeAndExtension(context: Context, uri: Uri): Pair<String, String>? {
        val resolverMime = try {
            context.contentResolver.getType(uri)?.lowercase()
        } catch (_: Exception) {
            null
        }
        val pathExt = uri.lastPathSegment
            ?.substringBefore("?")
            ?.substringAfterLast(".", "")
            ?.lowercase()
            .orEmpty()

        val mime = when {
            resolverMime != null && (resolverMime.startsWith("image/") || resolverMime.startsWith("video/")) -> resolverMime
            pathExt in VIDEO_EXTENSIONS -> when (pathExt) {
                "webm" -> "video/webm"
                "mov" -> "video/quicktime"
                "3gp" -> "video/3gpp"
                "mkv" -> "video/x-matroska"
                else -> "video/mp4"
            }
            pathExt in IMAGE_EXTENSIONS -> when (pathExt) {
                "png" -> "image/png"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "heic" -> "image/heic"
                "heif" -> "image/heif"
                else -> "image/jpeg"
            }
            else -> return null
        }

        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
            ?.lowercase()
            ?.takeIf { it.isNotBlank() }
            ?: pathExt.takeIf { it in IMAGE_EXTENSIONS || it in VIDEO_EXTENSIONS }
            ?: if (mime.startsWith("video/")) "mp4" else "jpg"

        return mime to ext
    }

    /**
     * Uploads an image or video (max 40 MB) to the private "status-media" Storage bucket
     * under "{userId}/{uuid}.{ext}" and returns the stored object path and media type.
     */
    suspend fun uploadStatusMedia(
        context: Context,
        userId: String,
        mediaUriString: String
    ): Result<UploadedStatusMedia> = withContext(Dispatchers.IO) {
        val cleanUserId = userId.trim()
        if (!SupabaseChatService.isUuid(cleanUserId)) {
            return@withContext Result.failure(Exception("Cannot upload status media: valid user ID is unavailable."))
        }
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to post media statuses."))
        }
        val uri = try {
            Uri.parse(mediaUriString.trim())
        } catch (_: Exception) {
            return@withContext Result.failure(Exception("Selected media URI is invalid."))
        }
        val (mime, ext) = resolveMimeAndExtension(context, uri)
            ?: return@withContext Result.failure(Exception("Only image and video files are allowed for statuses."))

        val bytes = try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(Exception("Could not open the selected media file."))
            stream.use { readBytesWithLimit(it, MAX_STATUS_MEDIA_BYTES) }
                ?: return@withContext Result.failure(Exception("Status media must be 40 MB or smaller."))
        } catch (e: Exception) {
            return@withContext Result.failure(Exception(e.localizedMessage ?: "Failed to read selected media file."))
        }
        if (bytes.isEmpty()) {
            return@withContext Result.failure(Exception("Selected media file is empty."))
        }

        val objectPath = buildObjectPath(cleanUserId, ext)
        val mediaType = if (mime.startsWith("video/")) MEDIA_TYPE_VIDEO else MEDIA_TYPE_IMAGE

        try {
            val request = attachAuthHeaders(
                Request.Builder()
                    .url("${projectBaseUrl()}/storage/v1/object/$STATUS_MEDIA_BUCKET/$objectPath")
                    .header("x-upsert", "false")
                    .post(bytes.toRequestBody(mime.toMediaType()))
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code in 200..299) {
                    Result.success(UploadedStatusMedia(objectPath = objectPath, mediaType = mediaType))
                } else {
                    Result.failure(Exception(extractError(resp.code, body, "Could not upload status media")))
                }
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to upload status media."))
        }
    }

    /**
     * Requests (or returns a cached valid) signed URL for viewing/playing private status media.
     */
    suspend fun createSignedMediaUrl(
        objectPath: String,
        expiresInSec: Int = SIGNED_URL_EXPIRES_SEC
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanPath = objectPath.trim().trimStart('/')
        if (cleanPath.isBlank()) {
            return@withContext Result.failure(Exception("Status media path is missing."))
        }
        val now = System.currentTimeMillis()
        signedUrlCache[cleanPath]?.let { cached ->
            if (cached.expiresAtMillis - 60_000L > now) {
                return@withContext Result.success(cached.url)
            }
        }
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to view status media."))
        }

        try {
            val payload = JSONObject().put("expiresIn", expiresInSec).toString()
            val request = attachAuthHeaders(
                Request.Builder()
                    .url("${projectBaseUrl()}/storage/v1/object/sign/$STATUS_MEDIA_BUCKET/$cleanPath")
                    .header("Content-Type", "application/json")
                    .post(payload.toRequestBody(jsonMediaType))
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(resp.code, body, "Status media is unavailable or expired"))
                    )
                }
                val signedUrl = resolveSignedUrlFromResponse(body)
                    ?: return@withContext Result.failure(Exception("Could not create signed URL for status media."))
                signedUrlCache[cleanPath] = CachedSignedUrl(
                    url = signedUrl,
                    expiresAtMillis = now + expiresInSec * 1000L
                )
                Result.success(signedUrl)
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to load status media."))
        }
    }

    suspend fun deleteStatusMedia(objectPath: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanPath = objectPath.trim().trimStart('/')
        if (cleanPath.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.success(Unit)
        }
        try {
            val request = attachAuthHeaders(
                Request.Builder()
                    .url("${projectBaseUrl()}/storage/v1/object/$STATUS_MEDIA_BUCKET/$cleanPath")
                    .delete()
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                signedUrlCache.remove(cleanPath)
                if (resp.code in 200..299 || resp.code == 404) {
                    Result.success(Unit)
                } else {
                    val body = resp.body?.string().orEmpty()
                    Result.failure(Exception(extractError(resp.code, body, "Could not delete status media")))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createStatus(
        userId: String,
        userName: String,
        userHandle: String,
        userAvatarColor: String,
        content: String,
        caption: String,
        mediaPath: String?,
        mediaType: String,
        backgroundColor: String,
        fontStyle: String
    ): Result<StatusRowDto> = withContext(Dispatchers.IO) {
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to post a status."))
        }
        val cleanUserId = userId.trim()
        if (!SupabaseChatService.isUuid(cleanUserId)) {
            return@withContext Result.failure(Exception("Cannot post status: valid user ID is unavailable."))
        }
        val now = System.currentTimeMillis()
        val expires = now + STATUS_TTL_MILLIS
        val statusId = "status_${UUID.randomUUID()}"
        val cleanHandle = if (userHandle.startsWith("@")) userHandle else "@$userHandle"
        val resolvedType = mediaType.lowercase().ifBlank {
            if (!mediaPath.isNullOrBlank()) MEDIA_TYPE_IMAGE else MEDIA_TYPE_TEXT
        }

        try {
            val payload = JSONObject().apply {
                put("id", statusId)
                put("user_id", cleanUserId)
                put("user_name", userName)
                put("user_handle", cleanHandle)
                put("user_avatar_color", userAvatarColor)
                put("content", content.trim())
                put("caption", caption.trim())
                if (!mediaPath.isNullOrBlank()) {
                    put("media_uri", mediaPath)
                    put("media_path", mediaPath)
                } else {
                    put("media_uri", JSONObject.NULL)
                    put("media_path", JSONObject.NULL)
                }
                put("media_type", resolvedType)
                put("background_color", backgroundColor)
                put("font_style", fontStyle)
                put("created_at", Instant.ofEpochMilli(now).toString())
                put("expires_at", Instant.ofEpochMilli(expires).toString())
                put("created_at_millis", now)
                put("expires_at_millis", expires)
            }.toString()

            val request = attachAuthHeaders(
                Request.Builder()
                    .url("${projectBaseUrl()}/rest/v1/statuses")
                    .header("Content-Type", "application/json")
                    .header("Prefer", "return=representation")
                    .post(payload.toRequestBody(jsonMediaType))
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(resp.code, body, "Could not post status"))
                    )
                }
                val parsed = try {
                    val trimmed = body.trim()
                    if (trimmed.startsWith("[")) {
                        val arr = JSONArray(trimmed)
                        if (arr.length() > 0) arr.optJSONObject(0)?.let(::parseStatusRow) else null
                    } else if (trimmed.startsWith("{")) {
                        parseStatusRow(JSONObject(trimmed))
                    } else null
                } catch (_: Exception) {
                    null
                }
                Result.success(
                    parsed ?: StatusRowDto(
                        id = statusId,
                        userId = cleanUserId,
                        userName = userName,
                        userHandle = cleanHandle,
                        userAvatarColor = userAvatarColor,
                        content = content.trim(),
                        caption = caption.trim(),
                        mediaPath = mediaPath,
                        mediaType = resolvedType,
                        backgroundColor = backgroundColor,
                        fontStyle = fontStyle,
                        createdAtMillis = now,
                        expiresAtMillis = expires
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to post status."))
        }
    }

    /**
     * Fetches all active statuses visible to the signed-in user.
     * Supabase RLS enforces:
     *  - expires_at > now() (24-hour expiry)
     *  - viewer is the owner or shares a 1-on-1 chat with the owner
     *  - no block exists in either direction
     */
    suspend fun fetchActiveStatuses(): Result<List<StatusRowDto>> = withContext(Dispatchers.IO) {
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to view statuses."))
        }
        try {
            val request = attachAuthHeaders(
                Request.Builder()
                    .url("${projectBaseUrl()}/rest/v1/statuses?select=*&order=created_at_millis.desc")
                    .get()
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(resp.code, body, "Could not load statuses"))
                    )
                }
                val arr = JSONArray(body.ifBlank { "[]" })
                val now = System.currentTimeMillis()
                val list = buildList {
                    for (i in 0 until arr.length()) {
                        val row = arr.optJSONObject(i)?.let(::parseStatusRow) ?: continue
                        if (row.expiresAtMillis > now) {
                            add(row)
                        }
                    }
                }
                Result.success(list)
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to load statuses."))
        }
    }

    suspend fun deleteStatus(statusId: String, mediaPath: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        if (statusId.isBlank()) {
            return@withContext Result.failure(Exception("Status ID is missing."))
        }
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to delete your status."))
        }
        try {
            val encodedId = URLEncoder.encode(statusId, "UTF-8")
            val request = attachAuthHeaders(
                Request.Builder()
                    .url("${projectBaseUrl()}/rest/v1/statuses?id=eq.$encodedId")
                    .delete()
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(resp.code, body, "Could not delete status"))
                    )
                }
            }
            if (isStoragePath(mediaPath)) {
                deleteStatusMedia(mediaPath!!)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to delete status."))
        }
    }

    /**
     * Records a view once per (status_id, viewer_id) pair using ignore-duplicates.
     */
    suspend fun recordStatusView(
        statusId: String,
        viewerId: String,
        viewerName: String,
        viewerHandle: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (statusId.isBlank() || !SupabaseChatService.isUuid(viewerId) || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.success(Unit)
        }
        try {
            val payload = JSONObject().apply {
                put("status_id", statusId)
                put("viewer_id", viewerId.trim())
                put("viewer_name", viewerName.ifBlank { "VibeChat User" })
                put("viewer_handle", viewerHandle.removePrefix("@"))
            }.toString()

            val request = attachAuthHeaders(
                Request.Builder()
                    .url("${projectBaseUrl()}/rest/v1/status_views?on_conflict=status_id,viewer_id")
                    .header("Content-Type", "application/json")
                    .header("Prefer", "resolution=ignore-duplicates,return=minimal")
                    .post(payload.toRequestBody(jsonMediaType))
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                if (resp.code in 200..299 || resp.code == 409) {
                    Result.success(Unit)
                } else {
                    val body = resp.body?.string().orEmpty()
                    Result.failure(Exception(extractError(resp.code, body, "Could not record status view")))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Fetches the viewer list for a status. RLS ensures only the status owner receives rows.
     */
    suspend fun fetchStatusViewers(statusId: String): Result<List<StatusViewDto>> = withContext(Dispatchers.IO) {
        if (statusId.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.success(emptyList())
        }
        try {
            val encodedId = URLEncoder.encode(statusId, "UTF-8")
            val request = attachAuthHeaders(
                Request.Builder()
                    .url("${projectBaseUrl()}/rest/v1/status_views?status_id=eq.$encodedId&select=*&order=viewed_at.desc")
                    .get()
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(resp.code, body, "Could not load status viewers"))
                    )
                }
                val arr = JSONArray(body.ifBlank { "[]" })
                val viewers = buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let(::parseStatusViewRow)?.let(::add)
                    }
                }.distinctBy { it.viewerId }
                Result.success(viewers)
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to load status viewers."))
        }
    }

    /**
     * Upserts the signed-in user's emoji reaction in public.status_reactions (one row per status_id, user_id).
     */
    suspend fun upsertStatusReaction(
        statusId: String,
        userId: String,
        emoji: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanEmoji = emoji.trim()
        val cleanUserId = userId.trim()
        if (statusId.isBlank() || !SupabaseChatService.isUuid(cleanUserId) || cleanEmoji.isBlank()) {
            return@withContext Result.failure(Exception("Cannot save reaction: valid user ID is unavailable."))
        }
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to react to statuses."))
        }
        try {
            val payload = JSONObject().apply {
                put("status_id", statusId)
                put("user_id", cleanUserId)
                put("emoji", cleanEmoji)
            }.toString()

            val request = attachAuthHeaders(
                Request.Builder()
                    .url("${projectBaseUrl()}/rest/v1/status_reactions?on_conflict=status_id,user_id")
                    .header("Content-Type", "application/json")
                    .header("Prefer", "resolution=merge-duplicates,return=minimal")
                    .post(payload.toRequestBody(jsonMediaType))
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                if (resp.code in 200..299) {
                    Result.success(Unit)
                } else {
                    val body = resp.body?.string().orEmpty()
                    Result.failure(Exception(extractError(resp.code, body, "Could not save reaction")))
                }
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to save reaction."))
        }
    }

    /**
     * Fetches reactions for a batch of active status IDs from public.status_reactions.
     */
    suspend fun fetchStatusReactions(
        statusIds: List<String>
    ): Result<Map<String, List<StatusReactionDto>>> = withContext(Dispatchers.IO) {
        val cleanIds = statusIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isEmpty() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.success(emptyMap())
        }
        try {
            val inList = cleanIds.joinToString(",") { URLEncoder.encode(it, "UTF-8") }
            val request = attachAuthHeaders(
                Request.Builder()
                    .url("${projectBaseUrl()}/rest/v1/status_reactions?status_id=in.($inList)&select=*&order=created_at.desc")
                    .get()
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(resp.code, body, "Could not load status reactions"))
                    )
                }
                val arr = JSONArray(body.ifBlank { "[]" })
                val grouped = mutableMapOf<String, MutableList<StatusReactionDto>>()
                for (i in 0 until arr.length()) {
                    val row = arr.optJSONObject(i)?.let(::parseStatusReactionRow) ?: continue
                    grouped.getOrPut(row.statusId) { mutableListOf() }.add(row)
                }
                Result.success(grouped)
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to load status reactions."))
        }
    }

    suspend fun fetchStatusReactionsForStatus(
        statusId: String
    ): Result<List<StatusReactionDto>> =
        fetchStatusReactions(listOf(statusId)).map { it[statusId].orEmpty() }

    fun clearCache() {
        signedUrlCache.clear()
    }
}
