package com.example.data.remote

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit

sealed class TokenRefreshResult {
    data class Success(val accessToken: String, val refreshToken: String) : TokenRefreshResult()
    data class Rejected(val message: String) : TokenRefreshResult()
    data class NetworkError(val message: String) : TokenRefreshResult()
    data object NoRefreshToken : TokenRefreshResult()
}

/**
 * Single-flight Supabase session renewal manager shared by every HTTP client
 * (database/REST, Storage, Edge Functions), Realtime WebSocket, and ViewModel.
 *
 * Guarantees:
 * - Only one refresh_token call executes at a time across coroutines and OkHttp threads.
 * - Both access and refresh tokens are saved via [onTokensRefreshed] after every rotation.
 * - Requests proactively refresh shortly before expiry and retry once on 401 / "JWT expired".
 * - Sign-out ([onSessionExpired]) only fires when the refresh token is explicitly rejected,
 *   never for network errors, timeouts, or 5xx responses.
 */
object SupabaseSessionManager {

    const val EXPIRY_SKEW_SECONDS = 120L // Refresh 2 minutes before JWT exp
    const val MAX_SESSION_DURATION_MILLIS = 3L * 60L * 60L * 1000L // 3 hours hard re-auth limit
    const val SESSION_EXPIRED_MESSAGE = "Session expired, please sign in again"
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val refreshLock = Any()

    fun isSessionMaxAgeExceeded(
        signedInAtMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        maxDurationMillis: Long = MAX_SESSION_DURATION_MILLIS
    ): Boolean {
        if (signedInAtMillis <= 0L) return false
        return (nowMillis - signedInAtMillis) >= maxDurationMillis
    }

    fun millisUntilSessionMaxAge(
        signedInAtMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        maxDurationMillis: Long = MAX_SESSION_DURATION_MILLIS
    ): Long {
        if (signedInAtMillis <= 0L) return maxDurationMillis
        return (maxDurationMillis - (nowMillis - signedInAtMillis)).coerceAtLeast(0L)
    }

    @Volatile
    var currentRefreshToken: String? = null

    @Volatile
    private var refreshTokenLoader: (() -> String?)? = null

    @Volatile
    private var onTokensRefreshed: ((accessToken: String, refreshToken: String) -> Unit)? = null

    @Volatile
    private var onSessionExpired: ((reason: String) -> Unit)? = null

    @Volatile
    private var lastRejectedRefreshToken: String? = null

    @Volatile
    private var customRefreshExecutor: ((refreshToken: String) -> TokenRefreshResult)? = null

    private val bareRefreshClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun configure(
        refreshTokenLoader: (() -> String?)? = null,
        onTokensRefreshed: (accessToken: String, refreshToken: String) -> Unit,
        onSessionExpired: (reason: String) -> Unit
    ) {
        this.refreshTokenLoader = refreshTokenLoader
        this.onTokensRefreshed = onTokensRefreshed
        this.onSessionExpired = onSessionExpired
    }

    fun setSessionTokens(accessToken: String?, refreshToken: String?) {
        SupabaseClientManager.currentAccessToken = accessToken?.takeIf { it.isNotBlank() }
        if (refreshToken != null) {
            val clean = refreshToken.takeIf { it.isNotBlank() }
            if (clean != null && clean != lastRejectedRefreshToken) {
                lastRejectedRefreshToken = null
            }
            currentRefreshToken = clean
        }
    }

    fun clearTokens() {
        synchronized(refreshLock) {
            SupabaseClientManager.currentAccessToken = null
            currentRefreshToken = null
            lastRejectedRefreshToken = null
        }
    }

    internal fun setTestRefreshExecutor(executor: ((refreshToken: String) -> TokenRefreshResult)?) {
        customRefreshExecutor = executor
    }

    internal fun resetForTesting() {
        synchronized(refreshLock) {
            SupabaseClientManager.currentAccessToken = null
            currentRefreshToken = null
            lastRejectedRefreshToken = null
            refreshTokenLoader = null
            onTokensRefreshed = null
            onSessionExpired = null
            customRefreshExecutor = null
        }
    }

