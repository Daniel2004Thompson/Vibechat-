package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.MessageEntity
import com.example.data.remote.CallRowDto
import com.example.data.remote.SupabaseCallService
import com.example.data.remote.SupabaseChatService
import com.example.data.remote.SupabaseClientManager
import com.example.util.CallHistoryCache
import com.example.util.CallHistoryHelper
import com.example.util.ChatTimelineItem
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GroupChatAndCallTest {

    private val selfId = "11111111-1111-1111-1111-111111111111"
    private val peerId = "22222222-2222-2222-2222-222222222222"
    private val groupRoomId = "33333333-3333-3333-3333-333333333333"
    private val otherGroupRoomId = "44444444-4444-4444-4444-444444444444"

    @Test
    fun parseCallRow_acceptsGroupCallWithoutReceiverId() {
        val json = JSONObject()
            .put("id", "call-grp-1")
            .put("caller_id", peerId)
            .put("receiver_id", JSONObject.NULL)
            .put("room_id", groupRoomId)
            .put("type", "video")
            .put("status", "ringing")
            .put("created_at", "2027-01-02T05:00:00Z")

        val row = SupabaseCallService.parseCallRow(json)
        assertNotNull(row)
        assertTrue(row!!.isGroupCall)
        assertEquals("", row.receiverId)
        assertEquals(groupRoomId, row.roomId)
        assertTrue(row.isVideo)
        assertEquals("ringing", row.status)
    }

    @Test
    fun parseCallRow_rejectsRowWithoutReceiverIdAndRoomId() {
        val json = JSONObject()
            .put("id", "call-bad")
            .put("caller_id", peerId)
            .put("type", "voice")
            .put("status", "ringing")

        assertNull(SupabaseCallService.parseCallRow(json))
    }

    @Test
    fun parseCallRow_keepsDirectCallAsNonGroup() {
        val json = JSONObject()
            .put("id", "call-dm-1")
            .put("caller_id", selfId)
            .put("receiver_id", peerId)
            .put("room_id", groupRoomId)
            .put("type", "voice")
            .put("status", "ended")

        val row = SupabaseCallService.parseCallRow(json)
        assertNotNull(row)
        assertFalse(row!!.isGroupCall)
        assertEquals(peerId, row.receiverId)
    }

    @Test
    fun callsForPeer_excludesGroupCalls_andCallsForRoomMatchesOnlyTargetGroup() {
        val directCall = CallRowDto(
            id = "dm-1",
            callerId = selfId,
            receiverId = peerId,
            type = "voice",
            status = "ended",
            roomId = groupRoomId,
            createdAt = Instant.ofEpochMilli(1_000L).toString()
        )
        val groupCall1 = CallRowDto(
            id = "grp-1",
            callerId = peerId,
            receiverId = "",
            type = "video",
            status = "accepted",
            roomId = groupRoomId,
            createdAt = Instant.ofEpochMilli(2_000L).toString()
        )
        val groupCall2 = CallRowDto(
            id = "grp-2",
            callerId = peerId,
            receiverId = "",
            type = "voice",
            status = "ringing",
            roomId = otherGroupRoomId,
            createdAt = Instant.ofEpochMilli(3_000L).toString()
        )

        val all = listOf(directCall, groupCall1, groupCall2)

        val peerCalls = CallHistoryHelper.callsForPeer(all, setOf(selfId), setOf(peerId))
        assertEquals(listOf("dm-1"), peerCalls.map { it.id })

        val roomCalls = CallHistoryHelper.callsForRoom(all, groupRoomId)
        assertEquals(listOf("grp-1"), roomCalls.map { it.id })
    }

    @Test
    fun activeGroupCallForRoom_respectsRingingTimeoutAndAcceptedAndEnded() {
        val now = 100_000L
        val freshRinging = CallRowDto(
            id = "ring-fresh",
            callerId = peerId,
            receiverId = "",
            type = "voice",
            status = "ringing",
            roomId = groupRoomId,
            createdAt = Instant.ofEpochMilli(now - 5_000L).toString()
        )
        assertEquals("ring-fresh", CallHistoryHelper.activeGroupCallForRoom(listOf(freshRinging), groupRoomId, now)?.id)

        val expiredRinging = freshRinging.copy(
            id = "ring-expired",
            createdAt = Instant.ofEpochMilli(now - 35_000L).toString()
        )
        assertNull(CallHistoryHelper.activeGroupCallForRoom(listOf(expiredRinging), groupRoomId, now))

        val acceptedOngoing = CallRowDto(
            id = "ongoing-1",
            callerId = peerId,
            receiverId = "",
            type = "video",
            status = "accepted",
            roomId = groupRoomId,
            createdAt = Instant.ofEpochMilli(now - 120_000L).toString()
        )
        assertEquals("ongoing-1", CallHistoryHelper.activeGroupCallForRoom(listOf(acceptedOngoing), groupRoomId, now)?.id)

        val endedCall = acceptedOngoing.copy(id = "ended-1", status = "ended")
        assertNull(CallHistoryHelper.activeGroupCallForRoom(listOf(endedCall), groupRoomId, now))
    }

    @Test
    fun buildChatTimeline_includesGroupCallsInChronologicalOrder() {
        val now = 1_000_000L
        val msg1 = MessageEntity(
            id = "m1",
            conversationId = groupRoomId,
            senderId = peerId,
            senderName = "Alice",
            content = "Hello group",
            createdAtMillis = now - 20_000L
        )
        val groupCall = CallRowDto(
            id = "gc-1",
            callerId = peerId,
            receiverId = "",
            type = "video",
            status = "accepted",
            roomId = groupRoomId,
            createdAt = Instant.ofEpochMilli(now - 10_000L).toString()
        )
        val msg2 = MessageEntity(
            id = "m2",
            conversationId = groupRoomId,
            senderId = selfId,
            senderName = "You",
            content = "Joining!",
            createdAtMillis = now
        )

        val timeline = CallHistoryHelper.buildChatTimeline(
            messages = listOf(msg2, msg1),
            calls = listOf(groupCall),
            selfIds = setOf(selfId),
            peerIds = setOf(peerId),
            isGroup = true,
            isSelfChat = false,
            nowMillis = now,
            roomId = groupRoomId
        )

        assertEquals(3, timeline.size)
        assertTrue(timeline[0] is ChatTimelineItem.Message)
        assertTrue(timeline[1] is ChatTimelineItem.Call)
        assertTrue(timeline[2] is ChatTimelineItem.Message)

        val callItem = timeline[1] as ChatTimelineItem.Call
        assertTrue(callItem.presentation.isGroupCall)
        assertTrue(callItem.presentation.canJoinGroupCall)
        assertEquals("Group video call", callItem.presentation.title)
    }

    @Test
    fun callHistoryCache_persistsGroupCallsWithoutReceiverId() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cacheUid = "test-cache-$selfId"
        val groupCall = CallRowDto(
            id = "gc-cache-1",
            callerId = peerId,
            receiverId = "",
            type = "voice",
            status = "accepted",
            roomId = groupRoomId,
            createdAt = Instant.ofEpochMilli(1_700_000_000_000L).toString()
        )

        CallHistoryCache.save(context, cacheUid, listOf(groupCall))
        val loaded = CallHistoryCache.load(context, cacheUid)
        assertEquals(1, loaded.size)
        assertEquals("gc-cache-1", loaded.first().id)
        assertEquals("", loaded.first().receiverId)
        assertEquals(groupRoomId, loaded.first().roomId)
        assertTrue(loaded.first().isGroupCall)
        CallHistoryCache.clear(context, cacheUid)
    }

    @Test
    fun createGroupChat_andCreateGroupCall_validateInputs() = runTest {
        val prevToken = SupabaseClientManager.currentAccessToken
        try {
            SupabaseClientManager.currentAccessToken = null
            assertTrue(SupabaseChatService.createGroupChat("Team", listOf(peerId)).isFailure)
            assertTrue(SupabaseCallService.createGroupCall(groupRoomId, isVideo = false).isFailure)

            SupabaseClientManager.currentAccessToken = "dummy-token"
            assertTrue(SupabaseChatService.createGroupChat("   ", listOf(peerId)).isFailure)
            assertTrue(SupabaseChatService.createGroupChat("Team", listOf("not-a-uuid")).isFailure)
            assertTrue(SupabaseCallService.createGroupCall("conv_grp_1234", isVideo = true).isFailure)
        } finally {
            SupabaseClientManager.currentAccessToken = prevToken
        }
    }
}
