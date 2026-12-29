package com.example

import com.example.util.CallTonePlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CallTonePlayerTest {

    @Test
    fun generateRingbackPcm_hasExpectedCadenceAndNonSilentTone() {
        val sampleRate = 16_000
        val pcm = CallTonePlayer.generateRingbackPcm(sampleRate)
        assertEquals(sampleRate * 4, pcm.size)

        // First 1.5s contains audible dual-tone signal without clipping
        val activeSlice = pcm.copyOfRange(sampleRate / 4, sampleRate)
        val peak = activeSlice.maxOf { abs(it.toInt()) }
        assertTrue("Expected audible ringback peak, got $peak", peak > 4_000)
        assertTrue("Expected headroom below clipping, got $peak", peak < 25_000)

        // Trailing silence window is quiet
        val silenceSlice = pcm.copyOfRange(sampleRate * 2, pcm.size)
        assertEquals(0, silenceSlice.maxOf { abs(it.toInt()) })
    }

    @Test
    fun generateIncomingChimePcm_hasTwoAudiblePulsesAndSilenceTail() {
        val sampleRate = 16_000
        val pcm = CallTonePlayer.generateIncomingChimePcm(sampleRate)
        assertEquals((sampleRate * 2.8f).toInt(), pcm.size)

        val pulse1Peak = pcm.copyOfRange(sampleRate / 10, sampleRate / 3).maxOf { abs(it.toInt()) }
        val gapPeak = pcm.copyOfRange((sampleRate * 0.45f).toInt(), (sampleRate * 0.55f).toInt()).maxOf { abs(it.toInt()) }
        val pulse2Peak = pcm.copyOfRange((sampleRate * 0.7f).toInt(), (sampleRate * 0.9f).toInt()).maxOf { abs(it.toInt()) }
        val tailPeak = pcm.copyOfRange((sampleRate * 1.2f).toInt(), pcm.size).maxOf { abs(it.toInt()) }

        assertTrue(pulse1Peak > 4_000)
        assertEquals(0, gapPeak)
        assertTrue(pulse2Peak > 4_000)
        assertEquals(0, tailPeak)
    }
}
