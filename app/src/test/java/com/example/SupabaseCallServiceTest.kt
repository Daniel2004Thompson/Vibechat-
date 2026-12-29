package com.example

import com.example.data.remote.SupabaseCallService
import com.example.data.remote.SupabaseClientManager
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SupabaseCallServiceTest {

    @Before
    fun setUp() {
        SupabaseClientManager.currentAccessToken = null
    }

    @After
    fun tearDown() {
        SupabaseClientManager.currentAccessToken = null
    }

    @Test
    fun parseCallRow_parsesVoiceAndVideoRows() {
        val videoObj = JSONObject().apply {
            put("id", "call-123")
            put("caller_id", "user-a")
            put("receiver_id", "user-b")
            put("type", "video")
            put("status", "ringing")
            put("room_id", "room-9")
        }
        val videoRow = SupabaseCallService.parseCallRow(videoObj)
        assertNotNull(videoRow)
        assertEquals("call-123", videoRow!!.id)
        assertEquals("user-a", videoRow.callerId)
        assertEquals("user-b", videoRow.receiverId)
        assertTrue(videoRow.isVideo)
        assertEquals("ringing", videoRow.status)
        assertEquals("room-9", videoRow.roomId)

        val voiceObj = JSONObject().apply {
            put("id", "call-456")
            put("caller_id", "user-c")
            put("receiver_id", "user-d")
            put("type", "voice")
            put("status", "accepted")
        }
        val voiceRow = SupabaseCallService.parseCallRowResponse("[$voiceObj]")
        assertNotNull(voiceRow)
        assertFalse(voiceRow!!.isVideo)
        assertEquals("accepted", voiceRow.status)

        assertNull(SupabaseCallService.parseCallRowResponse("[]"))
        assertNull(SupabaseCallService.parseCallRowResponse("not-json"))
    }

    @Test
    fun parseLiveKitCredentials_supportsCommonKeyNames() {
        val standard = """{"url":"wss://example.livekit.cloud","token":"jwt-abc"}"""
        val creds1 = SupabaseCallService.parseLiveKitCredentials(standard)
        assertNotNull(creds1)
        assertEquals("wss://example.livekit.cloud", creds1!!.url)
        assertEquals("jwt-abc", creds1.token)

        val alt = """{"serverUrl":"wss://alt.livekit.cloud","accessToken":"jwt-xyz"}"""
        val creds2 = SupabaseCallService.parseLiveKitCredentials(alt)
        assertNotNull(creds2)
        assertEquals("wss://alt.livekit.cloud", creds2!!.url)
        assertEquals("jwt-xyz", creds2.token)

        assertNull(SupabaseCallService.parseLiveKitCredentials("""{"url":"wss://only-url"}"""))
        assertNull(SupabaseCallService.parseLiveKitCredentials("""{"token":"only-token"}"""))
    }

    @Test
    fun serviceMethods_rejectMissingAuthOrBlankInputs() = runBlocking {
        assertTrue(SupabaseCallService.createCall("", isVideo = false).isFailure)
        val signedOutCreate = SupabaseCallService.createCall("user-b", isVideo = true)
        assertTrue(signedOutCreate.isFailure)
        assertTrue(signedOutCreate.exceptionOrNull()?.message.orEmpty().contains("sign in", ignoreCase = true))

        val signedOutUpdate = SupabaseCallService.updateCallStatus("call-1", SupabaseCallService.STATUS_MISSED)
        assertTrue(signedOutUpdate.isFailure)

        val signedOutToken = SupabaseCallService.fetchLiveKitToken("call-1")
        assertTrue(signedOutToken.isFailure)
        assertTrue(signedOutToken.exceptionOrNull()?.message.orEmpty().contains("sign in", ignoreCase = true))
    }
}
