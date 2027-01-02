package com.example

import com.example.data.remote.SupabaseApiService
import com.example.data.remote.SupabaseClientManager
import com.example.data.remote.SupabaseIdTokenSignInRequest
import com.example.data.remote.SupabasePasswordSignInRequest
import com.example.data.remote.SupabaseSessionManager
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

class AuthGrantTypeTest {

    private fun buildCapturingApi(onCapture: (Request) -> Unit): SupabaseApiService {
        val authInterceptor = Interceptor { chain ->
            val original = chain.request()
            val targetPath = SupabaseClientManager.buildTargetPathHeader(original.url.encodedPath)
            val built = original.newBuilder()
                .header("Content-Type", "application/json")
                .header("x-target-path", targetPath)
                .build()
            chain.proceed(built)
        }
        val captureInterceptor = Interceptor { chain ->
            val req = chain.request()
            onCapture(req)
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("""{"access_token":"a","refresh_token":"r"}""".toResponseBody("application/json".toMediaType()))
                .build()
        }
        val client = OkHttpClient.Builder()
            .addInterceptor(authInterceptor)
            .addInterceptor(SupabaseSessionManager.tokenRefreshInterceptor)
            .addInterceptor(captureInterceptor)
            .build()
        val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        return Retrofit.Builder()
            .baseUrl("https://example.supabase.co/functions/v1/Access-point/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(SupabaseApiService::class.java)
    }

    private fun readBody(request: Request): String {
        val buffer = Buffer()
        request.body?.writeTo(buffer)
        return buffer.readUtf8()
    }

    @Test
    fun buildTargetPathHeader_stripsQueryStringAndPrefix() {
        assertEquals(
            "/auth/v1/token",
            SupabaseClientManager.buildTargetPathHeader("/functions/v1/Access-point/auth/v1/token")
        )
        assertEquals(
            "/auth/v1/token",
            SupabaseClientManager.buildTargetPathHeader("/functions/v1/Access-point/auth/v1/token?grant_type=password")
        )
        assertEquals(
            "/rest/v1/users",
            SupabaseClientManager.buildTargetPathHeader("/functions/v1/Access-point/rest/v1/users")
        )
    }

    @Test
    fun signInWithPassword_sendsGrantTypeInUrlOnlyAndJsonBody() = runBlocking {
        var captured: Request? = null
        val api = buildCapturingApi { captured = it }

        api.signInWithPassword(
            request = SupabasePasswordSignInRequest(email = "test@example.com", password = "secret-value")
        )

        val req = requireNotNull(captured)
        assertEquals("POST", req.method)
        assertEquals("/functions/v1/Access-point/auth/v1/token", req.url.encodedPath)
        assertEquals("password", req.url.queryParameter("grant_type"))
        assertEquals("/auth/v1/token", req.header("x-target-path"))
        assertFalse(req.header("x-target-path").orEmpty().contains("grant_type"))
        val body = readBody(req)
        assertTrue(body.contains(""""email":"test@example.com""""))
        assertTrue(body.contains(""""password":"secret-value""""))
    }

    @Test
    fun refreshAuthToken_sendsGrantTypeRefreshTokenInUrlOnly() = runBlocking {
        var captured: Request? = null
        val api = buildCapturingApi { captured = it }

        api.refreshAuthToken(request = mapOf("refresh_token" to "tok_dummy"))

        val req = requireNotNull(captured)
        assertEquals("POST", req.method)
        assertEquals("refresh_token", req.url.queryParameter("grant_type"))
        assertEquals("/auth/v1/token", req.header("x-target-path"))
        assertFalse(req.header("x-target-path").orEmpty().contains("?"))
    }

    @Test
    fun signInWithIdToken_sendsGrantTypeIdTokenInUrlOnly() = runBlocking {
        var captured: Request? = null
        val api = buildCapturingApi { captured = it }

        api.signInWithIdToken(
            request = SupabaseIdTokenSignInRequest(provider = "google", idToken = "id_dummy", nonce = null)
        )

        val req = requireNotNull(captured)
        assertEquals("POST", req.method)
        assertEquals("id_token", req.url.queryParameter("grant_type"))
        assertEquals("/auth/v1/token", req.header("x-target-path"))
        assertNull(req.header("x-target-path")?.substringAfter("?", "")?.takeIf { it.isNotEmpty() })
    }
}
