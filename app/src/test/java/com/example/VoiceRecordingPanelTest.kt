package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.ui.components.VoiceNotePreviewPanel
import com.example.ui.components.VoiceRecordingPanel
import com.example.ui.theme.VibeChatTheme
import com.example.util.DateUtils
import com.example.util.VoiceRecorderHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class VoiceRecordingPanelTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun formatRecordingTimerOutputsMmSs() {
        assertEquals("00:00", DateUtils.formatRecordingTimer(0))
        assertEquals("00:07", DateUtils.formatRecordingTimer(7))
        assertEquals("01:05", DateUtils.formatRecordingTimer(65))
        assertEquals("12:34", DateUtils.formatRecordingTimer(754))
    }

    @Test
    fun normalizeAmplitudeDistinguishesSilenceFromSpeech() {
        val silence = VoiceRecorderHelper.normalizeAmplitude(0)
        val noiseFloor = VoiceRecorderHelper.normalizeAmplitude(100)
        val speech = VoiceRecorderHelper.normalizeAmplitude(4500)
        val loud = VoiceRecorderHelper.normalizeAmplitude(18000)

        assertEquals(VoiceRecorderHelper.CALM_AMPLITUDE, silence, 0.001f)
        assertEquals(VoiceRecorderHelper.CALM_AMPLITUDE, noiseFloor, 0.001f)
        assertTrue("Speech should raise waveform above silence", speech > silence * 3f)
        assertTrue("Loud speech should be taller than quiet speech", loud > speech)
        assertEquals(1.0f, loud, 0.001f)
    }

    @Test
    fun recordingPanelRendersControlsInOrderAndHandlesCancelAndLock() {
        var canceled = false
        var lockToggled = false
        var stopped = false
        val bars = List(VoiceRecorderHelper.LIVE_BAR_COUNT) { idx ->
            if (idx % 2 == 0) 0.25f else 0.78f
        }

        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                VoiceRecordingPanel(
                    durationSec = 7,
                    waveformBars = bars,
                    isLocked = false,
                    onCancel = { canceled = true },
                    onToggleLock = { lockToggled = true },
                    onStopAndPreview = { stopped = true }
                )
            }
        }

        composeTestRule.onNodeWithTag("voice_recording_panel").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cancel_voice_note_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("live_voice_waveform").assertIsDisplayed()
        composeTestRule.onNodeWithText("00:07").assertIsDisplayed()
        composeTestRule.onNodeWithTag("lock_voice_note_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("Recording...").assertIsDisplayed()

        composeTestRule.onNodeWithTag("cancel_voice_note_button").performClick()
        composeTestRule.onNodeWithTag("lock_voice_note_button").performClick()

        assertTrue(canceled)
        assertTrue(lockToggled)
        assertTrue(!stopped)
    }

    @Test
    fun lockedRecordingShowsStopButtonAndTriggersPreview() {
        var stopped = false

        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                VoiceRecordingPanel(
                    durationSec = 14,
                    waveformBars = List(VoiceRecorderHelper.LIVE_BAR_COUNT) { 0.5f },
                    isLocked = true,
                    onCancel = {},
                    onToggleLock = {},
                    onStopAndPreview = { stopped = true }
                )
            }
        }

        composeTestRule.onNodeWithText("Recording locked").assertIsDisplayed()
        composeTestRule.onNodeWithText("00:14").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stop_voice_note_button").assertIsDisplayed().performClick()
        assertTrue(stopped)
    }

    @Test
    fun previewPanelRendersDeletePlaySendAndInvokesCallbacks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val helper = VoiceRecorderHelper(context)
        var deleted = false
        var sent = false

        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                VoiceNotePreviewPanel(
                    filePath = "/tmp/fake_preview.m4a",
                    durationSec = 9,
                    waveformCsv = "0.2,0.5,0.8,0.4,0.9,0.3,0.6",
                    voiceRecorderHelper = helper,
                    onDelete = { deleted = true },
                    onSend = { sent = true }
                )
            }
        }

        composeTestRule.onNodeWithTag("voice_preview_panel").assertIsDisplayed()
        composeTestRule.onNodeWithTag("delete_voice_preview_button").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("play_pause_voice_preview_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("00:09").assertIsDisplayed()
        composeTestRule.onNodeWithTag("send_voice_note_button").assertIsDisplayed().performClick()

        assertTrue(deleted)
        assertTrue(sent)
        helper.release()
    }
}
