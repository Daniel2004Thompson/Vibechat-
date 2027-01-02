package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.ui.components.VibeAvatar
import com.example.ui.theme.VibeBlue
import com.example.util.CallParticipantSnapshot
import com.example.util.DateUtils
import com.example.util.LiveKitCallManager
import io.livekit.android.renderer.TextureViewRenderer
import livekit.org.webrtc.RendererCommon

enum class CallPhase {
    IDLE,
    OUTGOING_RINGING,
    INCOMING_RINGING,
    CONNECTING,
    CONNECTED,
    ENDED
}

data class ActiveCallUiState(
    val phase: CallPhase = CallPhase.IDLE,
    val callId: String = "",
    val roomId: String = "",
    val peerUserId: String = "",
    val peerName: String = "",
    val peerAvatarColor: String = "#0066E6",
    val peerAvatarUri: String? = null,
    val isVideo: Boolean = false,
    val isMicMuted: Boolean = false,
    val isCameraOff: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isPeerMuted: Boolean = false,
    val isPeerCameraOff: Boolean = false,
    val durationSec: Int = 0,
    val statusNote: String? = null,
    val isGroupCall: Boolean = false,
    val isStarter: Boolean = false,
    val groupName: String = "",
    val participantNames: Map<String, String> = emptyMap()
)

/**
 * Full-screen Voice & Video Call overlay backed by LiveKitCallManager.
 */
