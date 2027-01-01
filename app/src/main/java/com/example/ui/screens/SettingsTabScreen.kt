package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MailOutline
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.local.MessageEntity
import com.example.data.local.UserProfileEntity
import com.example.data.remote.SupabaseClientManager
import com.example.data.repository.UserSessionPrefs
import com.example.ui.components.VibeAvatar
import com.example.ui.components.VibeChatAppIconImage
import com.example.ui.components.VibeMainScreenBackdrop
import com.example.ui.components.parseHexColor
import com.example.ui.theme.AvatarColors
import com.example.ui.theme.ChatAccentTheme
import com.example.ui.theme.VibeBlue
import com.example.ui.theme.VibeNavy
import com.example.util.DateUtils
import com.example.util.HardwareVaultManager

@Composable
fun SettingsTabScreen(
    session: UserSessionPrefs,
    vaultConfig: HardwareVaultManager.VaultConfig,
    starredMessages: List<MessageEntity>,
    isSyncingCloud: Boolean,
    allContacts: List<UserProfileEntity> = emptyList(),
    onToggleBlockContact: (String) -> Unit = {},
    onUpdateProfile: (String, String, String, String, String, String?) -> Unit,
    onSaveVaultConfig: (String, String, String) -> Unit,
    onClearVaultConfig: () -> Unit,
    onSetDarkMode: (String) -> Unit,
    onSetAccentTheme: (String) -> Unit,
    onSetReadReceipts: (Boolean) -> Unit,
    onSetOnlineStatus: (Boolean) -> Unit,
    onSetNotifications: (Boolean) -> Unit,
    onSetGroupNotifications: (Boolean) -> Unit = {},
    onSetCallNotifications: (Boolean) -> Unit = {},
    onSetVibration: (Boolean) -> Unit,
    onSetReplySuggestions: (Boolean) -> Unit = {},
    onSyncSupabase: () -> Unit,
    onOpenChangeEmail: () -> Unit = {},
    onOpenChangePassword: () -> Unit = {},
    isDeletingAccount: Boolean = false,
    deleteAccountError: String? = null,
    onClearDeleteAccountError: () -> Unit = {},
    onDeleteAccount: () -> Unit = {},
    onSignOut: () -> Unit
) {
    var showEditProfileDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showBlockedContactsDialog by remember { mutableStateOf(false) }
    var showTwoStepDialog by remember { mutableStateOf(false) }
    var showActiveSessionsDialog by remember { mutableStateOf(false) }
    var showSoundVibrationDialog by remember { mutableStateOf(false) }
    var showStarredDialog by remember { mutableStateOf(false) }
    var showSqlSchemaDialog by remember { mutableStateOf(false) }
    var showHardwareVaultDialog by remember { mutableStateOf(false) }
    var showSignOutConfirmDialog by remember { mutableStateOf(false) }
    var showReplySuggestionsNoticeDialog by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var deleteConfirmInput by remember { mutableStateOf("") }

    val blockedContacts = remember(allContacts) { allContacts.filter { it.isBlocked } }
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val navyText = if (isDark) MaterialTheme.colorScheme.onBackground else VibeNavy
    val subText = if (isDark) MaterialTheme.colorScheme.onSurfaceVariant else Color(0xFF5D7699)
    val cardBg = if (isDark) MaterialTheme.colorScheme.surface else Color.White
    val cardBorder = if (isDark) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
    } else {
        BorderStroke(1.dp, Color(0xFFE6EFFC))
    }
    val dividerColor = if (isDark) MaterialTheme.colorScheme.outline.copy(alpha = 0.28f) else Color(0xFFEDF3FC)

    val profilePhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onUpdateProfile(
                session.displayName,
                session.username,
                session.bio,
                session.statusText,
                session.avatarColor,
                uri.toString()
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        VibeMainScreenBackdrop(isDark = isDark)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = null,
                        tint = navyText,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = navyText
                    )
                }
            }

            // Profile Card with Avatar + Edit Profile pill
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_profile_card"),
                    shape = RoundedCornerShape(22.dp),
                    border = cardBorder,
                    elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 2.dp),
                    colors = CardDefaults.cardColors(containerColor = cardBg)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { showEditProfileDialog = true }
                                .padding(bottom = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .clickable {
                                        profilePhotoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                contentAlignment = Alignment.BottomEnd
                            ) {
                                VibeAvatar(
                                    name = session.displayName.ifBlank { session.username.ifBlank { "Vibe User" } },
                                    avatarColorHex = session.avatarColor,
                                    avatarUri = session.avatarUri,
                                    size = 58.dp,
                                    isOnline = session.onlineStatusVisible,
                                    showOnlineIndicator = false
                                )
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(VibeBlue)
                                        .border(1.5.dp, Color.White, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CameraAlt,
                                        contentDescription = "Change profile picture",
                                        tint = Color.White,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = session.displayName.ifBlank { "Vibe User" },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = navyText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "@${session.username.ifBlank { "user" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = subText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = "View profile",
                                tint = navyText.copy(alpha = 0.6f)
                            )
                        }

                        Surface(
                            onClick = { showEditProfileDialog = true },
                            shape = RoundedCornerShape(50),
                            color = if (isDark) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else Color(0xFFEAF3FF),
                            border = if (isDark) null else BorderStroke(1.dp, Color(0xFFD5E6FC)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("edit_profile_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "Edit Profile",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isDark) MaterialTheme.colorScheme.onPrimaryContainer else VibeNavy
                                )
                            }
                        }
                    }
                }
            }

            // Account & Privacy Section
            item {
                Text(
                    text = "Account & Privacy",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = navyText,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    border = cardBorder,
                    elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 1.5.dp),
                    colors = CardDefaults.cardColors(containerColor = cardBg)
                ) {
                    Column {
                        SettingsActionRow(
                            icon = Icons.Default.Lock,
                            title = "Privacy Settings",
                            subtitle = null,
                            navyText = navyText,
                            subText = subText,
                            onClick = { showPrivacyDialog = true }
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = dividerColor)
                        SettingsSwitchRow(
                            icon = Icons.Default.AutoAwesome,
                            title = "Reply Suggestions",
                            subtitle = if (session.replySuggestionsEnabled) {
                                "On • Sends recent chat text to Google Gemini"
                            } else {
                                "Off • Nothing sent to Google Gemini"
                            },
                            checked = session.replySuggestionsEnabled,
                            navyText = navyText,
                            subText = subText,
                            modifier = Modifier.testTag("reply_suggestions_switch_row"),
                            switchModifier = Modifier.testTag("reply_suggestions_switch"),
                            onCheckedChange = { enable ->
                                if (enable && !session.replySuggestionsEnabled) {
                                    showReplySuggestionsNoticeDialog = true
                                } else if (!enable) {
                                    onSetReplySuggestions(false)
                                }
                            }
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = dividerColor)
                        SettingsActionRow(
                            icon = Icons.Default.Block,
                            title = "Blocked Contacts",
                            subtitle = if (blockedContacts.isNotEmpty()) "${blockedContacts.size} blocked" else null,
                            navyText = navyText,
                            subText = subText,
                            onClick = { showBlockedContactsDialog = true }
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = dividerColor)
                        SettingsActionRow(
                            icon = Icons.Default.VerifiedUser,
                            title = "Two-Step Verification",
                            subtitle = "Coming soon",
                            navyText = navyText,
                            subText = subText,
                            onClick = { showTwoStepDialog = true }
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = dividerColor)
                        SettingsActionRow(
                            icon = Icons.Default.Devices,
                            title = "Active Sessions",
                            subtitle = null,
                            navyText = navyText,
                            subText = subText,
                            onClick = { showActiveSessionsDialog = true }
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = dividerColor)
                        SettingsActionRow(
                            icon = Icons.Default.MailOutline,
                            title = "Change Email Address",
                            subtitle = session.email.ifBlank { "Update your linked email" },
                            navyText = navyText,
                            subText = subText,
                            modifier = Modifier.testTag("settings_change_email_row"),
                            onClick = onOpenChangeEmail
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = dividerColor)
                        SettingsActionRow(
                            icon = Icons.Default.Security,
                            title = "Change Password",
                            subtitle = "Keep your account secure",
                            navyText = navyText,
                            subText = subText,
                            modifier = Modifier.testTag("settings_change_password_row"),
                            onClick = onOpenChangePassword
                        )
                    }
                }
            }

            // Notifications Section
            item {
                Text(
                    text = "Notifications",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = navyText,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    border = cardBorder,
                    elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 1.5.dp),
                    colors = CardDefaults.cardColors(containerColor = cardBg)
                ) {
                    Column {
                        SettingsSwitchRow(
                            icon = Icons.Default.Notifications,
                            title = "Message Notifications",
                            checked = session.notificationsEnabled,
                            navyText = navyText,
                            onCheckedChange = onSetNotifications
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = dividerColor)
                        SettingsSwitchRow(
                            icon = Icons.Default.Group,
                            title = "Group Notifications",
                            checked = session.groupNotificationsEnabled,
                            navyText = navyText,
                            onCheckedChange = onSetGroupNotifications
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = dividerColor)
                        SettingsSwitchRow(
                            icon = Icons.Default.Call,
                            title = "Call Notifications",
                            checked = session.callNotificationsEnabled,
                            navyText = navyText,
                            onCheckedChange = onSetCallNotifications
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = dividerColor)
                        SettingsActionRow(
                            icon = Icons.AutoMirrored.Filled.VolumeUp,
                            title = "Sound & Vibration",
                            subtitle = null,
                            navyText = navyText,
                            subText = subText,
                            onClick = { showSoundVibrationDialog = true }
                        )
                    }
                }
            }

            // Appearance Section
            item {
                Text(
                    text = "Appearance",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = navyText,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    border = cardBorder,
                    elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 1.5.dp),
                    colors = CardDefaults.cardColors(containerColor = cardBg)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        val modeLabel = when (session.darkMode) {
                            "DARK" -> "Dark"
                            "SYSTEM" -> "Auto"
                            else -> "Light"
                        }
                        val modeIcon = when (session.darkMode) {
                            "DARK" -> Icons.Default.DarkMode
                            "SYSTEM" -> Icons.Default.BrightnessAuto
                            else -> Icons.Default.LightMode
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Palette,
                                    contentDescription = null,
                                    tint = VibeBlue,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = "Theme Mode",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = navyText
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = modeIcon,
                                    contentDescription = null,
                                    tint = VibeBlue,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = modeLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = subText
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                Triple("LIGHT", "Light", Icons.Default.LightMode),
                                Triple("DARK", "Dark", Icons.Default.DarkMode),
                                Triple("SYSTEM", "Auto", Icons.Default.BrightnessAuto)
                            ).forEach { (mode, label, icon) ->
                                val selected = session.darkMode == mode
                                Surface(
                                    onClick = { onSetDarkMode(mode) },
                                    shape = RoundedCornerShape(50),
                                    color = when {
                                        selected -> VibeBlue
                                        isDark -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                        else -> Color(0xFFEFF5FF)
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = if (selected) Color.White else VibeBlue,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (selected) Color.White else navyText
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Text(
                            text = "Accent Palette",
                            style = MaterialTheme.typography.labelMedium,
                            color = subText
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            ChatAccentTheme.entries.forEach { theme ->
                                val isSelected = session.accentThemeId == theme.id
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onSetAccentTheme(theme.id) }
                                        .padding(4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(theme.primary)
                                            .border(
                                                width = if (isSelected) 3.dp else 0.dp,
                                                color = if (isSelected) navyText else Color.Transparent,
                                                shape = CircleShape
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isSelected) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = "Selected theme",
                                                tint = Color.White,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = theme.label.substringBefore(" "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = subText
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Starred Messages
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { showStarredDialog = true },
                    shape = RoundedCornerShape(20.dp),
                    border = cardBorder,
                    elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 1.5.dp),
                    colors = CardDefaults.cardColors(containerColor = cardBg)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = null,
                                tint = Color(0xFFF59E0B)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "Starred Messages",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = navyText
                                )
                                Text(
                                    text = "${starredMessages.size} bookmarked message(s)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = subText
                                )
                            }
                        }
                        Text(
                            text = "View All",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = VibeBlue
                        )
                    }
                }
            }

            // Cloud Gateway / Edge Function Access-Point
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    border = cardBorder,
                    elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 1.5.dp),
                    colors = CardDefaults.cardColors(containerColor = cardBg)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = null,
                                tint = VibeBlue
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Edge Function Access-Point",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = navyText
                                )
                                Text(
                                    text = "Secure Cloud Gateway active • Zero API keys stored in app",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = subText
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { showHardwareVaultDialog = true },
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(containerColor = VibeBlue),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("configure_vault_button")
                            ) {
                                Text("Configure Root", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }

                            OutlinedButton(
                                onClick = onSyncSupabase,
                                enabled = !isSyncingCloud,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, VibeBlue.copy(alpha = 0.5f)),
                                modifier = Modifier.weight(1f)
                            ) {
                                if (isSyncingCloud) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = VibeBlue
                                    )
                                } else {
                                    Text("Sync Cloud", color = VibeBlue, maxLines = 1)
                                }
                            }

                            IconButton(onClick = { showSqlSchemaDialog = true }) {
                                Icon(
                                    imageVector = Icons.Default.Code,
                                    contentDescription = "View SQL Schema",
                                    tint = VibeBlue
                                )
                            }
                        }
                    }
                }
            }

            // Sign Out Button
            item {
                OutlinedButton(
                    onClick = { showSignOutConfirmDialog = true },
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("sign_out_button"),
                    shape = RoundedCornerShape(50)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Logout,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Sign Out",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Delete Account Button
            item {
                Button(
                    onClick = {
                        deleteConfirmInput = ""
                        onClearDeleteAccountError()
                        showDeleteAccountDialog = true
                    },
                    enabled = !isDeletingAccount,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("delete_account_button"),
                    shape = RoundedCornerShape(50)
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete account"
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Delete account",
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // About VibeChat Branding Card
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_about_app_card"),
                    shape = RoundedCornerShape(20.dp),
                    border = cardBorder,
                    colors = CardDefaults.cardColors(
                        containerColor = if (isDark) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f) else Color(0xFFF0F6FF)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VibeChatAppIconImage(size = 56.dp)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text(
                                text = "VibeChat",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = navyText
                            )
                            Text(
                                text = "Connect • Chat • Be You",
                                style = MaterialTheme.typography.bodySmall,
                                color = VibeBlue,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Version ${BuildConfig.VERSION_NAME} • Secure Cloud Sync",
                                style = MaterialTheme.typography.labelSmall,
                                color = subText
                            )
                        }
                    }
                }
            }
        }
    }

    // Privacy Settings Dialog
    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text("Privacy Settings") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.DoneAll, contentDescription = null, tint = VibeBlue)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Read Receipts")
                        }
                        Switch(
                            checked = session.readReceiptsEnabled,
                            onCheckedChange = onSetReadReceipts,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = VibeBlue,
                                checkedBorderColor = Color.Transparent,
                                uncheckedThumbColor = Color.White,
                                uncheckedTrackColor = if (isDark) Color(0xFF2B4568) else Color(0xFFD5E0F0),
                                uncheckedBorderColor = Color.Transparent
                            )
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Visibility, contentDescription = null, tint = VibeBlue)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Show Online Status")
                        }
                        Switch(
                            checked = session.onlineStatusVisible,
                            onCheckedChange = onSetOnlineStatus,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = VibeBlue,
                                checkedBorderColor = Color.Transparent,
                                uncheckedThumbColor = Color.White,
                                uncheckedTrackColor = if (isDark) Color(0xFF2B4568) else Color(0xFFD5E0F0),
                                uncheckedBorderColor = Color.Transparent
                            )
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) { Text("Done") }
            }
        )
    }

    // Reply Suggestions Notice Dialog (must be confirmed before enabling)
    if (showReplySuggestionsNoticeDialog) {
        AlertDialog(
            onDismissRequest = { showReplySuggestionsNoticeDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = VibeBlue
                )
            },
            title = { Text("Turn on Reply Suggestions?") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Reply Suggestions uses Google's Gemini API through VibeChat's backend.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "When enabled, opening a chat or updating messages in that chat sends up to the last 8 non-blank messages (labeled only \"me\" or \"them\", without names, emails, or user IDs) to Google's Gemini API. Because the app currently skips only \"AUDIO\" rather than \"VOICE\", those 8 items may include text messages and non-blank captions, filenames, or placeholders from voice-note, photo, file, vibe-card, or deleted messages.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "On the free tier, Google may use this text to improve its products and human reviewers may read it. Do not turn this on if you share sensitive or private information.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "While this switch is off, VibeChat sends nothing to Gemini for reply suggestions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showReplySuggestionsNoticeDialog = false
                        onSetReplySuggestions(true)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VibeBlue),
                    modifier = Modifier.testTag("confirm_enable_reply_suggestions_button")
                ) {
                    Text("Turn On", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showReplySuggestionsNoticeDialog = false },
                    modifier = Modifier.testTag("cancel_enable_reply_suggestions_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // Delete Account Confirmation Dialog
    if (showDeleteAccountDialog) {
        val canConfirmDelete = !isDeletingAccount &&
            com.example.data.remote.SupabaseAccountDeletionService.isConfirmationValid(deleteConfirmInput)
        AlertDialog(
            onDismissRequest = {
                if (!isDeletingAccount) {
                    showDeleteAccountDialog = false
                    deleteConfirmInput = ""
                    onClearDeleteAccountError()
                }
            },
            icon = {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("Delete account?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "This is permanent and cannot be undone. Your VibeChat account and associated data will be permanently deleted, and you will be signed out of this device.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Type DELETE below to confirm.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = deleteConfirmInput,
                        onValueChange = {
                            deleteConfirmInput = it
                            if (deleteAccountError != null) onClearDeleteAccountError()
                        },
                        enabled = !isDeletingAccount,
                        singleLine = true,
                        label = { Text("Confirmation") },
                        placeholder = { Text("DELETE") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("delete_account_confirm_input")
                    )
                    if (!deleteAccountError.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = deleteAccountError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .testTag("delete_account_error_text")
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = onDeleteAccount,
                    enabled = canConfirmDelete,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_delete_account_button")
                ) {
                    if (isDeletingAccount) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onError
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Deleting…")
                    } else {
                        Text("Delete account")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDeleteAccountDialog = false
                        deleteConfirmInput = ""
                        onClearDeleteAccountError()
                    },
                    enabled = !isDeletingAccount,
                    modifier = Modifier.testTag("cancel_delete_account_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // Blocked Contacts Dialog
    if (showBlockedContactsDialog) {
        AlertDialog(
            onDismissRequest = { showBlockedContactsDialog = false },
            title = { Text("Blocked Contacts (${blockedContacts.size})") },
            text = {
                if (blockedContacts.isEmpty()) {
                    Text(
                        text = "You haven't blocked anyone yet. You can block a contact from inside their chat menu.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.heightIn(max = 220.dp)
                    ) {
                        items(blockedContacts, key = { it.id }) { contact ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                VibeAvatar(
                                    name = contact.displayName,
                                    avatarColorHex = contact.avatarColor,
                                    avatarUri = contact.avatarUri,
                                    size = 40.dp
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(contact.displayName, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "@${contact.username}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(onClick = { onToggleBlockContact(contact.id) }) {
                                    Text("Unblock", color = VibeBlue)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBlockedContactsDialog = false }) { Text("Close") }
            }
        )
    }

    // Two-Step Verification Dialog
    if (showTwoStepDialog) {
        AlertDialog(
            onDismissRequest = { showTwoStepDialog = false },
            title = { Text("Two-Step Verification (Coming soon)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Dedicated two-step verification (TOTP/PIN) is coming soon. Today, email verification codes protect sign-ins and email changes.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Linked email: ${session.email.ifBlank { "Not set" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = VibeBlue,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showTwoStepDialog = false
                        onOpenChangeEmail()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VibeBlue)
                ) {
                    Text("Change Email")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTwoStepDialog = false }) { Text("Close") }
            }
        )
    }

    // Active Sessions Dialog
    if (showActiveSessionsDialog) {
        AlertDialog(
            onDismissRequest = { showActiveSessionsDialog = false },
            title = { Text("Active Sessions") },
            text = {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "This Android Device (Active)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = session.email.ifBlank { session.username.ifBlank { "Signed-in account" } },
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "Session ID: ${session.userId.take(12)}…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Cloud Service Connected",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF16A34A),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showActiveSessionsDialog = false
                        showSignOutConfirmDialog = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Sign Out")
                }
            },
            dismissButton = {
                TextButton(onClick = { showActiveSessionsDialog = false }) { Text("Close") }
            }
        )
    }

    // Sound & Vibration Dialog
    if (showSoundVibrationDialog) {
        AlertDialog(
            onDismissRequest = { showSoundVibrationDialog = false },
            title = { Text("Sound & Vibration") },
            text = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Vibration, contentDescription = null, tint = VibeBlue)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Haptic Vibration")
                    }
                    Switch(
                        checked = session.vibrationEnabled,
                        onCheckedChange = onSetVibration,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = VibeBlue,
                            checkedBorderColor = Color.Transparent,
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = if (isDark) Color(0xFF2B4568) else Color(0xFFD5E0F0),
                            uncheckedBorderColor = Color.Transparent
                        )
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showSoundVibrationDialog = false }) { Text("Done") }
            }
        )
    }

    if (showSignOutConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirmDialog = false },
            icon = {
                Image(
                    painter = painterResource(id = R.drawable.ic_google_logo),
                    contentDescription = "Google Logo",
                    modifier = Modifier.size(36.dp)
                )
            },
            title = {
                Text(
                    text = "Sign out of your account?",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Are you sure you want to sign out from VibeChat?",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF4285F4)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = session.displayName.firstOrNull()?.uppercase() ?: "G",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = session.displayName.ifBlank { "Google User" },
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    text = session.email,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSignOutConfirmDialog = false
                        onSignOut()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Sign Out")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showHardwareVaultDialog) {
        var accessPointUrl by remember { mutableStateOf(vaultConfig.accessPointUrl) }

        AlertDialog(
            onDismissRequest = { showHardwareVaultDialog = false },
            title = { Text("Edge Function Access-Point") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "All database queries, authentication requests, and real-time operations route directly through your Edge Function access point. Zero API keys are stored in this app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = accessPointUrl,
                        onValueChange = { accessPointUrl = it },
                        label = { Text("Edge Function Root URL") },
                        placeholder = { Text("https://<cloud-gateway-url>/functions/v1/Access-point") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveVaultConfig(accessPointUrl, "", "")
                        showHardwareVaultDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VibeBlue)
                ) {
                    Text("Save Root")
                }
            },
            dismissButton = {
                Row {
                    if (vaultConfig.supabaseUrl.isNotBlank() || vaultConfig.backendProxyUrl.isNotBlank()) {
                        TextButton(
                            onClick = {
                                onClearVaultConfig()
                                showHardwareVaultDialog = false
                            }
                        ) {
                            Text("Clear", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = { showHardwareVaultDialog = false }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }

    if (showEditProfileDialog) {
        var name by remember { mutableStateOf(session.displayName) }
        var username by remember { mutableStateOf(session.username) }
        var bio by remember { mutableStateOf(session.bio) }
        var statusText by remember { mutableStateOf(session.statusText) }
        var colorHex by remember { mutableStateOf(session.avatarColor) }
        var currentAvatarUri by remember { mutableStateOf(session.avatarUri) }

        val editPhotoPickerLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia()
        ) { uri ->
            if (uri != null) {
                currentAvatarUri = uri.toString()
            }
        }

        AlertDialog(
            onDismissRequest = { showEditProfileDialog = false },
            title = { Text("Edit Profile") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .clickable {
                                editPhotoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                        contentAlignment = Alignment.BottomEnd
                    ) {
                        VibeAvatar(
                            name = name.ifBlank { "User" },
                            avatarColorHex = colorHex,
                            avatarUri = currentAvatarUri,
                            size = 72.dp
                        )
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(VibeBlue)
                                .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.CameraAlt,
                                contentDescription = "Pick photo",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                editPhotoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CameraAlt,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Change Photo", style = MaterialTheme.typography.labelMedium)
                        }

                        if (!currentAvatarUri.isNullOrBlank()) {
                            TextButton(
                                onClick = { currentAvatarUri = null },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Remove", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Display Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Username") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = statusText,
                        onValueChange = { statusText = it },
                        label = { Text("Short Status") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = bio,
                        onValueChange = { bio = it },
                        label = { Text("Bio") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.align(Alignment.Start)
                    ) {
                        AvatarColors.take(6).forEach { hex ->
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(parseHexColor(hex))
                                    .border(
                                        width = if (colorHex == hex) 2.dp else 0.dp,
                                        color = if (colorHex == hex) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                        shape = CircleShape
                                    )
                                    .clickable { colorHex = hex }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateProfile(name, username, bio, statusText, colorHex, currentAvatarUri)
                        showEditProfileDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VibeBlue)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditProfileDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showStarredDialog) {
        AlertDialog(
            onDismissRequest = { showStarredDialog = false },
            title = { Text("Starred Messages (${starredMessages.size})") },
            text = {
                if (starredMessages.isEmpty()) {
                    Text("Long-press any message in a conversation and tap 'Star Message' to bookmark it here.")
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.heightIn(max = 260.dp)
                    ) {
                        items(starredMessages, key = { it.id }) { msg ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = msg.senderName,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = VibeBlue,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = DateUtils.formatRelativeTime(msg.createdAtMillis),
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(msg.content, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showStarredDialog = false }) { Text("Close") }
            }
        )
    }

    if (showSqlSchemaDialog) {
        val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
        var copiedToClipboard by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showSqlSchemaDialog = false },
            title = { Text("Cloud Database SQL Schema") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = "Run this script in your Supabase SQL Editor. It automatically syncs all Supabase Authentication users into public profiles and enables username search:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = SupabaseClientManager.SUPABASE_SQL_SCHEMA.trim(),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(SupabaseClientManager.SUPABASE_SQL_SCHEMA.trim()))
                            copiedToClipboard = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = VibeBlue)
                    ) {
                        Text(if (copiedToClipboard) "Copied!" else "Copy SQL")
                    }
                    TextButton(onClick = { showSqlSchemaDialog = false }) { Text("Done") }
                }
            }
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    navyText: Color,
    subText: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = VibeBlue,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = navyText
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = subText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = navyText.copy(alpha = 0.6f)
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    navyText: Color,
    subtitle: String? = null,
    subText: Color = navyText.copy(alpha = 0.65f),
    modifier: Modifier = Modifier,
    switchModifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit
) {
    val isDarkSwitch = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = VibeBlue,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = navyText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = subText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = switchModifier,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = VibeBlue,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = if (isDarkSwitch) Color(0xFF2B4568) else Color(0xFFD5E0F0),
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}
