package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ConversationEntity
import com.example.data.local.LatestMessageStatus
import com.example.data.local.MessageEntity
import com.example.data.local.VibeChatDatabase
import com.example.data.remote.ChatMessageRowDto
import com.example.data.remote.ReadReceiptSignal
import com.example.data.remote.SupabaseChatService
import com.example.data.repository.VibeChatRepository
import com.example.ui.screens.ChatsTabScreen
import com.example.ui.theme.VibeChatTheme
import com.example.ui.viewmodel.ChatFilterType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class ReadReceiptTest {

    @get:Rule
    val composeTestRule = createComposeRule()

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
    fun `peer reply promotes earlier outgoing DM messages to READ and stale update never downgrades`() = runBlocking {
        val dao = db.vibeChatDao()
        dao.upsertConversation(
            ConversationEntity(
                id = "room-dm-read-1",
                name = "Daniel",
                isGroup = false,
                participantIdsCsv = "u_miebaka,u_daniel",
                lastMessageText = "hi",
                lastMessageTimestamp = 1_000L
            )
        )
        dao.upsertMessage(
            MessageEntity(
                id = "msg-out-1",
                conversationId = "room-dm-read-1",
                senderId = "u_miebaka",
                senderName = "You",
                content = "hi",
                deliveryStatus = "SENT",
                createdAtMillis = 1_000L
            )
        )

        // Daniel replies at t=5000 -> proves he viewed msg-out-1
        repository.upsertRemoteChatMessage(
            dto = ChatMessageRowDto(
                id = "msg-in-1",
                roomId = "room-dm-read-1",
                senderId = "u_daniel",
                body = "I'm fine",
                replyTo = null,
                createdAtMillis = 5_000L,
                editedAtMillis = null,
                isEdited = false,
                isDeleted = false,
                deliveryStatus = "SENT"
            ),
            currentUserId = "u_miebaka",
            currentUserName = "Miebaka",
            currentUserColor = "#0066E6"
        )

        assertEquals("READ", dao.getMessageById("msg-out-1")?.deliveryStatus)

        // Stale remote update reporting SENT must NOT downgrade READ back to SENT
        repository.upsertRemoteChatMessage(
            dto = ChatMessageRowDto(
                id = "msg-out-1",
                roomId = "room-dm-read-1",
                senderId = "u_miebaka",
                body = "hi",
                replyTo = null,
                createdAtMillis = 1_000L,
                editedAtMillis = null,
                isEdited = false,
                isDeleted = false,
                deliveryStatus = "SENT"
            ),
            currentUserId = "u_miebaka",
            currentUserName = "Miebaka",
            currentUserColor = "#0066E6"
        )

        assertEquals("READ", dao.getMessageById("msg-out-1")?.deliveryStatus)
    }

    @Test
    fun `markOutgoingMessagesAsReadUpTo matches case-insensitively and respects timestamp`() = runBlocking {
        val dao = db.vibeChatDao()
        dao.upsertMessage(
            MessageEntity(
                id = "m1",
                conversationId = "room-1",
                senderId = "U_ME_ABC",
                senderName = "You",
                content = "earlier",
                deliveryStatus = "SENT",
                createdAtMillis = 1_000L
            )
        )
        dao.upsertMessage(
            MessageEntity(
                id = "m2",
                conversationId = "room-1",
                senderId = "u_me_abc",
                senderName = "You",
                content = "later",
                deliveryStatus = "SENT",
                createdAtMillis = 5_000L
            )
        )

        repository.markOutgoingMessagesAsReadUpTo("room-1", "u_me_abc", 2_000L)

        assertEquals("READ", dao.getMessageById("m1")?.deliveryStatus)
        assertEquals("SENT", dao.getMessageById("m2")?.deliveryStatus)

        val latestMap = repository.latestMessageStatusesFlow.first()
        assertEquals("SENT", latestMap["room-1"]?.deliveryStatus)
        assertEquals(5_000L, latestMap["room-1"]?.createdAtMillis)
    }

    @Test
    fun `read receipt json round trip and parseMessageRow recognizes read_by and is_read`() {
        val signal = ReadReceiptSignal(roomId = "room-x", readerId = "u-2", readUpToMillis = 123_456L)
        val parsed = ReadReceiptSignal.fromJson(signal.toJson())
        assertNotNull(parsed)
        assertEquals(signal, parsed)

        val rowIsRead = SupabaseChatService.parseMessageRow(
            JSONObject()
                .put("id", "m-read-1")
                .put("room_id", "room-x")
                .put("sender_id", "u-1")
                .put("body", "hello")
                .put("created_at", "2026-12-28T00:41:00Z")
                .put("is_read", true)
        )
        assertEquals("READ", rowIsRead?.deliveryStatus)

        val rowReadBy = SupabaseChatService.parseMessageRow(
            JSONObject()
                .put("id", "m-read-2")
                .put("room_id", "room-x")
                .put("sender_id", "u-1")
                .put("body", "hello")
                .put("created_at", "2026-12-28T00:41:00Z")
                .put("read_by", JSONArray().put("u-2"))
        )
        assertEquals("READ", rowReadBy?.deliveryStatus)
    }

    @Test
    fun `chats list renders Read Sent and no ticks accurately`() {
        val convRead = ConversationEntity(
            id = "c_read",
            name = "Daniel",
            participantIdsCsv = "u_me,u_daniel",
            lastMessageText = "See you!",
            lastMessageTimestamp = 3_000L,
            unreadCount = 0
        )
        val convSent = ConversationEntity(
            id = "c_sent",
            name = "Sarah",
            participantIdsCsv = "u_me,u_sarah",
            lastMessageText = "Hello?",
            lastMessageTimestamp = 2_000L,
            unreadCount = 0
        )
        val convIncoming = ConversationEntity(
            id = "c_in",
            name = "Alex",
            participantIdsCsv = "u_me,u_alex",
            lastMessageText = "I'm fine",
            lastMessageTimestamp = 1_000L,
            unreadCount = 0
        )
        val statuses = mapOf(
            "c_read" to LatestMessageStatus("c_read", "u_me", "READ", "TEXT", 3_000L),
            "c_sent" to LatestMessageStatus("c_sent", "u_me", "SENT", "TEXT", 2_000L),
            "c_in" to LatestMessageStatus("c_in", "u_alex", "SENT", "TEXT", 1_000L)
        )

        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                ChatsTabScreen(
                    conversations = listOf(convRead, convSent, convIncoming),
                    searchQuery = "",
                    selectedFilter = ChatFilterType.ALL,
                    currentUserId = "u_me",
                    latestMessageStatuses = statuses,
                    onSearchQueryChange = {},
                    onFilterChange = {},
                    onOpenConversation = {},
                    onCreateGroupClick = {},
                    onNewDirectChatClick = {},
                    onTogglePin = {},
                    onToggleMute = {},
                    onDeleteConversation = {},
                    onSupabaseBadgeClick = {}
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("Read").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Sent").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithContentDescription("Read").fetchSemanticsNodes().size == 1)
        assertTrue(composeTestRule.onAllNodesWithContentDescription("Sent").fetchSemanticsNodes().size == 1)
    }
}
