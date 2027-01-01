package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.VibeBlue
import com.example.ui.theme.VibeNavy
import com.example.util.DateUtils
import com.example.util.VoiceRecorderHelper

/**
 * Shared global voice-note recording panel rendered directly below the message composer
 * across all accounts, one-to-one chats, and group conversations.
 *
 * Layout order (left to right):
 *   Cancel (X) -> Live microphone waveform -> MM:SS timer -> Lock (hands-free)
 * Directly beneath:
 *   Pulsing blue dot + "Recording..." (or "Recording locked" + Stop pill when locked)
 */
@Composable
fun VoiceRecordingPanel(
    durationSec: Int,
    waveformBars: List<Float>,
    isLocked: Boolean,
    onCancel: () -> Unit,
    onToggleLock: () -> Unit,
    onStopAndPreview: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = isSystemInDarkTheme() && MaterialTheme.colorScheme.surface.let {
        (0.299f * it.red + 0.587f * it.green + 0.114f * it.blue) < 0.5f
    }
    val panelBackground = if (isDark) MaterialTheme.colorScheme.surface else Color.White
    val panelBorder = if (isDark) {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    } else {
        Color(0xFFCFE2FF)
    }
    val buttonSurface = if (isDark) MaterialTheme.colorScheme.surfaceVariant else Color.White
    val buttonBorder = if (isDark) {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
    } else {
        Color(0xFFDCEAFF)
    }
    val iconTint = if (isDark) MaterialTheme.colorScheme.onSurface else Color(0xFF0A2A66)
    val timerColor = if (isDark) MaterialTheme.colorScheme.onSurface else VibeNavy

    val infiniteTransition = rememberInfiniteTransition(label = "voice_rec_indicator")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "rec_dot_alpha"
    )

    val displayBars = remember(waveformBars) {
        if (waveformBars.isEmpty()) {
            List(VoiceRecorderHelper.LIVE_BAR_COUNT) { VoiceRecorderHelper.CALM_AMPLITUDE }
        } else {
            waveformBars.takeLast(VoiceRecorderHelper.LIVE_BAR_COUNT)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("voice_recording_panel"),
            shape = RoundedCornerShape(32.dp),
            color = panelBackground,
            border = BorderStroke(1.2.dp, panelBorder),
            shadowElevation = 5.dp,
            tonalElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 1. Cancel button (circular white with dark-blue X)
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("cancel_voice_note_button")
                ) {
                    Surface(
                        modifier = Modifier.size(40.dp),
                        shape = CircleShape,
                        color = buttonSurface,
                        border = BorderStroke(1.dp, buttonBorder),
                        shadowElevation = 2.dp
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cancel recording",
                                tint = iconTint,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                // 2. Live audio waveform driven directly by microphone maxAmplitude samples
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .testTag("live_voice_waveform"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.5.dp)
                ) {
                    val lastIdx = (displayBars.size - 1).coerceAtLeast(1)
                    displayBars.forEachIndexed { index, rawLevel ->
                        // Gentle symmetric envelope so the wave tapers naturally like the reference
                        // while still staying completely driven by real microphone amplitude.
                        val centerDist = kotlin.math.abs((index - lastIdx / 2f) / (lastIdx / 2f))
                        val envelope = 1f - (centerDist * 0.32f)
                        val clampedLevel = rawLevel.coerceIn(VoiceRecorderHelper.CALM_AMPLITUDE, 1f)
                        val targetHeightDp = (4f + (clampedLevel * envelope * 28f)).dp
                        val animatedHeight by animateDpAsState(
                            targetValue = targetHeightDp,
                            animationSpec = tween(durationMillis = 65, easing = LinearEasing),
                            label = "live_bar_$index"
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(animatedHeight)
                                    .clip(RoundedCornerShape(50))
                                    .background(VibeBlue)
                            )
                        }
                    }
                }

                // 3. Recording timer in MM:SS format
                Text(
                    text = DateUtils.formatRecordingTimer(durationSec),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum"
                    ),
                    color = timerColor,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .padding(horizontal = 2.dp)
                        .testTag("voice_recording_timer")
                )

                // 4. Lock button (hands-free recording)
                IconButton(
                    onClick = onToggleLock,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("lock_voice_note_button")
                ) {
                    Surface(
                        modifier = Modifier.size(40.dp),
                        shape = CircleShape,
                        color = if (isLocked) VibeBlue else buttonSurface,
                        border = BorderStroke(
                            1.dp,
                            if (isLocked) VibeBlue else buttonBorder
                        ),
                        shadowElevation = 2.dp
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isLocked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                                contentDescription = if (isLocked) "Hands-free recording locked" else "Lock hands-free recording",
                                tint = if (isLocked) Color.White else iconTint,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Recording status directly underneath the panel, horizontally centered
        Row(
            modifier = Modifier.testTag("voice_recording_status"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(VibeBlue.copy(alpha = pulseAlpha))
            )
            Text(
                text = if (isLocked) "Recording locked" else "Recording...",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = timerColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (isLocked) {
                Surface(
                    onClick = onStopAndPreview,
                    shape = RoundedCornerShape(50),
                    color = VibeBlue,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("stop_voice_note_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = "Stop recording and preview",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Stop",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

/**
 * Post-recording preview panel rendered below the composer after recording stops.
 * Allows playing/pausing the real recorded audio file, seeking on the waveform, deleting, or sending.
 */
@Composable
fun VoiceNotePreviewPanel(
    filePath: String,
    durationSec: Int,
    waveformCsv: String,
    voiceRecorderHelper: VoiceRecorderHelper,
    onDelete: () -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeUri by voiceRecorderHelper.activePlaybackUri.collectAsState()
    val helperIsPlaying by voiceRecorderHelper.isPlaying.collectAsState()
    val helperProgress by voiceRecorderHelper.playbackProgress.collectAsState()
    val helperCurrentSec by voiceRecorderHelper.playbackCurrentSec.collectAsState()
    val helperDurationSec by voiceRecorderHelper.playbackDurationSec.collectAsState()
    var localError by remember(filePath) { mutableStateOf<String?>(null) }

    val isThisActive = activeUri == filePath
    val isPlaying = isThisActive && helperIsPlaying
    val progress = if (isThisActive) helperProgress else 0f
    val totalSec = if (isThisActive && helperDurationSec > 0) helperDurationSec else durationSec.coerceAtLeast(1)
    val displaySec = if (isThisActive && helperCurrentSec > 0) helperCurrentSec else totalSec

    val isDark = MaterialTheme.colorScheme.surface.let {
        (0.299f * it.red + 0.587f * it.green + 0.114f * it.blue) < 0.5f
    }
    val panelBackground = if (isDark) MaterialTheme.colorScheme.surface else Color.White
    val panelBorder = if (isDark) {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    } else {
        Color(0xFFCFE2FF)
    }
    val timerColor = if (isDark) MaterialTheme.colorScheme.onSurface else VibeNavy

    val bars = remember(waveformCsv) {
        val parsed = VoiceRecorderHelper.parseWaveformCsv(waveformCsv)
        if (parsed.isEmpty()) List(18) { 0.25f } else parsed.take(22)
    }

    DisposableEffect(filePath) {
        onDispose {
            if (voiceRecorderHelper.activePlaybackUri.value == filePath) {
                voiceRecorderHelper.stopPlayback()
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("voice_preview_panel"),
            shape = RoundedCornerShape(32.dp),
            color = panelBackground,
            border = BorderStroke(1.2.dp, panelBorder),
            shadowElevation = 5.dp,
            tonalElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Delete recorded audio
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("delete_voice_preview_button")
                ) {
                    Surface(
                        modifier = Modifier.size(38.dp),
                        shape = CircleShape,
                        color = if (isDark) MaterialTheme.colorScheme.surfaceVariant else Color.White,
                        border = BorderStroke(1.dp, Color(0xFFDCEAFF))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Delete voice note",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                // Play / pause preview
                IconButton(
                    onClick = {
                        if (isPlaying) {
                            voiceRecorderHelper.pausePlayback()
                        } else {
                            localError = null
                            voiceRecorderHelper.playAudioFile(
                                pathOrUrl = filePath,
                                onCompletion = { localError = null },
                                onError = { msg -> localError = msg }
                            )
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("play_pause_voice_preview_button")
                ) {
                    Surface(
                        modifier = Modifier.size(38.dp),
                        shape = CircleShape,
                        color = VibeBlue
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "Pause preview" else "Play preview",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                // Recorded waveform with tap-to-seek progress
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    bars.forEachIndexed { index, amp ->
                        val fraction = (index + 1).toFloat() / bars.size.toFloat()
                        val active = fraction <= progress
                        val barHeight = (4f + (amp.coerceIn(0.12f, 1f) * 24f)).dp
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clickable {
                                    if (isThisActive) {
                                        voiceRecorderHelper.seekTo(fraction, filePath)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(barHeight)
                                    .clip(RoundedCornerShape(50))
                                    .background(if (active) VibeBlue else VibeBlue.copy(alpha = 0.28f))
                            )
                        }
                    }
                }

                Text(
                    text = DateUtils.formatRecordingTimer(displaySec),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum"
                    ),
                    color = timerColor,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )

                // Send recorded audio file
                IconButton(
                    onClick = onSend,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("send_voice_note_button")
                ) {
                    Surface(
                        modifier = Modifier.size(40.dp),
                        shape = CircleShape,
                        color = VibeBlue
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send voice note",
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }
        }

        if (!localError.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = localError.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        } else {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Preview voice note",
                style = MaterialTheme.typography.labelMedium,
                color = timerColor.copy(alpha = 0.72f)
            )
        }
    }
}
