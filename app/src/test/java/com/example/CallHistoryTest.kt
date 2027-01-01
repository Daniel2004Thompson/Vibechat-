package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.local.UserProfileEntity
import com.example.data.remote.CallRowDto
import com.example.data.remote.SupabaseCallService
import com.example.ui.screens.CallPhase
import com.example.ui.screens.ChatDetailScreen
import com.example.ui.screens.ChatsTabScreen
import com.example.ui.theme.VibeChatTheme
import com.example.ui.viewmodel.ChatFilterType
import com.example.ui.viewmodel.VibeChatViewModel
import com.example.util.CallDirection
import com.example.util.CallHistoryCache
import com.example.util.CallHistoryHelper
import com.example.util.ChatTimelineItem
import com.example.util.EffectiveCallStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class CallHistoryTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val selfId = "11111111-1111-1111-1111-111111111111"
    private val peerId = "22222222-2222-2222-2222-222222222222"
    private val otherId = "33333333-3333-3333-3333-333333333333"

    @Test
    fun `presentCall formats outgoing voice and video labels and no answer states accurately`() {
        val nowMs = 1_750_000_100_000L
        val recentIso = Instant.ofEpochMilli(nowMs - 5_000L).toString()

        val answeredVoice = CallRowDto("c1", selfId, peerId, "voice", "ended", createdAt = recentIso)
        val p1 = CallHistoryHelper.presentCall(answeredVoice, setOf(selfId), nowMs)!!
        assertEquals(CallDirection.OUTGOING, p1.direction)
        assertEquals("Voice call", p1.title)
        assertEquals(null, p1.subtitle)
        assertFalse(p1.isErrorStyle)

        val missedVideo = CallRowDto("c2", selfId, peerId, "video", "missed", createdAt = recentIso)
        val p2 = CallHistoryHelper.presentCall(missedVideo, setOf(selfId), nowMs)!!
        assertEquals("Video call", p2.title)
        assertEquals("No answer", p2.subtitle)
        assertEquals("Video call · No answer", p2.chatListPreview)
        assertFalse(p2.isErrorStyle)

        val declinedVoice = CallRowDto("c3", selfId, peerId, "voice", "declined", createdAt = recentIso)
        val p3 = CallHistoryHelper.presentCall(declinedVoice, setOf(selfId), nowMs)!!
        assertEquals("Voice call", p3.title)
        assertEquals("No answer", p3.subtitle)
        assertFalse(p3.isErrorStyle)
    }

    @Test
    fun `presentCall formats incoming missed in red and declined call accurately`() {
        val nowMs = 1_750_000_100_000L
        val recentIso = Instant.ofEpochMilli(nowMs - 5_000L).toString()

        val missedVoice = CallRowDto("c1", peerId, selfId, "voice", "missed", createdAt = recentIso)
        val p1 = CallHistoryHelper.presentCall(missedVoice, setOf(selfId), nowMs)!!
        assertEquals(CallDirection.INCOMING, p1.direction)
        assertEquals("Missed voice call", p1.title)
        assertTrue(p1.isErrorStyle)
        assertEquals("Missed voice call", p1.chatListPreview)

        val missedVideo = CallRowDto("c2", peerId, selfId, "video", "missed", createdAt = recentIso)
        val p2 = CallHistoryHelper.presentCall(missedVideo, setOf(selfId), nowMs)!!
        assertEquals("Missed video call", p2.title)
        assertTrue(p2.isErrorStyle)
        assertEquals("Missed video call", p2.chatListPreview)

        val declinedCall = CallRowDto("c3", peerId, selfId, "video", "declined", createdAt = recentIso)
        val p3 = CallHistoryHelper.presentCall(declinedCall, setOf(selfId), nowMs)!!
        assertEquals("Declined call", p3.title)
        assertFalse(p3.isErrorStyle)
        assertEquals("Declined call", p3.chatListPreview)
    }

    @Test
    fun `ringing call older than 30 seconds is treated as missed`() {
        val nowMs = 1_750_000_100_000L
        val freshRingingIso = Instant.ofEpochMilli(nowMs - 10_000L).toString()
        val staleRingingIso = Instant.ofEpochMilli(nowMs - 31_000L).toString()

        val freshIncoming = CallRowDto("c_fresh", peerId, selfId, "voice", "ringing", createdAt = freshRingingIso)
        val pFresh = CallHistoryHelper.presentCall(freshIncoming, setOf(selfId), nowMs)!!
        assertEquals(EffectiveCallStatus.RINGING, pFresh.effectiveStatus)
        assertFalse(pFresh.isErrorStyle)

        val staleIncoming = CallRowDto("c_stale_in", peerId, selfId, "video", "ringing", createdAt = staleRingingIso)
        val pStaleIn = CallHistoryHelper.presentCall(staleIncoming, setOf(selfId), nowMs)!!
        assertEquals(EffectiveCallStatus.MISSED, pStaleIn.effectiveStatus)
        assertEquals("Missed video call", pStaleIn.title)
        assertTrue(pStaleIn.isErrorStyle)

        val staleOutgoing = CallRowDto("c_stale_out", selfId, peerId, "voice", "ringing", createdAt = staleRingingIso)
        val pStaleOut = CallHistoryHelper.presentCall(staleOutgoing, setOf(selfId), nowMs)!!
        assertEquals(EffectiveCallStatus.MISSED, pStaleOut.effectiveStatus)
        assertEquals("Voice call", pStaleOut.title)
        assertEquals("No answer", pStaleOut.subtitle)
        assertFalse(pStaleOut.isErrorStyle)
    }

    @Test
    fun `buildChatTimeline mixes messages and matching 1to1 calls chronologically and ignores groups`() {
        val base = 1_750_000_000_000L
        val msg1 = MessageEntity(
            id = "m1",
            conversationId = "room1",
            senderId = selfId,
            senderName = "Me",
            content = "Hey",
            createdAtMillis = base + 1_000L
        )
        val callMid = CallRowDto(
            id = "call1",
            callerId = peerId,
            receiverId = selfId,
            type = "voice",
            status = "missed",
            createdAt = Instant.ofEpochMilli(base + 2_000L).toString()
        )
        val unrelatedCall = CallRowDto(
            id = "call_other",
            callerId = otherId,
            receiverId = selfId,
            type = "video",
            status = "ended",
            createdAt = Instant.ofEpochMilli(base + 2_500L).toString()
        )
        val msg2 = MessageEntity(
            id = "m2",
            conversationId = "room1",
            senderId = peerId,
            senderName = "Alex",
            content = "Sorry missed you",
            createdAtMillis = base + 3_000L
        )

        val directTimeline = CallHistoryHelper.buildChatTimeline(
            messages = listOf(msg2, msg1),
            calls = listOf(callMid, unrelatedCall),
            selfIds = setOf(selfId),
            peerIds = setOf(peerId),
            isGroup = false,
            isSelfChat = false,
            nowMillis = base + 60_000L
        )
        assertEquals(listOf("msg_m1", "call_call1", "msg_m2"), directTimeline.map { it.key })
        assertTrue(directTimeline[1] is ChatTimelineItem.Call)

        val groupTimeline = CallHistoryHelper.buildChatTimeline(
            messages = listOf(msg1, msg2),
            calls = listOf(callMid),
            selfIds = setOf(selfId),
            peerIds = setOf(peerId),
            isGroup = true,
            isSelfChat = false,
            nowMillis = base + 60_000L
        )
        assertEquals(listOf("msg_m1", "msg_m2"), groupTimeline.map { it.key })
    }

    @Test
    fun `parseCallListResponse and CallHistoryCache roundtrip persist calls across reloads`() {
        val raw = """
            [
              {"id":"c1","caller_id":"$selfId","receiver_id":"$peerId","type":"video","status":"missed","created_at":"2026-12-30T10:00:00Z"},
              {"id":"c2","caller_id":"$peerId","receiver_id":"$selfId","type":"voice","status":"declined","created_at":"2026-12-30T11:00:00Z"}
            ]
        """.trimIndent()
        val parsed = SupabaseCallService.parseCallListResponse(raw)
        assertEquals(2, parsed.size)
        assertTrue(parsed[0].isVideo)
        assertEquals("declined", parsed[1].status)

        val context = ApplicationProvider.getApplicationContext<Context>()
        CallHistoryCache.clear(context)
        CallHistoryCache.save(context, selfId, parsed)
        val reloaded = CallHistoryCache.load(context, selfId)
        assertEquals(2, reloaded.size)
        assertEquals("c2", reloaded[0].id)
        CallHistoryCache.clear(context, selfId)
        assertTrue(CallHistoryCache.load(context, selfId).isEmpty())
    }

    @Test
    fun `chat detail screen renders call entries and tapping calls back with same type`() {
        val nowMs = System.currentTimeMillis()
        val voiceCall = CallRowDto(
            id = "c_voice",
            callerId = peerId,
            receiverId = selfId,
            type = "voice",
            status = "missed",
            createdAt = Instant.ofEpochMilli(nowMs - 10_000L).toString()
        )
        val videoCall = CallRowDto(
            id = "c_video",
            callerId = selfId,
            receiverId = peerId,
            type = "video",
            status = "missed",
            createdAt = Instant.ofEpochMilli(nowMs - 5_000L).toString()
        )
        val conv = ConversationEntity(
            id = "room-1",
            name = "Alex",
            isGroup = false,
            participantIdsCsv = "$selfId,$peerId",
            lastMessageText = "Hello",
            lastMessageTimestamp = nowMs - 20_000L
        )
        var voiceCallbacks = 0
        var videoCallbacks = 0

        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                ChatDetailScreen(
                    conversation = conv,
                    messages = emptyList(),
                    currentUserId = selfId,
                    otherContact = UserProfileEntity(id = peerId, email = "", username = "alex", displayName = "Alex"),
                    replyingToMessage = null,
                    calls = listOf(voiceCall, videoCall),
                    resolvedPeerId = peerId,
                    onBack = {},
                    onOpenInfo = {},
                    onSendText = { _, _, _ -> },
                    onSendVoice = { _, _, _ -> },
                    onSelectReply = {},
                    onToggleReaction = { _, _ -> },
                    onToggleStar = {},
                    onDeleteMessage = {},
                    onStartVoiceCall = { voiceCallbacks++ },
                    onStartVideoCall = { videoCallbacks++ }
                )
            }
        }

        composeTestRule.onNodeWithTag("call_history_item_c_voice").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("call_history_item_c_video").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("Missed voice call").assertIsDisplayed()
        composeTestRule.onNodeWithText("Video call").assertIsDisplayed()
        composeTestRule.onNodeWithText("No answer").assertIsDisplayed()
        assertEquals(1, voiceCallbacks)
        assertEquals(1, videoCallbacks)
    }

    @Test
    fun `chats tab shows latest call preview when newer than last message`() {
        val nowMs = System.currentTimeMillis()
        val conv = ConversationEntity(
            id = "room-1",
            name = "Alex",
            isGroup = false,
            participantIdsCsv = "$selfId,$peerId",
            lastMessageText = "Older text message",
            lastMessageTimestamp = nowMs - 60_000L
        )
        val latestMissedCall = CallRowDto(
            id = "c_latest",
            callerId = peerId,
            receiverId = selfId,
            type = "video",
            status = "missed",
            createdAt = Instant.ofEpochMilli(nowMs - 5_000L).toString()
        )

        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                ChatsTabScreen(
                    conversations = listOf(conv),
                    searchQuery = "",
                    selectedFilter = ChatFilterType.ALL,
                    currentUserId = selfId,
                    callHistory = listOf(latestMissedCall),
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

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("conversation_call_preview_room-1", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithText("Missed video call", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `caller sees No answer instead of Missed call and receiver still sees Missed call`() {
        assertEquals("No answer", VibeChatViewModel.resolveMissedCallScreenNote(isCaller = true))
        assertEquals("Missed call", VibeChatViewModel.resolveMissedCallScreenNote(isCaller = false))
    }

    @Test
    fun `late Realtime updates are ignored after call screen is already ended`() {
        assertTrue(VibeChatViewModel.shouldIgnoreCallUpdate("call-1", CallPhase.ENDED, "call-1"))
        assertTrue(VibeChatViewModel.shouldIgnoreCallUpdate("call-1", CallPhase.IDLE, "call-1"))
        assertTrue(VibeChatViewModel.shouldIgnoreCallUpdate("call-1", CallPhase.OUTGOING_RINGING, "call-2"))
        assertFalse(VibeChatViewModel.shouldIgnoreCallUpdate("call-1", CallPhase.OUTGOING_RINGING, "call-1"))
        assertFalse(VibeChatViewModel.shouldIgnoreCallUpdate("call-1", CallPhase.CONNECTED, "call-1"))
    }
}
