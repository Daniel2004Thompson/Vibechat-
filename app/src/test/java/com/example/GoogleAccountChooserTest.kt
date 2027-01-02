package com.example

import android.content.Context
import android.util.Base64
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.ui.screens.AuthFlowScreen
import com.example.ui.theme.VibeChatTheme
import com.example.util.GoogleAuthManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class GoogleAccountChooserTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `nonce pair produces unique raw nonce and matching sha256 hex digest`() {
        val first = GoogleAuthManager.generateNoncePair()
        val second = GoogleAuthManager.generateNoncePair()

        assertEquals(64, first.rawNonce.length)
        assertEquals(64, first.hashedNonce.length)
        assertNotEquals(first.rawNonce, first.hashedNonce)
        assertNotEquals(first.rawNonce, second.rawNonce)
        assertEquals(GoogleAuthManager.sha256Hex(first.rawNonce), first.hashedNonce)
        assertTrue(first.hashedNonce.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun `web client id validator accepts valid google client ids and rejects placeholders`() {
        assertTrue(
            GoogleAuthManager.hasValidWebClientId("123456789012-abc123def456.apps.googleusercontent.com")
        )
        assertFalse(GoogleAuthManager.hasValidWebClientId(""))
        assertFalse(GoogleAuthManager.hasValidWebClientId("YOUR_WEB_CLIENT_ID.apps.googleusercontent.com"))
        assertFalse(GoogleAuthManager.hasValidWebClientId("123456789012-abc.example.com"))
    }

    @Test
    fun `tapping google sign in button skips intermediate chooser and reports missing client id`() {
        val messages = mutableListOf<String>()

        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                AuthFlowScreen(
                    isLoading = false,
                    onSignInPassword = { _, _, _ -> },
                    onSignUpEmail = { _, _, _, _, _, _, _ -> },
                    onRequestOtp = { _, _, _, _ -> },
                    onVerifyOtp = { _, _, _, _, _ -> },
                    onShowMessage = { messages.add(it) }
                )
            }
        }

        composeTestRule.onNodeWithTag("google_signin_button").performClick()
        composeTestRule.waitForIdle()

        // No intermediate chooser or "Use another account" screen may appear.
        composeTestRule.onNodeWithTag("google_account_chooser_screen").assertDoesNotExist()
        composeTestRule.onNodeWithText("Use another account").assertDoesNotExist()
        composeTestRule.onNodeWithText("Choose Google account on this phone").assertDoesNotExist()
        composeTestRule.onNodeWithText("Welcome Back").assertIsDisplayed()

        val context = ApplicationProvider.getApplicationContext<Context>()
        if (GoogleAuthManager.resolveWebClientId(context).isBlank()) {
            assertTrue(messages.any { it.contains("GOOGLE_WEB_CLIENT_ID") })
        }
    }

    @Test
    fun `jwt claim extractor reads user identity fields safely`() {
        val header = Base64.encodeToString(
            """{"alg":"HS256","typ":"JWT"}""".toByteArray(),
            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
        )
        val payload = Base64.encodeToString(
            """{"sub":"uid-123","email":"user@gmail.com","user_metadata":{"full_name":"User Name","avatar_url":"https://example.com/a.png"}}""".toByteArray(),
            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
        )
        val claims = GoogleAuthManager.extractClaimsFromJwt("$header.$payload.sig")
        assertEquals("uid-123", claims?.userId)
        assertEquals("user@gmail.com", claims?.email)
        assertEquals("User Name", claims?.displayName)
        assertEquals("https://example.com/a.png", claims?.avatarUrl)
    }

    @Test
    fun `formatCredentialError preserves exception class type raw message and actionable hint`() {
        val devErr = GoogleAuthManager.formatCredentialError(
            type = "androidx.credentials.TYPE_GET_CREDENTIAL_EXCEPTION",
            rawMessage = "[28444] Developer console is not set up correctly.",
            exceptionClass = "GetCredentialUnknownException"
        )
        assertTrue(devErr.contains("GetCredentialUnknownException"))
        assertTrue(devErr.contains("TYPE_GET_CREDENTIAL_EXCEPTION"))
        assertTrue(devErr.contains("[28444] Developer console is not set up correctly."))
        assertTrue(devErr.contains("SHA-1"))

        val cancelErr = GoogleAuthManager.formatCredentialError(
            type = "androidx.credentials.TYPE_GET_CREDENTIAL_CANCELLATION_EXCEPTION",
            rawMessage = "activity is cancelled by the user.",
            exceptionClass = "GetCredentialCancellationException"
        )
        assertTrue(cancelErr.contains("GetCredentialCancellationException"))
        assertTrue(cancelErr.contains("TYPE_GET_CREDENTIAL_CANCELLATION_EXCEPTION"))
        assertTrue(cancelErr.contains("activity is cancelled by the user."))

        val netErr = GoogleAuthManager.formatCredentialError(
            type = "androidx.credentials.TYPE_GET_CREDENTIAL_EXCEPTION",
            rawMessage = "7: Network error occurred"
        )
        assertTrue(netErr.contains("7: Network error occurred"))
        assertTrue(netErr.contains("internet connection"))

        val fallback = GoogleAuthManager.formatCredentialError("other", "")
        assertEquals("CredentialManager [GetCredentialException | other]: No error message provided.", fallback)
    }

    @Test
    fun `auth flow screen shows persistent google sign in error card and dismisses cleanly`() {
        val errorText = "Supabase signInWithIdToken [HTTP 400]: Nonce mismatch | raw: {\"msg\":\"Nonce mismatch\"}"
        var currentError: String? = errorText

        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                AuthFlowScreen(
                    isLoading = false,
                    googleAuthError = currentError,
                    onSetGoogleAuthError = { currentError = it },
                    onSignInPassword = { _, _, _ -> },
                    onSignUpEmail = { _, _, _, _, _, _, _ -> },
                    onRequestOtp = { _, _, _, _ -> },
                    onVerifyOtp = { _, _, _, _, _ -> },
                    onShowMessage = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("google_signin_error_card").assertIsDisplayed()
        composeTestRule.onNodeWithText(errorText).assertIsDisplayed()
        composeTestRule.onNodeWithTag("google_signin_error_dismiss").performClick()
        assertEquals(null, currentError)
    }
}

