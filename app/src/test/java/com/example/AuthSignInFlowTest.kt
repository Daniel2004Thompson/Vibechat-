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
    fun `wrong password does not open verification page`() {
        var passwordLoginEmail: String? = null
        var passwordLoginSecret: String? = null
        var otpRequested = false

        composeTestRule.setContent {
            VibeChatTheme {
                AuthFlowScreen(
                    isLoading = false,
                    onSignInPassword = { email, pwd, _ ->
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
    fun `valid password opens sign in verification page with resolved email`() {
        var verifiedIdentifier: String? = null
        var verifiedCode: String? = null

        composeTestRule.setContent {
            VibeChatTheme {
                AuthFlowScreen(
                    isLoading = false,
                    onSignInPassword = { _, _, onCodeSent ->
                        onCodeSent("resolved@example.com")
                    },
                    onSignUpEmail = { _, _, _, _, _, _, _ -> },
                    onRequestOtp = { _, _, _, onSent -> onSent() },
                    onVerifyOtp = { email, code, _, _, _ ->
                        verifiedIdentifier = email
                        verifiedCode = code
                    }
                )
            }
        }

        composeTestRule.onNodeWithTag("login_email_input").performTextInput("johndoe")
        composeTestRule.onNodeWithTag("login_password_input").performTextInput("correct-pass")
        composeTestRule.onNodeWithTag("login_submit_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Enter Verification Code").assertIsDisplayed()
        composeTestRule.onNodeWithText("Verify & Sign In").assertIsDisplayed()
        composeTestRule.onNodeWithText(
            "Enter the 6-digit verification code sent to resolved@example.com to access your VibeChat account."
        ).assertIsDisplayed()

        composeTestRule.onNodeWithTag("otp_code_input").performTextInput("123456")
        composeTestRule.onNodeWithTag("verify_otp_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals("resolved@example.com", verifiedIdentifier)
        assertEquals("123456", verifiedCode)
    }

    @Test
    fun `empty password shows error and does not open verification page`() {
        var passwordCalled = false
        var otpRequested = false
        var shownMessage: String? = null

        composeTestRule.setContent {
            VibeChatTheme {
                AuthFlowScreen(
                    isLoading = false,
                    onSignInPassword = { _, _, _ -> passwordCalled = true },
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
    fun `sign in screen shows only password and google sign in options`() {
        composeTestRule.setContent {
            VibeChatTheme {
                AuthFlowScreen(
                    isLoading = false,
                    onSignInPassword = { _, _, _ -> },
                    onSignUpEmail = { _, _, _, _, _, _, _ -> },
                    onRequestOtp = { _, _, _, _ -> },
                    onVerifyOtp = { _, _, _, _, _ -> }
                )
            }
        }

        composeTestRule.onNodeWithTag("login_submit_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("google_signin_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("login_request_otp_button").assertDoesNotExist()
        composeTestRule.onNodeWithText("Sign in with a verification code instead").assertDoesNotExist()
    }

    @Test
    fun `sign up and forgot password verification pages remain intact`() {
        var signUpCalled = false
        var resetCalled = false

        composeTestRule.setContent {
            VibeChatTheme {
                AuthFlowScreen(
                    isLoading = false,
                    onSignInPassword = { _, _, _ -> },
                    onSignUpEmail = { _, _, _, _, _, _, onCodeSent ->
                        signUpCalled = true
                        onCodeSent()
                    },
                    onRequestOtp = { _, _, _, onSent -> onSent() },
                    onVerifyOtp = { _, _, _, _, _ -> },
                    onRequestPasswordReset = { _, onSent ->
                        resetCalled = true
                        onSent()
                    }
                )
            }
        }

        // Sign Up -> OTP verification page
        composeTestRule.onNodeWithTag("go_to_create_account_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("register_name_input").performScrollTo().performTextInput("Jane Doe")
        composeTestRule.onNodeWithTag("register_username_input").performScrollTo().performTextInput("janedoe")
        composeTestRule.onNodeWithTag("register_email_input").performScrollTo().performTextInput("jane@example.com")
        composeTestRule.onNodeWithTag("register_password_input").performScrollTo().performTextInput("secret123")
        composeTestRule.onNodeWithTag("register_confirm_password_input").performScrollTo().performTextInput("secret123")
        composeTestRule.onNodeWithTag("register_submit_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertTrue(signUpCalled)
        composeTestRule.onNodeWithText("Verify Your Account").assertIsDisplayed()
        composeTestRule.onNodeWithText("Verify & Create Account").assertIsDisplayed()

        // Navigate back to Sign In -> Forgot Password -> Reset verification page
        composeTestRule.onNodeWithTag("otp_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("go_to_sign_in_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("forgot_password_link").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reset_email_input").performScrollTo().performTextInput("jane@example.com")
        composeTestRule.onNodeWithTag("send_reset_code_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertTrue(resetCalled)
        composeTestRule.onNodeWithText("Set New Password").assertIsDisplayed()
        composeTestRule.onNodeWithText("Reset Password").assertIsDisplayed()
    }
}
