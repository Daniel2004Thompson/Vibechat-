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
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Connects existing VibeChat profile picture buttons to Supabase Storage ("avatars" bucket)
 * and the public.users.avatar_url column using the app's existing Supabase client & Auth JWT.
 * A database trigger copies users.avatar_url to chat_profiles.avatar_url.
 */
object SupabaseAvatarService {

    const val AVATARS_BUCKET = "avatars"
    const val MAX_AVATAR_BYTES = 5 * 1024 * 1024 // 5 MB

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val jpegMediaType = "image/jpeg".toMediaType()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(SupabaseSessionManager.tokenRefreshInterceptor)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private fun projectBaseUrl(): String =
        SupabaseClientManager.getProjectBaseUrl().trimEnd('/')

    private fun restBaseUrl(): String =
        SupabaseClientManager.rawUrl.trimEnd('/')
            .ifBlank { SupabaseClientManager.DEFAULT_ACCESS_POINT_URL }

    private fun sanitizeFolderName(userId: String): String =
        userId.trim().replace("[^a-zA-Z0-9_-]".toRegex(), "_")

    private fun encodeQueryValue(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    private fun extractError(code: Int, body: String, fallback: String): String {
        if (code == 401 && SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return "Please sign in with your account first."
        }
        return SupabaseClientManager.parseSupabaseErrorMessage(body, "$fallback (HTTP $code)")
    }

    private fun buildRestRequest(
        pathAndQuery: String,
        method: String = "GET",
        jsonBody: String? = null,
        preferHeader: String? = null
    ): Request {
        val normalizedPath = if (pathAndQuery.startsWith("/")) pathAndQuery else "/$pathAndQuery"
        val builder = Request.Builder()
            .url("${restBaseUrl()}$normalizedPath")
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
            "PATCH" -> builder.patch(body ?: "{}".toRequestBody(jsonMediaType))
            "DELETE" -> builder.delete(body)
            else -> builder.get()
        }
        return builder.build()
    }

    private fun buildStorageRequest(
        objectPath: String,
        method: String,
        jpegBytes: ByteArray? = null,
        upsert: Boolean = true
    ): Request {
        val cleanPath = objectPath.trimStart('/')
        val builder = Request.Builder()
            .url("${projectBaseUrl()}/storage/v1/object/$AVATARS_BUCKET/$cleanPath")

        val anonKey = BuildConfig.SUPABASE_ANON_KEY
        if (anonKey.isNotBlank()) {
            builder.header("apikey", anonKey)
        }
        val token = SupabaseClientManager.currentAccessToken
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        if (upsert && method.equals("POST", ignoreCase = true)) {
            builder.header("x-upsert", "true")
        }

        when (method.uppercase()) {
            "POST" -> builder.post((jpegBytes ?: ByteArray(0)).toRequestBody(jpegMediaType))
            "PUT" -> builder.put((jpegBytes ?: ByteArray(0)).toRequestBody(jpegMediaType))
            "DELETE" -> builder.delete()
            else -> builder.get()
        }
        return builder.build()
    }

    private fun execute(request: Request): Pair<Int, String> {
        httpClient.newCall(request).execute().use { resp ->
            return resp.code to resp.body?.string().orEmpty()
        }
    }

    fun buildPublicAvatarUrl(objectPath: String, cacheBustMillis: Long = System.currentTimeMillis()): String {
        val cleanPath = objectPath.trimStart('/')
        return "${projectBaseUrl()}/storage/v1/object/public/$AVATARS_BUCKET/$cleanPath?t=$cacheBustMillis"
    }

    fun extractStorageObjectPath(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val withoutQuery = url.substringBefore("?").substringBefore("#")
        val markers = listOf(
            "/storage/v1/object/public/$AVATARS_BUCKET/",
            "/storage/v1/object/sign/$AVATARS_BUCKET/",
            "/storage/v1/object/authenticated/$AVATARS_BUCKET/",
            "/storage/v1/object/$AVATARS_BUCKET/"
        )
        for (marker in markers) {
            val idx = withoutQuery.indexOf(marker)
            if (idx >= 0) {
                val rawPath = withoutQuery.substring(idx + marker.length).trimStart('/')
                if (rawPath.isNotBlank()) {
                    return try {
                        URLDecoder.decode(rawPath, "UTF-8")
                    } catch (_: Exception) {
                        rawPath
                    }
                }
            }
        }
        return null
    }

