package com.example

import com.example.data.remote.SupabaseClientManager
import com.example.data.remote.SupabaseSessionManager
import com.example.data.remote.TokenRefreshResult
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SessionRenewalTest {

    private fun fakeJwt(expEpochSeconds: Long): String {
        val header = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray(Charsets.UTF_8))
        val payload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"user-1","exp":$expEpochSeconds}""".toByteArray(Charsets.UTF_8))
        return "$header.$payload.sig"
    }

    @Before
    fun setUp() {
        SupabaseSessionManager.resetForTesting()
    }

    @After
    fun tearDown() {
        SupabaseSessionManager.resetForTesting()
    }

    @Test
    fun parseJwtExpiryAndExpiringSoonWorkAccurately() {
        val nowSec = 1_800_000_000L
        val expiredJwt = fakeJwt(nowSec - 60)
        val expiringSoonJwt = fakeJwt(nowSec + 60) // inside 120s skew
        val freshJwt = fakeJwt(nowSec + 3600)

        assertEquals(nowSec - 60, SupabaseSessionManager.parseJwtExpiryEpochSeconds(expiredJwt))
        assertNull(SupabaseSessionManager.parseJwtExpiryEpochSeconds("not-a-jwt"))
        assertNull(SupabaseSessionManager.parseJwtExpiryEpochSeconds(null))

        assertTrue(SupabaseSessionManager.isTokenExpiringSoon(expiredJwt, nowEpochSeconds = nowSec))
        assertTrue(SupabaseSessionManager.isTokenExpiringSoon(expiringSoonJwt, nowEpochSeconds = nowSec))
        assertFalse(SupabaseSessionManager.isTokenExpiringSoon(freshJwt, nowEpochSeconds = nowSec))
        assertTrue(SupabaseSessionManager.isTokenExpiringSoon("", nowEpochSeconds = nowSec))
    }

    @Test
    fun millisUntilProactiveRefreshClampsMinimum30Seconds() {
        val nowMillis = 1_800_000_000_000L
        val nowSec = nowMillis / 1000L

        val alreadyExpired = fakeJwt(nowSec - 10)
        assertEquals(
            30_000L,
            SupabaseSessionManager.millisUntilProactiveRefresh(alreadyExpired, nowMillis = nowMillis)
        )

        val oneHourLater = fakeJwt(nowSec + 3600)
        assertEquals(
            (3600L - SupabaseSessionManager.EXPIRY_SKEW_SECONDS) * 1000L,
            SupabaseSessionManager.millisUntilProactiveRefresh(oneHourLater, nowMillis = nowMillis)
        )
    }

    @Test
    fun shouldSkipAuthRefreshOnlySkipsAuthTokenFlows() {
        assertTrue(SupabaseSessionManager.shouldSkipAuthRefresh("/auth/v1/token"))
        assertTrue(SupabaseSessionManager.shouldSkipAuthRefresh("/auth/v1/token?grant_type=refresh_token"))
        assertTrue(SupabaseSessionManager.shouldSkipAuthRefresh("/auth/v1/signup"))
        assertTrue(SupabaseSessionManager.shouldSkipAuthRefresh("/auth/v1/otp"))
        assertTrue(SupabaseSessionManager.shouldSkipAuthRefresh("/auth/v1/recover"))
        assertTrue(SupabaseSessionManager.shouldSkipAuthRefresh("/auth/v1/verify"))

        assertFalse(SupabaseSessionManager.shouldSkipAuthRefresh("/rest/v1/chat_messages"))
        assertFalse(SupabaseSessionManager.shouldSkipAuthRefresh("/storage/v1/object/chat-media/a.jpg"))
        assertFalse(SupabaseSessionManager.shouldSkipAuthRefresh("/functions/v1/livekit-token"))
        assertFalse(SupabaseSessionManager.shouldSkipAuthRefresh("/functions/v1/Chat-assist"))
    }

    @Test
    fun isAuthExpiredResponseDetects401AndJwtExpiredBodies() {
        assertTrue(SupabaseSessionManager.isAuthExpiredResponse(401, null))
        assertTrue(SupabaseSessionManager.isAuthExpiredResponse(401, ""))
        assertTrue(SupabaseSessionManager.isAuthExpiredResponse(403, """{"code":"PGRST301","message":"JWT expired"}"""))
        assertTrue(SupabaseSessionManager.isAuthExpiredResponse(400, """{"error":"invalid jwt"}"""))
        assertTrue(SupabaseSessionManager.isAuthExpiredResponse(400, """{"msg":"Token is expired"}"""))

        assertFalse(SupabaseSessionManager.isAuthExpiredResponse(400, """{"message":"column does not exist"}"""))
        assertFalse(SupabaseSessionManager.isAuthExpiredResponse(404, """{"message":"not found"}"""))
        assertFalse(SupabaseSessionManager.isAuthExpiredResponse(500, """{"message":"JWT expired"}"""))
    }

    @Test
    fun isRefreshTokenRejectedDistinguishesRejectionFromTransientErrors() {
        assertTrue(SupabaseSessionManager.isRefreshTokenRejected(401, ""))
        assertTrue(SupabaseSessionManager.isRefreshTokenRejected(403, ""))
        assertTrue(SupabaseSessionManager.isRefreshTokenRejected(400, """{"error":"invalid_grant"}"""))
        assertTrue(SupabaseSessionManager.isRefreshTokenRejected(400, """{"error_description":"Invalid Refresh Token: Refresh Token Not Found"}"""))
        assertTrue(SupabaseSessionManager.isRefreshTokenRejected(400, """{"msg":"Refresh token already used"}"""))
        assertTrue(SupabaseSessionManager.isRefreshTokenRejected(400, """{"msg":"Session not found"}"""))

        assertFalse(SupabaseSessionManager.isRefreshTokenRejected(400, """{"message":"malformed request"}"""))
        assertFalse(SupabaseSessionManager.isRefreshTokenRejected(408, "timeout"))
        assertFalse(SupabaseSessionManager.isRefreshTokenRejected(429, "rate limit"))
        assertFalse(SupabaseSessionManager.isRefreshTokenRejected(500, "server error"))
        assertFalse(SupabaseSessionManager.isRefreshTokenRejected(503, "unavailable"))
    }

    @Test
    fun concurrentRefreshCallsCoalesceToSingleRequestAndPersistBothTokens() {
        val nowSec = System.currentTimeMillis() / 1000L
        val oldAccess = fakeJwt(nowSec - 10)
        val newAccess = fakeJwt(nowSec + 3600)
        val oldRefresh = "refresh-old"
        val newRefresh = "refresh-new"

        val refreshCallCount = AtomicInteger(0)
        val savedPairs = CopyOnWriteArrayList<Pair<String, String>>()
        val expiredCalls = AtomicInteger(0)

        SupabaseSessionManager.configure(
            onTokensRefreshed = { access, refresh -> savedPairs.add(access to refresh) },
            onSessionExpired = { expiredCalls.incrementAndGet() }
        )
        SupabaseSessionManager.setSessionTokens(oldAccess, oldRefresh)
        SupabaseSessionManager.setTestRefreshExecutor { token ->
            assertEquals(oldRefresh, token)
            refreshCallCount.incrementAndGet()
            Thread.sleep(80)
            TokenRefreshResult.Success(newAccess, newRefresh)
        }

        val workers = 6
        val pool = Executors.newFixedThreadPool(workers)
        val ready = CountDownLatch(workers)
        val go = CountDownLatch(1)
        val done = CountDownLatch(workers)
        val results = CopyOnWriteArrayList<TokenRefreshResult>()

        repeat(workers) {
            pool.execute {
                ready.countDown()
                go.await(5, TimeUnit.SECONDS)
                results.add(
                    SupabaseSessionManager.refreshBlocking(
                        failedAccessToken = oldAccess,
                        forceRefresh = true
                    )
                )
                done.countDown()
            }
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS))
        go.countDown()
        assertTrue(done.await(5, TimeUnit.SECONDS))
        pool.shutdownNow()

        assertEquals("Only one refresh_token request should execute", 1, refreshCallCount.get())
        assertEquals("Both tokens should be saved once", listOf(newAccess to newRefresh), savedPairs.toList())
        assertEquals(0, expiredCalls.get())
        assertEquals(newAccess, SupabaseClientManager.currentAccessToken)
        assertEquals(newRefresh, SupabaseSessionManager.currentRefreshToken)
        assertTrue(results.all { it is TokenRefreshResult.Success && it.accessToken == newAccess && it.refreshToken == newRefresh })
    }

    @Test
    fun networkErrorDoesNotSignOutAndKeepsTokensIntact() {
        val nowSec = System.currentTimeMillis() / 1000L
        val oldAccess = fakeJwt(nowSec - 10)
        val oldRefresh = "refresh-keep"
        val expiredCalls = AtomicInteger(0)

        SupabaseSessionManager.configure(
            onTokensRefreshed = { _, _ -> },
            onSessionExpired = { expiredCalls.incrementAndGet() }
        )
        SupabaseSessionManager.setSessionTokens(oldAccess, oldRefresh)
        SupabaseSessionManager.setTestRefreshExecutor {
            TokenRefreshResult.NetworkError("Offline")
        }

        val outcome = SupabaseSessionManager.refreshBlocking(failedAccessToken = oldAccess, forceRefresh = true)
        assertTrue(outcome is TokenRefreshResult.NetworkError)
        assertEquals("Network error must NOT sign out", 0, expiredCalls.get())
        assertEquals(oldAccess, SupabaseClientManager.currentAccessToken)
        assertEquals(oldRefresh, SupabaseSessionManager.currentRefreshToken)
    }

    @Test
    fun rejectedRefreshTokenTriggersSignOutOnce() {
        val nowSec = System.currentTimeMillis() / 1000L
        val oldAccess = fakeJwt(nowSec - 10)
        val badRefresh = "refresh-revoked"
        val expiredReasons = CopyOnWriteArrayList<String>()
        val executorCalls = AtomicInteger(0)

        SupabaseSessionManager.configure(
            onTokensRefreshed = { _, _ -> },
            onSessionExpired = { reason -> expiredReasons.add(reason) }
        )
        SupabaseSessionManager.setSessionTokens(oldAccess, badRefresh)
        SupabaseSessionManager.setTestRefreshExecutor {
            executorCalls.incrementAndGet()
            TokenRefreshResult.Rejected("Refresh token revoked")
        }

        val first = SupabaseSessionManager.refreshBlocking(failedAccessToken = oldAccess, forceRefresh = true)
        val second = SupabaseSessionManager.refreshBlocking(failedAccessToken = oldAccess, forceRefresh = true)

        assertTrue(first is TokenRefreshResult.Rejected)
        assertTrue(second is TokenRefreshResult.Rejected)
        assertEquals("Should only call server once for already-rejected refresh token", 1, executorCalls.get())
        assertEquals(1, expiredReasons.size)
    }

    @Test
    fun interceptorRefreshesOnceAndRetriesOn401JwtExpired() {
        val nowSec = System.currentTimeMillis() / 1000L
        // Valid exp so proactive refresh doesn't run; simulates early server-side JWT expiry.
        val staleAccess = fakeJwt(nowSec + 1800)
        val renewedAccess = fakeJwt(nowSec + 7200)
        val refreshCount = AtomicInteger(0)
        val seenAuthHeaders = CopyOnWriteArrayList<String>()
        val savedPairs = CopyOnWriteArrayList<Pair<String, String>>()

        SupabaseSessionManager.configure(
            onTokensRefreshed = { a, r -> savedPairs.add(a to r) },
            onSessionExpired = { }
        )
        SupabaseSessionManager.setSessionTokens(staleAccess, "rt-1")
        SupabaseSessionManager.setTestRefreshExecutor {
            refreshCount.incrementAndGet()
            TokenRefreshResult.Success(renewedAccess, "rt-2")
        }

        val serverCallCount = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor(SupabaseSessionManager.tokenRefreshInterceptor)
            .addInterceptor { chain ->
                val req = chain.request()
                val auth = req.header("Authorization").orEmpty()
                seenAuthHeaders.add(auth)
                val attempt = serverCallCount.incrementAndGet()
                if (attempt == 1) {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(401)
                        .message("Unauthorized")
                        .body("""{"code":"PGRST301","message":"JWT expired"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"ok":true}""".toResponseBody("application/json".toMediaType()))
                        .build()
                }
            }
            .build()

        val request = Request.Builder()
            .url("https://example.supabase.co/rest/v1/chat_messages")
            .header("Authorization", "Bearer $staleAccess")
            .post("""{"body":"hi"}""".toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { resp ->
            assertEquals(200, resp.code)
        }

        assertEquals(1, refreshCount.get())
        assertEquals(2, serverCallCount.get())
        assertEquals(
            listOf("Bearer $staleAccess", "Bearer $renewedAccess"),
            seenAuthHeaders.toList()
        )
        assertEquals(listOf(renewedAccess to "rt-2"), savedPairs.toList())
    }

    @Test
    fun interceptorProactivelyRefreshesExpiringTokenBeforeSending() {
        val nowSec = System.currentTimeMillis() / 1000L
        val expiringSoon = fakeJwt(nowSec + 30)
        val renewedAccess = fakeJwt(nowSec + 3600)
        val refreshCount = AtomicInteger(0)
        val seenAuthHeaders = CopyOnWriteArrayList<String>()

        SupabaseSessionManager.configure(
            onTokensRefreshed = { _, _ -> },
            onSessionExpired = { }
        )
        SupabaseSessionManager.setSessionTokens(expiringSoon, "rt-old")
        SupabaseSessionManager.setTestRefreshExecutor {
            refreshCount.incrementAndGet()
            TokenRefreshResult.Success(renewedAccess, "rt-new")
        }

        val client = OkHttpClient.Builder()
            .addInterceptor(SupabaseSessionManager.tokenRefreshInterceptor)
            .addInterceptor { chain ->
                val req = chain.request()
                seenAuthHeaders.add(req.header("Authorization").orEmpty())
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("[]".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val request = Request.Builder()
            .url("https://example.supabase.co/storage/v1/object/chat-media/test.jpg")
            .header("Authorization", "Bearer $expiringSoon")
            .get()
            .build()

        client.newCall(request).execute().use { resp ->
            assertEquals(200, resp.code)
        }

        assertEquals(1, refreshCount.get())
        assertEquals(listOf("Bearer $renewedAccess"), seenAuthHeaders.toList())
    }
}
