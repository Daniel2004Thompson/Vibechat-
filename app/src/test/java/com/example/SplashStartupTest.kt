package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.example.ui.screens.SplashScreen
import com.example.ui.theme.VibeChatTheme
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class SplashStartupTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `native launch drawables resolve cleanly`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        assertNotNull(ContextCompat.getDrawable(context, R.drawable.splash_launch_background))
        assertNotNull(ContextCompat.getDrawable(context, R.drawable.vibechat_splash_logo))
        assertNotNull(ContextCompat.getDrawable(context, R.drawable.vibechat_splash_mark_v31))
    }

    @Test
    fun `SplashScreen renders logo and tagline immediately on first frame and skips on tap`() {
        var finished = false
        composeTestRule.setContent {
            VibeChatTheme(darkTheme = false) {
                SplashScreen(
                    onSplashFinished = { finished = true },
                    durationMillis = 5_000L
                )
            }
        }

        composeTestRule.onNodeWithTag("splash_screen_root").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("VibeChat").assertIsDisplayed()
        composeTestRule.onNodeWithText("Connect • Chat • Be You").assertIsDisplayed()

        composeTestRule.onNodeWithTag("splash_screen_root").performClick()
        assertTrue(finished)
    }
}
