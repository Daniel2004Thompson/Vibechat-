package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.remote.SupabaseClientManager
import com.example.data.remote.SupabaseVoiceNoteService
import com.example.ui.theme.VibeBlue
import com.example.ui.theme.VibeBlueLight
import com.example.ui.theme.VibeCyan
import com.example.util.DateUtils
import com.example.util.VoiceRecorderHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun parseHexColor(hex: String, fallback: Color = VibeBlue): Color {
    return try {
        val cleaned = hex.trim().removePrefix("#")
        val value = cleaned.toLong(16)
        if (cleaned.length == 6) {
            Color(0xFF000000 or value)
        } else if (cleaned.length == 8) {
            Color(value)
        } else {
            fallback
        }
    } catch (_: Exception) {
        fallback
    }
}

fun extractInitials(name: String): String {
    val cleaned = name.trim().removePrefix("@").trim()
    val firstChar = cleaned.firstOrNull { it.isLetterOrDigit() }
    return firstChar?.uppercaseChar()?.toString() ?: "V"
}

@Composable
fun VibeAvatar(
    name: String,
    avatarColorHex: String,
    modifier: Modifier = Modifier,
    avatarUri: String? = null,
    size: Dp = 50.dp,
    isOnline: Boolean = false,
    showOnlineIndicator: Boolean = false,
    isGroup: Boolean = false
) {
    val baseColor = parseHexColor(avatarColorHex)
    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            baseColor,
                            baseColor.copy(alpha = 0.72f)
                        )
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isGroup) {
                Icon(
                    imageVector = Icons.Default.Groups,
                    contentDescription = "$name group icon",
                    tint = Color.White,
                    modifier = Modifier.size(size * 0.52f)
                )
            } else {
                Text(
                    text = extractInitials(name),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = (size.value * 0.44f).sp
                )
            }

            val validAvatarUri = avatarUri?.trim()?.takeIf {
                it.isNotBlank() && !it.equals("null", ignoreCase = true)
            }
            if (validAvatarUri != null) {
                AsyncImage(
                    model = validAvatarUri,
                    contentDescription = "$name avatar",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
        }

        if (showOnlineIndicator) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(size * 0.28f)
                    .clip(CircleShape)
                    .background(if (isOnline) Color(0xFF22C55E) else Color(0xFF94A3B8))
                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
            )
        }
    }
}

@Composable
fun StoryRingAvatar(
    name: String,
    avatarColorHex: String,
    segmentCount: Int,
    hasUnviewed: Boolean,
    modifier: Modifier = Modifier,
    avatarUri: String? = null,
    size: Dp = 58.dp,
    showOnlineBadge: Boolean = false,
    onClick: () -> Unit = {}
) {
    val activeRingStart = Color(0xFF22C55E)
    val activeRingEnd = VibeBlue
    val viewedColor = Color(0xFF8FA3BD).copy(alpha = 0.78f)

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 2.8.dp.toPx()
            val count = segmentCount.coerceAtLeast(1)
            val gapDegrees = if (count == 1) 0f else 10f
            val sweepPerSegment = (360f - (gapDegrees * count)) / count

            for (i in 0 until count) {
                val startAngle = -90f + i * (sweepPerSegment + gapDegrees)
                drawArc(
                    brush = if (hasUnviewed) {
                        Brush.sweepGradient(listOf(activeRingStart, activeRingEnd, activeRingStart))
                    } else {
                        Brush.linearGradient(listOf(viewedColor, viewedColor))
                    },
                    startAngle = startAngle,
                    sweepAngle = sweepPerSegment,
                    useCenter = false,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )
            }
        }

        VibeAvatar(
            name = name,
            avatarColorHex = avatarColorHex,
            avatarUri = avatarUri,
            size = size - 9.dp
        )

        if (showOnlineBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(2.dp)
                    .size(size * 0.24f)
                    .clip(CircleShape)
                    .background(Color(0xFF22C55E))
                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
            )
        }
    }
}

