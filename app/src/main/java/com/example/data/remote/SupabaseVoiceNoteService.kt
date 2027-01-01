package com.example.data.remote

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
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Handles private Supabase Storage ("voice-notes" bucket) uploads and signed playback URLs
 * using the app's existing Supabase client and Auth JWT session.
 */
object SupabaseVoiceNoteService {

    const val VOICE_NOTES_BUCKET = "voice-notes"
    const val MAX_VOICE_NOTE_BYTES = 40 * 1024 * 1024 // 40 MB
    const val SIGNED_URL_EXPIRES_SEC = 3600 // 1 hour

    private data class CachedSignedUrl(val url: String, val expiresAtMillis: Long)

    private val signedUrlCache = ConcurrentHashMap<String, CachedSignedUrl>()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val audioMediaType = "audio/mp4".toMediaType()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(SupabaseSessionManager.tokenRefreshInterceptor)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .build()
    }

    private fun projectBaseUrl(): String =
        SupabaseClientManager.getProjectBaseUrl().trimEnd('/')

    private fun sanitizeSegment(raw: String): String =
        raw.trim().replace("[^a-zA-Z0-9_-]".toRegex(), "_")

    private fun extractError(code: Int, body: String, fallback: String): String {
        if (code == 401 && SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return "Please sign in with your account first."
        }
        return SupabaseClientManager.parseSupabaseErrorMessage(body, "$fallback (HTTP $code)")
    }

    /**
     * Returns true when [pathOrUrl] looks like a private Storage object path
     * (e.g. "roomId/userId/uuid.m4a") rather than a local file URI or HTTP URL.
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

    fun buildObjectPath(roomId: String, userId: String, extension: String = "m4a"): String {
        val safeRoom = sanitizeSegment(roomId)
        val safeUser = sanitizeSegment(userId)
        val ext = extension.trimStart('.').ifBlank { "m4a" }.lowercase()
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
     * Uploads a recorded audio file to the private "voice-notes" bucket under
     * "{roomId}/{userId}/{uuid}.m4a" and returns the stored object path.
     */
    suspend fun uploadVoiceNote(
        roomId: String,
        userId: String,
        audioFile: File
    ): Result<String> = withContext(Dispatchers.IO) {
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to send voice notes."))
        }
        if (!audioFile.exists() || !audioFile.isFile || audioFile.length() <= 0L) {
            return@withContext Result.failure(Exception("Recorded audio file is missing or empty."))
        }
        if (audioFile.length() > MAX_VOICE_NOTE_BYTES) {
            return@withContext Result.failure(Exception("Voice note must be under 40 MB."))
        }
        if (!SupabaseChatService.isUuid(roomId) || !SupabaseChatService.isUuid(userId)) {
            return@withContext Result.failure(Exception("Cannot upload voice note: valid chat or user ID is missing."))
        }

        val ext = audioFile.extension.ifBlank { "m4a" }
        val objectPath = buildObjectPath(roomId, userId, ext)
        val mime = when (ext.lowercase()) {
            "aac" -> "audio/aac".toMediaType()
            "mp3" -> "audio/mpeg".toMediaType()
            "ogg" -> "audio/ogg".toMediaType()
            "webm" -> "audio/webm".toMediaType()
            "wav" -> "audio/wav".toMediaType()
            else -> audioMediaType
        }

        try {
            val builder = Request.Builder()
                .url("${projectBaseUrl()}/storage/v1/object/$VOICE_NOTES_BUCKET/$objectPath")
                .header("x-upsert", "false")
                .post(audioFile.asRequestBody(mime))

            val anonKey = BuildConfig.SUPABASE_ANON_KEY
            if (anonKey.isNotBlank()) builder.header("apikey", anonKey)
            SupabaseClientManager.currentAccessToken?.takeIf { it.isNotBlank() }?.let {
                builder.header("Authorization", "Bearer $it")
            }

            httpClient.newCall(builder.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code in 200..299) {
                    Result.success(objectPath)
                } else {
                    Result.failure(Exception(extractError(resp.code, body, "Could not upload voice note")))
                }
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to upload voice note."))
        }
    }

    /**
     * Generates (or returns a valid cached) signed URL for playing a private voice note.
     */
    suspend fun createSignedPlaybackUrl(
        objectPath: String,
        expiresInSec: Int = SIGNED_URL_EXPIRES_SEC
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanPath = objectPath.trim().trimStart('/')
        if (cleanPath.isBlank()) {
            return@withContext Result.failure(Exception("Voice note path is missing."))
        }
        val now = System.currentTimeMillis()
        signedUrlCache[cleanPath]?.let { cached ->
            if (cached.expiresAtMillis - 60_000L > now) {
                return@withContext Result.success(cached.url)
            }
        }
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to play voice notes."))
        }

        try {
            val payload = JSONObject().put("expiresIn", expiresInSec).toString()
            val builder = Request.Builder()
                .url("${projectBaseUrl()}/storage/v1/object/sign/$VOICE_NOTES_BUCKET/$cleanPath")
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody(jsonMediaType))

            val anonKey = BuildConfig.SUPABASE_ANON_KEY
            if (anonKey.isNotBlank()) builder.header("apikey", anonKey)
            SupabaseClientManager.currentAccessToken?.takeIf { it.isNotBlank() }?.let {
                builder.header("Authorization", "Bearer $it")
            }

            httpClient.newCall(builder.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code !in 200..299) {
                    return@withContext Result.failure(
                        Exception(extractError(resp.code, body, "Could not access voice note"))
                    )
                }
                val signedUrl = resolveSignedUrlFromResponse(body)
                    ?: return@withContext Result.failure(Exception("Supabase did not return a playable voice note URL."))
                signedUrlCache[cleanPath] = CachedSignedUrl(
                    url = signedUrl,
                    expiresAtMillis = now + expiresInSec * 1000L
                )
                Result.success(signedUrl)
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to load voice note."))
        }
    }

    /**
     * Best-effort cleanup if saving the chat_messages row fails after uploading the audio file.
     */
    suspend fun deleteVoiceNote(objectPath: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanPath = objectPath.trim().trimStart('/')
        if (cleanPath.isBlank() || SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.success(Unit)
        }
        try {
            val builder = Request.Builder()
                .url("${projectBaseUrl()}/storage/v1/object/$VOICE_NOTES_BUCKET/$cleanPath")
                .delete()
            val anonKey = BuildConfig.SUPABASE_ANON_KEY
            if (anonKey.isNotBlank()) builder.header("apikey", anonKey)
            SupabaseClientManager.currentAccessToken?.takeIf { it.isNotBlank() }?.let {
                builder.header("Authorization", "Bearer $it")
            }
            httpClient.newCall(builder.build()).execute().use { resp ->
                signedUrlCache.remove(cleanPath)
                if (resp.code in 200..299 || resp.code == 404) {
                    Result.success(Unit)
                } else {
                    val body = resp.body?.string().orEmpty()
                    Result.failure(Exception(extractError(resp.code, body, "Could not delete voice note")))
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