@Composable
fun CallScreen(
    state: ActiveCallUiState,
    liveKitCallManager: LiveKitCallManager,
    onAcceptCall: () -> Unit,
    onDeclineCall: () -> Unit,
    onEndCall: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit
) {
    BackHandler {
        // Keep accidental back presses from silently dropping an active call; decline/end instead.
        if (state.phase == CallPhase.INCOMING_RINGING) {
            onDeclineCall()
        } else {
            onEndCall()
        }
    }

    val hasRemoteVideo by liveKitCallManager.hasRemoteVideo.collectAsState()
    val isFrontCamera by liveKitCallManager.isFrontCamera.collectAsState()
    val participants by liveKitCallManager.participants.collectAsState()
    val isInspection = LocalInspectionMode.current

    if (state.isGroupCall) {
        GroupCallScreenContent(
            state = state,
            participants = participants,
            isFrontCamera = isFrontCamera,
            isInspection = isInspection,
            liveKitCallManager = liveKitCallManager,
            onAcceptCall = onAcceptCall,
            onDeclineCall = onDeclineCall,
            onEndCall = onEndCall,
            onToggleMute = onToggleMute,
            onToggleSpeaker = onToggleSpeaker,
            onToggleCamera = onToggleCamera,
            onSwitchCamera = onSwitchCamera
        )
        return
    }

    val showRemoteVideo = state.isVideo && state.phase == CallPhase.CONNECTED && hasRemoteVideo && !state.isPeerCameraOff
    val showLocalVideo = state.isVideo &&
        (state.phase == CallPhase.OUTGOING_RINGING || state.phase == CallPhase.CONNECTING || state.phase == CallPhase.CONNECTED) &&
        !state.isCameraOff

    var isLocalFullScreen by remember(state.callId) { mutableStateOf(false) }
    LaunchedEffect(showLocalVideo) {
        if (!showLocalVideo) {
            isLocalFullScreen = false
        }
    }

    val showingLocalFull = showLocalVideo && isLocalFullScreen
    val showingRemoteFull = showRemoteVideo && !showingLocalFull
    val showFullScreenVideo = showingLocalFull || showingRemoteFull
    val showLocalPip = showLocalVideo && !showingLocalFull
    val showRemotePip = showRemoteVideo && showingLocalFull

    val pulseTransition = rememberInfiniteTransition(label = "call_pulse")
    val ringScale1 by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.32f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Restart),
        label = "ring1"
    )
    val ringAlpha1 by pulseTransition.animateFloat(
        initialValue = 0.42f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Restart),
        label = "alpha1"
    )

    val statusText = when (state.phase) {
        CallPhase.OUTGOING_RINGING -> if (state.isVideo) "Video calling…" else "Calling…"
        CallPhase.INCOMING_RINGING -> if (state.isVideo) "Incoming video call" else "Incoming voice call"
        CallPhase.CONNECTING -> "Connecting…"
        CallPhase.CONNECTED -> DateUtils.formatDurationSeconds(state.durationSec)
        CallPhase.ENDED -> state.statusNote ?: "Call ended"
        CallPhase.IDLE -> ""
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF071A38), Color(0xFF0A2A66), Color(0xFF0052CC))
                )
            )
            .testTag("active_call_screen")
    ) {
        val screenW = maxWidth
        val screenH = maxHeight
        val isCompactWidth = screenW < 360.dp
        val isCompactHeight = screenH < 640.dp
        val avatarOuterSize = (minOf(screenW, screenH) * 0.30f).coerceIn(88.dp, 132.dp)
        val avatarPulseSize = avatarOuterSize + 14.dp
        val avatarInnerSize = (avatarOuterSize - 8.dp).coerceAtLeast(80.dp)
        val pipWidth = (screenW * 0.25f).coerceIn(82.dp, 114.dp)
        val pipHeight = (pipWidth * 1.4f).coerceAtMost(screenH * 0.26f)
        val controlCircleSize = if (isCompactWidth) 48.dp else 54.dp
        val endCircleSize = if (isCompactWidth) 50.dp else 56.dp
        val incomingCircleSize = if (isCompactHeight || isCompactWidth) 58.dp else 68.dp
        // Full-Screen Video Surface (remote by default when connected, or local when user taps the PiP)
        if (showingLocalFull) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "Exit full screen camera"
                    ) { isLocalFullScreen = false }
                    .semantics { contentDescription = "Tap to minimize your video" }
                    .testTag("call_fullscreen_local_video")
            ) {
                if (!isInspection) {
                    key("local_full") {
                        AndroidView(
                            factory = { ctx ->
                                TextureViewRenderer(ctx).apply {
                                    runCatching {
                                        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                                        setEnableHardwareScaler(true)
                                        setMirror(isFrontCamera)
                                        liveKitCallManager.attachLocalRenderer(this)
                                    }
                                }
                            },
                            update = { view ->
                                runCatching { view.setMirror(isFrontCamera) }
                            },
                            onRelease = { view ->
                                runCatching {
                                    liveKitCallManager.detachLocalRenderer(view)
                                    view.release()
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        } else if (showingRemoteFull && !isInspection) {
            key("remote_full") {
                AndroidView(
                    factory = { ctx ->
                        TextureViewRenderer(ctx).apply {
                            runCatching {
                                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                                setEnableHardwareScaler(true)
                                liveKitCallManager.attachRemoteRenderer(this)
                            }
                        }
                    },
                    onRelease = { view ->
                        runCatching {
                            liveKitCallManager.detachRemoteRenderer(view)
                            view.release()
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Subtle dark scrim over video for readable controls
        if (showFullScreenVideo) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.45f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.55f)
                            )
                        )
                    )
            )
        }

        // Main Foreground Layout
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .padding(
                    horizontal = if (isCompactWidth) 14.dp else 24.dp,
                    vertical = if (isCompactHeight) 12.dp else 18.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Bar: Encryption badge + Peer info (compact in video mode)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.White.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = Color(0xFF93C5FD),
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (state.isVideo) "Encrypted Video Call" else "Encrypted Voice Call",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.92f),
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                if (showFullScreenVideo) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = state.peerName.ifBlank { "VibeChat User" },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }
            }

            // Center Avatar (Voice Call, Ringing, Connecting, or Peer Camera Off)
            if (!showFullScreenVideo) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (state.phase == CallPhase.OUTGOING_RINGING ||
                            state.phase == CallPhase.INCOMING_RINGING ||
                            state.phase == CallPhase.CONNECTING
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(avatarPulseSize)
                                    .scale(ringScale1)
                                    .clip(CircleShape)
                                    .background(Color(0xFF38BDF8).copy(alpha = ringAlpha1))
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(avatarOuterSize)
                                .clip(CircleShape)
                                .border(3.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            VibeAvatar(
                                name = state.peerName.ifBlank { "User" },
                                avatarColorHex = state.peerAvatarColor,
                                avatarUri = state.peerAvatarUri,
                                size = avatarInnerSize
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(if (isCompactHeight) 12.dp else 22.dp))

                    Text(
                        text = state.peerName.ifBlank { "VibeChat User" },
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFFBFDBFE),
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.testTag("call_status_text")
                    )

                    if (state.isPeerMuted && state.phase == CallPhase.CONNECTED) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.Black.copy(alpha = 0.3f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.Default.MicOff,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "${state.peerName.substringBefore(" ")} is muted",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }

                    if (!state.statusNote.isNullOrBlank() && state.phase != CallPhase.ENDED) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = state.statusNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.78f)
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(1.dp))
            }

            // Bottom Controls
            if (state.phase == CallPhase.INCOMING_RINGING) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 20.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton(
                            onClick = onDeclineCall,
                            modifier = Modifier
                                .size(incomingCircleSize)
                                .clip(CircleShape)
                                .background(Color(0xFFEF4444))
                                .testTag("call_decline_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CallEnd,
                                contentDescription = "Decline call",
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Decline", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton(
                            onClick = onAcceptCall,
                            modifier = Modifier
                                .size(incomingCircleSize)
                                .clip(CircleShape)
                                .background(Color(0xFF22C55E))
                                .testTag("call_accept_button")
                        ) {
                            Icon(
                                imageVector = if (state.isVideo) Icons.Default.Videocam else Icons.Default.Call,
                                contentDescription = "Accept call",
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Accept", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(36.dp),
                    color = Color.Black.copy(alpha = 0.36f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = if (isCompactWidth) 6.dp else 12.dp, vertical = if (isCompactHeight) 10.dp else 14.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CallControlCircle(
                            icon = if (state.isSpeakerOn) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                            contentDescription = if (state.isSpeakerOn) "Turn speaker off" else "Turn speaker on",
                            active = state.isSpeakerOn,
                            onClick = onToggleSpeaker,
                            buttonSize = controlCircleSize,
                            testTag = "call_speaker_button"
                        )

                        if (state.isVideo) {
                            CallControlCircle(
                                icon = if (state.isCameraOff) Icons.Default.VideocamOff else Icons.Default.Videocam,
                                contentDescription = if (state.isCameraOff) "Turn camera on" else "Turn camera off",
                                active = state.isCameraOff,
                                onClick = onToggleCamera,
                                buttonSize = controlCircleSize,
                                testTag = "call_camera_toggle_button"
                            )

                            CallControlCircle(
                                icon = Icons.Default.Cameraswitch,
                                contentDescription = "Switch camera",
                                active = false,
                                onClick = onSwitchCamera,
                                buttonSize = controlCircleSize,
                                testTag = "call_switch_camera_button"
                            )
                        }

                        CallControlCircle(
                            icon = if (state.isMicMuted) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = if (state.isMicMuted) "Unmute microphone" else "Mute microphone",
                            active = state.isMicMuted,
                            onClick = onToggleMute,
                            buttonSize = controlCircleSize,
                            testTag = "call_mute_button"
                        )

                        IconButton(
                            onClick = onEndCall,
                            modifier = Modifier
                                .size(endCircleSize)
                                .clip(CircleShape)
                                .background(Color(0xFFEF4444))
                                .testTag("call_end_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CallEnd,
                                contentDescription = "End call",
                                tint = Color.White,
                                modifier = Modifier.size(if (isCompactWidth) 24.dp else 28.dp)
                            )
                        }
                    }
                }
            }
        }

        // Top-right PiP Preview (tap to show full face or swap between local and remote video)
        if ((showLocalPip || showRemotePip)) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                    .padding(top = if (isCompactHeight) 48.dp else 64.dp, end = 16.dp)
                    .width(pipWidth)
                    .height(pipHeight)
                    .clip(RoundedCornerShape(18.dp))
                    .border(2.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
                    .background(Color.Black)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = if (showLocalPip) "Show full face" else "Show remote video full screen"
                    ) {
                        isLocalFullScreen = !isLocalFullScreen
                    }
                    .semantics {
                        contentDescription = if (showLocalPip) {
                            "Tap to view your camera full screen"
                        } else {
                            "Tap to view ${state.peerName.ifBlank { "caller" }} full screen"
                        }
                    }
                    .testTag("call_pip_video")
            ) {
                if (!isInspection) {
                    if (showLocalPip) {
                        key("local_pip") {
                            AndroidView(
                                factory = { ctx ->
                                    TextureViewRenderer(ctx).apply {
                                        runCatching {
                                            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                                            setEnableHardwareScaler(true)
                                            setMirror(isFrontCamera)
                                            liveKitCallManager.attachLocalRenderer(this)
                                        }
                                    }
                                },
                                update = { view ->
                                    runCatching { view.setMirror(isFrontCamera) }
                                },
                                onRelease = { view ->
                                    runCatching {
                                        liveKitCallManager.detachLocalRenderer(view)
                                        view.release()
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    } else if (showRemotePip) {
                        key("remote_pip") {
                            AndroidView(
                                factory = { ctx ->
                                    TextureViewRenderer(ctx).apply {
                                        runCatching {
                                            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                                            setEnableHardwareScaler(true)
                                            liveKitCallManager.attachRemoteRenderer(this)
                                        }
                                    }
                                },
                                onRelease = { view ->
                                    runCatching {
                                        liveKitCallManager.detachRemoteRenderer(view)
                                        view.release()
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CallControlCircle(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String,
    buttonSize: androidx.compose.ui.unit.Dp = 54.dp
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(buttonSize)
            .clip(CircleShape)
            .background(if (active) Color.White else VibeBlue.copy(alpha = 0.45f))
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (active) Color(0xFF0B1F44) else Color.White,
            modifier = Modifier.size(if (buttonSize < 52.dp) 22.dp else 24.dp)
        )
    }
}

@Composable
private fun GroupCallScreenContent(
    state: ActiveCallUiState,
    participants: List<CallParticipantSnapshot>,
    isFrontCamera: Boolean,
    isInspection: Boolean,
    liveKitCallManager: LiveKitCallManager,
    onAcceptCall: () -> Unit,
    onDeclineCall: () -> Unit,
    onEndCall: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit
) {
    val displayTitle = state.groupName.ifBlank { state.peerName.ifBlank { "Group Call" } }
    val statusText = when (state.phase) {
        CallPhase.OUTGOING_RINGING -> if (state.isVideo) "Starting group video call…" else "Starting group voice call…"
        CallPhase.INCOMING_RINGING -> {
            val starter = state.peerName.takeIf { it.isNotBlank() }
            if (starter != null) "$starter started a ${if (state.isVideo) "video" else "voice"} call"
            else "Incoming group ${if (state.isVideo) "video" else "voice"} call"
        }
        CallPhase.CONNECTING -> "Joining call…"
        CallPhase.CONNECTED -> {
            val count = participants.size.coerceAtLeast(1)
            "$count in call · ${DateUtils.formatDurationSeconds(state.durationSec)}"
        }
        CallPhase.ENDED -> state.statusNote ?: "Call ended"
        CallPhase.IDLE -> ""
    }

    val displayedParticipants = if (participants.isNotEmpty()) {
        participants
    } else if (state.phase == CallPhase.OUTGOING_RINGING || state.phase == CallPhase.CONNECTING || state.phase == CallPhase.CONNECTED) {
        listOf(
            CallParticipantSnapshot(
                identity = "local_pending",
                name = "You",
                isLocal = true,
                isMuted = state.isMicMuted,
                isCameraOff = !state.isVideo || state.isCameraOff,
                hasVideo = state.isVideo && !state.isCameraOff
            )
        )
    } else {
        emptyList()
    }

    val columns = if (displayedParticipants.size <= 1) 1 else 2

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF071A38), Color(0xFF0A2A66), Color(0xFF0052CC))
                )
            )
            .testTag("active_group_call_screen")
    ) {
        val screenW = maxWidth
        val isCompactWidth = screenW < 360.dp
        val controlCircleSize = if (isCompactWidth) 48.dp else 54.dp
        val endCircleSize = if (isCompactWidth) 50.dp else 56.dp
        val incomingCircleSize = if (isCompactWidth) 58.dp else 68.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .padding(horizontal = if (isCompactWidth) 12.dp else 18.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.White.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = Color(0xFF93C5FD),
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (state.isVideo) "Group Video Call" else "Group Voice Call",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.92f),
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFBFDBFE),
                    modifier = Modifier.testTag("call_status_text")
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Main area: Incoming avatar or participant video/avatar grid
            if (state.phase == CallPhase.INCOMING_RINGING) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    VibeAvatar(
                        name = displayTitle,
                        avatarColorHex = state.peerAvatarColor,
                        avatarUri = state.peerAvatarUri,
                        size = 116.dp,
                        isGroup = true
                    )
                    if (!state.statusNote.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = state.statusNote,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.8f)
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("group_call_participant_grid"),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(displayedParticipants, key = { "${it.isLocal}_${it.identity}" }) { participant ->
                        val resolvedName = if (participant.isLocal) {
                            "You"
                        } else {
                            state.participantNames[participant.identity]
                                ?: state.participantNames[participant.identity.lowercase()]
                                ?: participant.name.ifBlank { "Member" }
                        }
                        val effectiveMuted = if (participant.isLocal) state.isMicMuted else participant.isMuted
                        val effectiveShowVideo = state.isVideo && !isInspection &&
                            if (participant.isLocal) !state.isCameraOff && participant.identity != "local_pending"
                            else participant.hasVideo && !participant.isCameraOff

                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = Color(0xFF0F2957),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (displayedParticipants.size <= 2) 240.dp else 180.dp)
                                .testTag("group_call_tile_${participant.identity}")
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                if (effectiveShowVideo) {
                                    key("${participant.isLocal}_${participant.identity}") {
                                        AndroidView(
                                            factory = { ctx ->
                                                TextureViewRenderer(ctx).apply {
                                                    runCatching {
                                                        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                                                        setEnableHardwareScaler(true)
                                                        if (participant.isLocal) {
                                                            setMirror(isFrontCamera)
                                                        }
                                                        liveKitCallManager.attachParticipantRenderer(
                                                            identity = participant.identity,
                                                            isLocal = participant.isLocal,
                                                            renderer = this
                                                        )
                                                    }
                                                }
                                            },
                                            update = { view ->
                                                if (participant.isLocal) {
                                                    runCatching { view.setMirror(isFrontCamera) }
                                                }
                                            },
                                            onRelease = { view ->
                                                runCatching {
                                                    liveKitCallManager.detachParticipantRenderer(
                                                        identity = participant.identity,
                                                        isLocal = participant.isLocal,
                                                        renderer = view
                                                    )
                                                    view.release()
                                                }
                                            },
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        VibeAvatar(
                                            name = resolvedName,
                                            avatarColorHex = if (participant.isLocal) "#0066E6" else state.peerAvatarColor,
                                            size = 64.dp
                                        )
                                    }
                                }

                                // Name & mute badge
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color.Black.copy(alpha = 0.56f),
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (effectiveMuted) {
                                            Icon(
                                                imageVector = Icons.Default.MicOff,
                                                contentDescription = "Muted",
                                                tint = Color(0xFFFCA5A5),
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                        Text(
                                            text = resolvedName,
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Controls
            if (state.phase == CallPhase.INCOMING_RINGING) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton(
                            onClick = onDeclineCall,
                            modifier = Modifier
                                .size(incomingCircleSize)
                                .clip(CircleShape)
                                .background(Color(0xFFEF4444))
                                .testTag("call_decline_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CallEnd,
                                contentDescription = "Decline group call",
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Decline", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton(
                            onClick = onAcceptCall,
                            modifier = Modifier
                                .size(incomingCircleSize)
                                .clip(CircleShape)
                                .background(Color(0xFF22C55E))
                                .testTag("call_accept_button")
                        ) {
                            Icon(
                                imageVector = if (state.isVideo) Icons.Default.Videocam else Icons.Default.Call,
                                contentDescription = "Join group call",
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Join", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(36.dp),
                    color = Color.Black.copy(alpha = 0.36f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = if (isCompactWidth) 6.dp else 12.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CallControlCircle(
                            icon = if (state.isSpeakerOn) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                            contentDescription = if (state.isSpeakerOn) "Turn speaker off" else "Turn speaker on",
                            active = state.isSpeakerOn,
                            onClick = onToggleSpeaker,
                            buttonSize = controlCircleSize,
                            testTag = "call_speaker_button"
                        )

                        if (state.isVideo) {
                            CallControlCircle(
                                icon = if (state.isCameraOff) Icons.Default.VideocamOff else Icons.Default.Videocam,
                                contentDescription = if (state.isCameraOff) "Turn camera on" else "Turn camera off",
                                active = state.isCameraOff,
                                onClick = onToggleCamera,
                                buttonSize = controlCircleSize,
                                testTag = "call_camera_toggle_button"
                            )

                            CallControlCircle(
                                icon = Icons.Default.Cameraswitch,
                                contentDescription = "Switch camera",
                                active = false,
                                onClick = onSwitchCamera,
                                buttonSize = controlCircleSize,
                                testTag = "call_switch_camera_button"
                            )
                        }

                        CallControlCircle(
                            icon = if (state.isMicMuted) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = if (state.isMicMuted) "Unmute microphone" else "Mute microphone",
                            active = state.isMicMuted,
                            onClick = onToggleMute,
                            buttonSize = controlCircleSize,
                            testTag = "call_mute_button"
                        )

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(
                                onClick = onEndCall,
                                modifier = Modifier
                                    .size(endCircleSize)
                                    .clip(CircleShape)
                                    .background(Color(0xFFEF4444))
                                    .testTag("call_end_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CallEnd,
                                    contentDescription = if (state.isStarter) "End call for everyone" else "Leave call",
                                    tint = Color.White,
                                    modifier = Modifier.size(if (isCompactWidth) 24.dp else 28.dp)
                                )
                            }
                            Text(
                                text = if (state.isStarter) "End" else "Leave",
                                color = Color.White.copy(alpha = 0.9f),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        }
    }
}
