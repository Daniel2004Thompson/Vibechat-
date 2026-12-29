package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.UserPreferencesRepository
import com.example.ui.components.extractInitials
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AvatarInitialsTest {

    @Test
    fun `extractInitials returns clean single first letter for all users`() {
        assertEquals("D", extractInitials("Daniel Thompson"))
        assertEquals("D", extractInitials("daniel"))
        assertEquals("D", extractInitials("@daniel"))
        assertEquals("M", extractInitials("Miebaka Thompson"))
        assertEquals("M", extractInitials("miebaka"))
        assertEquals("S", extractInitials("Sarah"))
        assertEquals("P", extractInitials("Prince"))
        assertEquals("A", extractInitials("Alex"))
        assertEquals("V", extractInitials("   "))
    }

    @Test
    fun `switching users or signing out clears previous account avatarUri`() = runBlocking {
        val repo = UserPreferencesRepository(ApplicationProvider.getApplicationContext())

        repo.saveSession(
            userId = "u_miebaka",
            email = "danikalthom@gmail.com",
            displayName = "Miebaka Thompson",
            username = "miebaka",
            bio = "Bio",
            avatarColor = "#00897B",
            accessToken = "tok_1",
            avatarUri = "https://example.com/miebaka_m.png"
        )
        assertEquals("https://example.com/miebaka_m.png", repo.sessionFlow.first().avatarUri)

        // Switching directly to Daniel without a photo must NOT keep Miebaka's avatarUri
        repo.saveSession(
            userId = "u_daniel",
            email = "danielkaladathompson@gmail.com",
            displayName = "Daniel Thompson",
            username = "daniel",
            bio = "Bio",
            avatarColor = "#0066E6",
            accessToken = "tok_2",
            avatarUri = null
        )
        val danielSession = repo.sessionFlow.first()
        assertEquals("Daniel Thompson", danielSession.displayName)
        assertNull(danielSession.avatarUri)

        // Setting Daniel's own photo then signing out must clear it completely
        repo.updateProfileDetails(
            displayName = "Daniel Thompson",
            username = "daniel",
            bio = "Bio",
            statusText = "Available",
            avatarColor = "#0066E6",
            avatarUri = "file:///data/files/avatars/avatar_u_daniel.jpg"
        )
        repo.clearSession()
        val cleared = repo.sessionFlow.first()
        assertNull(cleared.avatarUri)
        assertEquals("", cleared.displayName)
        assertEquals("", cleared.userId)
    }
}
