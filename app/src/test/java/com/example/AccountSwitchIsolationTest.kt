package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.local.StatusStoryEntity
import com.example.data.local.UserProfileEntity
import com.example.data.local.VibeChatDatabase
import com.example.data.remote.ChatMessageRowDto
import com.example.data.repository.VibeChatRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AccountSwitchIsolationTest {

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
    fun `clearCachedChatsForSignOut clears all account tables and allows clean second account sync`() = runBlocking {
        val dao = db.vibeChatDao()
        val now = System.currentTimeMillis()

        // Seed Account A data across all four Room tables
        dao.upsertProfile(
            UserProfileEntity(
                id = "user-a",
                email = "alice@example.com",
                username = "alice",
                displayName = "Alice"
            )
        )
        dao.upsertProfile(
            UserProfileEntity(
                id = "user-a-contact",
                email = "bob@example.com",
                username = "bob",
                displayName = "Bob"
            )
        )
        dao.upsertConversation(
            ConversationEntity(
                id = "room-a",
                name = "Bob",
                isGroup = false,
                participantIdsCsv = "user-a,user-a-contact",
                lastMessageText = "Old account secret message",
                lastMessageTimestamp = now
            )
        )
        dao.upsertMessage(
            MessageEntity(
                id = "msg-a-1",
                conversationId = "room-a",
                senderId = "user-a-contact",
                senderName = "Bob",
                content = "Old account secret message",
                createdAtMillis = now
            )
        )
        dao.upsertStatusStory(
            StatusStoryEntity(
                id = "status-a-1",
                userId = "user-a-contact",
                userName = "Bob",
                userHandle = "bob",
                userAvatarColor = "#10B981",
                content = "Old account status",
                createdAtMillis = now,
                expiresAtMillis = now + 86_400_000L
            )
        )

        repository.clearCachedChatsForSignOut()

        assertTrue("Messages must be cleared on sign out", dao.getAllMessagesOnce().isEmpty())
        assertTrue("Conversations must be cleared on sign out", dao.getAllConversationsOnce().isEmpty())
        assertTrue("Statuses must be cleared on sign out", dao.getAllStatusStoriesOnce().isEmpty())
        assertTrue("Profiles must be cleared on sign out", dao.getAllProfilesOnce().isEmpty())

        // Incoming message for Account B should appear cleanly with zero Account A leftovers
        repository.upsertRemoteChatMessage(
            dto = ChatMessageRowDto(
                id = "msg-b-1",
                roomId = "room-b",
                senderId = "user-sender-b",
                body = "Hello second account!",
                replyTo = null,
                createdAtMillis = now + 1000L,
                editedAtMillis = null,
                isEdited = false,
                isDeleted = false,
                deliveryStatus = "SENT"
            ),
            currentUserId = "user-b",
            currentUserName = "Account B",
            currentUserColor = "#0066E6"
        )

        val conversations = dao.getAllConversationsOnce()
        val messages = dao.getAllMessagesOnce()
        assertEquals(1, conversations.size)
        assertEquals("room-b", conversations.first().id)
        assertEquals(listOf("user-b", "user-sender-b"), conversations.first().participantIds())
        assertEquals(1, messages.size)
        assertEquals("Hello second account!", messages.first().content)
    }
}
