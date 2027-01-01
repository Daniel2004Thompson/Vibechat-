package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.ui.screens.AuthFlowScreen
import com.example.ui.theme.VibeChatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class AuthSignInFlowTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `tapping Sign In uses password login and never opens OTP screen`() {
        var passwordLoginEmail: String? = null
        var passwordLoginSecret: String? = null
        var otpRequested = false

        composeTestRule.setContent {
            VibeChatTheme {
                AuthFlowScreen(
                    isLoading = false,
                    onSignInPassword = { email, pwd ->
                        passwordLoginEmail = email
                        passwordLoginSecret = pwd
                    },
                    onSignUpEmail = { _, _, _, _, _, _, _ -> },
                    onRequestOtp = { _, _, _, onSent ->
                        otpRequested = true
                        onSent()
                    },
                    onVerifyOtp = { _, _, _, _, _ -> }
                )
            }
        }

        composeTestRule.onNodeWithTag("login_email_input").performTextInput("user@example.com")
        composeTestRule.onNodeWithTag("login_password_input").performTextInput("wrong-password")
        composeTestRule.onNodeWithTag("login_submit_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals("user@example.com", passwordLoginEmail)
        assertEquals("wrong-password", passwordLoginSecret)
        assertFalse(otpRequested)
        composeTestRule.onNodeWithText("Enter Verification Code").assertDoesNotExist()
        composeTestRule.onNodeWithTag("login_submit_button").assertIsDisplayed()
    }

    @Test
    fun `tapping Sign In with empty password shows error and does not open OTP screen`() {
        var passwordCalled = false
        var otpRequested = false
        var shownMessage: String? = null

        composeTestRule.setContent {
            VibeChatTheme {
                AuthFlowScreen(
                    isLoading = false,
                    onSignInPassword = { _, _ -> passwordCalled = true },
                    onSignUpEmail = { _, _, _, _, _, _, _ -> },
                    onRequestOtp = { _, _, _, onSent ->
                        otpRequested = true
                        onSent()
                    },
                    onVerifyOtp = { _, _, _, _, _ -> },
                    onShowMessage = { shownMessage = it }
                )
            }
        }

        composeTestRule.onNodeWithTag("login_email_input").performTextInput("user@example.com")
        composeTestRule.onNodeWithTag("login_submit_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertFalse(passwordCalled)
        assertFalse(otpRequested)
        assertEquals("Please enter your email or username and password", shownMessage)
        composeTestRule.onNodeWithText("Enter Verification Code").assertDoesNotExist()
    }

    @Test
    fun `verification code login still works when explicitly selected`() {
        var otpEmail: String? = null

        composeTestRule.setContent {
            VibeChatTheme {
                AuthFlowScreen(
                    isLoading = false,
                    onSignInPassword = { _, _ -> },
                    onSignUpEmail = { _, _, _, _, _, _, _ -> },
                    onRequestOtp = { email, _, _, onSent ->
                        otpEmail = email
                        onSent()
                    },
                    onVerifyOtp = { _, _, _, _, _ -> }
                )
            }
        }

        composeTestRule.onNodeWithTag("login_email_input").performTextInput("user@example.com")
        composeTestRule.onNodeWithTag("login_request_otp_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals("user@example.com", otpEmail)
        composeTestRule.onNodeWithText("Enter Verification Code").assertIsDisplayed()
        assertTrue(true)
    }
}
