package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.local.StatusStoryEntity
import com.example.data.repository.UserSessionPrefs
import com.example.ui.components.StoryRingAvatar
import com.example.ui.components.VibeAvatar
import com.example.ui.components.VibeMainScreenBackdrop
import com.example.ui.components.parseHexColor
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.theme.StatusBackgroundColors
import com.example.ui.theme.VibeBlue
import com.example.ui.viewmodel.GroupedStatusUser
import com.example.util.DateUtils
import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.remote.StatusViewDto
import com.example.data.remote.SupabaseStatusService
import kotlinx.coroutines.delay

@Composable
fun StatusTabScreen(
    groupedStatuses: List<GroupedStatusUser>,
    session: UserSessionPrefs,
    onCreateStatusClick: () -> Unit,
    onOpenUserStories: (GroupedStatusUser) -> Unit,
    isLoading: Boolean = false,
    errorMessage: String? = null,
    onRetry: () -> Unit = {}
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val myGroup = groupedStatuses.find {
        it.userId == session.userId ||
            it.userId == "user_me" ||
            it.userName == "My Status" ||
            (session.email.isNotBlank() && it.userId.equals(session.email, ignoreCase = true))
    }
    val otherGroups = groupedStatuses.filter { it != myGroup }
    val recentUpdates = otherGroups.filter { it.hasUnviewed }
    val viewedUpdates = otherGroups.filter { !it.hasUnviewed }
    var showAllContactStatuses by rememberSaveable { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        VibeMainScreenBackdrop(isDark = isDark)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top Header matching reference: Status + royal blue '+' icon
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Status",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    IconButton(
                        onClick = onCreateStatusClick,
                        modifier = Modifier.testTag("status_top_add_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add Status",
                            tint = VibeBlue,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }

            if (isLoading) {
                item {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(50))
                            .testTag("status_loading_indicator"),
                        color = VibeBlue,
                        trackColor = VibeBlue.copy(alpha = 0.2f)
                    )
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("status_error_banner"),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onRetry) {
                                Text(
                                    text = "Retry",
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // My Status Card matching reference: Circular avatar + My Status / Just now + blue pill "Add Status" button
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .clickable {
                            if (myGroup != null && myGroup.stories.isNotEmpty()) {
                                onOpenUserStories(myGroup)
                            } else {
                                onCreateStatusClick()
                            }
                        }
                        .testTag("my_status_card"),
                    shape = RoundedCornerShape(22.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 1.5.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box {
                            if (myGroup != null) {
                                StoryRingAvatar(
                                    name = session.displayName.ifBlank { "You" },
                                    avatarColorHex = session.avatarColor,
                                    avatarUri = session.avatarUri,
                                    segmentCount = myGroup.stories.size,
                                    hasUnviewed = true,
                                    size = 58.dp,
                                    showOnlineBadge = true,
                                    onClick = { onOpenUserStories(myGroup) }
                                )
                            } else {
                                VibeAvatar(
                                    name = session.displayName.ifBlank { "You" },
                                    avatarColorHex = session.avatarColor,
                                    avatarUri = session.avatarUri,
                                    size = 56.dp
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF22C55E))
                                        .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = "Add status",
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "My Status",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                            Text(
                                text = if (myGroup != null) {
                                    DateUtils.formatRelativeTime(myGroup.stories.last().createdAtMillis)
                                } else {
                                    "Tap to share a vibe"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        Button(
                            onClick = onCreateStatusClick,
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = VibeBlue,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.testTag("add_status_button")
                        ) {
                            Text(
                                text = "Add Status",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            // Recent Updates Section (Circular avatars row matching reference)
            item {
                Text(
                    text = "Recent Updates",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (recentUpdates.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.Visibility,
                                contentDescription = null,
                                tint = VibeBlue.copy(alpha = 0.7f),
                                modifier = Modifier.size(30.dp)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "No recent updates yet",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Status updates from your contacts will appear here as circular stories.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(vertical = 2.dp)
                    ) {
                        items(recentUpdates, key = { "recent_${it.userId}" }) { group ->
                            StatusCircleItem(
                                group = group,
                                hasUnviewed = true,
                                onClick = { onOpenUserStories(group) }
                            )
                        }
                    }
                }
            }

            // Viewed Updates Section
            if (viewedUpdates.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Viewed Updates",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        TextButton(onClick = { onOpenUserStories(viewedUpdates.first()) }) {
                            Text("See All", color = VibeBlue, fontWeight = FontWeight.SemiBold)
                            Spacer(modifier = Modifier.width(2.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = null,
                                tint = VibeBlue,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(vertical = 2.dp)
                    ) {
                        items(viewedUpdates, key = { "viewed_${it.userId}" }) { group ->
                            StatusCircleItem(
                                group = group,
                                hasUnviewed = false,
                                onClick = { onOpenUserStories(group) }
                            )
                        }
                    }
                }
            }

            // Contact Status List Section
            if (otherGroups.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Contact Status",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (otherGroups.size > 3) {
                            TextButton(onClick = { showAllContactStatuses = !showAllContactStatuses }) {
                                Text(
                                    text = if (showAllContactStatuses) "Show Less" else "See All",
                                    color = VibeBlue,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    tint = VibeBlue,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                val displayedContactStatuses = if (showAllContactStatuses) otherGroups else otherGroups.take(4)
                items(displayedContactStatuses, key = { "contact_status_${it.userId}" }) { group ->
                    StatusUserRow(group = group, onClick = { onOpenUserStories(group) })
                }
            }
        }
    }
}

@Composable
private fun StatusCircleItem(
    group: GroupedStatusUser,
    hasUnviewed: Boolean,
    onClick: () -> Unit
) {
    val latest = group.stories.last()
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(72.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp)
            .testTag("status_circle_${group.userId}")
    ) {
        StoryRingAvatar(
            name = group.userName,
            avatarColorHex = group.userAvatarColor,
            avatarUri = group.userAvatarUri,
            segmentCount = group.stories.size,
            hasUnviewed = hasUnviewed,
            size = 64.dp,
            showOnlineBadge = true,
            onClick = onClick
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = group.userName.substringBefore(" "),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = DateUtils.formatRelativeTime(latest.createdAtMillis),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun StatusUserRow(
    group: GroupedStatusUser,
    onClick: () -> Unit
) {
    val latest = group.stories.last()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("status_user_${group.userId}"),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            VibeAvatar(
                name = group.userName,
                avatarColorHex = group.userAvatarColor,
                avatarUri = group.userAvatarUri,
                size = 48.dp,
                isOnline = true,
                showOnlineIndicator = true
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.userName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = latest.content.replace("\n", " ").ifBlank { "Online" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "View status",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun CreateStatusScreen(
    onBack: () -> Unit,
    onPostStatus: (String, String, String?, String, String) -> Unit,
    isPosting: Boolean = false,
    errorMessage: String? = null
) {
    BackHandler(enabled = !isPosting, onBack = onBack)
    val context = LocalContext.current

    var statusText by rememberSaveable { mutableStateOf("") }
    var caption by rememberSaveable { mutableStateOf("") }
    var mediaUri by rememberSaveable { mutableStateOf<String?>(null) }
    var colorIndex by rememberSaveable { mutableIntStateOf(1) }
    var fontIndex by rememberSaveable { mutableIntStateOf(0) }

    val fontStyles = listOf("DISPLAY", "MODERN", "MONO")
    val currentBgHex = StatusBackgroundColors[colorIndex % StatusBackgroundColors.size]
    val currentFontStyle = fontStyles[fontIndex % fontStyles.size]

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            mediaUri = uri.toString()
        }
    }

    val bgColor = parseHexColor(currentBgHex)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(bgColor, bgColor.copy(alpha = 0.8f), Color(0xFF090D16))
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Top Controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(
                    enabled = !isPosting,
                    onClick = {
                        photoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                        )
                    }
                ) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = "Pick photo or video", tint = Color.White)
                }
                IconButton(enabled = !isPosting, onClick = { fontIndex = (fontIndex + 1) % fontStyles.size }) {
                    Icon(Icons.Default.TextFields, contentDescription = "Cycle font", tint = Color.White)
                }
                IconButton(enabled = !isPosting, onClick = { colorIndex = (colorIndex + 1) % StatusBackgroundColors.size }) {
                    Icon(Icons.Default.ColorLens, contentDescription = "Cycle background color", tint = Color.White)
                }
            }
        }

        val selectedMime = remember(mediaUri) {
            mediaUri?.let {
                try {
                    context.contentResolver.getType(Uri.parse(it))
                } catch (_: Exception) {
                    null
                }
            }
        }
        val isSelectedVideo = remember(mediaUri, selectedMime) {
            SupabaseStatusService.isVideoUriOrPath(mediaUri, selectedMime)
        }

        // Center Status Composer (never overlaps top bar or bottom composer on small phones / keyboard)
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val previewHeight = (maxHeight * 0.56f).coerceIn(130.dp, 260.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (!mediaUri.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(previewHeight)
                            .clip(RoundedCornerShape(22.dp))
                            .background(Color.Black.copy(alpha = 0.45f))
                    ) {
                    if (isSelectedVideo) {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.Videocam,
                                contentDescription = "Selected status video",
                                tint = Color.White,
                                modifier = Modifier.size(56.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Video selected (max 40 MB)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.9f),
                                fontWeight = FontWeight.Medium
                            )
                        }
                    } else {
                        AsyncImage(
                            model = mediaUri,
                            contentDescription = "Selected status photo",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                    if (!isPosting) {
                        IconButton(
                            onClick = { mediaUri = null },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                        ) {
                            Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.6f)) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove selected media",
                                    tint = Color.White,
                                    modifier = Modifier.padding(6.dp).size(18.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            OutlinedTextField(
                value = statusText,
                onValueChange = { statusText = it },
                placeholder = {
                    Text(
                        text = "Type your status vibe…",
                        color = Color.White.copy(alpha = 0.55f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                textStyle = MaterialTheme.typography.headlineMedium.copy(
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    fontFamily = when (currentFontStyle) {
                        "DISPLAY" -> OutfitFontFamily
                        "MONO" -> FontFamily.Monospace
                        else -> PlusJakartaFontFamily
                    },
                    fontWeight = FontWeight.Bold
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("status_text_input")
            )
            }
        }

        // Bottom Caption & Post Bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_status_error")
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = caption,
                    onValueChange = { caption = it },
                    enabled = !isPosting,
                    placeholder = { Text("Add a caption…", color = Color.White.copy(alpha = 0.7f)) },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = Color.Black.copy(alpha = 0.3f),
                        unfocusedContainerColor = Color.Black.copy(alpha = 0.25f),
                        focusedBorderColor = Color.White.copy(alpha = 0.5f),
                        unfocusedBorderColor = Color.White.copy(alpha = 0.2f)
                    ),
                    modifier = Modifier.weight(1f)
                )

                FloatingActionButton(
                    onClick = {
                        if (!isPosting) {
                            onPostStatus(
                                statusText,
                                caption,
                                mediaUri,
                                currentBgHex,
                                currentFontStyle
                            )
                        }
                    },
                    containerColor = VibeBlue,
                    contentColor = Color.White,
                    shape = CircleShape,
                    modifier = Modifier.testTag("publish_status_button")
                ) {
                    if (isPosting) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp)
                        )
                    } else {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Post status")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatusStoryViewerScreen(
    group: GroupedStatusUser,
    currentUserId: String,
    onClose: () -> Unit,
    onStoryViewed: (String) -> Unit,
    onReactOrReply: (StatusStoryEntity, String) -> Unit,
    onDeleteStory: (String) -> Unit,
    viewersByStoryId: Map<String, List<StatusViewDto>> = emptyMap(),
    isViewersLoading: Boolean = false,
    viewersError: String? = null,
    onLoadViewers: (String) -> Unit = {}
) {
    BackHandler(onBack = onClose)

    val stories = group.stories
    if (stories.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    var currentIndex by remember { mutableIntStateOf(0) }
    val safeIndex = currentIndex.coerceIn(0, stories.lastIndex)
    val currentStory = stories[safeIndex]
    val viewers = viewersByStoryId[currentStory.id].orEmpty()
    val isOwner = currentStory.userId == currentUserId || currentStory.userId == "user_me"
    val isVideo = remember(currentStory.mediaUri) {
        SupabaseStatusService.isVideoUriOrPath(currentStory.mediaUri)
    }

    var replyInput by remember { mutableStateOf("") }
    var progress by remember { mutableFloatStateOf(0f) }
    var showViewersSheet by remember { mutableStateOf(false) }

    var resolvedMediaUrl by remember(currentStory.id) { mutableStateOf<String?>(null) }
    var isMediaLoading by remember(currentStory.id) { mutableStateOf(false) }
    var mediaError by remember(currentStory.id) { mutableStateOf<String?>(null) }
    var storyDurationMs by remember(currentStory.id) { mutableStateOf(if (isVideo) 15_000L else 5_000L) }

    LaunchedEffect(currentStory.id, currentStory.mediaUri) {
        val raw = currentStory.mediaUri
        if (raw.isNullOrBlank()) {
            resolvedMediaUrl = null
            isMediaLoading = false
            mediaError = null
        } else if (SupabaseStatusService.isStoragePath(raw)) {
            isMediaLoading = true
            mediaError = null
            val res = SupabaseStatusService.createSignedMediaUrl(raw)
            res.onSuccess { url ->
                resolvedMediaUrl = url
                mediaError = null
            }.onFailure { err ->
                resolvedMediaUrl = null
                mediaError = err.localizedMessage ?: "Unable to load status media"
            }
            isMediaLoading = false
        } else {
            resolvedMediaUrl = raw
            isMediaLoading = false
            mediaError = null
        }
    }

    LaunchedEffect(currentStory.id, isOwner) {
        if (isOwner) {
            onLoadViewers(currentStory.id)
        } else {
            onStoryViewed(currentStory.id)
        }
    }

    LaunchedEffect(currentStory.id, isMediaLoading, showViewersSheet, storyDurationMs) {
        if (isMediaLoading || showViewersSheet) return@LaunchedEffect
        progress = 0f
        val totalDurationMs = storyDurationMs.coerceAtLeast(3_000L)
        val tickMs = 50L
        var elapsed = 0L
        while (elapsed < totalDurationMs) {
            delay(tickMs)
            elapsed += tickMs
            progress = (elapsed.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
        }
        if (safeIndex < stories.lastIndex) {
            currentIndex = safeIndex + 1
        } else {
            onClose()
        }
    }

    val bgColor = parseHexColor(currentStory.backgroundColor)
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 50, easing = LinearEasing),
        label = "story_progress"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(bgColor, bgColor.copy(alpha = 0.85f), Color(0xFF070B12))
                )
            )
            .pointerInput(safeIndex, stories.size) {
                detectTapGestures { offset ->
                    val width = size.width
                    if (offset.x < width * 0.35f) {
                        if (safeIndex > 0) currentIndex = safeIndex - 1
                    } else {
                        if (safeIndex < stories.lastIndex) currentIndex = safeIndex + 1
                        else onClose()
                    }
                }
            }
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Segmented Progress Bars + Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    stories.forEachIndexed { idx, _ ->
                        val segProgress = when {
                            idx < safeIndex -> 1f
                            idx == safeIndex -> animatedProgress
                            else -> 0f
                        }
                        LinearProgressIndicator(
                            progress = { segProgress },
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(50)),
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.3f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        VibeAvatar(
                            name = currentStory.userName,
                            avatarColorHex = currentStory.userAvatarColor,
                            avatarUri = group.userAvatarUri,
                            size = 42.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentStory.userName,
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = DateUtils.formatRelativeTime(currentStory.createdAtMillis),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.75f),
                                maxLines = 1
                            )
                        }
                    }

                    Row {
                        if (currentStory.userId == currentUserId || currentStory.userId == "user_me") {
                            IconButton(
                                onClick = {
                                    onDeleteStory(currentStory.id)
                                    onClose()
                                }
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete status", tint = Color.White)
                            }
                        }
                        IconButton(onClick = onClose) {
                            Icon(Icons.Default.Close, contentDescription = "Close viewer", tint = Color.White)
                        }
                    }
                }
            }

            // Story Body Content
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val viewerMediaHeight = (maxHeight * 0.62f).coerceIn(150.dp, 360.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (!currentStory.mediaUri.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(viewerMediaHeight)
                                .clip(RoundedCornerShape(24.dp))
                                .background(Color.Black.copy(alpha = 0.35f)),
                            contentAlignment = Alignment.Center
                        ) {
                    when {
                        isMediaLoading -> {
                            CircularProgressIndicator(
                                color = Color.White,
                                modifier = Modifier.testTag("status_media_loading")
                            )
                        }
                        !mediaError.isNullOrBlank() -> {
                            Text(
                                text = mediaError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.9f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .padding(16.dp)
                                    .testTag("status_media_error")
                            )
                        }
                        resolvedMediaUrl != null && isVideo -> {
                            AndroidView(
                                factory = { ctx ->
                                    VideoView(ctx).apply {
                                        setOnPreparedListener { mp ->
                                            val dur = mp.duration.toLong()
                                            if (dur in 1_000L..60_000L) {
                                                storyDurationMs = dur
                                            }
                                            mp.isLooping = false
                                            start()
                                        }
                                        setOnErrorListener { _, _, _ ->
                                            mediaError = "Could not play this video status."
                                            true
                                        }
                                    }
                                },
                                update = { vv ->
                                    val target = resolvedMediaUrl
                                    if (target != null && vv.tag != target) {
                                        vv.tag = target
                                        vv.setVideoURI(Uri.parse(target))
                                    }
                                },
                                onRelease = { vv ->
                                    vv.stopPlayback()
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("status_video_view")
                            )
                        }
                        resolvedMediaUrl != null -> {
                            AsyncImage(
                                model = resolvedMediaUrl,
                                contentDescription = "Story image",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            Text(
                text = currentStory.content,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = 28.sp,
                    lineHeight = 36.sp,
                    fontFamily = when (currentStory.fontStyle) {
                        "DISPLAY" -> OutfitFontFamily
                        "MONO" -> FontFamily.Monospace
                        else -> PlusJakartaFontFamily
                    }
                ),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            if (currentStory.caption.isNotBlank()) {
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = 0.35f)
                ) {
                    Text(
                        text = currentStory.caption,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
            }
            }
        }

        // Bottom Views / Reactions & Reply Composer
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (isOwner || currentStory.reactionsList().isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = if (isOwner) {
                        Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .clickable {
                                showViewersSheet = true
                                onLoadViewers(currentStory.id)
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("status_viewers_button")
                    } else {
                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    }
                ) {
                    if (isOwner) {
                        Icon(
                            imageVector = Icons.Default.Visibility,
                            contentDescription = "Viewers",
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(16.dp)
                        )
                        val countLabel = if (isViewersLoading && viewers.isEmpty()) "…" else viewers.size.toString()
                        Text(
                            text = "$countLabel views",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.9f)
                        )
                    }
                    if (currentStory.reactionsList().isNotEmpty()) {
                        val prefix = if (isOwner) "• " else ""
                        Text(
                            text = "$prefix${currentStory.reactionsList().joinToString(" ")}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Quick Emoji Reaction Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                listOf("🔥", "❤️", "😂", "🙌", "🎉", "😍").forEach { emoji ->
                    Surface(
                        onClick = { onReactOrReply(currentStory, emoji) },
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = emoji,
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = replyInput,
                    onValueChange = { replyInput = it },
                    placeholder = { Text("Reply to ${currentStory.userName}…", color = Color.White.copy(alpha = 0.7f)) },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = Color.Black.copy(alpha = 0.35f),
                        unfocusedContainerColor = Color.Black.copy(alpha = 0.25f),
                        focusedBorderColor = Color.White.copy(alpha = 0.6f),
                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f)
                    ),
                    modifier = Modifier.weight(1f)
                )

                IconButton(
                    onClick = {
                        if (replyInput.isNotBlank()) {
                            onReactOrReply(currentStory, replyInput)
                            replyInput = ""
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(VibeBlue)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send status reply",
                        tint = Color.White
                    )
                }
            }
        }
        }

        if (showViewersSheet && isOwner) {
            ModalBottomSheet(
                onDismissRequest = { showViewersSheet = false }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .navigationBarsPadding()
                ) {
                    Text(
                        text = "Viewed by (${viewers.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    when {
                        isViewersLoading -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                        !viewersError.isNullOrBlank() -> {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = viewersError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    textAlign = TextAlign.Center
                                )
                                TextButton(onClick = { onLoadViewers(currentStory.id) }) {
                                    Text("Retry")
                                }
                            }
                        }
                        viewers.isEmpty() -> {
                            Text(
                                text = "No one has viewed this status yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 20.dp)
                            )
                        }
                        else -> {
                            viewers.forEach { viewer ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    VibeAvatar(
                                        name = viewer.viewerName,
                                        avatarColorHex = "#2563EB",
                                        avatarUri = null,
                                        size = 40.dp
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = viewer.viewerName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        if (viewer.viewerHandle.isNotBlank()) {
                                            Text(
                                                text = "@${viewer.viewerHandle.removePrefix("@")}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Text(
                                        text = DateUtils.formatRelativeTime(viewer.viewedAtMillis),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}
