package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.components.VibeChatFullLogo
import com.example.ui.theme.VibeBlue
import com.example.ui.theme.VibeNavy
import com.example.util.DeviceGoogleAccount

private const val GOOGLE_PRIVACY_POLICY_URL = "https://policies.google.com/privacy"

/**
 * Full-screen minimalist Google Account Selection screen styled for VibeChat.
 * Displays only real device/authenticated Google accounts (never hardcoded samples)
 * and delegates authentication to Google's official OAuth flow.
 */
@Composable
fun GoogleAccountChooserScreen(
    accounts: List<DeviceGoogleAccount>,
    isLoading: Boolean,
    errorMessage: String?,
    onAccountSelected: (DeviceGoogleAccount) -> Unit,
    onUseAnotherAccount: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var showPrivacyDialog by remember { mutableStateOf(false) }

    BackHandler(onBack = onClose)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("google_account_chooser_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.Start
        ) {
            // Top bar: VibeChat logo + dual-tone wordmark (dark navy "Vibe" + bright blue "Chat") and close (X)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                VibeChatFullLogo(
                    height = 84.dp,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .testTag("google_chooser_vibechat_logo")
                )

                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("google_chooser_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = Color(0xFF1F1F1F),
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // Official multicolour Google G branding
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.testTag("google_chooser_google_branding")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_google_logo),
                    contentDescription = "Google",
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = "Sign in with Google",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = Color(0xFF444746)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Main heading matching reference image
            Text(
                text = "Choose an account",
                fontSize = 31.sp,
                lineHeight = 38.sp,
                fontWeight = FontWeight.Normal,
                color = Color(0xFF1F1F1F),
                modifier = Modifier.testTag("google_chooser_heading")
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = buildAnnotatedString {
                    withStyle(
                        SpanStyle(
                            color = Color(0xFF1F1F1F),
                            fontWeight = FontWeight.Normal
                        )
                    ) {
                        append("to continue to ")
                    }
                    withStyle(
                        SpanStyle(
                            color = VibeBlue,
                            fontWeight = FontWeight.SemiBold
                        )
                    ) {
                        append("VibeChat")
                    }
                },
                fontSize = 18.sp,
                lineHeight = 24.sp,
                modifier = Modifier.testTag("google_chooser_subtitle")
            )

            if (isLoading) {
                Spacer(modifier = Modifier.height(18.dp))
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .testTag("google_chooser_loading"),
                    color = VibeBlue,
                    trackColor = Color(0xFFE6F0FF)
                )
                Spacer(modifier = Modifier.height(10.dp))
            } else {
                Spacer(modifier = Modifier.height(28.dp))
            }

            if (!errorMessage.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 14.dp)
                        .testTag("google_chooser_error"),
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFFDECEC)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = "Error",
                            tint = Color(0xFFB3261E),
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.5.sp,
                                lineHeight = 18.sp
                            ),
                            color = Color(0xFF7F1D1D)
                        )
                    }
                }
            }

            // Real device/authenticated Google account rows (zero hardcoded samples)
            accounts.forEachIndexed { index, account ->
                GoogleAccountRow(
                    account = account,
                    enabled = !isLoading,
                    onClick = { onAccountSelected(account) },
                    modifier = Modifier.testTag("google_account_row_$index")
                )
                HorizontalDivider(
                    color = Color(0xFFE8EAED),
                    thickness = 1.dp
                )
            }

            // "Use another account" option
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 68.dp)
                    .testTag("google_use_another_account")
                    .clickable(enabled = !isLoading, onClick = onUseAnotherAccount)
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFF8F9FA))
                        .border(1.dp, Color(0xFFDADCE0), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PersonOutline,
                        contentDescription = "Use another account",
                        tint = Color(0xFF444746),
                        modifier = Modifier.size(23.dp)
                    )
                }
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = "Use another account",
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF1F1F1F),
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Continue",
                    tint = Color(0xFF444746),
                    modifier = Modifier.size(22.dp)
                )
            }

            HorizontalDivider(
                color = Color(0xFFE8EAED),
                thickness = 1.dp
            )

            Spacer(modifier = Modifier.height(22.dp))

            // Exact privacy disclosure copy
            Text(
                text = "To continue, Google will share your name, email address and profile picture with VibeChat.",
                fontSize = 14.5.sp,
                lineHeight = 21.sp,
                color = Color(0xFF5F6368),
                modifier = Modifier.testTag("google_chooser_privacy_text")
            )

            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("google_learn_more_link")
                    .clickable {
                        try {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(GOOGLE_PRIVACY_POLICY_URL))
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            showPrivacyDialog = true
                        }
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = "Learn more",
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = VibeBlue
                )
            }
        }
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Google Sign-In Privacy",
                    color = VibeNavy,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = "When you sign in with Google, VibeChat receives only your basic profile information—your name, email address, and profile picture—to create or sign into your account. VibeChat never sees or stores your Google password.",
                    color = Color(0xFF444746),
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) {
                    Text("Got it", color = VibeBlue, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }
}

@Composable
private fun GoogleAccountRow(
    account: DeviceGoogleAccount,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val initial = account.displayName.firstOrNull()?.uppercase()
        ?: account.email.firstOrNull()?.uppercase()
        ?: "G"
    var imageLoadFailed by remember(account.avatarUrl) { mutableStateOf(false) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!account.avatarUrl.isNullOrBlank() && !imageLoadFailed) {
            AsyncImage(
                model = account.avatarUrl,
                contentDescription = "${account.displayName} profile picture",
                contentScale = ContentScale.Crop,
                onError = { imageLoadFailed = true },
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(VibeBlue)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(VibeBlue),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initial,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Spacer(modifier = Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = account.displayName,
                fontSize = 16.5.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF1F1F1F),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = account.email,
                fontSize = 14.sp,
                color = Color(0xFF5F6368),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = "Select account",
            tint = Color(0xFF444746),
            modifier = Modifier.size(22.dp)
        )
    }
}
