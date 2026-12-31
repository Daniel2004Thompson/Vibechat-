package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.remote.SupabaseChatService
import com.example.ui.screens.ChatDetailScreen
import com.example.ui.theme.VibeChatTheme
import com.example.util.SyncCursorStore
import com.example.util.SyncProfiler
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class FastSyncTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        SyncCursorStore.clearForUser(context, userId = null)
        SyncProfiler.reset()
    }

    @Test
    fun `SyncCursorStore isolates users and clears only target user on sign out`() {
        val userA = "11111111-1111-1111-1111-111111111111"
        val userB = "22222222-2222-2222-2222-222222222222"
        val roomId = "room_alpha"

        SyncCursorStore.setRoomsLastSyncMillis(context, userA, 10_000L)
        SyncCursorStore.setRoomLastSyncMillis(context, userA, roomId, 12_000L)
        SyncCursorStore.setRoomHasMoreOlder(context, userA, roomId, true)

        SyncCursorStore.setRoomsLastSyncMillis(context, userB, 20_000L)
        SyncCursorStore.setRoomHasMoreOlder(context, userB, roomId, false)

        // Schema hints are global
        SyncCursorStore.setProfileIdColumn(context, "user_id")
        SyncCursorStore.setMemberUserColumn(context, "user_id")
        SyncCursorStore.setMessageChangeFilterMode(context, "edited")

        // Cursor never regresses backwards
        SyncCursorStore.setRoomsLastSyncMillis(context, userA, 5_000L)
        assertEquals(10_000L, SyncCursorStore.getRoomsLastSyncMillis(context, userA))
        assertEquals(12_000L, SyncCursorStore.getRoomLastSyncMillis(context, userA, roomId))
        assertTrue(SyncCursorStore.getRoomHasMoreOlder(context, userA, roomId))
        assertEquals(20_000L, SyncCursorStore.getRoomsLastSyncMillis(context, userB))
        assertFalse(SyncCursorStore.getRoomHasMoreOlder(context, userB, roomId))

        // Sign out userA clears userA cursors but preserves userB and schema hints
        SyncCursorStore.clearForUser(context, userA)
        assertNull(SyncCursorStore.getRoomsLastSyncMillis(context, userA))
        assertNull(SyncCursorStore.getRoomLastSyncMillis(context, userA, roomId))
        assertFalse(SyncCursorStore.getRoomHasMoreOlder(context, userA, roomId))
        assertEquals(20_000L, SyncCursorStore.getRoomsLastSyncMillis(context, userB))
        assertEquals("user_id", SyncCursorStore.getProfileIdColumn(context))
        assertEquals("user_id", SyncCursorStore.getMemberUserColumn(context))
        assertEquals("edited", SyncCursorStore.getMessageChangeFilterMode(context))
    }

    @Test
    fun `toCursorIsoWithOverlap subtracts 2 seconds safely`() {
        val ts = 1_750_000_010_000L
        assertEquals(
            Instant.ofEpochMilli(ts - 2_000L).toString(),
            SyncCursorStore.toCursorIsoWithOverlap(ts)
        )
        assertEquals(
            Instant.ofEpochMilli(0L).toString(),
            SyncCursorStore.toCursorIsoWithOverlap(500L)
        )
    }

    @Test
    fun `SyncProfiler records measures and resets step timings`() = runTest {
        val out = SyncProfiler.measure("phase1_rooms") {
            "ok"
        }
        assertEquals("ok", out)
        assertTrue(SyncProfiler.snapshot().containsKey("phase1_rooms"))
        assertTrue((SyncProfiler.latestTimingsMs.value["phase1_rooms"] ?: -1L) >= 0L)

        SyncProfiler.record("phase2_calls", 42L)
        assertEquals(42L, SyncProfiler.snapshot()["phase2_calls"])

        SyncProfiler.reset()
        assertTrue(SyncProfiler.snapshot().isEmpty())
        assertTrue(SyncProfiler.latestTimingsMs.value.isEmpty())
    }

    @Test
    fun `buildMessagesChangedPath covers all 4 filter modes and room scoping`() {
        val since = "2026-12-01T00:00:00Z"
        val encSince = java.net.URLEncoder.encode(since, "UTF-8")

        val full = SupabaseChatService.buildMessagesChangedPath("room-1", since, "full", 100)
        assertTrue(full.contains("room_id=eq.room-1&"))
        assertTrue(full.contains("or=(created_at.gt.$encSince,edited_at.gt.$encSince,updated_at.gt.$encSince,deleted_at.gt.$encSince)"))
        assertTrue(full.contains("limit=100"))

        val updated = SupabaseChatService.buildMessagesChangedPath(null, since, "updated", 250)
        assertFalse(updated.contains("room_id=eq."))
        assertTrue(updated.contains("or=(created_at.gt.$encSince,updated_at.gt.$encSince,deleted_at.gt.$encSince)"))
        assertTrue(updated.contains("limit=250"))

        val edited = SupabaseChatService.buildMessagesChangedPath("room-2", since, "edited", 50)
        assertTrue(edited.contains("or=(created_at.gt.$encSince,edited_at.gt.$encSince,deleted_at.gt.$encSince)"))

        val created = SupabaseChatService.buildMessagesChangedPath("room-2", since, "created", 50)
        assertTrue(created.contains("created_at=gt.$encSince"))
        assertFalse(created.contains("edited_at.gt."))
    }

    @Test
    fun `buildOlderMessagesPath uses keyset lt cursor and descending order`() {
        val before = "2026-12-01T12:30:00Z"
        val encBefore = java.net.URLEncoder.encode(before, "UTF-8")
        val path = SupabaseChatService.buildOlderMessagesPath("room-xyz", before, 30)
        assertEquals(
            "/rest/v1/chat_messages?room_id=eq.room-xyz&created_at=lt.$encBefore&order=created_at.desc&limit=30&select=*",
            path
        )
    }

    @Test
    fun `ChatDetailScreen shows older messages loader when hasMoreOlder and isLoadingOlder`() {
        val conv = ConversationEntity(
            id = "room_1",
            name = "Alex",
            isGroup = false,
            participantIdsCsv = "u1,u2"
        )
        val msg = MessageEntity(
            id = "m1",
            conversationId = "room_1",
            senderId = "u2",
            senderName = "Alex",
            content = "Hello!",
            createdAtMillis = 1_750_000_000_000L
        )
        var loadMoreCalls = 0

        composeTestRule.setContent {
            VibeChatTheme {
                ChatDetailScreen(
                    conversation = conv,
                    messages = listOf(msg),
                    currentUserId = "u1",
                    replyingToMessage = null,
                    hasMoreOlder = true,
                    isLoadingOlder = true,
                    onLoadOlderMessages = { loadMoreCalls++ },
                    onBack = {},
                    onOpenInfo = {},
                    onSendText = { _, _, _ -> },
                    onSendVoice = { _, _, _ -> },
                    onSelectReply = {},
                    onToggleReaction = { _, _ -> },
                    onToggleStar = {},
                    onDeleteMessage = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("older_messages_loader").assertIsDisplayed()
        composeTestRule.onNodeWithText("Hello!").assertIsDisplayed()
        // When isLoadingOlder is true, duplicate loadMore must not fire
        assertEquals(0, loadMoreCalls)
    }

    @Test
    fun `ChatDetailScreen triggers onLoadOlderMessages when top items are visible`() {
        val conv = ConversationEntity(
            id = "room_2",
            name = "Sam",
            isGroup = false,
            participantIdsCsv = "u1,u2"
        )
        val msg = MessageEntity(
            id = "m1",
            conversationId = "room_2",
            senderId = "u2",
            senderName = "Sam",
            content = "Recent message",
            createdAtMillis = 1_750_000_000_000L
        )
        var loadMoreCalls = 0

        composeTestRule.setContent {
            VibeChatTheme {
                ChatDetailScreen(
                    conversation = conv,
                    messages = listOf(msg),
                    currentUserId = "u1",
                    replyingToMessage = null,
                    hasMoreOlder = true,
                    isLoadingOlder = false,
                    onLoadOlderMessages = { loadMoreCalls++ },
                    onBack = {},
                    onOpenInfo = {},
                    onSendText = { _, _, _ -> },
                    onSendVoice = { _, _, _ -> },
                    onSelectReply = {},
                    onToggleReaction = { _, _ -> },
                    onToggleStar = {},
                    onDeleteMessage = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("older_messages_loader").assertIsDisplayed()
        composeTestRule.onNodeWithText("Scroll up for older messages").assertIsDisplayed()
        assertTrue(loadMoreCalls >= 1)
    }
}