    private val expClaimRegex = Regex(""""exp"\s*:\s*(\d+)(?:\.\d+)?""")

    /**
     * Extracts the `exp` epoch-seconds claim from a JWT payload without Android-only Base64 or JSON APIs.
     */
    fun parseJwtExpiryEpochSeconds(jwt: String?): Long? {
        if (jwt.isNullOrBlank()) return null
        val parts = jwt.trim().split(".")
        if (parts.size < 2) return null
        return try {
            val payloadPart = parts[1].let { raw ->
                val padLen = (4 - (raw.length % 4)) % 4
                raw + "=".repeat(padLen)
            }
            val decodedBytes = Base64.getUrlDecoder().decode(payloadPart)
            val payloadJson = String(decodedBytes, Charsets.UTF_8)
            val match = expClaimRegex.find(payloadJson) ?: return null
            match.groupValues[1].toLongOrNull()?.takeIf { it > 0L }
        } catch (_: Exception) {
            null
        }
    }

    fun isTokenExpiringSoon(
        jwt: String?,
        nowEpochSeconds: Long = System.currentTimeMillis() / 1000L,
        skewSeconds: Long = EXPIRY_SKEW_SECONDS
    ): Boolean {
        if (jwt.isNullOrBlank()) return true
        val exp = parseJwtExpiryEpochSeconds(jwt) ?: return false
        return exp <= (nowEpochSeconds + skewSeconds)
    }

    /**
     * Computes delay (ms) until the next proactive refresh (minimum 30s to prevent tight loops).
     */
    fun millisUntilProactiveRefresh(
        jwt: String?,
        nowMillis: Long = System.currentTimeMillis(),
        skewSeconds: Long = EXPIRY_SKEW_SECONDS
    ): Long? {
        val expSec = parseJwtExpiryEpochSeconds(jwt) ?: return null
        val targetMillis = (expSec - skewSeconds) * 1000L
        return (targetMillis - nowMillis).coerceAtLeast(30_000L)
    }

    internal fun shouldSkipAuthRefresh(encodedPath: String): Boolean {
        val lower = encodedPath.lowercase()
        return lower.contains("/auth/v1/token") ||
            lower.contains("/auth/v1/signup") ||
            lower.contains("/auth/v1/recover") ||
            lower.contains("/auth/v1/otp") ||
            lower.contains("/auth/v1/verify")
    }

    internal fun isAuthExpiredResponse(code: Int, peekedBody: String?): Boolean {
        if (code == 401) return true
        if ((code == 400 || code == 403) && !peekedBody.isNullOrBlank()) {
            val lower = peekedBody.lowercase()
            return lower.contains("jwt expired") ||
                lower.contains("pgrst301") ||
                lower.contains("invalid jwt") ||
                lower.contains("token is expired")
        }
        return false
    }

    internal fun isRefreshTokenRejected(httpCode: Int, errorBody: String?): Boolean {
        if (httpCode !in setOf(400, 401, 403)) return false
        if (httpCode == 401 || httpCode == 403) return true
        val lower = errorBody.orEmpty().lowercase()
        return lower.contains("invalid_grant") ||
            lower.contains("refresh_token_not_found") ||
            lower.contains("invalid refresh token") ||
            lower.contains("already used") ||
            lower.contains("revoked") ||
            lower.contains("refresh token expired") ||
            lower.contains("session not found") ||
            lower.contains("session_not_found")
    }

    /**
     * Ensures the current access token is valid, refreshing if expiring soon (or when [forceRefresh]
     * is true after a 401 / "JWT expired"). Concurrent callers coalesce onto a single refresh.
     */
    suspend fun ensureFreshAccessToken(forceRefresh: Boolean = false): TokenRefreshResult =
        withContext(Dispatchers.IO) {
            val current = SupabaseClientManager.currentAccessToken?.takeIf { it.isNotBlank() }
            if (!forceRefresh && current != null && !isTokenExpiringSoon(current)) {
                return@withContext TokenRefreshResult.Success(
                    accessToken = current,
                    refreshToken = currentRefreshToken.orEmpty()
                )
            }
            refreshBlocking(
                failedAccessToken = if (forceRefresh) current else null,
                forceRefresh = forceRefresh
            )
        }

