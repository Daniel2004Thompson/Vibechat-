package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.local.UserProfileEntity
import com.example.data.local.VibeChatDatabase
import com.example.data.remote.ChatMessageRowDto
import com.example.data.repository.VibeChatRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IncomingMessageSyncTest {

    private lateinit var db: VibeChatDatabase
    private lateinit var repository: VibeChatRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            VibeChatDatabase::class.java
        ).allowMainThreadQueries().build()
        repository = VibeChatRepository(db.vibeChatDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `purgeAllMockData preserves incoming direct conversation and messages from unsaved user`() = runBlocking {
        val dao = db.vibeChatDao()
        dao.upsertProfile(
            UserProfileEntity(
                id = "user-stranger-1",
                email = "stranger@example.com",
                username = "alexsender",
                displayName = "Alex Sender",
                isSavedContact = false
            )
        )
        dao.upsertConversation(
            ConversationEntity(
                id = "room-uuid-real-1",
                name = "Alex Sender",
                isGroup = false,
                participantIdsCsv = "user-me-1,user-stranger-1",
                lastMessageText = "Hey! Are you there?",
                lastMessageTimestamp = 1700000005000L,
                unreadCount = 1
            )
        )
        dao.upsertMessage(
            MessageEntity(
                id = "msg-uuid-real-1",
                conversationId = "room-uuid-real-1",
                senderId = "user-stranger-1",
                senderName = "Alex Sender",
                content = "Hey! Are you there?",
                createdAtMillis = 1700000005000L
            )
        )

        repository.purgeAllMockData(currentUserId = "user-me-1", currentUserEmail = "me@example.com")

        val conv = dao.getConversationById("room-uuid-real-1")
        assertNotNull("Incoming direct chat from unsaved user must not be wiped", conv)
        assertEquals("Hey! Are you there?", conv?.lastMessageText)
        assertEquals(1, dao.getMessagesForConversationOnce("room-uuid-real-1").size)
        assertFalse(
            "Peer must remain unsaved in Contacts until explicitly added",
            dao.getProfileById("user-stranger-1")?.isSavedContact ?: true
        )
    }

    @Test
    fun `upsertRemoteChatMessage creates room with both participants and persists message`() = runBlocking {
        val dto = ChatMessageRowDto(
            id = "msg-rt-1",
            roomId = "room-rt-1",
            senderId = "user-other-99",
            body = "Hi before you searched my username!",
            replyTo = null,
            createdAtMillis = 1700000010000L,
            editedAtMillis = null,
            isEdited = false,
            isDeleted = false,
            deliveryStatus = "SENT"
        )

        repository.upsertRemoteChatMessage(
            dto = dto,
            currentUserId = "user-me-1",
            currentUserName = "Me",
            currentUserColor = "#0066E6"
        )

        val conv = db.vibeChatDao().getConversationById("room-rt-1")
        assertNotNull(conv)
        assertEquals(listOf("user-me-1", "user-other-99"), conv?.participantIds())
        assertEquals("Hi before you searched my username!", conv?.lastMessageText)
        assertEquals(1, db.vibeChatDao().getMessagesForConversationOnce("room-rt-1").size)
    }

    @Test
    fun `syncChatRoomsFromSupabase falls back to chat_members per-room fetch for receiver when bulk query fails`() = runBlocking {
        val originalUrl = com.example.data.remote.SupabaseClientManager.rawUrl
        val originalToken = com.example.data.remote.SupabaseClientManager.currentAccessToken
        val observedBulkQuery = mutableListOf<String>()

        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val pathAndQuery = exchange.requestURI.rawPath +
                (exchange.requestURI.rawQuery?.let { "?$it" } ?: "")
            val (status, json) = when {
                pathAndQuery.startsWith("/rest/v1/chat_hidden") -> 200 to "[]"
                pathAndQuery.startsWith("/rest/v1/chat_messages") && !pathAndQuery.contains("room_id=eq.") -> {
                    observedBulkQuery.add(pathAndQuery)
                    400 to """{"message":"room_id filter required"}"""
                }
                pathAndQuery.startsWith("/rest/v1/chat_members") && pathAndQuery.contains("user_id=eq.user-receiver") -> {
                    200 to """[{"room_id":"room-dm-1","user_id":"user-receiver"}]"""
                }
                pathAndQuery.startsWith("/rest/v1/chat_messages") && pathAndQuery.contains("room_id=eq.room-dm-1") -> {
                    200 to """[{"id":"m-2","room_id":"room-dm-1","sender_id":"user-sender","body":"good evening","created_at":"2026-12-31T02:10:00Z"},{"id":"m-1","room_id":"room-dm-1","sender_id":"user-sender","body":"hello","created_at":"2026-12-31T02:09:00Z"}]"""
                }
                pathAndQuery.startsWith("/rest/v1/chat_rooms") -> {
                    200 to """[{"id":"room-dm-1","is_group":false}]"""
                }
                pathAndQuery.startsWith("/rest/v1/chat_members") && pathAndQuery.contains("room_id=in.") -> {
                    200 to """[{"room_id":"room-dm-1","user_id":"user-receiver"},{"room_id":"room-dm-1","user_id":"user-sender"}]"""
                }
                pathAndQuery.startsWith("/rest/v1/chat_profiles") -> {
                    200 to """[{"id":"user-sender","username":"daniel","display_name":"Daniel"}]"""
                }
                else -> 200 to "[]"
            }
            val bytes = json.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()

        try {
            com.example.data.remote.SupabaseClientManager.applyRuntimeConfig("http://127.0.0.1:${server.address.port}")
            com.example.data.remote.SupabaseClientManager.currentAccessToken = "test-access-token"

            val res = repository.syncChatRoomsFromSupabase(
                currentUserId = "user-receiver",
                selfDisplayName = "uniport",
                selfUsername = "uniport"
            )

            assertEquals(true, res.isSuccess)
            assertEquals(1, res.getOrNull())
            assertEquals(true, observedBulkQuery.any { it.contains("order=created_at.desc") })

            val conv = db.vibeChatDao().getConversationById("room-dm-1")
            assertNotNull("Receiver must see direct chat immediately on sign-in", conv)
            assertEquals("Daniel", conv?.name)
            assertEquals("good evening", conv?.lastMessageText)
            assertEquals(2, conv?.unreadCount)
            assertEquals(true, conv?.participantIds()?.contains("user-receiver"))

            val msgs = db.vibeChatDao().getMessagesForConversationOnce("room-dm-1")
            assertEquals(listOf("hello", "good evening"), msgs.map { it.content })
        } finally {
            server.stop(0)
            com.example.data.remote.SupabaseClientManager.applyRuntimeConfig(originalUrl)
            com.example.data.remote.SupabaseClientManager.currentAccessToken = originalToken
        }
    }

    @Test
    fun `syncChatRoomsFromSupabase recovers sent messages for sender when bulk query omits room`() = runBlocking {
        val originalUrl = com.example.data.remote.SupabaseClientManager.rawUrl
        val originalToken = com.example.data.remote.SupabaseClientManager.currentAccessToken

        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val pathAndQuery = exchange.requestURI.rawPath +
                (exchange.requestURI.rawQuery?.let { "?$it" } ?: "")
            val (status, json) = when {
                pathAndQuery.startsWith("/rest/v1/chat_hidden") -> 200 to "[]"
                pathAndQuery.startsWith("/rest/v1/chat_messages") && !pathAndQuery.contains("room_id=eq.") -> {
                    200 to "[]"
                }
                pathAndQuery.startsWith("/rest/v1/chat_members") && pathAndQuery.contains("user_id=eq.user-sender") -> {
                    200 to """[{"room_id":"room-dm-2","user_id":"user-sender"}]"""
                }
                pathAndQuery.startsWith("/rest/v1/chat_messages") && pathAndQuery.contains("room_id=eq.room-dm-2") -> {
                    200 to """[{"id":"m-sent-1","room_id":"room-dm-2","sender_id":"user-sender","body":"good evening","created_at":"2026-12-31T02:10:00Z"}]"""
                }
                pathAndQuery.startsWith("/rest/v1/chat_rooms") -> {
                    200 to """[{"id":"room-dm-2","is_group":false}]"""
                }
                pathAndQuery.startsWith("/rest/v1/chat_members") && pathAndQuery.contains("room_id=in.") -> {
                    200 to """[{"room_id":"room-dm-2","user_id":"user-sender"},{"room_id":"room-dm-2","user_id":"user-uniport"}]"""
                }
                pathAndQuery.startsWith("/rest/v1/chat_profiles") -> {
                    200 to """[{"id":"user-uniport","username":"uniport","display_name":"uniport"}]"""
                }
                else -> 200 to "[]"
            }
            val bytes = json.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()

        try {
            com.example.data.remote.SupabaseClientManager.applyRuntimeConfig("http://127.0.0.1:${server.address.port}")
            com.example.data.remote.SupabaseClientManager.currentAccessToken = "test-access-token"

            val res = repository.syncChatRoomsFromSupabase(
                currentUserId = "user-sender",
                selfDisplayName = "Daniel",
                selfUsername = "daniel"
            )

            assertEquals(true, res.isSuccess)
            assertEquals(1, res.getOrNull())

            val conv = db.vibeChatDao().getConversationById("room-dm-2")
            assertNotNull("Sender must see previously sent direct chat without searching username", conv)
            assertEquals("uniport", conv?.name)
            assertEquals("good evening", conv?.lastMessageText)
            assertEquals(0, conv?.unreadCount)
            assertEquals(true, conv?.participantIds()?.contains("user-sender"))
        } finally {
            server.stop(0)
            com.example.data.remote.SupabaseClientManager.applyRuntimeConfig(originalUrl)
            com.example.data.remote.SupabaseClientManager.currentAccessToken = originalToken
        }
    }
}
