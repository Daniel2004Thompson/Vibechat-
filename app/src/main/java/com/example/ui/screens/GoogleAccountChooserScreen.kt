package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.components.VibeChatAppIconImage
import com.example.ui.components.VibeChatFullLogo
import com.example.ui.theme.VibeBlue
import com.example.ui.theme.VibeNavy
import com.example.util.DeviceGoogleAccount
import com.example.util.GoogleAuthManager

private const val GOOGLE_PRIVACY_POLICY_URL = "https://policies.google.com/privacy"

enum class GoogleAuthMode(val badgeLabel: String) {
    SIGN_IN("Sign in with Google"),
    SIGN_UP("Sign up with Google")
}

/**
 * Full-screen minimalist Google Account Selection screen branded with VibeChat's official logo
 * and app icon, paired with Google's official multicolour G mark.
 * Displays only real device/authenticated Google accounts (never hardcoded samples),
 * and surfaces a clean Supabase redirect URL helper if an OAuth return is blocked by a legacy Replit URL.
 */
@Composable
fun GoogleAccountChooserScreen(
    accounts: List<DeviceGoogleAccount>,
    isLoading: Boolean,
    errorMessage: String?,
    onAccountSelected: (DeviceGoogleAccount) -> Unit,
    onUseAnotherAccount: () -> Unit,
    onClose: () -> Unit,
    onPickDeviceAccount: (() -> Unit)? = null,
    authMode: GoogleAuthMode = GoogleAuthMode.SIGN_IN,
    showRedirectSetupHelp: Boolean = false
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
            // Top bar: Official VibeChat brand logo + close (X) icon
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                VibeChatFullLogo(
                    height = 76.dp,
                    modifier = Modifier
                        .padding(top = 2.dp)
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

            Spacer(modifier = Modifier.height(18.dp))

            // Official multicolour Google G + Sign in / Sign up mode label
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xFFF6F8FC),
                border = BorderStroke(1.dp, Color(0xFFE0E6F0)),
                modifier = Modifier.testTag("google_chooser_google_branding")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_google_logo),
                        contentDescription = "Google",
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = authMode.badgeLabel,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = Color(0xFF3C4043)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Heading row paired with crisp rounded VibeChat app icon badge
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                VibeChatAppIconImage(
                    size = 42.dp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .testTag("google_chooser_app_icon")
                )
                Column {
                    Text(
                        text = "Choose an account",
                        fontSize = 27.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Normal,
                        color = Color(0xFF1F1F1F),
                        modifier = Modifier.testTag("google_chooser_heading")
                    )
                    Spacer(modifier = Modifier.height(2.dp))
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
                        fontSize = 17.sp,
                        lineHeight = 22.sp,
                        modifier = Modifier.testTag("google_chooser_subtitle")
                    )
                }
            }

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
                Spacer(modifier = Modifier.height(24.dp))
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

            if (showRedirectSetupHelp) {
                OAuthRedirectSetupCard(
                    redirectUri = GoogleAuthManager.OAUTH_REDIRECT_URI,
                    onCopy = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(
                            ClipData.newPlainText("VibeChat OAuth Redirect", GoogleAuthManager.OAUTH_REDIRECT_URI)
                        )
                        Toast.makeText(
                            context,
                            "Copied ${GoogleAuthManager.OAUTH_REDIRECT_URI}",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                        .testTag("oauth_redirect_setup_card")
                )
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

            if (onPickDeviceAccount != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 68.dp)
                        .testTag("google_pick_device_account")
                        .clickable(enabled = !isLoading, onClick = onPickDeviceAccount)
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFF0F6FF))
                            .border(1.dp, Color(0xFFD2E3FC), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_google_logo),
                            contentDescription = "Google",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (accounts.isEmpty()) {
                                "Choose Google account on this phone"
                            } else {
                                "Choose another phone account"
                            },
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF1F1F1F),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Show accounts signed into your device",
                            fontSize = 13.5.sp,
                            color = Color(0xFF5F6368),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Open device account picker",
                        tint = Color(0xFF444746),
                        modifier = Modifier.size(22.dp)
                    )
                }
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
private fun OAuthRedirectSetupCard(
    redirectUri: String,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFFF0F6FF),
        border = BorderStroke(1.dp, Color(0xFFBFDBFE))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = "Setup notice",
                    tint = VibeBlue,
                    modifier = Modifier.size(19.dp)
                )
                Text(
                    text = "Update Supabase redirect URL",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = VibeNavy
                )
            }
            Text(
                text = "Your browser did not return to VibeChat. If it opened a stopped Replit page, open Supabase Dashboard → Authentication → URL Configuration, add the redirect URL below, and replace the old Replit Site URL.",
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = Color(0xFF334155)
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color.White,
                border = BorderStroke(1.dp, Color(0xFFD2E3FC))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = redirectUri,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = VibeNavy,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onCopy,
                        modifier = Modifier.testTag("copy_oauth_redirect_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = "Copy redirect URL",
                            tint = VibeBlue,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Copy",
                            color = VibeBlue,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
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
