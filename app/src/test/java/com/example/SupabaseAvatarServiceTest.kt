package com.example

import com.example.data.remote.SupabaseAvatarService
import com.example.data.remote.SupabaseClientManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SupabaseAvatarServiceTest {

    @Test
    fun `buildPublicAvatarUrl and extractStorageObjectPath round trip cleanly`() {
        val url = SupabaseAvatarService.buildPublicAvatarUrl("user-123/avatar.jpg", cacheBustMillis = 42L)
        assertTrue(url.contains("/storage/v1/object/public/avatars/user-123/avatar.jpg?t=42"))
        assertEquals("user-123/avatar.jpg", SupabaseAvatarService.extractStorageObjectPath(url))
        assertNull(SupabaseAvatarService.extractStorageObjectPath("https://lh3.googleusercontent.com/photo.jpg"))
        assertNull(SupabaseAvatarService.extractStorageObjectPath(null))
    }

    @Test
    fun `setAvatar rejects missing auth token and files over 5 MB`() = runBlocking {
        SupabaseClientManager.currentAccessToken = null
        val noAuth = SupabaseAvatarService.setAvatar("user-123", byteArrayOf(1, 2, 3))
        assertTrue(noAuth.isFailure)

        SupabaseClientManager.currentAccessToken = "test-jwt"
        val oversized = ByteArray(SupabaseAvatarService.MAX_AVATAR_BYTES + 1) { 1 }
        val tooBig = SupabaseAvatarService.setAvatar("user-123", oversized)
        assertTrue(tooBig.isFailure)
        assertTrue(tooBig.exceptionOrNull()?.message?.contains("5 MB") == true)

        val empty = SupabaseAvatarService.setAvatar("user-123", ByteArray(0))
        assertTrue(empty.isFailure)
        SupabaseClientManager.currentAccessToken = null
    }

    @Test
    fun `removeAvatar and fetchAvatarUrl fail clearly when signed out`() = runBlocking {
        SupabaseClientManager.currentAccessToken = null
        assertTrue(SupabaseAvatarService.removeAvatar("user-123").isFailure)
        assertTrue(SupabaseAvatarService.fetchAvatarUrl("user-123").isFailure)
    }

    @Test
    fun `setAvatar and removeAvatar persist strictly to users table and never hit profiles`() = runBlocking {
        val originalUrl = SupabaseClientManager.rawUrl
        val originalToken = SupabaseClientManager.currentAccessToken

        val seenPaths = mutableListOf<String>()
        var storedAvatarUrl: String? = null
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.rawPath
            val query = exchange.requestURI.rawQuery?.let { "?$it" }.orEmpty()
            val method = exchange.requestMethod
            val body = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()
            seenPaths.add("$method $path$query")

            val (status, respJson) = when {
                path.startsWith("/rest/v1/profiles") -> 500 to """{"message":"profiles table must not be used"}"""
                path.startsWith("/storage/v1/object/avatars/") && method == "POST" -> 200 to """{"Key":"avatars/user-1/avatar.jpg"}"""
                path.startsWith("/storage/v1/object/avatars/") && method == "DELETE" -> 200 to """{"message":"deleted"}"""
                path == "/rest/v1/users" && method == "PATCH" -> {
                    val obj = org.json.JSONObject(body)
                    storedAvatarUrl = if (obj.isNull("avatar_url")) null else obj.optString("avatar_url")
                    assertTrue("PATCH must include avatar_url key", obj.has("avatar_url"))
                    200 to if (storedAvatarUrl == null) {
                        """[{"id":"user-1","avatar_url":null}]"""
                    } else {
                        """[{"id":"user-1","avatar_url":"$storedAvatarUrl"}]"""
                    }
                }
                path == "/rest/v1/users" && method == "GET" -> {
                    200 to if (storedAvatarUrl == null) {
                        """[{"avatar_url":null}]"""
                    } else {
                        """[{"avatar_url":"$storedAvatarUrl"}]"""
                    }
                }
                else -> 404 to """{"message":"unexpected $method $path"}"""
            }
            val bytes = respJson.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()

        try {
            SupabaseClientManager.applyRuntimeConfig("http://127.0.0.1:${server.address.port}")
            SupabaseClientManager.currentAccessToken = "test-jwt"

            val saveRes = SupabaseAvatarService.setAvatar("user-1", byteArrayOf(1, 2, 3))
            assertTrue("Expected setAvatar success, got ${saveRes.exceptionOrNull()}", saveRes.isSuccess)
            val savedUrl = saveRes.getOrNull()
            assertTrue(!savedUrl.isNullOrBlank() && savedUrl == storedAvatarUrl)

            val loaded = SupabaseAvatarService.fetchAvatarUrl("user-1")
            assertTrue(loaded.isSuccess)
            assertEquals(savedUrl, loaded.getOrNull())

            val removeRes = SupabaseAvatarService.removeAvatar("user-1", savedUrl)
            assertTrue("Expected removeAvatar success, got ${removeRes.exceptionOrNull()}", removeRes.isSuccess)
            assertNull(removeRes.getOrNull())
            assertNull(storedAvatarUrl)

            val loadedAfterRemove = SupabaseAvatarService.fetchAvatarUrl("user-1")
            assertTrue(loadedAfterRemove.isSuccess)
            assertNull(loadedAfterRemove.getOrNull())

            assertTrue(
                "Must never call /rest/v1/profiles",
                seenPaths.none { it.contains("/rest/v1/profiles") }
            )
            assertTrue(
                "Must PATCH /rest/v1/users",
                seenPaths.any { it.startsWith("PATCH /rest/v1/users") }
            )
        } finally {
            server.stop(0)
            SupabaseClientManager.applyRuntimeConfig(originalUrl)
            SupabaseClientManager.currentAccessToken = originalToken
        }
    }

    @Test
    fun `setAvatar returns failure when saving users avatar_url fails`() = runBlocking {
        val originalUrl = SupabaseClientManager.rawUrl
        val originalToken = SupabaseClientManager.currentAccessToken

        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.rawPath
            val method = exchange.requestMethod
            val (status, respJson) = when {
                path.startsWith("/storage/v1/object/avatars/") && method == "POST" -> 200 to """{"Key":"avatars/user-1/avatar.jpg"}"""
                path == "/rest/v1/users" && method == "PATCH" -> 403 to """{"message":"permission denied for table users"}"""
                else -> 404 to """{"message":"unexpected"}"""
            }
            val bytes = respJson.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()

        try {
            SupabaseClientManager.applyRuntimeConfig("http://127.0.0.1:${server.address.port}")
            SupabaseClientManager.currentAccessToken = "test-jwt"

            val res = SupabaseAvatarService.setAvatar("user-1", byteArrayOf(1, 2, 3))
            assertTrue("Expected failure when users PATCH returns 403", res.isFailure)
            assertTrue(res.exceptionOrNull()?.message?.contains("permission denied") == true)
        } finally {
            server.stop(0)
            SupabaseClientManager.applyRuntimeConfig(originalUrl)
            SupabaseClientManager.currentAccessToken = originalToken
        }
    }

    @Test
    fun `refreshPeerAvatarsFromChatProfiles updates and clears peer avatars in profiles and chats`() = runBlocking {
        val originalUrl = SupabaseClientManager.rawUrl
        val originalToken = SupabaseClientManager.currentAccessToken

        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            androidx.test.core.app.ApplicationProvider.getApplicationContext(),
            com.example.data.local.VibeChatDatabase::class.java
        ).allowMainThreadQueries().build()
        val repo = com.example.data.repository.VibeChatRepository(db.vibeChatDao())

        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.rawPath
            val (status, respJson) = if (path == "/rest/v1/chat_profiles") {
                200 to """[
                    {"id":"peer-with-photo","username":"alice","display_name":"Alice","avatar_url":"https://example.com/alice.jpg"},
                    {"id":"peer-removed","username":"bob","display_name":"Bob","avatar_url":null}
                ]"""
            } else {
                500 to """{"message":"unexpected $path"}"""
            }
            val bytes = respJson.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()

        try {
            SupabaseClientManager.applyRuntimeConfig("http://127.0.0.1:${server.address.port}")
            SupabaseClientManager.currentAccessToken = "test-jwt"

            val dao = db.vibeChatDao()
            dao.upsertProfile(
                com.example.data.local.UserProfileEntity(
                    id = "peer-removed",
                    email = "",
                    username = "bob",
                    displayName = "Bob",
                    avatarUri = "https://example.com/old-bob.jpg",
                    isSavedContact = true
                )
            )
            dao.upsertConversation(
                com.example.data.local.ConversationEntity(
                    id = "room-bob",
                    name = "Bob",
                    isGroup = false,
                    participantIdsCsv = "me,peer-removed",
                    avatarUri = "https://example.com/old-bob.jpg"
                )
            )

            repo.refreshPeerAvatarsFromChatProfiles(
                userIds = setOf("peer-with-photo", "peer-removed"),
                excludeUserIds = setOf("me")
            )

            assertEquals("https://example.com/alice.jpg", dao.getProfileById("peer-with-photo")?.avatarUri)
            assertNull("Removed peer avatar must clear in contacts", dao.getProfileById("peer-removed")?.avatarUri)
            assertNull("Removed peer avatar must clear in chats", dao.getConversationById("room-bob")?.avatarUri)
        } finally {
            server.stop(0)
            db.close()
            SupabaseClientManager.applyRuntimeConfig(originalUrl)
            SupabaseClientManager.currentAccessToken = originalToken
        }
    }
}
