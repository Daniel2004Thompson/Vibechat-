package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.ui.screens.AuthFlowScreen
import com.example.ui.screens.GoogleAccountChooserScreen
import com.example.ui.screens.GoogleAuthMode
import com.example.ui.theme.VibeChatTheme
import com.example.util.DeviceGoogleAccount
import com.example.util.GoogleAuthManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun `google account chooser renders branding, accounts, privacy copy, and triggers callbacks`() {
        var selectedAccount: DeviceGoogleAccount? = null
        var useAnotherClicked = false
        var closed = false

        val testAccounts = listOf(
            DeviceGoogleAccount(
                email = "alex.rivera@gmail.com",
                displayName = "Alex Rivera",
                avatarUrl = null
            ),
            DeviceGoogleAccount(
                email = "sam.chen@gmail.com",
                displayName = "Sam Chen",
                avatarUrl = "https://example.com/sam.png"
            )
        )

        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                GoogleAccountChooserScreen(
                    accounts = testAccounts,
                    isLoading = false,
                    errorMessage = null,
                    onAccountSelected = { selectedAccount = it },
                    onUseAnotherAccount = { useAnotherClicked = true },
                    onClose = { closed = true }
                )
            }
        }

        composeTestRule.onNodeWithTag("google_account_chooser_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("google_chooser_vibechat_logo").assertIsDisplayed()
        composeTestRule.onNodeWithTag("google_chooser_app_icon").assertIsDisplayed()
        composeTestRule.onNodeWithTag("google_chooser_google_branding").assertIsDisplayed()
        composeTestRule.onNodeWithText("Choose an account").assertIsDisplayed()
        composeTestRule.onNodeWithText("to continue to VibeChat").assertIsDisplayed()
        composeTestRule.onNodeWithText("Alex Rivera").assertIsDisplayed()
        composeTestRule.onNodeWithText("alex.rivera@gmail.com").assertIsDisplayed()
        composeTestRule.onNodeWithText("Sam Chen").assertIsDisplayed()
        composeTestRule.onNodeWithText("sam.chen@gmail.com").assertIsDisplayed()
        composeTestRule.onNodeWithText("Use another account").assertIsDisplayed()
        composeTestRule.onNodeWithText(
            "To continue, Google will share your name, email address and profile picture with VibeChat."
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText("Learn more").assertIsDisplayed()

        composeTestRule.onNodeWithTag("google_account_row_1").performClick()
        assertEquals("sam.chen@gmail.com", selectedAccount?.email)

        composeTestRule.onNodeWithTag("google_use_another_account").performClick()
        assertTrue(useAnotherClicked)

        composeTestRule.onNodeWithTag("google_chooser_close_button").performClick()
        assertTrue(closed)
    }

    @Test
    fun `google account chooser shows loading state and error message safely`() {
        var selected: DeviceGoogleAccount? = null
        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                GoogleAccountChooserScreen(
                    accounts = listOf(DeviceGoogleAccount("taylor@gmail.com", "Taylor Brooks")),
                    isLoading = true,
                    errorMessage = "Network unavailable",
                    onAccountSelected = { selected = it },
                    onUseAnotherAccount = {},
                    onClose = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("google_chooser_loading").assertIsDisplayed()
        composeTestRule.onNodeWithText("Network unavailable").assertIsDisplayed()
        composeTestRule.onNodeWithTag("google_account_row_0").performClick()
        assertNull(selected)
    }

    @Test
    fun `google auth manager persists avatar url and builds oauth uri with login hint`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        GoogleAuthManager.rememberDeviceGoogleAccount(
            context = context,
            email = "jordan.lee@gmail.com",
            displayName = "Jordan Lee",
            avatarUrl = "https://lh3.googleusercontent.com/a/jordan"
        )
        // Updating without an avatarUrl must not erase the previously stored real avatar URL
        GoogleAuthManager.rememberDeviceGoogleAccount(
            context = context,
            email = "jordan.lee@gmail.com",
            displayName = "Jordan Lee",
            avatarUrl = null
        )

        val stored = GoogleAuthManager.getVisibleDeviceGoogleAccounts(context)
            .firstOrNull { it.email == "jordan.lee@gmail.com" }
        assertEquals("Jordan Lee", stored?.displayName)
        assertEquals("https://lh3.googleusercontent.com/a/jordan", stored?.avatarUrl)

        val uriWithHint = GoogleAuthManager.buildGoogleOAuthUri("jordan.lee@gmail.com")
        assertEquals("google", uriWithHint.getQueryParameter("provider"))
        assertEquals("vibechat://auth-callback", uriWithHint.getQueryParameter("redirect_to"))
        assertEquals("select_account", uriWithHint.getQueryParameter("prompt"))
        assertEquals("jordan.lee@gmail.com", uriWithHint.getQueryParameter("login_hint"))

        val uriNoHint = GoogleAuthManager.buildGoogleOAuthUri(null)
        assertEquals("select_account", uriNoHint.getQueryParameter("prompt"))
        assertNull(uriNoHint.getQueryParameter("login_hint"))
    }

    @Test
    fun `sign in and sign up google button opens full screen chooser and close returns safely`() {
        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                AuthFlowScreen(
                    isLoading = false,
                    onSignInPassword = { _, _ -> },
                    onSignUpEmail = { _, _, _, _, _, _, _ -> },
                    onRequestOtp = { _, _, _, _ -> },
                    onVerifyOtp = { _, _, _, _, _ -> }
                )
            }
        }

        composeTestRule.onNodeWithTag("google_signin_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("google_account_chooser_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("google_chooser_close_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Welcome Back").assertIsDisplayed()
    }

    @Test
    fun `empty accounts chooser shows choose from this phone option and fires callback`() {
        var pickDeviceClicked = false
        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                GoogleAccountChooserScreen(
                    accounts = emptyList(),
                    isLoading = false,
                    errorMessage = null,
                    onAccountSelected = {},
                    onUseAnotherAccount = {},
                    onClose = {},
                    onPickDeviceAccount = { pickDeviceClicked = true }
                )
            }
        }

        composeTestRule.onNodeWithTag("google_pick_device_account").assertIsDisplayed()
        composeTestRule.onNodeWithText("Choose Google account on this phone").assertIsDisplayed()
        composeTestRule.onNodeWithTag("google_pick_device_account").performClick()
        assertTrue(pickDeviceClicked)
    }

    @Test
    fun `legacy replit redirect host detector catches replit links and allows valid oauth urls`() {
        assertEquals("replit.dev", GoogleAuthManager.findBlockedLegacyHost("https://2e.expo.janeway.replit.dev"))
        assertEquals("replit.app", GoogleAuthManager.findBlockedLegacyHost("https://my-app.replit.app/callback"))
        assertEquals("replit.co", GoogleAuthManager.findBlockedLegacyHost("https://demo.repl.replit.co"))
        assertNull(GoogleAuthManager.findBlockedLegacyHost("https://accounts.google.com/o/oauth2/v2/auth"))
        assertNull(GoogleAuthManager.findBlockedLegacyHost("vibechat://auth-callback#access_token=abc"))
    }

    @Test
    fun `signup mode renders sign up with google badge and redirect setup helper card`() {
        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                GoogleAccountChooserScreen(
                    accounts = emptyList(),
                    isLoading = false,
                    errorMessage = null,
                    authMode = GoogleAuthMode.SIGN_UP,
                    showRedirectSetupHelp = true,
                    onAccountSelected = {},
                    onUseAnotherAccount = {},
                    onClose = {}
                )
            }
        }

        composeTestRule.onNodeWithText("Sign up with Google").assertIsDisplayed()
        composeTestRule.onNodeWithTag("oauth_redirect_setup_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("vibechat://auth-callback").assertIsDisplayed()
        composeTestRule.onNodeWithTag("copy_oauth_redirect_button").assertIsDisplayed()
    }
}
