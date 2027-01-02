package com.example

import com.example.data.remote.SupabaseChannelService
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
class ChannelsTest {

    @Test
    fun `parseChannelRow requires is_channel when requested and uses chat_members is_admin`() {
        val roomId = "11111111-2222-3333-4444-555555555555"
        val channelJson = JSONObject()
            .put("id", roomId)
            .put("name", "Vibe Updates")
            .put("description", "Official product updates")
            .put("is_channel", true)

        val asFollower = SupabaseChannelService.parseChannelRow(
            obj = channelJson,
            followedRoomIds = setOf(roomId),
            adminRoomIds = emptySet(),
            requireChannelFlag = true
        )
        assertNotNull(asFollower)
        assertEquals("Vibe Updates", asFollower!!.name)
        assertTrue(asFollower.isChannel)
        assertTrue(asFollower.isFollowing)
        assertFalse(asFollower.isAdmin)

        val asAdmin = SupabaseChannelService.parseChannelRow(
            obj = channelJson,
            followedRoomIds = setOf(roomId),
            adminRoomIds = setOf(roomId),
            requireChannelFlag = true
        )
        assertNotNull(asAdmin)
        assertTrue(asAdmin!!.isAdmin)

        val nonChannel = JSONObject()
            .put("id", "22222222-2222-3333-4444-555555555555")
            .put("name", "Regular Group")
            .put("is_channel", false)
        assertNull(
            SupabaseChannelService.parseChannelRow(
                obj = nonChannel,
                requireChannelFlag = true
            )
        )
    }

    @Test
    fun `parseSearchChannelsResponse maps room_id, following, and admin state`() {
        val c1 = "aaaaaaaa-1111-2222-3333-444444444444"
        val c2 = "bbbbbbbb-1111-2222-3333-444444444444"
        val raw = """
            [
              {"room_id":"$c1","name":"News","description":"Daily brief"},
              {"id":"$c2","name":"Tech","description":"Releases"}
            ]
        """.trimIndent()

        val parsed = SupabaseChannelService.parseSearchChannelsResponse(
            rawBody = raw,
            followedRoomIds = setOf(c1),
            adminRoomIds = setOf(c2)
        )
        assertEquals(2, parsed.size)
        assertEquals(c1, parsed[0].roomId)
        assertTrue(parsed[0].isFollowing)
        assertFalse(parsed[0].isAdmin)
        assertEquals(c2, parsed[1].roomId)
        assertFalse(parsed[1].isFollowing)
        assertTrue(parsed[1].isAdmin)
    }

    @Test
    fun `parseUuidResponse supports room_id and plain UUID responses`() {
        val uuid = "cccccccc-1111-2222-3333-444444444444"
        assertEquals(uuid, SupabaseChannelService.parseUuidResponse(uuid))
        assertEquals(uuid, SupabaseChannelService.parseUuidResponse("\"$uuid\""))
        assertEquals(uuid, SupabaseChannelService.parseUuidResponse("""{"room_id":"$uuid"}"""))
        assertNull(SupabaseChannelService.parseUuidResponse("null"))
    }

    @Test
    fun `RPC helpers validate inputs before network calls`() = runBlocking {
        assertTrue(SupabaseChannelService.createChannel("   ", "desc").isFailure)
        assertTrue(SupabaseChannelService.followChannel("not-a-uuid").isFailure)
        assertTrue(SupabaseChannelService.unfollowChannel("not-a-uuid").isFailure)
    }
}
