package com.example.data.remote

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Calls the deployed Supabase Edge Function "delete-user-account" with POST and the
 * signed-in user's access token. Uses tokenRefreshInterceptor so an expiring token
 * is refreshed once before failing.
 */
object SupabaseAccountDeletionService {

    const val DELETE_ACCOUNT_FUNCTION_URL =
        "https://dktdmacqwloszwkvprcy.supabase.co/functions/v1/delete-user-account"

    const val CONFIRMATION_PHRASE = "DELETE"

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(SupabaseSessionManager.tokenRefreshInterceptor)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private fun deleteAccountUrl(): String {
        val base = SupabaseClientManager.getProjectBaseUrl()
            .ifBlank { BuildConfig.SUPABASE_URL }
            .trimEnd('/')
        return if (base.startsWith("https://") || base.startsWith("http://")) {
            "$base/functions/v1/delete-user-account"
        } else {
            DELETE_ACCOUNT_FUNCTION_URL
        }
    }

    fun isConfirmationValid(input: String): Boolean = input.trim() == CONFIRMATION_PHRASE

    internal fun evaluateDeleteResponse(code: Int, rawBody: String): Result<Unit> {
        val trimmed = rawBody.trim()
        if (code in 200..299) {
            if (trimmed.startsWith("{")) {
                try {
                    val obj = JSONObject(trimmed)
                    val hasExplicitFalse = (obj.has("ok") && !obj.isNull("ok") && !obj.optBoolean("ok", true)) ||
                        (obj.has("success") && !obj.isNull("success") && !obj.optBoolean("success", true))
                    val errText = obj.optString("error").takeIf { it.isNotBlank() && it != "null" }
                    if (hasExplicitFalse || errText != null) {
                        val msg = errText
                            ?: SupabaseClientManager.parseSupabaseErrorMessage(trimmed, "Failed to delete account.")
                        return Result.failure(Exception(msg))
                    }
                } catch (_: Exception) {
                    // Non-standard JSON on a 2xx response — treat HTTP 2xx as success.
                }
            }
            return Result.success(Unit)
        }
        val errorMsg = SupabaseClientManager.parseSupabaseErrorMessage(
            trimmed,
            "Failed to delete account (HTTP $code)."
        )
        return Result.failure(Exception(errorMsg))
    }

    suspend fun deleteCurrentAccount(accessTokenOverride: String? = null): Result<Unit> =
        withContext(Dispatchers.IO) {
            val jwt = accessTokenOverride?.takeIf { it.isNotBlank() }
                ?: SupabaseClientManager.currentAccessToken?.takeIf { it.isNotBlank() }
                ?: return@withContext Result.failure(
                    Exception("You must be signed in to delete your account.")
                )

            try {
                val requestBuilder = Request.Builder()
                    .url(deleteAccountUrl())
                    .header("Authorization", "Bearer $jwt")
                    .header("Content-Type", "application/json")
                    .post("{}".toRequestBody(jsonMediaType))

                val pubKey = BuildConfig.SUPABASE_ANON_KEY.trim()
                if (pubKey.isNotBlank()) {
                    requestBuilder.header("apikey", pubKey)
                }

                httpClient.newCall(requestBuilder.build()).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    evaluateDeleteResponse(resp.code, body)
                }
            } catch (e: Exception) {
                Result.failure(
                    Exception(e.localizedMessage ?: "Network error while deleting account.")
                )
            }
        }
}
