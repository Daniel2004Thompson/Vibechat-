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
}
