package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.local.VibeChatDatabase
import com.example.data.remote.ChatMessageRowDto
import com.example.data.remote.SupabaseChatService
import com.example.data.remote.SupabaseClientManager
import com.example.data.repository.VibeChatRepository
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UnreadCountTest {

    private lateinit var db: VibeChatDatabase
    private lateinit var repository: VibeChatRepository

    private var originalUrl: String = ""
    private var originalToken: String? = null

    private val meId = "11111111-1111-4111-8111-111111111111"
    private val peerId = "22222222-2222-4222-8222-222222222222"
    private val roomId = "33333333-3333-4333-8333-333333333333"

    @Before
    fun setUp() {
        originalUrl = SupabaseClientManager.rawUrl
        originalToken = SupabaseClientManager.currentAccessToken
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            VibeChatDatabase::class.java
        ).allowMainThreadQueries().build()
        repository = VibeChatRepository(db.vibeChatDao())
    }

    @After
    fun tearDown() {
        db.close()
        SupabaseClientManager.applyRuntimeConfig(originalUrl)
        SupabaseClientManager.currentAccessToken = originalToken
    }

    @Test
    fun `computeUnreadCount counts only other peoples non-deleted messages newer than last_read_at`() {
        val messages = listOf(
            // Peer message before cutoff (even though deliveryStatus is SENT)
            row(id = "m1", senderId = peerId, body = "old", createdAtMillis = 1_000L, deliveryStatus = "SENT"),
            // Peer message exactly at cutoff (already read)
            row(id = "m2", senderId = peerId, body = "boundary", createdAtMillis = 2_000L, deliveryStatus = "DELIVERED"),
            // My own message after cutoff (must not count)
            row(id = "m3", senderId = meId.uppercase(), body = "my reply", createdAtMillis = 3_000L, deliveryStatus = "SENT"),
            // Deleted peer message after cutoff (must not count)
            row(id = "m4", senderId = peerId, body = "gone", createdAtMillis = 4_000L, isDeleted = true),
            // Empty text message after cutoff (must not count)
            row(id = "m5", senderId = peerId, body = "   ", createdAtMillis = 4_500L),
            // Unread peer text message
            row(id = "m6", senderId = peerId, body = "new 1", createdAtMillis = 5_000L, deliveryStatus = "SENT"),
            // Unread peer voice note
            row(id = "m7", senderId = peerId, body = "", createdAtMillis = 6_000L, messageType = "VOICE")
        )

        val unread = SupabaseChatService.computeUnreadCount(
            messages = messages,
            selfIds = setOf(meId),
            myLastReadAtMillis = 2_000L
        )
        assertEquals(2, unread)

        val unreadNeverRead = SupabaseChatService.computeUnreadCount(
            messages = messages,
            selfIds = setOf(meId),
            myLastReadAtMillis = null
        )
        // m1, m2, m6, m7 are visible non-deleted peer messages
        assertEquals(4, unreadNeverRead)
    }

    @Test
    fun `markChatRead validates auth and UUID then posts p_room and parses returned timestamptz`() = runBlocking {
        SupabaseClientManager.currentAccessToken = null
        assertTrue(SupabaseChatService.markChatRead(roomId).isFailure)

        SupabaseClientManager.currentAccessToken = "test-jwt"
        assertTrue(SupabaseChatService.markChatRead("not-a-uuid").isFailure)

        var capturedPath = ""
        var capturedBody = ""
        val serverReadIso = "2026-12-31T02:15:30Z"

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            capturedPath = exchange.requestURI.rawPath
            capturedBody = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()
            val bytes = "\"$serverReadIso\"".toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()

        try {
            SupabaseClientManager.applyRuntimeConfig("http://127.0.0.1:${server.address.port}")
            val result = SupabaseChatService.markChatRead(roomId)

            assertTrue(result.isSuccess)
            assertEquals("/rest/v1/rpc/mark_chat_read", capturedPath)
            assertEquals(roomId, JSONObject(capturedBody).optString("p_room"))
            assertEquals(Instant.parse(serverReadIso).toEpochMilli(), result.getOrNull())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `fetchVisibleRoomsWithMessages uses my chat_members last_read_at instead of deliveryStatus`() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val pathAndQuery = exchange.requestURI.rawPath +
                (exchange.requestURI.rawQuery?.let { "?$it" } ?: "")
            val json = when {
                pathAndQuery.startsWith("/rest/v1/chat_hidden") -> "[]"
                pathAndQuery.startsWith("/rest/v1/chat_messages") -> """
                    [
                      {"id":"m1","room_id":"$roomId","sender_id":"$peerId","body":"one","created_at":"2026-12-31T02:01:00Z","delivery_status":"SENT"},
                      {"id":"m2","room_id":"$roomId","sender_id":"$peerId","body":"two","created_at":"2026-12-31T02:02:00Z","delivery_status":"SENT"},
                      {"id":"m3","room_id":"$roomId","sender_id":"$peerId","body":"three","created_at":"2026-12-31T02:03:00Z","delivery_status":"DELIVERED"},
                      {"id":"m4","room_id":"$roomId","sender_id":"$peerId","body":"four","created_at":"2026-12-31T02:04:00Z","delivery_status":"SENT"},
                      {"id":"m5","room_id":"$roomId","sender_id":"$peerId","body":"five","created_at":"2026-12-31T02:05:00Z","delivery_status":"SENT"}
                    ]
                """.trimIndent()
                pathAndQuery.startsWith("/rest/v1/chat_rooms") -> """[{"id":"$roomId","is_group":false}]"""
                pathAndQuery.startsWith("/rest/v1/chat_members") -> """
                    [
                      {"room_id":"$roomId","user_id":"$meId","last_read_at":"2026-12-31T02:03:00Z"},
                      {"room_id":"$roomId","user_id":"$peerId","last_read_at":"2026-12-31T02:00:00Z"}
                    ]
                """.trimIndent()
                pathAndQuery.startsWith("/rest/v1/chat_profiles") ->
                    """[{"id":"$peerId","username":"daniel","display_name":"Daniel"}]"""
                else -> "[]"
            }
            val bytes = json.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()

        try {
            SupabaseClientManager.applyRuntimeConfig("http://127.0.0.1:${server.address.port}")
            SupabaseClientManager.currentAccessToken = "test-jwt"

            val res = SupabaseChatService.fetchVisibleRoomsWithMessages(currentUserId = meId)
            assertTrue(res.isSuccess)
            val sync = res.getOrThrow()
            val room = sync.rooms.single()
            assertEquals(2, room.unreadCount)
            assertEquals(Instant.parse("2026-12-31T02:03:00Z").toEpochMilli(), room.myLastReadAtMillis)
            assertEquals(
                Instant.parse("2026-12-31T02:03:00Z").toEpochMilli(),
                sync.selfLastReadByRoom[roomId]
            )
            assertEquals(
                Instant.parse("2026-12-31T02:00:00Z").toEpochMilli(),
                sync.peerLastReadByRoom[roomId]
            )
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `stale server last_read_at does not resurrect old unread count until sign out clears watermark`() = runBlocking {
        val m5Millis = Instant.parse("2026-12-31T02:05:00Z").toEpochMilli()
        val staleServerReadIso = "2026-12-31T02:00:00Z"

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val pathAndQuery = exchange.requestURI.rawPath +
                (exchange.requestURI.rawQuery?.let { "?$it" } ?: "")
            val json = when {
                pathAndQuery.startsWith("/rest/v1/chat_hidden") -> "[]"
                pathAndQuery.startsWith("/rest/v1/chat_messages") -> """
                    [
                      {"id":"m1","room_id":"$roomId","sender_id":"$peerId","body":"1","created_at":"2026-12-31T02:01:00Z"},
                      {"id":"m2","room_id":"$roomId","sender_id":"$peerId","body":"2","created_at":"2026-12-31T02:02:00Z"},
                      {"id":"m3","room_id":"$roomId","sender_id":"$peerId","body":"3","created_at":"2026-12-31T02:03:00Z"},
                      {"id":"m4","room_id":"$roomId","sender_id":"$peerId","body":"4","created_at":"2026-12-31T02:04:00Z"},
                      {"id":"m5","room_id":"$roomId","sender_id":"$peerId","body":"5","created_at":"2026-12-31T02:05:00Z"}
                    ]
                """.trimIndent()
                pathAndQuery.startsWith("/rest/v1/chat_rooms") -> """[{"id":"$roomId","is_group":false}]"""
                pathAndQuery.startsWith("/rest/v1/chat_members") -> """
                    [
                      {"room_id":"$roomId","user_id":"$meId","last_read_at":"$staleServerReadIso"},
                      {"room_id":"$roomId","user_id":"$peerId","last_read_at":"$staleServerReadIso"}
                    ]
                """.trimIndent()
                pathAndQuery.startsWith("/rest/v1/chat_profiles") ->
                    """[{"id":"$peerId","username":"daniel","display_name":"Daniel"}]"""
                else -> "[]"
            }
            val bytes = json.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()

        try {
            SupabaseClientManager.applyRuntimeConfig("http://127.0.0.1:${server.address.port}")
            SupabaseClientManager.currentAccessToken = "test-jwt"

            // First sync with stale read_at sees 5 unread
            repository.syncChatRoomsFromSupabase(currentUserId = meId)
            assertEquals(5, db.vibeChatDao().getConversationById(roomId)?.unreadCount)

            // User reads the chat locally up to m5 timestamp
            repository.markConversationRead(conversationId = roomId, currentUserId = meId, readAtMillis = m5Millis)
            assertEquals(0, db.vibeChatDao().getConversationById(roomId)?.unreadCount)

            // Subsequent sync with stale server last_read_at must keep unread at 0
            repository.syncChatRoomsFromSupabase(currentUserId = meId)
            assertEquals(0, db.vibeChatDao().getConversationById(roomId)?.unreadCount)

            // Signing out clears local watermarks so another session uses server truth
            repository.clearCachedChatsForSignOut()
            repository.syncChatRoomsFromSupabase(currentUserId = meId)
            assertEquals(5, db.vibeChatDao().getConversationById(roomId)?.unreadCount)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `recomputeUnreadCountForRoom respects local read watermark and ignores deleted and own messages`() = runBlocking {
        val dao = db.vibeChatDao()
        dao.upsertConversation(
            ConversationEntity(
                id = roomId,
                name = "Daniel",
                participantIdsCsv = "$meId,$peerId",
                lastMessageText = "new",
                lastMessageTimestamp = 6_000L,
                unreadCount = 0
            )
        )
        dao.upsertMessage(
            MessageEntity(
                id = "m1",
                conversationId = roomId,
                senderId = peerId,
                senderName = "Daniel",
                content = "already read",
                createdAtMillis = 1_000L
            )
        )
        dao.upsertMessage(
            MessageEntity(
                id = "m2",
                conversationId = roomId,
                senderId = meId,
                senderName = "Me",
                content = "own",
                createdAtMillis = 4_000L
            )
        )
        dao.upsertMessage(
            MessageEntity(
                id = "m3",
                conversationId = roomId,
                senderId = peerId,
                senderName = "Daniel",
                content = "deleted",
                messageType = "DELETED",
                createdAtMillis = 5_000L
            )
        )
        dao.upsertMessage(
            MessageEntity(
                id = "m4",
                conversationId = roomId,
                senderId = peerId,
                senderName = "Daniel",
                content = "new",
                createdAtMillis = 6_000L
            )
        )

        repository.recordSelfReadTimestamp(roomId, 2_000L)
        repository.recomputeUnreadCountForRoom(roomId, setOf(meId))

        val conv = dao.getConversationById(roomId)
        assertNotNull(conv)
        assertEquals(1, conv?.unreadCount)
    }

    private fun row(
        id: String,
        senderId: String,
        body: String,
        createdAtMillis: Long,
        isDeleted: Boolean = false,
        deliveryStatus: String = "SENT",
        messageType: String = "TEXT"
    ) = ChatMessageRowDto(
        id = id,
        roomId = roomId,
        senderId = senderId,
        body = body,
        replyTo = null,
        createdAtMillis = createdAtMillis,
        editedAtMillis = null,
        isEdited = false,
        isDeleted = isDeleted,
        deliveryStatus = deliveryStatus,
        messageType = messageType
    )
}
