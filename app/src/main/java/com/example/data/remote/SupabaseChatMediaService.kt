package com.example.data.remote

import android.content.Context
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Handles private Supabase Storage ("chat-media" bucket) uploads, signed URLs,
 * and authenticated downloads for chat photos and files.
 *
 * Object path format: "{roomId}/{userId}/{uuid}.{ext}"
 * Reuses the app's existing Supabase URL, publishable key, and signed-in JWT.
 */
object SupabaseChatMediaService {

    const val CHAT_MEDIA_BUCKET = "chat-media"
    const val MAX_MEDIA_BYTES = 40L * 1024L * 1024L // 40 MB
    const val SIGNED_URL_EXPIRES_SEC = 3600 // 1 hour

    private data class CachedSignedUrl(val url: String, val expiresAtMillis: Long)

    private val signedUrlCache = ConcurrentHashMap<String, CachedSignedUrl>()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val octetStreamMediaType = "application/octet-stream".toMediaType()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(SupabaseSessionManager.tokenRefreshInterceptor)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .build()
    }

    private fun projectBaseUrl(): String =
        SupabaseClientManager.getProjectBaseUrl().trimEnd('/')

    private fun sanitizeSegment(raw: String): String =
        raw.trim().replace("[^a-zA-Z0-9_-]".toRegex(), "_")

    private fun sanitizeFileName(raw: String): String =
        raw.trim().replace("[\\\\/:*?\"<>|]".toRegex(), "_").ifBlank { "attachment" }

    private fun extractError(code: Int, body: String, fallback: String): String {
        if (code == 401 && SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return "Please sign in with your account first."
        }
        return SupabaseClientManager.parseSupabaseErrorMessage(body, "$fallback (HTTP $code)")
    }

    private fun attachAuthHeaders(builder: Request.Builder): Request.Builder {
        val anonKey = BuildConfig.SUPABASE_ANON_KEY
        if (anonKey.isNotBlank()) builder.header("apikey", anonKey)
        SupabaseClientManager.currentAccessToken?.takeIf { it.isNotBlank() }?.let {
            builder.header("Authorization", "Bearer $it")
        }
        return builder
    }

    /**
     * Returns true when [pathOrUrl] looks like a private Storage object path
     * (e.g. "roomUuid/userUuid/fileUuid.jpg") rather than a local file URI or HTTP URL.
     */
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

    fun buildObjectPath(roomId: String, userId: String, extension: String): String {
        val safeRoom = sanitizeSegment(roomId)
        val safeUser = sanitizeSegment(userId)
        val ext = extension.trim().trimStart('.').lowercase()
            .replace("[^a-z0-9]".toRegex(), "")
            .ifBlank { "bin" }
        return "$safeRoom/$safeUser/${UUID.randomUUID()}.$ext"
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

    /**
     * Uploads a local photo or file to the private "chat-media" bucket under
     * "{roomId}/{userId}/{uuid}.{ext}" and returns the stored object path.
     */
    suspend fun uploadMediaFile(
        roomId: String,
        userId: String,
        file: File,
        mimeType: String?
    ): Result<String> = withContext(Dispatchers.IO) {
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to send photos and files."))
        }
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            return@withContext Result.failure(Exception("Selected file is missing or empty."))
        }
        if (file.length() > MAX_MEDIA_BYTES) {
            return@withContext Result.failure(Exception("File must be 40 MB or smaller."))
        }
        if (!SupabaseChatService.isUuid(roomId) || !SupabaseChatService.isUuid(userId)) {
            return@withContext Result.failure(Exception("Cannot upload file: valid chat or user ID is missing."))
        }

        val ext = file.extension.ifBlank {
            when (mimeType?.lowercase()?.substringBefore(';')) {
                "image/jpeg" -> "jpg"
                "image/png" -> "png"
                "image/webp" -> "webp"
                "image/gif" -> "gif"
                "application/pdf" -> "pdf"
                else -> "bin"
            }
        }
        val objectPath = buildObjectPath(roomId, userId, ext)
        val contentType = mimeType
            ?.trim()
            ?.takeIf { it.isNotBlank() && it.contains("/") }
            ?.let { runCatching { it.toMediaType() }.getOrNull() }
            ?: octetStreamMediaType

        try {
            val request = attachAuthHeaders(
                Request.Builder()
                    .url("${projectBaseUrl()}/storage/v1/object/$CHAT_MEDIA_BUCKET/$objectPath")
                    .header("x-upsert", "false")
                    .post(file.asRequestBody(contentType))
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code in 200..299) {
                    Result.success(objectPath)
                } else {
                    Result.failure(Exception(extractError(resp.code, body, "Could not upload file")))
                }
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to upload file."))
        }
    }

    /**
     * Generates (or returns a valid cached) signed URL for viewing/downloading a private chat file.
     */
    suspend fun createSignedUrl(
        objectPath: String,
        expiresInSec: Int = SIGNED_URL_EXPIRES_SEC
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanPath = objectPath.trim().trimStart('/')
        if (cleanPath.isBlank()) {
            return@withContext Result.failure(Exception("Media path is missing."))
        }
        val now = System.currentTimeMillis()
        signedUrlCache[cleanPath]?.let { cached ->
            if (cached.expiresAtMillis - 60_000L > now) {
                return@withContext Result.success(cached.url)
            }
        }
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to view shared media."))
        }

        try {
            val payload = JSONObject().put("expiresIn", expiresInSec).toString()
            val request = attachAuthHeaders(
                Request.Builder()
                    .url("${projectBaseUrl()}/storage/v1/object/sign/$CHAT_MEDIA_BUCKET/$cleanPath")
                    .header("Content-Type", "application/json")
                    .post(payload.toRequestBody(jsonMediaType))
            ).build()

            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(resp.code, body, "Could not access shared file"))
                    )
                }
                val signedUrl = resolveSignedUrlFromResponse(body)
                    ?: return@withContext Result.failure(Exception("Supabase did not return a signed URL."))
                signedUrlCache[cleanPath] = CachedSignedUrl(
                    url = signedUrl,
                    expiresAtMillis = now + expiresInSec * 1000L
                )
                Result.success(signedUrl)
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to load shared file."))
        }
    }

    /**
     * Downloads a private chat-media object via a signed URL into the app cache directory
     * so Android's FileProvider can open it with an external viewer.
     */
    suspend fun downloadToCache(
        context: Context,
        objectPath: String,
        displayName: String
    ): Result<File> = withContext(Dispatchers.IO) {
        val cleanPath = objectPath.trim().trimStart('/')
        val cacheDir = File(context.cacheDir, "chat_media_downloads").apply { mkdirs() }
        val ext = cleanPath.substringAfterLast('.', "")
        val baseName = sanitizeFileName(displayName)
        val fileName = if (ext.isNotBlank() && !baseName.endsWith(".$ext", ignoreCase = true)) {
            "$baseName.$ext"
        } else {
            baseName
        }
        val destFile = File(cacheDir, "${cleanPath.hashCode().toUInt()}_$fileName")
        if (destFile.exists() && destFile.length() > 0L) {
            return@withContext Result.success(destFile)
        }

        val signedUrl = createSignedUrl(cleanPath).getOrElse { return@withContext Result.failure(it) }
        try {
            val req = Request.Builder().url(signedUrl).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.code !in 200..299) {
                    return@withContext Result.failure(Exception("Could not download file (HTTP ${resp.code})."))
                }
                val body = resp.body ?: return@withContext Result.failure(Exception("Downloaded file was empty."))
                val tempFile = File(cacheDir, "${destFile.name}.part")
                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        input.copyTo(output)
                    }
                }
                if (tempFile.length() <= 0L) {
                    tempFile.delete()
                    return@withContext Result.failure(Exception("Downloaded file was empty."))
                }
                if (destFile.exists()) destFile.delete()
                if (!tempFile.renameTo(destFile)) {
                    tempFile.copyTo(destFile, overwrite = true)
                    tempFile.delete()
                }
                Result.success(destFile)
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to download file."))
        }
    }

    /**
     * Best-effort cleanup if inserting the chat_messages row fails after uploading the file.
     */
    suspend fun deleteMedia(objectPath: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanPath = objectPath.trim().trimStart('/')
        if (cleanPath.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.success(Unit)
        }
        try {
            val request = attachAuthHeaders(
                Request.Builder()
                    .url("${projectBaseUrl()}/storage/v1/object/$CHAT_MEDIA_BUCKET/$cleanPath")
                    .delete()
            ).build()
            httpClient.newCall(request).execute().use { resp ->
                signedUrlCache.remove(cleanPath)
                if (resp.code in 200..299 || resp.code == 404) {
                    Result.success(Unit)
                } else {
                    val body = resp.body?.string().orEmpty()
                    Result.failure(Exception(extractError(resp.code, body, "Could not delete uploaded file")))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun clearCache() {
        signedUrlCache.clear()
    }
}
