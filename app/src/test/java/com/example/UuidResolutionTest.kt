package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.VibeChatDatabase
import com.example.data.remote.SupabaseCallService
import com.example.data.remote.SupabaseChatService
import com.example.data.remote.SupabaseClientManager
import com.example.data.remote.SupabaseStatusService
import com.example.data.remote.SupabaseVoiceNoteService
import com.example.data.repository.VibeChatRepository
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UuidResolutionTest {

    private val selfUuid = "11111111-1111-4111-8111-111111111111"
    private val peerUuid = "22222222-2222-4222-8222-222222222222"
    private val roomUuid = "33333333-3333-4333-8333-333333333333"
    private val callUuid = "44444444-4444-4444-8444-444444444444"

    private var originalUrl: String = ""
    private var originalToken: String? = null

    @Before
    fun setUp() {
        originalUrl = SupabaseClientManager.rawUrl
        originalToken = SupabaseClientManager.currentAccessToken
    }

    @After
    fun tearDown() {
        SupabaseClientManager.applyRuntimeConfig(originalUrl)
        SupabaseClientManager.currentAccessToken = originalToken
    }

    @Test
    fun `isUuid and resolveSelfUuid accept UUIDs and reject usernames and placeholders`() {
        assertTrue(SupabaseChatService.isUuid(selfUuid))
        assertTrue(SupabaseChatService.isUuid(peerUuid.uppercase()))
        assertFalse(SupabaseChatService.isUuid("daniel"))
        assertFalse(SupabaseChatService.isUuid("@daniel"))
        assertFalse(SupabaseChatService.isUuid("user_me"))
        assertFalse(SupabaseChatService.isUuid(""))
        assertFalse(SupabaseChatService.isUuid(null))

        SupabaseClientManager.currentAccessToken = null
        assertEquals(selfUuid, SupabaseChatService.resolveSelfUuid(selfUuid))
        assertNull(SupabaseChatService.resolveSelfUuid("daniel"))
        assertNull(SupabaseChatService.resolveSelfUuid("user_me"))
        assertNull(SupabaseChatService.resolveSelfUuid(""))
    }

    @Test
    fun `searchUserExact never returns username as id and resolves UUID from chat_profiles`() = runBlocking {
        val seenPaths = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.rawPath
            val query = exchange.requestURI.rawQuery.orEmpty()
            seenPaths.add("$path?$query")

            val (status, respJson) = when {
                path == "/rest/v1/rpc/search_user" -> 200 to """[{"username":"daniel","display_name":"Daniel","avatar_url":null}]"""
                path == "/rest/v1/chat_profiles" -> 200 to """[{"user_id":"$peerUuid","username":"daniel","display_name":"Daniel","avatar_url":null}]"""
                else -> 404 to """{"message":"unexpected $path"}"""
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

            val res = SupabaseChatService.searchUserExact("daniel")
            assertTrue("Expected success, got ${res.exceptionOrNull()}", res.isSuccess)
            val dto = res.getOrNull()
            assertEquals("daniel", dto?.username)
            assertEquals(peerUuid, dto?.id)
            assertTrue(seenPaths.any { it.startsWith("/rest/v1/chat_profiles") })
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `searchUserExact returns blank id instead of username when profile UUID is missing`() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.rawPath
            val (status, respJson) = when {
                path == "/rest/v1/rpc/search_user" -> 200 to """[{"id":"daniel","username":"daniel","display_name":"Daniel"}]"""
                path == "/rest/v1/chat_profiles" -> 200 to """[]"""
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

            val res = SupabaseChatService.searchUserExact("daniel")
            assertTrue(res.isSuccess)
            assertEquals("", res.getOrNull()?.id)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `fetchRoomPeerUserId returns the other member user_id UUID from chat_members`() = runBlocking {
        val seenPaths = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.rawPath
            val query = exchange.requestURI.rawQuery.orEmpty()
            seenPaths.add("$path?$query")

            val (status, respJson) = if (path == "/rest/v1/chat_members") {
                200 to """[{"user_id":"$selfUuid"},{"user_id":"$peerUuid"}]"""
            } else {
                404 to """{"message":"unexpected $path"}"""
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

            val res = SupabaseChatService.fetchRoomPeerUserId(roomUuid, selfUuid)
            assertTrue("Expected success, got ${res.exceptionOrNull()}", res.isSuccess)
            assertEquals(peerUuid, res.getOrNull())
            assertTrue(seenPaths.any { it.startsWith("/rest/v1/chat_members") })

            val invalidRoom = SupabaseChatService.fetchRoomPeerUserId("daniel", selfUuid)
            assertTrue(invalidRoom.isSuccess)
            assertNull(invalidRoom.getOrNull())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `calls, livekit, blocking, voice notes, and status reject non-UUIDs before hitting server`() = runBlocking {
        var hitCount = 0
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            hitCount++
            val bytes = """{"message":"must not be called"}""".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(500, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()

        val tempAudio = File.createTempFile("voice_test", ".m4a").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        try {
            SupabaseClientManager.applyRuntimeConfig("http://127.0.0.1:${server.address.port}")
            SupabaseClientManager.currentAccessToken = "test-jwt"

            // Calls & LiveKit
            assertTrue(SupabaseCallService.createCall("daniel", isVideo = false).isFailure)
            assertTrue(SupabaseCallService.updateCallStatus("daniel", SupabaseCallService.STATUS_ENDED).isFailure)
            assertTrue(SupabaseCallService.fetchLiveKitToken("daniel").isFailure)

            // Blocking
            assertTrue(SupabaseChatService.blockUser("daniel").isFailure)
            assertTrue(SupabaseChatService.unblockUser("daniel").isFailure)

            // Voice notes
            assertTrue(SupabaseVoiceNoteService.uploadVoiceNote("daniel", selfUuid, tempAudio).isFailure)
            assertTrue(SupabaseVoiceNoteService.uploadVoiceNote(roomUuid, "user_me", tempAudio).isFailure)
            assertTrue(SupabaseChatService.sendVoiceMessage("daniel", "path/a.m4a", 5).isFailure)

            // Status
            assertTrue(
                SupabaseStatusService.createStatus(
                    userId = "user_me",
                    userName = "Daniel",
                    userHandle = "daniel",
                    userAvatarColor = "#0066E6",
                    content = "Hello",
                    caption = "",
                    mediaPath = null,
                    mediaType = "text",
                    backgroundColor = "#0066E6",
                    fontStyle = "DISPLAY"
                ).isFailure
            )
            assertTrue(SupabaseStatusService.upsertStatusReaction("status_1", "user_me", "🔥").isFailure)
            assertTrue(SupabaseStatusService.recordStatusView("status_1", "daniel", "Daniel", "daniel").isSuccess)
            assertTrue(
                SupabaseStatusService.uploadStatusMedia(
                    context = ApplicationProvider.getApplicationContext(),
                    userId = "user_me",
                    mediaUriString = "content://media/external/images/media/1"
                ).isFailure
            )

            assertEquals("No HTTP request should be sent with non-UUID identifiers", 0, hitCount)
        } finally {
            tempAudio.delete()
            server.stop(0)
        }
    }

    @Test
    fun `ensureRoomPlaceholder never stores username as user_profiles id or participantIdsCsv`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            VibeChatDatabase::class.java
        ).allowMainThreadQueries().build()
        val repo = VibeChatRepository(db.vibeChatDao())

        try {
            repo.ensureRoomPlaceholder(
                roomId = roomUuid,
                currentUserId = selfUuid,
                peerId = "daniel",
                peerUsername = "daniel",
                peerDisplayName = "Daniel",
                peerAvatarUrl = null
            )

            val dao = db.vibeChatDao()
            assertNull("Must not insert non-UUID username into user_profiles", dao.getProfileById("daniel"))
            val conv = dao.getConversationById(roomUuid)
            assertEquals("Daniel", conv?.name)
            assertFalse("participantIdsCsv must not contain 'daniel'", conv?.participantIds().orEmpty().contains("daniel"))
            assertTrue(conv?.participantIds().orEmpty().contains(selfUuid))
        } finally {
            db.close()
        }
    }
}
