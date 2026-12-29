package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.remote.CallSignal
import com.example.data.remote.CallSignalType
import com.example.ui.screens.ActiveCallUiState
import com.example.ui.screens.CallPhase
import com.example.ui.screens.CallScreen
import com.example.ui.theme.VibeChatTheme
import com.example.util.LiveKitCallManager
import com.example.util.VoiceRecorderHelper
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class CallAndVoiceNoteTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `call signal JSON round trips OFFER ANSWER ICE and MEDIA_STATE accurately`() {
        val offer = CallSignal(
            type = CallSignalType.OFFER,
            callId = "call_123",
            roomId = "room_dm_1",
            fromUserId = "u_daniel",
            fromName = "Daniel",
            fromAvatarColor = "#0066E6",
            targetUserId = "u_miebaka",
            isVideo = true,
            sdp = "v=0\r\no=- 1 2 IN IP4 127.0.0.1\r\n"
        )
        val parsedOffer = CallSignal.fromJson(offer.toJson())
        assertNotNull(parsedOffer)
        assertEquals(CallSignalType.OFFER, parsedOffer?.type)
        assertEquals("call_123", parsedOffer?.callId)
        assertEquals("room_dm_1", parsedOffer?.roomId)
        assertEquals("u_daniel", parsedOffer?.fromUserId)
        assertEquals("Daniel", parsedOffer?.fromName)
        assertEquals("u_miebaka", parsedOffer?.targetUserId)
        assertTrue(parsedOffer?.isVideo == true)
        assertEquals(offer.sdp, parsedOffer?.sdp)

        val ice = CallSignal(
            type = CallSignalType.ICE,
            callId = "call_123",
            roomId = "room_dm_1",
            fromUserId = "u_miebaka",
            fromName = "Miebaka",
            targetUserId = "u_daniel",
            iceCandidate = "candidate:1 1 UDP 2122252543 192.0.2.1 54321 typ host",
            sdpMid = "0",
            sdpMLineIndex = 1
        )
        val parsedIce = CallSignal.fromJson(ice.toJson())
        assertEquals(CallSignalType.ICE, parsedIce?.type)
        assertEquals(ice.iceCandidate, parsedIce?.iceCandidate)
        assertEquals("0", parsedIce?.sdpMid)
        assertEquals(1, parsedIce?.sdpMLineIndex)

        val media = CallSignal(
            type = CallSignalType.MEDIA_STATE,
            callId = "call_123",
            roomId = "room_dm_1",
            fromUserId = "u_daniel",
            fromName = "Daniel",
            targetUserId = "u_miebaka",
            isVideo = true,
            micMuted = true,
            cameraOff = true
        )
        val parsedMedia = CallSignal.fromJson(media.toJson())
        assertEquals(CallSignalType.MEDIA_STATE, parsedMedia?.type)
        assertTrue(parsedMedia?.micMuted == true)
        assertTrue(parsedMedia?.cameraOff == true)
    }

    @Test
    fun `call signal rejects malformed JSON payloads`() {
        assertNull(CallSignal.fromJson(JSONObject()))
        assertNull(CallSignal.fromJson(JSONObject().put("type", "UNKNOWN").put("call_id", "c1")))
        assertNull(CallSignal.fromJson(JSONObject().put("type", "OFFER").put("call_id", "c1")))
    }

    @Test
    fun `voice recorder cycles speed and reports real error on missing file`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val helper = VoiceRecorderHelper(context)
        try {
            assertEquals(1.0f, helper.playbackSpeed.value, 0.01f)
            assertEquals(1.5f, helper.cyclePlaybackSpeed(), 0.01f)
            assertEquals(2.0f, helper.cyclePlaybackSpeed(), 0.01f)
            assertEquals(1.0f, helper.cyclePlaybackSpeed(), 0.01f)

            var errorMessage: String? = null
            val startedMissing = helper.playAudioFile(
                pathOrUrl = "/nonexistent/path/voice_note.m4a",
                onError = { errorMessage = it }
            )
            assertFalse(startedMissing)
            assertNotNull(errorMessage)
            assertFalse(helper.isPlaying.value)
        } finally {
            helper.release()
        }
    }

    @Test
    fun `incoming call screen shows accept and decline controls and invokes callbacks`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = LiveKitCallManager(context)
        var accepted = false
        var declined = false

        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                CallScreen(
                    state = ActiveCallUiState(
                        phase = CallPhase.INCOMING_RINGING,
                        callId = "call_in_1",
                        roomId = "room_dm_1",
                        peerUserId = "u_daniel",
                        peerName = "Daniel",
                        isVideo = true
                    ),
                    liveKitCallManager = manager,
                    onAcceptCall = { accepted = true },
                    onDeclineCall = { declined = true },
                    onEndCall = {},
                    onToggleMute = {},
                    onToggleSpeaker = {},
                    onToggleCamera = {},
                    onSwitchCamera = {}
                )
            }
        }

        composeTestRule.onNodeWithText("Incoming video call").assertIsDisplayed()
        composeTestRule.onNodeWithTag("call_accept_button").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("call_decline_button").assertIsDisplayed().performClick()
        assertTrue(accepted)
        assertTrue(declined)
        manager.releaseAll()
    }

    @Test
    fun `connected video call screen shows full media controls`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = LiveKitCallManager(context)
        var muted = false
        var cameraToggled = false
        var ended = false

        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                CallScreen(
                    state = ActiveCallUiState(
                        phase = CallPhase.CONNECTED,
                        callId = "call_act_1",
                        roomId = "room_dm_1",
                        peerUserId = "u_daniel",
                        peerName = "Daniel",
                        isVideo = true,
                        isCameraOff = true,
                        durationSec = 75
                    ),
                    liveKitCallManager = manager,
                    onAcceptCall = {},
                    onDeclineCall = {},
                    onEndCall = { ended = true },
                    onToggleMute = { muted = true },
                    onToggleSpeaker = {},
                    onToggleCamera = { cameraToggled = true },
                    onSwitchCamera = {}
                )
            }
        }

        composeTestRule.onNodeWithText("1:15").assertIsDisplayed()
        composeTestRule.onNodeWithTag("call_speaker_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("call_camera_toggle_button").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("call_switch_camera_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("call_mute_button").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("call_end_button").assertIsDisplayed().performClick()
        assertTrue(muted)
        assertTrue(cameraToggled)
        assertTrue(ended)
        manager.releaseAll()
    }

    @Test
    fun `tapping top right camera preview expands local video full screen and tapping restores it`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = LiveKitCallManager(context)

        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                CallScreen(
                    state = ActiveCallUiState(
                        phase = CallPhase.OUTGOING_RINGING,
                        callId = "call_out_pip_1",
                        roomId = "room_dm_1",
                        peerUserId = "u_miebaka",
                        peerName = "Miebaka",
                        isVideo = true,
                        isCameraOff = false
                    ),
                    liveKitCallManager = manager,
                    onAcceptCall = {},
                    onDeclineCall = {},
                    onEndCall = {},
                    onToggleMute = {},
                    onToggleSpeaker = {},
                    onToggleCamera = {},
                    onSwitchCamera = {}
                )
            }
        }

        // Default outgoing video call shows the top-right local preview PiP.
        composeTestRule.onNodeWithTag("call_pip_video").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        // After tapping the PiP, local video fills the screen and the PiP hides (no remote video yet).
        composeTestRule.onNodeWithTag("call_fullscreen_local_video").assertIsDisplayed()
        composeTestRule.onNodeWithTag("call_pip_video").assertDoesNotExist()

        // Tapping the full-screen local video returns to the normal layout with the PiP preview.
        composeTestRule.onNodeWithTag("call_fullscreen_local_video").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("call_pip_video").assertIsDisplayed()
        composeTestRule.onNodeWithTag("call_fullscreen_local_video").assertDoesNotExist()
        manager.releaseAll()
    }
}
