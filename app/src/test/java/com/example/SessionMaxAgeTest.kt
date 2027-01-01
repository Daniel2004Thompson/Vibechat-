package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.remote.SupabaseSessionManager
import com.example.data.repository.UserPreferencesRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SessionMaxAgeTest {

    @Test
    fun maxSessionDurationIsExactlyThreeHours() {
        assertEquals(3L * 60L * 60L * 1000L, SupabaseSessionManager.MAX_SESSION_DURATION_MILLIS)
        assertEquals("Session expired, please sign in again", SupabaseSessionManager.SESSION_EXPIRED_MESSAGE)
    }

    @Test
    fun isSessionMaxAgeExceededChecksExactBoundary() {
        val signIn = 1_800_000_000_000L
        val threeHours = SupabaseSessionManager.MAX_SESSION_DURATION_MILLIS

        assertFalse(SupabaseSessionManager.isSessionMaxAgeExceeded(0L, signIn + threeHours * 10))
        assertFalse(SupabaseSessionManager.isSessionMaxAgeExceeded(signIn, signIn + threeHours - 1L))
        assertTrue(SupabaseSessionManager.isSessionMaxAgeExceeded(signIn, signIn + threeHours))
        assertTrue(SupabaseSessionManager.isSessionMaxAgeExceeded(signIn, signIn + threeHours + 60_000L))
    }

    @Test
    fun millisUntilSessionMaxAgeComputesRemainingAndClampsToZero() {
        val signIn = 1_800_000_000_000L
        val threeHours = SupabaseSessionManager.MAX_SESSION_DURATION_MILLIS

        assertEquals(threeHours, SupabaseSessionManager.millisUntilSessionMaxAge(0L, signIn))
        assertEquals(60_000L, SupabaseSessionManager.millisUntilSessionMaxAge(signIn, signIn + threeHours - 60_000L))
        assertEquals(0L, SupabaseSessionManager.millisUntilSessionMaxAge(signIn, signIn + threeHours))
        assertEquals(0L, SupabaseSessionManager.millisUntilSessionMaxAge(signIn, signIn + threeHours + 5_000L))
    }

    @Test
    fun tokenRefreshDoesNotResetSavedSignInTimestampAndClearSessionRemovesIt() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        prefs.clearSession()

        val initialSignIn = 1_750_000_000_000L
        prefs.setRememberedLogin("user@example.com")
        prefs.saveSession(
            userId = "u1",
            email = "user@example.com",
            displayName = "Test User",
            username = "testuser",
            bio = "",
            avatarColor = "#0066E6",
            accessToken = "old-access",
            refreshToken = "old-refresh",
            signedInAtMillis = initialSignIn
        )

        // Token refresh updates access/refresh tokens only and MUST NOT reset signedInAtMillis
        prefs.updateAccessToken("new-access", "new-refresh")
        val afterRefresh = prefs.sessionFlow.first()
        assertEquals("new-access", afterRefresh.accessToken)
        assertEquals("new-refresh", afterRefresh.refreshToken)
        assertEquals(initialSignIn, afterRefresh.signedInAtMillis)

        // ensureSignedInAtMillis never overwrites an existing sign-in timestamp
        val ensured = prefs.ensureSignedInAtMillis(initialSignIn + 999_999L)
        assertEquals(initialSignIn, ensured)
        assertEquals(initialSignIn, prefs.sessionFlow.first().signedInAtMillis)

        // clearSession clears auth & sign-in timestamp, while keeping rememberedLogin
        prefs.clearSession()
        val afterClear = prefs.sessionFlow.first()
        assertFalse(afterClear.isLoggedIn)
        assertEquals(0L, afterClear.signedInAtMillis)
        assertEquals("user@example.com", afterClear.rememberedLogin)

        // When missing (0L), ensureSignedInAtMillis records the baseline once
        val baseline = 1_760_000_000_000L
        assertEquals(baseline, prefs.ensureSignedInAtMillis(baseline))
        assertEquals(baseline, prefs.sessionFlow.first().signedInAtMillis)
    }
}
