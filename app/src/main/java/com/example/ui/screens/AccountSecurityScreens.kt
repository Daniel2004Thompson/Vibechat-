package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.VibeAuthTopBar
import com.example.ui.components.VibeOutlinedTextField
import com.example.ui.components.VibePrimaryButton
import com.example.ui.components.VibeSecurityNoticeCard
import com.example.ui.components.VibeWaveBackgroundSoftBottom
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.VibeNavy
import com.example.ui.theme.VibeSlateText
import kotlinx.coroutines.delay

/**
 * Crisp light Change Email Address screen matching the reference design:
 * top back chevron + inline VibeChat logo, bold title, New Email Address field,
 * Verification Code field with inline "Send Code" action, royal blue Update Email button,
 * soft ice-blue security notice card, and flowing blue bottom waves.
 */
@Composable
fun ChangeEmailScreen(
    currentEmail: String,
    isLoading: Boolean,
    onSendCode: (newEmail: String, onSent: () -> Unit) -> Unit,
    onUpdateEmail: (newEmail: String, code: String, onSuccess: () -> Unit) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    var newEmail by remember { mutableStateOf("") }
    var verificationCode by remember { mutableStateOf("") }
    var codeSent by remember { mutableStateOf(false) }
    var resendSeconds by remember { mutableIntStateOf(0) }

    LaunchedEffect(resendSeconds) {
        if (resendSeconds > 0) {
            delay(1000)
            resendSeconds--
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
    ) {
        VibeWaveBackgroundSoftBottom(includeBlueRightAccent = true)

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .imePadding()
        ) {
            val horizontalPad = if (maxWidth < 360.dp) 16.dp else 24.dp
            val topGap = if (maxHeight < 640.dp) 14.dp else 28.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                VibeAuthTopBar(
                    onBack = onBack,
                    backButtonTag = "change_email_back_button"
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 480.dp)
                        .padding(horizontal = horizontalPad),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(modifier = Modifier.height(topGap))

                Text(
                    text = "Change Email Address",
                    fontFamily = OutfitFontFamily,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = VibeNavy,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Enter your new email address and the verification code sent to your new email.",
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                    color = VibeSlateText,
                    textAlign = TextAlign.Center
                )

                if (currentEmail.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Current: $currentEmail",
                        style = MaterialTheme.typography.labelMedium,
                        color = VibeSlateText.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(30.dp))

                VibeOutlinedTextField(
                    value = newEmail,
                    onValueChange = { newEmail = it },
                    placeholder = "New Email Address",
                    leadingIcon = Icons.Outlined.MailOutline,
                    keyboardType = KeyboardType.Email,
                    testTag = "change_email_new_input"
                )

                Spacer(modifier = Modifier.height(14.dp))

                val trailingLabel = when {
                    resendSeconds > 0 -> "${resendSeconds}s"
                    codeSent -> "Resend"
                    else -> "Send Code"
                }

                VibeOutlinedTextField(
                    value = verificationCode,
                    onValueChange = { verificationCode = it.filter { ch -> ch.isDigit() }.take(8) },
                    placeholder = "Verification Code",
                    leadingIcon = Icons.Outlined.Shield,
                    keyboardType = KeyboardType.NumberPassword,
                    trailingActionText = trailingLabel,
                    trailingActionEnabled = !isLoading && resendSeconds == 0 && newEmail.contains("@"),
                    onTrailingActionClick = {
                        onSendCode(newEmail.trim()) {
                            codeSent = true
                            resendSeconds = 45
                        }
                    },
                    testTag = "change_email_code_input"
                )

                Spacer(modifier = Modifier.height(24.dp))

                VibePrimaryButton(
                    text = "Update Email",
                    onClick = {
                        onUpdateEmail(newEmail.trim(), verificationCode.trim(), onBack)
                    },
                    isLoading = isLoading,
                    enabled = newEmail.isNotBlank() && verificationCode.length >= 6,
                    testTag = "change_email_submit_button"
                )

                Spacer(modifier = Modifier.height(22.dp))

                VibeSecurityNoticeCard(
                    text = "For your security, a verification code will be sent to your new email address."
                )

                Spacer(modifier = Modifier.height(40.dp))
            }
        }
        }
    }
}

/**
 * Matching Change Password screen using the exact same crisp white, royal blue,
 * sky blue, and soft blue bottom wave layout as Change Email Address.
 */
@Composable
fun ChangePasswordScreen(
    accountEmail: String,
    isLoading: Boolean,
    onUpdatePassword: (currentPassword: String, newPassword: String, confirmPassword: String, onSuccess: () -> Unit) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showCurrent by remember { mutableStateOf(false) }
    var showNew by remember { mutableStateOf(false) }
    var showConfirm by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
    ) {
        VibeWaveBackgroundSoftBottom(includeBlueRightAccent = true)

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .imePadding()
        ) {
            val horizontalPad = if (maxWidth < 360.dp) 16.dp else 24.dp
            val topGap = if (maxHeight < 640.dp) 14.dp else 28.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                VibeAuthTopBar(
                    onBack = onBack,
                    backButtonTag = "change_password_back_button"
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 480.dp)
                        .padding(horizontal = horizontalPad),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(modifier = Modifier.height(topGap))

                Text(
                    text = "Change Password",
                    fontFamily = OutfitFontFamily,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = VibeNavy,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Keep your VibeChat account secure by updating your password regularly.",
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                    color = VibeSlateText,
                    textAlign = TextAlign.Center
                )

                if (accountEmail.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Account: $accountEmail",
                        style = MaterialTheme.typography.labelMedium,
                        color = VibeSlateText.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(30.dp))

                VibeOutlinedTextField(
                    value = currentPassword,
                    onValueChange = { currentPassword = it },
                    placeholder = "Current Password",
                    leadingIcon = Icons.Outlined.Lock,
                    isPassword = true,
                    passwordVisible = showCurrent,
                    onTogglePasswordVisibility = { showCurrent = !showCurrent },
                    keyboardType = KeyboardType.Password,
                    testTag = "change_password_current_input"
                )

                Spacer(modifier = Modifier.height(14.dp))

                VibeOutlinedTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it },
                    placeholder = "New Password",
                    leadingIcon = Icons.Outlined.Lock,
                    isPassword = true,
                    passwordVisible = showNew,
                    onTogglePasswordVisibility = { showNew = !showNew },
                    keyboardType = KeyboardType.Password,
                    testTag = "change_password_new_input"
                )

                Spacer(modifier = Modifier.height(14.dp))

                VibeOutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    placeholder = "Confirm New Password",
                    leadingIcon = Icons.Outlined.Lock,
                    isPassword = true,
                    passwordVisible = showConfirm,
                    onTogglePasswordVisibility = { showConfirm = !showConfirm },
                    keyboardType = KeyboardType.Password,
                    testTag = "change_password_confirm_input"
                )

                Spacer(modifier = Modifier.height(24.dp))

                VibePrimaryButton(
                    text = "Update Password",
                    onClick = {
                        onUpdatePassword(currentPassword, newPassword, confirmPassword, onBack)
                    },
                    isLoading = isLoading,
                    enabled = newPassword.length >= 6 && confirmPassword.isNotBlank(),
                    testTag = "change_password_submit_button"
                )

                Spacer(modifier = Modifier.height(22.dp))

                VibeSecurityNoticeCard(
                    text = "Choose a strong password with at least 6 characters to protect your chats and account."
                )

                Spacer(modifier = Modifier.height(40.dp))
            }
        }
        }
    }
}
