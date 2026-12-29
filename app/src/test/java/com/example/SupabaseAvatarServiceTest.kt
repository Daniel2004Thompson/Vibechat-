package com.example

import com.example.data.remote.SupabaseAvatarService
import com.example.data.remote.SupabaseClientManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SupabaseAvatarServiceTest {

    @Test
    fun `buildPublicAvatarUrl and extractStorageObjectPath round trip cleanly`() {
        val url = SupabaseAvatarService.buildPublicAvatarUrl("user-123/avatar.jpg", cacheBustMillis = 42L)
        assertTrue(url.contains("/storage/v1/object/public/avatars/user-123/avatar.jpg?t=42"))
        assertEquals("user-123/avatar.jpg", SupabaseAvatarService.extractStorageObjectPath(url))
        assertNull(SupabaseAvatarService.extractStorageObjectPath("https://lh3.googleusercontent.com/photo.jpg"))
        assertNull(SupabaseAvatarService.extractStorageObjectPath(null))
    }

    @Test
    fun `setAvatar rejects missing auth token and files over 5 MB`() = runBlocking {
        SupabaseClientManager.currentAccessToken = null
        val noAuth = SupabaseAvatarService.setAvatar("user-123", byteArrayOf(1, 2, 3))
        assertTrue(noAuth.isFailure)

        SupabaseClientManager.currentAccessToken = "test-jwt"
        val oversized = ByteArray(SupabaseAvatarService.MAX_AVATAR_BYTES + 1) { 1 }
        val tooBig = SupabaseAvatarService.setAvatar("user-123", oversized)
        assertTrue(tooBig.isFailure)
        assertTrue(tooBig.exceptionOrNull()?.message?.contains("5 MB") == true)

        val empty = SupabaseAvatarService.setAvatar("user-123", ByteArray(0))
        assertTrue(empty.isFailure)
        SupabaseClientManager.currentAccessToken = null
    }

    @Test
    fun `removeAvatar and fetchAvatarUrl fail clearly when signed out`() = runBlocking {
        SupabaseClientManager.currentAccessToken = null
        assertTrue(SupabaseAvatarService.removeAvatar("user-123").isFailure)
        assertTrue(SupabaseAvatarService.fetchAvatarUrl("user-123").isFailure)
    }
}