@Composable
fun VoiceWaveformPlayer(
    mediaUri: String?,
    durationSec: Int,
    amplitudes: List<Float>,
    isOutgoing: Boolean,
    voiceRecorderHelper: VoiceRecorderHelper,
    modifier: Modifier = Modifier
) {
    val activeUri by voiceRecorderHelper.activePlaybackUri.collectAsState()
    val helperIsPlaying by voiceRecorderHelper.isPlaying.collectAsState()
    val helperProgress by voiceRecorderHelper.playbackProgress.collectAsState()
    val helperCurrentSec by voiceRecorderHelper.playbackCurrentSec.collectAsState()
    val helperDurationSec by voiceRecorderHelper.playbackDurationSec.collectAsState()
    val playbackSpeed by voiceRecorderHelper.playbackSpeed.collectAsState()

    var localError by remember(mediaUri) { mutableStateOf<String?>(null) }
    var resolvedUrl by remember(mediaUri) { mutableStateOf<String?>(null) }
    var isLoadingAudio by remember(mediaUri) { mutableStateOf(false) }
    val currentResolvedUrl by rememberUpdatedState(resolvedUrl)
    val scope = rememberCoroutineScope()

    val isThisActive = !mediaUri.isNullOrBlank() && (
        activeUri == mediaUri || (resolvedUrl != null && activeUri == resolvedUrl)
    )
    val isPlaying = isThisActive && helperIsPlaying
    val progress = if (isThisActive) helperProgress else 0f
    val totalSec = if (isThisActive && helperDurationSec > 0) helperDurationSec else durationSec.coerceAtLeast(1)

    DisposableEffect(mediaUri) {
        onDispose {
            val active = voiceRecorderHelper.activePlaybackUri.value
            val matched = !mediaUri.isNullOrBlank() && (
                active == mediaUri || (currentResolvedUrl != null && active == currentResolvedUrl)
            )
            if (matched) {
                voiceRecorderHelper.stopPlayback()
            }
        }
    }

    val activeBarColor = if (isOutgoing) VibeBlue else VibeBlue
    val inactiveBarColor = activeBarColor.copy(alpha = 0.28f)
    val speedLabel = when (playbackSpeed) {
        1.5f -> "1.5x"
        2.0f -> "2x"
        else -> "1x"
    }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier.padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    if (isLoadingAudio) return@IconButton
                    if (isPlaying) {
                        voiceRecorderHelper.pausePlayback()
                    } else if (SupabaseVoiceNoteService.isStoragePath(mediaUri)) {
                        localError = null
                        isLoadingAudio = true
                        val storagePath = mediaUri.orEmpty()
                        scope.launch {
                            val signedRes = SupabaseVoiceNoteService.createSignedPlaybackUrl(storagePath)
                            isLoadingAudio = false
                            signedRes.onSuccess { url ->
                                resolvedUrl = url
                                val started = voiceRecorderHelper.playAudioFile(
                                    pathOrUrl = url,
                                    onCompletion = { localError = null },
                                    onError = { msg -> localError = msg }
                                )
                                if (!started && localError == null) {
                                    localError = "Audio unavailable"
                                }
                            }.onFailure { err ->
                                localError = err.localizedMessage ?: "Failed to load voice note"
                            }
                        }
                    } else {
                        localError = null
                        val started = voiceRecorderHelper.playAudioFile(
                            pathOrUrl = mediaUri,
                            onCompletion = { localError = null },
                            onError = { msg -> localError = msg }
                        )
                        if (!started && localError == null) {
                            localError = "Audio unavailable"
                        }
                    }
                },
                modifier = Modifier
                    .size(48.dp)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(activeBarColor.copy(alpha = 0.14f))
            ) {
                if (isLoadingAudio) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = activeBarColor
                    )
                } else {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause voice note" else "Play voice note",
                        tint = activeBarColor
                    )
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            val bars = remember(amplitudes) {
                if (amplitudes.isEmpty()) {
                    listOf(0.3f, 0.6f, 0.85f, 0.45f, 0.9f, 0.5f, 0.7f, 0.4f, 0.8f, 0.6f, 0.35f, 0.75f, 0.55f, 0.4f, 0.65f, 0.5f)
                } else {
                    amplitudes
                }
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp),
                horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                bars.forEachIndexed { index, amp ->
                    val barFraction = (index + 1).toFloat() / bars.size.toFloat()
                    val isHighlighted = barFraction <= progress
                    val barHeight = (amp.coerceIn(0.18f, 1f) * 26f).dp
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clickable {
                                if (isThisActive) {
                                    voiceRecorderHelper.seekTo(barFraction, resolvedUrl ?: mediaUri)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(barHeight)
                                .clip(RoundedCornerShape(50))
                                .background(if (isHighlighted) activeBarColor else inactiveBarColor)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            val displaySec = if (isThisActive && helperCurrentSec > 0) helperCurrentSec else totalSec
            Text(
                text = DateUtils.formatDurationSeconds(displaySec),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.width(4.dp))

            Surface(
                onClick = { voiceRecorderHelper.cyclePlaybackSpeed() },
                shape = RoundedCornerShape(50),
                color = activeBarColor.copy(alpha = 0.14f),
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text(
                    text = speedLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = activeBarColor,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        localError?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 12.dp, bottom = 2.dp)
            )
        }
    }
}

@Composable
fun LiveRecordingWaveform(
    durationSec: Int,
    currentAmplitude: Float,
    isPaused: Boolean = false,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "rec_pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(550, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_dot"
    )

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(
                    if (isPaused) Color(0xFFF59E0B)
                    else Color(0xFFF43F5E).copy(alpha = pulseAlpha)
                )
        )
        Text(
            text = if (isPaused) "${DateUtils.formatDurationSeconds(durationSec)} Paused" else DateUtils.formatDurationSeconds(durationSec),
            style = MaterialTheme.typography.titleSmall,
            color = if (isPaused) Color(0xFFD97706) else Color(0xFFF43F5E),
            fontWeight = FontWeight.Bold
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .height(24.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (i in 0 until 14) {
                val factor = if (isPaused) {
                    0.22f
                } else {
                    ((kotlin.math.sin((i + durationSec) * 0.9) * 0.35 + 0.65) * currentAmplitude)
                        .toFloat()
                        .coerceIn(0.2f, 1f)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height((factor * 22f).dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (isPaused) VibeBlue.copy(alpha = 0.4f) else VibeBlue)
                )
            }
        }
    }
}

@Composable
fun SupabaseConnectionBadge(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isConnected = SupabaseClientManager.isConfigured
    val dotColor = if (isConnected) Color(0xFF22C55E) else VibeCyan
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = Color(0xFFEAF3FF),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFD0E3FF))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = "Cloud Service Connected",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF0B1F44),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}
