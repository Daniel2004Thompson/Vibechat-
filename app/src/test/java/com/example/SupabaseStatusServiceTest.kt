package com.example

import com.example.data.remote.SupabaseStatusService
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
class SupabaseStatusServiceTest {

    @Test
    fun isStoragePath_distinguishesPrivatePathsFromUrls() {
        assertTrue(SupabaseStatusService.isStoragePath("user_123/abc.jpg"))
        assertTrue(SupabaseStatusService.isStoragePath("550e8400-e29b-41d4-a716-446655440000/clip.mp4"))

        assertFalse(SupabaseStatusService.isStoragePath(null))
        assertFalse(SupabaseStatusService.isStoragePath(""))
        assertFalse(SupabaseStatusService.isStoragePath("https://example.com/status.jpg"))
        assertFalse(SupabaseStatusService.isStoragePath("http://example.com/status.jpg"))
        assertFalse(SupabaseStatusService.isStoragePath("content://media/picker/1"))
        assertFalse(SupabaseStatusService.isStoragePath("file:///data/user/0/cache/a.mp4"))
        assertFalse(SupabaseStatusService.isStoragePath("/storage/v1/object/sign/status-media/a.jpg"))
    }

    @Test
    fun isVideoUriOrPath_detectsVideoMimeAndExtensions() {
        assertTrue(SupabaseStatusService.isVideoUriOrPath("user/clip.mp4"))
        assertTrue(SupabaseStatusService.isVideoUriOrPath("user/clip.MOV?token=abc"))
        assertTrue(SupabaseStatusService.isVideoUriOrPath("content://picker/123", "video/mp4"))

        assertFalse(SupabaseStatusService.isVideoUriOrPath("user/photo.jpg"))
        assertFalse(SupabaseStatusService.isVideoUriOrPath("content://picker/124", "image/jpeg"))
        assertFalse(SupabaseStatusService.isVideoUriOrPath(null, null))
    }

    @Test
    fun buildObjectPath_usesSanitizedUserIdFolderAndExtension() {
        val path = SupabaseStatusService.buildObjectPath("user/with spaces", ".MP4")
        val parts = path.split("/")
        assertEquals(2, parts.size)
        assertEquals("user_with_spaces", parts[0])
        assertTrue(parts[1].endsWith(".mp4"))
    }

    @Test
    fun resolveSignedUrlFromResponse_handlesRelativeAndAbsoluteUrls() {
        val base = "https://example.supabase.co"
        val relative = SupabaseStatusService.resolveSignedUrlFromResponse(
            """{"signedURL":"/object/sign/status-media/u1/a.jpg?token=xyz"}""",
            base
        )
        assertEquals("https://example.supabase.co/storage/v1/object/sign/status-media/u1/a.jpg?token=xyz", relative)

        val prefixed = SupabaseStatusService.resolveSignedUrlFromResponse(
            """{"signedUrl":"/storage/v1/object/sign/status-media/u1/b.mp4?token=123"}""",
            base
        )
        assertEquals("https://example.supabase.co/storage/v1/object/sign/status-media/u1/b.mp4?token=123", prefixed)

        val absolute = SupabaseStatusService.resolveSignedUrlFromResponse(
            """{"signedURL":"https://cdn.supabase.co/signed/c.jpg?t=1"}""",
            base
        )
        assertEquals("https://cdn.supabase.co/signed/c.jpg?t=1", absolute)

        assertNull(SupabaseStatusService.resolveSignedUrlFromResponse("{}", base))
    }

    @Test
    fun parseStatusRow_supportsIsoTimestampsAndInfersMediaType() {
        val json = JSONObject().apply {
            put("id", "status_1")
            put("user_id", "user_abc")
            put("user_name", "Daniel")
            put("user_handle", "@daniel")
            put("content", "Check this out")
            put("caption", "Sunset")
            put("media_path", "user_abc/sunset.mp4")
            put("created_at", "2026-12-29T10:00:00Z")
            put("expires_at", "2026-12-30T10:00:00Z")
        }
        val dto = SupabaseStatusService.parseStatusRow(json)
        assertNotNull(dto)
        assertEquals("status_1", dto!!.id)
        assertEquals("user_abc", dto.userId)
        assertEquals("user_abc/sunset.mp4", dto.mediaPath)
        assertEquals(SupabaseStatusService.MEDIA_TYPE_VIDEO, dto.mediaType)
        assertEquals(SupabaseStatusService.STATUS_TTL_MILLIS, dto.expiresAtMillis - dto.createdAtMillis)
    }

    @Test
    fun parseStatusViewRow_parsesViewerMetadata() {
        val json = JSONObject().apply {
            put("status_id", "status_1")
            put("viewer_id", "user_xyz")
            put("viewer_name", "Miebaka")
            put("viewer_handle", "miebaka")
            put("viewed_at", "2026-12-29T10:05:00Z")
        }
        val dto = SupabaseStatusService.parseStatusViewRow(json)
        assertNotNull(dto)
        assertEquals("status_1", dto!!.statusId)
        assertEquals("user_xyz", dto.viewerId)
        assertEquals("Miebaka", dto.viewerName)
        assertEquals("miebaka", dto.viewerHandle)
        assertTrue(dto.viewedAtMillis > 0L)
    }

    @Test
    fun parseStatusReactionRow_parsesAndValidatesRequiredFields() {
        val valid = JSONObject().apply {
            put("status_id", "status_1")
            put("user_id", "user_xyz")
            put("emoji", "🔥")
            put("created_at", "2026-12-29T10:06:00Z")
        }
        val dto = SupabaseStatusService.parseStatusReactionRow(valid)
        assertNotNull(dto)
        assertEquals("status_1", dto!!.statusId)
        assertEquals("user_xyz", dto.userId)
        assertEquals("🔥", dto.emoji)
        assertTrue(dto.createdAtMillis > 0L)

        val missingEmoji = JSONObject().apply {
            put("status_id", "status_1")
            put("user_id", "user_xyz")
            put("emoji", "   ")
        }
        assertNull(SupabaseStatusService.parseStatusReactionRow(missingEmoji))
    }
}
