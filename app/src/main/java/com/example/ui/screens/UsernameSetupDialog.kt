package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.components.VibeChatFullLogo
import com.example.ui.components.VibeOutlinedTextField
import com.example.ui.components.VibePrimaryButton
import com.example.ui.components.VibeSecurityNoticeCard
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.VibeNavy
import com.example.ui.theme.VibeSlateText

/**
 * Prompts users who do not yet have a username in Supabase chat_profiles
 * to set one via RPC set_username(p_username).
 */
@Composable
fun SetUsernameRequiredDialog(
    isLoading: Boolean,
    errorMessage: String?,
    onSubmitUsername: (String) -> Unit
) {
    var username by remember { mutableStateOf("") }
    val cleanPreview = username.trim().removePrefix("@").lowercase()

    Dialog(
        onDismissRequest = { /* Username is required before chatting */ },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .widthIn(max = 420.dp)
                .imePadding(),
            shape = RoundedCornerShape(24.dp),
            color = Color.White,
            shadowElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                VibeChatFullLogo(height = 72.dp)

                Text(
                    text = "Set Your Username",
                    fontFamily = OutfitFontFamily,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = VibeNavy,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = "Choose a unique username so friends can find you when they type your exact handle.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = VibeSlateText,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(4.dp))

                VibeOutlinedTextField(
                    value = username,
                    onValueChange = { input ->
                        username = input.replace(" ", "").lowercase()
                    },
                    placeholder = "Username",
                    leadingIcon = Icons.Outlined.AlternateEmail,
                    testTag = "required_username_input"
                )

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                VibePrimaryButton(
                    text = "Save Username",
                    onClick = { onSubmitUsername(cleanPreview) },
                    isLoading = isLoading,
                    enabled = cleanPreview.length >= 3,
                    testTag = "save_required_username_button"
                )

                VibeSecurityNoticeCard(
                    text = "For privacy, VibeChat never lists or suggests usernames to other users."
                )
            }
        }
    }
}