    /**
     * Thread-safe blocking refresh shared by OkHttp interceptors and coroutine callers.
     */
    fun refreshBlocking(
        failedAccessToken: String? = null,
        forceRefresh: Boolean = false
    ): TokenRefreshResult {
        var shouldNotifyExpired: String? = null
        var tokensToPublish: Pair<String, String>? = null

        val result = synchronized(refreshLock) {
            val currentAccess = SupabaseClientManager.currentAccessToken?.takeIf { it.isNotBlank() }

            // Another thread already rotated the token while we were waiting on the lock.
            if (failedAccessToken != null && currentAccess != null && currentAccess != failedAccessToken) {
                return@synchronized TokenRefreshResult.Success(
                    accessToken = currentAccess,
                    refreshToken = currentRefreshToken.orEmpty()
                )
            }
            if (!forceRefresh && failedAccessToken == null && currentAccess != null && !isTokenExpiringSoon(currentAccess)) {
                return@synchronized TokenRefreshResult.Success(
                    accessToken = currentAccess,
                    refreshToken = currentRefreshToken.orEmpty()
                )
            }

            val refreshTok = currentRefreshToken?.takeIf { it.isNotBlank() }
                ?: refreshTokenLoader?.invoke()?.takeIf { it.isNotBlank() }?.also {
                    currentRefreshToken = it
                }
                ?: return@synchronized TokenRefreshResult.NoRefreshToken

            if (refreshTok == lastRejectedRefreshToken) {
                return@synchronized TokenRefreshResult.Rejected("Your session expired. Please sign in again.")
            }

            val outcome = customRefreshExecutor?.invoke(refreshTok) ?: executeRefreshHttp(refreshTok)
            when (outcome) {
                is TokenRefreshResult.Success -> {
                    SupabaseClientManager.currentAccessToken = outcome.accessToken
                    currentRefreshToken = outcome.refreshToken
                    lastRejectedRefreshToken = null
                    tokensToPublish = outcome.accessToken to outcome.refreshToken
                }
                is TokenRefreshResult.Rejected -> {
                    lastRejectedRefreshToken = refreshTok
                    shouldNotifyExpired = outcome.message
                }
                is TokenRefreshResult.NetworkError,
                TokenRefreshResult.NoRefreshToken -> Unit
            }
            outcome
        }

        // Fire callbacks outside the lock to prevent deadlocks.
        tokensToPublish?.let { (access, refresh) ->
            onTokensRefreshed?.invoke(access, refresh)
        }
        shouldNotifyExpired?.let { reason ->
            onSessionExpired?.invoke(reason)
        }
        return result
    }

