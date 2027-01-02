package com.example

import com.example.data.remote.SupabaseAuthRegistry
import com.example.data.remote.SupabaseCommunityService
import kotlinx.coroutines.runBlocking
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CommunitiesTest {

    @Test
    fun `SupabaseAuthRegistry no longer seeds local VibeChat Community demo`() {
        val convs = SupabaseAuthRegistry.buildRestoredConversations(
            currentUserId = "user-123",
            currentEmail = "test@example.com",
            currentUserName = "Tester"
        )
        val msgs = SupabaseAuthRegistry.buildRestoredMessages(
            currentUserId = "user-123",
            currentEmail = "test@example.com",
            currentUserName = "Tester"
        )
        assertTrue("Restored conversations should be empty", convs.isEmpty())
        assertTrue("Restored messages should be empty", msgs.isEmpty())
    }

    @Test
    fun `parseUuidResponse parses plain, quoted, object, and array UUIDs`() {
        val uuid = "11111111-2222-3333-4444-555555555555"
        assertEquals(uuid, SupabaseCommunityService.parseUuidResponse(uuid))
        assertEquals(uuid, SupabaseCommunityService.parseUuidResponse("\"$uuid\""))
        assertEquals(uuid, SupabaseCommunityService.parseUuidResponse("""{"id":"$uuid"}"""))
        assertEquals(uuid, SupabaseCommunityService.parseUuidResponse("""{"community_id":"$uuid"}"""))
        assertEquals(uuid, SupabaseCommunityService.parseUuidResponse("""[{"room_id":"$uuid"}]"""))
        assertNull(SupabaseCommunityService.parseUuidResponse("null"))
        assertNull(SupabaseCommunityService.parseUuidResponse("true"))
        assertNull(SupabaseCommunityService.parseUuidResponse(""))
    }

    @Test
    fun `parseCommunityRow uses invite_code and is_admin only`() {
        val row = JSONObject()
            .put("id", "11111111-2222-3333-4444-555555555555")
            .put("name", "Builders Club")
            .put("description", "Ship apps together")
            .put("invite_code", "BLDR2027")
            .put("announcement_room_id", "99999999-2222-3333-4444-555555555555")
            .put("member_count", 14)

        val asAdmin = SupabaseCommunityService.parseCommunityRow(
            obj = row,
            isAdminOverride = true
        )
        assertNotNull(asAdmin)
        assertEquals("Builders Club", asAdmin!!.name)
        assertEquals("BLDR2027", asAdmin.inviteCode)
        assertTrue(asAdmin.isAdmin)
        assertEquals(14, asAdmin.memberCount)

        val asMember = SupabaseCommunityService.parseCommunityRow(
            obj = row.put("role", "admin"),
            isAdminOverride = false
        )
        assertNotNull(asMember)
        assertFalse("Must rely on community_members.is_admin, not role", asMember!!.isAdmin)
    }

    @Test
    fun `parseCommunityRoomRow uses is_announcement and ignores type or room name`() {
        val cid = "11111111-2222-3333-4444-555555555555"
        val flagged = SupabaseCommunityService.parseCommunityRoomRow(
            JSONObject()
                .put("id", "aaaaaaaa-0000-0000-0000-000000000001")
                .put("community_id", cid)
                .put("name", "Updates")
                .put("is_announcement", true),
            communityIdFallback = cid
        )!!
        assertTrue(flagged.isAnnouncement)

        val notFlagged = SupabaseCommunityService.parseCommunityRoomRow(
            JSONObject()
                .put("id", "bbbbbbbb-0000-0000-0000-000000000002")
                .put("community_id", cid)
                .put("name", "Announcements")
                .put("type", "announcement")
                .put("is_announcement", false),
            communityIdFallback = cid
        )!!
        assertFalse("Must rely on chat_rooms.is_announcement, not type or name", notFlagged.isAnnouncement)
    }

    @Test
    fun `sortCommunityRooms puts Announcements first then groups by created time`() {
        val cid = "11111111-2222-3333-4444-555555555555"
        val annId = "aaaaaaaa-0000-0000-0000-000000000001"
        val g1Id = "bbbbbbbb-0000-0000-0000-000000000002"
        val g2Id = "cccccccc-0000-0000-0000-000000000003"

        val g2 = SupabaseCommunityService.parseCommunityRoomRow(
            JSONObject()
                .put("id", g2Id)
                .put("community_id", cid)
                .put("name", "Design")
                .put("is_announcement", false)
                .put("created_at", "2027-01-01T12:00:00Z"),
            communityIdFallback = cid,
            joinedRoomIds = setOf(g2Id)
        )!!
        val ann = SupabaseCommunityService.parseCommunityRoomRow(
            JSONObject()
                .put("id", annId)
                .put("community_id", cid)
                .put("name", "Announcements")
                .put("is_announcement", true)
                .put("created_at", "2027-01-02T12:00:00Z"),
            communityIdFallback = cid,
            joinedRoomIds = setOf(annId)
        )!!
        val g1 = SupabaseCommunityService.parseCommunityRoomRow(
            JSONObject()
                .put("id", g1Id)
                .put("community_id", cid)
                .put("name", "General")
                .put("is_announcement", false)
                .put("created_at", "2027-01-01T08:00:00Z"),
            communityIdFallback = cid,
            joinedRoomIds = emptySet()
        )!!

        val sorted = SupabaseCommunityService.sortCommunityRooms(listOf(g2, ann, g1))
        assertEquals(listOf(annId, g1Id, g2Id), sorted.map { it.roomId })
        assertTrue(sorted[0].isAnnouncement)
        assertTrue(sorted[0].isJoined)
        assertFalse(sorted[1].isJoined)
        assertTrue(sorted[2].isJoined)
    }

    @Test
    fun `RPC helpers validate required parameters before making network calls`() = runBlocking {
        assertTrue(SupabaseCommunityService.createCommunity("   ", "desc").isFailure)
        assertTrue(SupabaseCommunityService.joinCommunity("").isFailure)
        assertTrue(SupabaseCommunityService.createCommunityGroup("not-a-uuid", "General").isFailure)
        assertTrue(
            SupabaseCommunityService.createCommunityGroup(
                "11111111-2222-3333-4444-555555555555",
                "  "
            ).isFailure
        )
        assertTrue(SupabaseCommunityService.joinCommunityGroup("invalid-room").isFailure)
        assertTrue(SupabaseCommunityService.leaveCommunity("invalid-community").isFailure)
    }
}