    /**
     * Loads avatar_url from public.users for the given userId.
     * Ignores any legacy local-only URIs (file:// / content://).
     */
    suspend fun fetchAvatarUrl(userId: String): Result<String?> = withContext(Dispatchers.IO) {
        if (userId.isBlank()) return@withContext Result.failure(Exception("Missing user ID"))
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to load your profile photo."))
        }
        try {
            val encodedId = encodeQueryValue(userId)
            var (code, body) = execute(
                buildRestRequest("/rest/v1/users?id=eq.$encodedId&select=avatar_url&limit=1")
            )
            if (code == 400 && body.contains("column", ignoreCase = true)) {
                val alt = execute(
                    buildRestRequest("/rest/v1/users?user_id=eq.$encodedId&select=avatar_url&limit=1")
                )
                code = alt.first
                body = alt.second
            }
            if (code !in 200..299) {
                return@withContext Result.failure(Exception(extractError(code, body, "Failed to load profile photo")))
            }
            val arr = JSONArray(body.ifBlank { "[]" })
            if (arr.length() == 0) return@withContext Result.success(null)
            val obj = arr.getJSONObject(0)
            if (obj.isNull("avatar_url")) return@withContext Result.success(null)
            val rawUrl = obj.optString("avatar_url").trim()
            val validRemote = rawUrl.takeIf {
                it.isNotBlank() &&
                    !it.equals("null", ignoreCase = true) &&
                    (it.startsWith("http://") || it.startsWith("https://"))
            }
            Result.success(validRemote)
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to load profile photo"))
        }
    }

    /**
     * Uploads JPEG bytes (under 5 MB) to the public "avatars" Storage bucket
     * and saves its public URL to users.avatar_url, then re-loads avatar_url from the DB.
     */
    suspend fun setAvatar(userId: String, jpegBytes: ByteArray): Result<String> = withContext(Dispatchers.IO) {
        if (userId.isBlank()) return@withContext Result.failure(Exception("Missing user ID"))
        if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Please sign in to upload a profile photo."))
        }
        if (jpegBytes.isEmpty()) {
            return@withContext Result.failure(Exception("Could not read the selected photo."))
        }
        if (jpegBytes.size > MAX_AVATAR_BYTES) {
            return@withContext Result.failure(Exception("Profile photo must be under 5 MB."))
        }

        val folder = sanitizeFolderName(userId)
        val objectPath = "$folder/avatar.jpg"

        try {
            // 1. Upload JPEG to Supabase Storage bucket "avatars"
            val (uploadCode, uploadBody) = execute(
                buildStorageRequest(
                    objectPath = objectPath,
                    method = "POST",
                    jpegBytes = jpegBytes,
                    upsert = true
                )
            )
            if (uploadCode !in 200..299) {
                return@withContext Result.failure(
                    Exception(extractError(uploadCode, uploadBody, "Could not upload photo to storage"))
                )
            }

            // 2. Build cache-busted public URL
            val publicUrl = buildPublicAvatarUrl(objectPath)

            // 3. Persist URL to users.avatar_url
            val saveRes = writeUserAvatarUrl(userId, publicUrl)
            if (saveRes.isFailure) {
                return@withContext Result.failure(saveRes.exceptionOrNull() ?: Exception("Could not save photo URL"))
            }

            // 4. Reload avatar_url from users after change
            val reloadRes = fetchAvatarUrl(userId)
            if (reloadRes.isSuccess) {
                val persisted = reloadRes.getOrNull()
                if (persisted.isNullOrBlank()) {
                    return@withContext Result.failure(Exception("Could not save profile photo URL to your account."))
                }
                return@withContext Result.success(persisted)
            }
            Result.success(publicUrl)
        } catch (e: Exception) {
            Result.failure(Exception(e.localizedMessage ?: "Failed to upload profile photo"))
        }
    }

    /**
     * Deletes the user's photo from the "avatars" Storage bucket and sets users.avatar_url = null,
     * then re-loads avatar_url from the database.
     */
    suspend fun removeAvatar(userId: String, currentAvatarUrl: String? = null): Result<String?> =
        withContext(Dispatchers.IO) {
            if (userId.isBlank()) return@withContext Result.failure(Exception("Missing user ID"))
            if (SupabaseClientManager.currentAccessToken.isNullOrBlank()) {
                return@withContext Result.failure(Exception("Please sign in to remove your profile photo."))
            }

            val folder = sanitizeFolderName(userId)
            val pathsToDelete = linkedSetOf("$folder/avatar.jpg")
            extractStorageObjectPath(currentAvatarUrl)?.let { extracted ->
                pathsToDelete.add(extracted)
            }

            try {
                // 1. Remove file(s) from Storage bucket (404 / not found is treated as already removed)
                for (path in pathsToDelete) {
                    val (delCode, delBody) = execute(
                        buildStorageRequest(objectPath = path, method = "DELETE", upsert = false)
                    )
                    val isNotFound = delCode == 404 ||
                        delBody.contains("not_found", ignoreCase = true) ||
                        delBody.contains("not found", ignoreCase = true)
                    if (delCode !in 200..299 && !isNotFound) {
                        return@withContext Result.failure(
                            Exception(extractError(delCode, delBody, "Could not delete photo from storage"))
                        )
                    }
                }

                // 2. Clear users.avatar_url in database
                val clearRes = writeUserAvatarUrl(userId, null)
                if (clearRes.isFailure) {
                    return@withContext Result.failure(
                        clearRes.exceptionOrNull() ?: Exception("Could not clear profile photo in database")
                    )
                }

                // 3. Reload avatar_url from users after change
                val reloaded = fetchAvatarUrl(userId)
                if (reloaded.isSuccess) {
                    val persisted = reloaded.getOrNull()
                    if (!persisted.isNullOrBlank()) {
                        return@withContext Result.failure(Exception("Could not remove profile photo from your account."))
                    }
                    Result.success(null)
                } else {
                    Result.success(null)
                }
            } catch (e: Exception) {
                Result.failure(Exception(e.localizedMessage ?: "Failed to remove profile photo"))
            }
        }

    private fun writeUserAvatarUrl(userId: String, avatarUrl: String?): Result<Unit> {
        val encodedId = encodeQueryValue(userId)
        val patchBody = JSONObject().apply {
            if (avatarUrl == null) {
                put("avatar_url", JSONObject.NULL)
            } else {
                put("avatar_url", avatarUrl)
            }
        }.toString()

        var idColumn = "id"
        var (code, body) = execute(
            buildRestRequest(
                pathAndQuery = "/rest/v1/users?id=eq.$encodedId",
                method = "PATCH",
                jsonBody = patchBody,
                preferHeader = "return=representation"
            )
        )
        if (code == 400 && body.contains("column", ignoreCase = true)) {
            idColumn = "user_id"
            val alt = execute(
                buildRestRequest(
                    pathAndQuery = "/rest/v1/users?user_id=eq.$encodedId",
                    method = "PATCH",
                    jsonBody = patchBody,
                    preferHeader = "return=representation"
                )
            )
            code = alt.first
            body = alt.second
        }
        if (code !in 200..299) {
            return Result.failure(Exception(extractError(code, body, "Could not update users.avatar_url")))
        }

        // If no row existed in users yet, upsert one with avatar_url
        val updatedArr = try {
            JSONArray(body.ifBlank { "[]" })
        } catch (_: Exception) {
            JSONArray()
        }
        if (updatedArr.length() == 0) {
            val upsertBody = JSONObject().apply {
                put(idColumn, userId)
                if (avatarUrl == null) {
                    put("avatar_url", JSONObject.NULL)
                } else {
                    put("avatar_url", avatarUrl)
                }
            }.toString()
            val (uCode, uBody) = execute(
                buildRestRequest(
                    pathAndQuery = "/rest/v1/users",
                    method = "POST",
                    jsonBody = upsertBody,
                    preferHeader = "resolution=merge-duplicates,return=representation"
                )
            )
            if (uCode !in 200..299) {
                return Result.failure(Exception(extractError(uCode, uBody, "Could not save profile photo URL")))
            }
        }
        return Result.success(Unit)
    }
}