    private fun executeRefreshHttp(refreshToken: String): TokenRefreshResult {
        val baseUrl = SupabaseClientManager.rawUrl.trimEnd('/')
            .ifBlank { SupabaseClientManager.DEFAULT_ACCESS_POINT_URL }
        val targetPath = "/auth/v1/token"
        val refreshUrl = "$baseUrl$targetPath?grant_type=refresh_token"
        val bodyJson = JSONObject().put("refresh_token", refreshToken).toString()

        val reqBuilder = Request.Builder()
            .url(refreshUrl)
            .header("Content-Type", "application/json")
            .header("x-target-path", targetPath)
            .post(bodyJson.toRequestBody(jsonMediaType))

        val anonKey = BuildConfig.SUPABASE_ANON_KEY.trim()
        if (anonKey.isNotBlank()) {
            reqBuilder.header("apikey", anonKey)
        }

        return try {
            bareRefreshClient.newCall(reqBuilder.build()).execute().use { resp ->
                val code = resp.code
                val rawBody = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val json = JSONObject(rawBody)
                    val newAccess = json.optString("access_token").takeIf { it.isNotBlank() && it != "null" }
                    val newRefresh = json.optString("refresh_token").takeIf { it.isNotBlank() && it != "null" }
                        ?: refreshToken
                    if (!newAccess.isNullOrBlank()) {
                        TokenRefreshResult.Success(accessToken = newAccess, refreshToken = newRefresh)
                    } else {
                        TokenRefreshResult.NetworkError("Refresh response did not include an access token.")
                    }
                } else if (isRefreshTokenRejected(code, rawBody)) {
                    val msg = SupabaseClientManager.parseSupabaseErrorMessage(
                        rawBody,
                        "Your session expired. Please sign in again."
                    )
                    TokenRefreshResult.Rejected(msg)
                } else {
                    val msg = SupabaseClientManager.parseSupabaseErrorMessage(
                        rawBody,
                        "Session refresh temporarily unavailable (HTTP $code)"
                    )
                    TokenRefreshResult.NetworkError(msg)
                }
            }
        } catch (e: IOException) {
            TokenRefreshResult.NetworkError(e.localizedMessage ?: "Network unavailable while refreshing session")
        } catch (e: Exception) {
            TokenRefreshResult.NetworkError(e.localizedMessage ?: "Failed to refresh session")
        }
    }

    /**
     * Shared OkHttp interceptor for database/REST, Storage, and Edge Function clients:
     * 1. Proactively refreshes the JWT shortly before expiry.
     * 2. On HTTP 401 or "JWT expired", refreshes once under the single-flight lock and retries.
     */
    val tokenRefreshInterceptor: Interceptor = Interceptor { chain ->
        var request = chain.request()
        if (shouldSkipAuthRefresh(request.url.encodedPath) ||
            shouldSkipAuthRefresh(request.header("x-target-path").orEmpty())
        ) {
            return@Interceptor chain.proceed(request)
        }

        val authHeader = request.header("Authorization")
        val initialBearer = authHeader
            ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
            ?.substringAfter(" ", "")
            ?.trim()
            ?.takeIf { it.isNotBlank() }

        val anonKey = BuildConfig.SUPABASE_ANON_KEY.trim()
        val isUserJwt = initialBearer != null && (anonKey.isBlank() || initialBearer != anonKey)
        if (!isUserJwt) {
            return@Interceptor chain.proceed(request)
        }

        var usedBearer = initialBearer!!

        // Proactive refresh before sending if expiring soon and we have a refresh token
        val hasRefresh = !currentRefreshToken.isNullOrBlank() || !refreshTokenLoader?.invoke().isNullOrBlank()
        if (hasRefresh && isTokenExpiringSoon(usedBearer)) {
            val preRefresh = refreshBlocking(failedAccessToken = null, forceRefresh = false)
            if (preRefresh is TokenRefreshResult.Success && preRefresh.accessToken.isNotBlank()) {
                usedBearer = preRefresh.accessToken
                request = request.newBuilder()
                    .header("Authorization", "Bearer $usedBearer")
                    .build()
            }
        }

        val response = chain.proceed(request)
        val peeked = if (response.code in setOf(400, 401, 403)) {
            try {
                response.peekBody(4096).string()
            } catch (_: Exception) {
                null
            }
        } else null

        if (!isAuthExpiredResponse(response.code, peeked)) {
            return@Interceptor response
        }

        val bodyReplayable = request.body == null || !request.body!!.isOneShot()
        if (!bodyReplayable) {
            return@Interceptor response
        }

        val refreshOutcome = refreshBlocking(failedAccessToken = usedBearer, forceRefresh = true)
        if (refreshOutcome is TokenRefreshResult.Success && refreshOutcome.accessToken.isNotBlank()) {
            val newToken = refreshOutcome.accessToken
            response.close()
            val retriedRequest = request.newBuilder()
                .header("Authorization", "Bearer $newToken")
                .build()
            return@Interceptor chain.proceed(retriedRequest)
        }

        response
    }
}
