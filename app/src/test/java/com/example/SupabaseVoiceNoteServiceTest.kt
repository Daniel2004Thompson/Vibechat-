package com.example

import com.example.data.remote.SupabaseChatService
import com.example.data.remote.SupabaseClientManager
import com.example.data.remote.SupabaseVoiceNoteService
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SupabaseVoiceNoteServiceTest {

    @Before
    fun setUp() {
        SupabaseVoiceNoteService.clearCache()
        SupabaseClientManager.currentAccessToken = null
    }

    @After
    fun tearDown() {
        SupabaseVoiceNoteService.clearCache()
        SupabaseClientManager.currentAccessToken = null
    }

    @Test
    fun isStoragePath_distinguishesPrivatePathsFromUrisAndUrls() {
        assertTrue(SupabaseVoiceNoteService.isStoragePath("room-1/user-2/abc.m4a"))
        assertTrue(SupabaseVoiceNoteService.isStoragePath("room_1/user_2/nested/note.aac"))

        assertFalse(SupabaseVoiceNoteService.isStoragePath(null))
        assertFalse(SupabaseVoiceNoteService.isStoragePath(""))
        assertFalse(SupabaseVoiceNoteService.isStoragePath("   "))
        assertFalse(SupabaseVoiceNoteService.isStoragePath("note.m4a"))
        assertFalse(SupabaseVoiceNoteService.isStoragePath("https://example.com/a/b.m4a"))
        assertFalse(SupabaseVoiceNoteService.isStoragePath("http://example.com/a/b.m4a"))
        assertFalse(SupabaseVoiceNoteService.isStoragePath("file:///data/user/0/app/cache/note.m4a"))
        assertFalse(SupabaseVoiceNoteService.isStoragePath("content://media/audio/123"))
        assertFalse(SupabaseVoiceNoteService.isStoragePath("data:audio/mp4;base64,AAAA"))
        assertFalse(SupabaseVoiceNoteService.isStoragePath("/storage/emulated/0/note.m4a"))
    }

    @Test
    fun buildObjectPath_sanitizesSegmentsAndUsesRoomUserUuidStructure() {
        val path = SupabaseVoiceNoteService.buildObjectPath("room:1/a", "user@2", ".M4A")
        val parts = path.split("/")
        assertEquals(3, parts.size)
        assertEquals("room_1_a", parts[0])
        assertEquals("user_2", parts[1])
        assertTrue(parts[2].endsWith(".m4a"))
    }

    @Test
    fun resolveSignedUrlFromResponse_handlesRelativeAndAbsoluteUrls() {
        val base = "https://proj.supabase.co"

        val relShort = """{"signedURL":"/object/sign/voice-notes/r1/u1/n.m4a?token=abc"}"""
        assertEquals(
            "https://proj.supabase.co/storage/v1/object/sign/voice-notes/r1/u1/n.m4a?token=abc",
            SupabaseVoiceNoteService.resolveSignedUrlFromResponse(relShort, base)
        )

        val relFull = """{"signedUrl":"/storage/v1/object/sign/voice-notes/r1/u1/n.m4a?token=xyz"}"""
        assertEquals(
            "https://proj.supabase.co/storage/v1/object/sign/voice-notes/r1/u1/n.m4a?token=xyz",
            SupabaseVoiceNoteService.resolveSignedUrlFromResponse(relFull, base)
        )

        val absolute = """{"signedURL":"https://cdn.example.com/signed.m4a?token=1"}"""
        assertEquals(
            "https://cdn.example.com/signed.m4a?token=1",
            SupabaseVoiceNoteService.resolveSignedUrlFromResponse(absolute, base)
        )

        assertNull(SupabaseVoiceNoteService.resolveSignedUrlFromResponse("", base))
        assertNull(SupabaseVoiceNoteService.resolveSignedUrlFromResponse("not-json", base))
        assertNull(SupabaseVoiceNoteService.resolveSignedUrlFromResponse("""{"signedURL":null}""", base))
    }

    @Test
    fun uploadVoiceNote_failsWhenSignedOutOrFileMissing() = runBlocking {
        val tempFile = File.createTempFile("voice_test_", ".m4a").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }
        try {
            val signedOutRes = SupabaseVoiceNoteService.uploadVoiceNote("room-1", "user-1", tempFile)
            assertTrue(signedOutRes.isFailure)
            assertTrue(signedOutRes.exceptionOrNull()?.message.orEmpty().contains("sign in", ignoreCase = true))

            SupabaseClientManager.currentAccessToken = "test-jwt"
            val missingFile = File(tempFile.parentFile, "does_not_exist_${System.nanoTime()}.m4a")
            val missingRes = SupabaseVoiceNoteService.uploadVoiceNote("room-1", "user-1", missingFile)
            assertTrue(missingRes.isFailure)
            assertTrue(missingRes.exceptionOrNull()?.message.orEmpty().contains("missing", ignoreCase = true))
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun createSignedPlaybackUrl_failsWhenSignedOut() = runBlocking {
        val res = SupabaseVoiceNoteService.createSignedPlaybackUrl("room-1/user-1/note.m4a")
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull()?.message.orEmpty().contains("sign in", ignoreCase = true))
    }

    @Test
    fun parseMessageRow_parsesVoiceNoteColumnsAndInfersVoiceType() {
        val obj = JSONObject().apply {
            put("id", "msg-voice-1")
            put("room_id", "room-1")
            put("sender_id", "user-1")
            put("body", "Voice message")
            put("message_type", "VOICE")
            put("audio_path", "room-1/user-1/abc.m4a")
            put("voice_duration_sec", 14)
            put("waveform_csv", "0.2,0.5,0.8")
            put("created_at", "2026-12-29T10:00:00Z")
        }
        val dto = SupabaseChatService.parseMessageRow(obj)
        assertNotNull(dto)
        assertEquals("VOICE", dto!!.messageType)
        assertEquals("room-1/user-1/abc.m4a", dto.audioPath)
        assertEquals(14, dto.voiceDurationSec)
        assertEquals("0.2,0.5,0.8", dto.waveformCsv)

        val inferredObj = JSONObject().apply {
            put("id", "msg-voice-2")
            put("room_id", "room-1")
            put("sender_id", "user-1")
            put("body", "")
            put("audio_path", "room-1/user-1/def.m4a")
            put("voice_duration_sec", 7)
            put("created_at", "2026-12-29T10:01:00Z")
        }
        val inferred = SupabaseChatService.parseMessageRow(inferredObj)
        assertNotNull(inferred)
        assertEquals("VOICE", inferred!!.messageType)
        assertEquals("room-1/user-1/def.m4a", inferred.audioPath)
        assertEquals(7, inferred.voiceDurationSec)
    }
}
