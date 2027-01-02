package com.example.util

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.twilio.audioswitch.AudioDevice
import io.livekit.android.AudioOptions
import io.livekit.android.ConnectOptions
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.audio.AudioSwitchHandler
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.track.CameraPosition
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CallParticipantSnapshot(
    val identity: String,
    val name: String,
    val isLocal: Boolean,
    val isMuted: Boolean,
    val isCameraOff: Boolean,
    val hasVideo: Boolean
)

/**
 * Voice & video call engine powered by the LiveKit Android SDK.
 * Connects using the URL and participant token issued by the "livekit-token" Edge Function.
 */
class LiveKitCallManager(private val context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var room: Room? = null
    private var audioSwitchHandler: AudioSwitchHandler? = null
    private var eventsJob: Job? = null
    private val tonePlayer = CallTonePlayer(appContext)

    private var localVideoTrack: LocalVideoTrack? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var localRenderer: TextureViewRenderer? = null
    private var remoteRenderer: TextureViewRenderer? = null
    private val initializedRenderers = java.util.Collections.newSetFromMap(
        java.util.WeakHashMap<TextureViewRenderer, Boolean>()
    )

    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeakerOn: Boolean = false
    private var hasAudioRoutingOverride: Boolean = false

    private val _hasRemoteVideo = MutableStateFlow(false)
    val hasRemoteVideo: StateFlow<Boolean> = _hasRemoteVideo.asStateFlow()

    private val _isFrontCamera = MutableStateFlow(true)
    val isFrontCamera: StateFlow<Boolean> = _isFrontCamera.asStateFlow()

    private val _isPeerMuted = MutableStateFlow(false)
    val isPeerMuted: StateFlow<Boolean> = _isPeerMuted.asStateFlow()

    private val _isPeerCameraOff = MutableStateFlow(false)
    val isPeerCameraOff: StateFlow<Boolean> = _isPeerCameraOff.asStateFlow()

    private val remoteVideoTracksByIdentity = mutableMapOf<String, VideoTrack>()
    private val participantRenderersByIdentity = mutableMapOf<String, TextureViewRenderer>()

    private val _hasRemoteParticipant = MutableStateFlow(false)
    val hasRemoteParticipant: StateFlow<Boolean> = _hasRemoteParticipant.asStateFlow()

    private val _participants = MutableStateFlow<List<CallParticipantSnapshot>>(emptyList())
    val participants: StateFlow<List<CallParticipantSnapshot>> = _participants.asStateFlow()

    var onPeerJoined: (() -> Unit)? = null
    var onPeerLeft: (() -> Unit)? = null
    var onDisconnected: ((String?) -> Unit)? = null

    private fun createFreshRoom(): Room {
        disposeCall(stopTones = false)
        val handler = AudioSwitchHandler(appContext)
        audioSwitchHandler = handler
        val newRoom = LiveKit.create(
            appContext = appContext,
            overrides = LiveKitOverrides(
                audioOptions = AudioOptions(audioHandler = handler)
            )
        )
        room = newRoom
        initializedRenderers.clear()
        return newRoom
    }

    suspend fun connect(
        url: String,
        token: String,
        isVideo: Boolean,
        speakerOn: Boolean,
        micMuted: Boolean,
        cameraOff: Boolean
    ): Result<Unit> = withContext(Dispatchers.Main.immediate) {
        try {
            val activeRoom = createFreshRoom()
            configureAudioRouting(speakerOn)

            eventsJob?.cancel()
            eventsJob = scope.launch {
                activeRoom.events.collect { event ->
                    handleRoomEvent(event)
                }
            }

            activeRoom.connect(
                url = url,
                token = token,
                options = ConnectOptions(
                    autoSubscribe = true,
                    audio = !micMuted,
                    video = isVideo && !cameraOff
                )
            )

            // Sync local mic & camera explicitly in case defaults differ
            runCatching { activeRoom.localParticipant.setMicrophoneEnabled(!micMuted) }
            if (isVideo) {
                runCatching { activeRoom.localParticipant.setCameraEnabled(!cameraOff) }
                refreshLocalVideoTrack(activeRoom)
            }
            setSpeakerphone(speakerOn)

            // Inspect already-present remote participants/tracks (e.g., caller joined first)
            val remoteParticipants = activeRoom.remoteParticipants.values
            if (remoteParticipants.isNotEmpty()) {
                _hasRemoteParticipant.value = true
                stopRingtone()
                remoteParticipants.forEach { participant ->
                    val identityKey = participant.identity?.value.orEmpty()
                    participant.trackPublications.values.forEach { pub ->
                        val track = pub.track
                        if (pub.kind == Track.Kind.AUDIO) {
                            _isPeerMuted.value = pub.muted
                        } else if (pub.kind == Track.Kind.VIDEO) {
                            _isPeerCameraOff.value = pub.muted
                            if (track is VideoTrack) {
                                attachRemoteVideoTrack(track)
                                if (identityKey.isNotBlank()) {
                                    registerParticipantVideoTrack(identityKey, track)
                                }
                            }
                        }
                    }
                }
                onPeerJoined?.invoke()
            }
            refreshParticipantsSnapshot()

            Result.success(Unit)
        } catch (e: Exception) {
            disposeCall()
            Result.failure(Exception(e.localizedMessage ?: "Failed to connect to LiveKit call room."))
        }
    }

    private fun handleRoomEvent(event: RoomEvent) {
        when (event) {
            is RoomEvent.ParticipantConnected -> {
                _hasRemoteParticipant.value = true
                stopRingtone()
                refreshParticipantsSnapshot()
                onPeerJoined?.invoke()
            }
            is RoomEvent.ParticipantDisconnected -> {
                val activeRoom = room
                val leftId = event.participant.identity?.value.orEmpty()
                if (leftId.isNotBlank()) {
                    clearParticipantVideoTrack(leftId)
                }
                if (activeRoom == null || activeRoom.remoteParticipants.isEmpty()) {
                    _hasRemoteParticipant.value = false
                    clearRemoteVideoTrack()
                    refreshParticipantsSnapshot()
                    onPeerLeft?.invoke()
                } else {
                    refreshParticipantsSnapshot()
                }
            }
            is RoomEvent.TrackPublished -> {
                if (event.participant == room?.localParticipant) {
                    val track = event.publication.track
                    if (track is LocalVideoTrack) {
                        attachLocalVideoTrack(track)
                    }
                }
                refreshParticipantsSnapshot()
            }
            is RoomEvent.TrackUnpublished -> {
                if (event.participant == room?.localParticipant && event.publication.kind == Track.Kind.VIDEO) {
                    clearLocalVideoTrack()
                }
                refreshParticipantsSnapshot()
            }
            is RoomEvent.TrackSubscribed -> {
                val track = event.track
                val participantId = event.participant.identity?.value.orEmpty()
                if (track is VideoTrack) {
                    _isPeerCameraOff.value = event.publication.muted
                    attachRemoteVideoTrack(track)
                    if (participantId.isNotBlank()) {
                        registerParticipantVideoTrack(participantId, track)
                    }
                } else if (event.publication.kind == Track.Kind.AUDIO) {
                    _isPeerMuted.value = event.publication.muted
                }
                refreshParticipantsSnapshot()
                if (!_hasRemoteParticipant.value) {
                    _hasRemoteParticipant.value = true
                    stopRingtone()
                    onPeerJoined?.invoke()
                }
            }
            is RoomEvent.TrackUnsubscribed -> {
                if (event.track is VideoTrack) {
                    val participantId = event.participant.identity?.value.orEmpty()
                    if (participantId.isNotBlank()) {
                        clearParticipantVideoTrack(participantId)
                    }
                    if (remoteVideoTracksByIdentity.isEmpty()) {
                        clearRemoteVideoTrack()
                    }
                }
                refreshParticipantsSnapshot()
            }
            is RoomEvent.TrackMuted -> {
                if (event.participant != room?.localParticipant) {
                    when (event.publication.kind) {
                        Track.Kind.AUDIO -> _isPeerMuted.value = true
                        Track.Kind.VIDEO -> _isPeerCameraOff.value = true
                        else -> Unit
                    }
                }
                refreshParticipantsSnapshot()
            }
            is RoomEvent.TrackUnmuted -> {
                if (event.participant != room?.localParticipant) {
                    when (event.publication.kind) {
                        Track.Kind.AUDIO -> _isPeerMuted.value = false
                        Track.Kind.VIDEO -> _isPeerCameraOff.value = false
                        else -> Unit
                    }
                }
                refreshParticipantsSnapshot()
            }
            is RoomEvent.Disconnected -> {
                val reason = event.error?.localizedMessage
                onDisconnected?.invoke(reason)
            }
            else -> Unit
        }
    }

    private fun refreshLocalVideoTrack(activeRoom: Room) {
        val pub = activeRoom.localParticipant.getTrackPublication(Track.Source.CAMERA)
        val track = pub?.track as? LocalVideoTrack
        if (track != null) {
            attachLocalVideoTrack(track)
        }
    }

    private fun initRendererIfNeeded(renderer: TextureViewRenderer) {
        val activeRoom = room ?: return
        if (initializedRenderers.contains(renderer)) return
        try {
            activeRoom.initVideoRenderer(renderer)
            initializedRenderers.add(renderer)
        } catch (_: Throwable) {
        }
    }

    private fun attachLocalVideoTrack(track: LocalVideoTrack) {
        localRenderer?.let { r -> runCatching { localVideoTrack?.removeRenderer(r) } }
        localVideoTrack = track
        localRenderer?.let { r ->
            initRendererIfNeeded(r)
            runCatching { track.addRenderer(r) }
        }
    }

    private fun clearLocalVideoTrack() {
        localRenderer?.let { r -> runCatching { localVideoTrack?.removeRenderer(r) } }
        localVideoTrack = null
    }

    private fun attachRemoteVideoTrack(track: VideoTrack) {
        remoteRenderer?.let { r -> runCatching { remoteVideoTrack?.removeRenderer(r) } }
        remoteVideoTrack = track
        remoteRenderer?.let { r ->
            initRendererIfNeeded(r)
            runCatching { track.addRenderer(r) }
        }
        _hasRemoteVideo.value = true
    }

    private fun clearRemoteVideoTrack() {
        remoteRenderer?.let { r -> runCatching { remoteVideoTrack?.removeRenderer(r) } }
        remoteVideoTrack = null
        _hasRemoteVideo.value = false
    }

    fun attachLocalRenderer(renderer: TextureViewRenderer?) {
        localRenderer?.let { old -> runCatching { localVideoTrack?.removeRenderer(old) } }
        localRenderer = renderer
        if (renderer != null) {
            initRendererIfNeeded(renderer)
            room?.let { activeRoom ->
                if (localVideoTrack == null) {
                    refreshLocalVideoTrack(activeRoom)
                }
            }
            localVideoTrack?.let { track -> runCatching { track.addRenderer(renderer) } }
        }
    }

    fun attachRemoteRenderer(renderer: TextureViewRenderer?) {
        remoteRenderer?.let { old -> runCatching { remoteVideoTrack?.removeRenderer(old) } }
        remoteRenderer = renderer
        if (renderer != null) {
            initRendererIfNeeded(renderer)
            remoteVideoTrack?.let { track -> runCatching { track.addRenderer(renderer) } }
        }
    }

    fun detachLocalRenderer(renderer: TextureViewRenderer) {
        runCatching { localVideoTrack?.removeRenderer(renderer) }
        if (localRenderer === renderer) {
            localRenderer = null
        }
    }

    fun detachRemoteRenderer(renderer: TextureViewRenderer) {
        runCatching { remoteVideoTrack?.removeRenderer(renderer) }
        if (remoteRenderer === renderer) {
            remoteRenderer = null
        }
    }

    private fun registerParticipantVideoTrack(identity: String, track: VideoTrack) {
        val old = remoteVideoTracksByIdentity[identity]
        val renderer = participantRenderersByIdentity[identity]
        if (old != null && renderer != null && old !== track) {
            runCatching { old.removeRenderer(renderer) }
        }
        remoteVideoTracksByIdentity[identity] = track
        if (renderer != null) {
            initRendererIfNeeded(renderer)
            runCatching { track.addRenderer(renderer) }
        }
    }

    private fun clearParticipantVideoTrack(identity: String) {
        val old = remoteVideoTracksByIdentity.remove(identity)
        val renderer = participantRenderersByIdentity[identity]
        if (old != null && renderer != null) {
            runCatching { old.removeRenderer(renderer) }
        }
    }

    fun attachParticipantRenderer(identity: String, isLocal: Boolean, renderer: TextureViewRenderer?) {
        if (isLocal) {
            attachLocalRenderer(renderer)
            return
        }
        val oldRenderer = participantRenderersByIdentity[identity]
        val track = remoteVideoTracksByIdentity[identity]
            ?: room?.remoteParticipants?.values
                ?.firstOrNull { it.identity?.value == identity }
                ?.trackPublications?.values
                ?.firstOrNull { it.kind == Track.Kind.VIDEO && it.track is VideoTrack }
                ?.track as? VideoTrack
        if (oldRenderer != null && track != null && oldRenderer !== renderer) {
            runCatching { track.removeRenderer(oldRenderer) }
        }
        if (renderer == null) {
            participantRenderersByIdentity.remove(identity)
            return
        }
        participantRenderersByIdentity[identity] = renderer
        initRendererIfNeeded(renderer)
        if (track != null) {
            remoteVideoTracksByIdentity[identity] = track
            runCatching { track.addRenderer(renderer) }
        }
    }

    fun detachParticipantRenderer(identity: String, isLocal: Boolean, renderer: TextureViewRenderer) {
        if (isLocal) {
            detachLocalRenderer(renderer)
            return
        }
        remoteVideoTracksByIdentity[identity]?.let { track ->
            runCatching { track.removeRenderer(renderer) }
        }
        if (participantRenderersByIdentity[identity] === renderer) {
            participantRenderersByIdentity.remove(identity)
        }
    }

    private fun refreshParticipantsSnapshot() {
        val activeRoom = room
        if (activeRoom == null) {
            _participants.value = emptyList()
            return
        }
        val list = mutableListOf<CallParticipantSnapshot>()
        val local = activeRoom.localParticipant
        val localId = local.identity?.value?.takeIf { it.isNotBlank() } ?: "local"
        val localAudioPub = local.getTrackPublication(Track.Source.MICROPHONE)
        val localVideoPub = local.getTrackPublication(Track.Source.CAMERA)
        val localHasVideo = (localVideoPub?.track is LocalVideoTrack || localVideoTrack != null) && localVideoPub?.muted != true
        list.add(
            CallParticipantSnapshot(
                identity = localId,
                name = local.name?.takeIf { it.isNotBlank() } ?: "You",
                isLocal = true,
                isMuted = localAudioPub == null || localAudioPub.muted,
                isCameraOff = !localHasVideo,
                hasVideo = localHasVideo
            )
        )
        activeRoom.remoteParticipants.values.forEach { p ->
            val pid = p.identity?.value?.takeIf { it.isNotBlank() } ?: return@forEach
            val audioPub = p.trackPublications.values.firstOrNull { it.kind == Track.Kind.AUDIO }
            val videoPub = p.trackPublications.values.firstOrNull { it.kind == Track.Kind.VIDEO }
            val track = videoPub?.track as? VideoTrack
            if (track != null && !remoteVideoTracksByIdentity.containsKey(pid)) {
                remoteVideoTracksByIdentity[pid] = track
            }
            val hasVideo = track != null && videoPub.muted != true
            list.add(
                CallParticipantSnapshot(
                    identity = pid,
                    name = p.name?.takeIf { it.isNotBlank() } ?: pid.take(8),
                    isLocal = false,
                    isMuted = audioPub?.muted ?: true,
                    isCameraOff = !hasVideo,
                    hasVideo = hasVideo
                )
            )
        }
        _participants.value = list
    }

    suspend fun setMicMuted(muted: Boolean): Result<Unit> = runCatching {
        val activeRoom = room ?: return@runCatching
        activeRoom.localParticipant.setMicrophoneEnabled(!muted)
        refreshParticipantsSnapshot()
    }

    suspend fun setCameraOff(off: Boolean): Result<Unit> = runCatching {
        val activeRoom = room ?: return@runCatching
        activeRoom.localParticipant.setCameraEnabled(!off)
        if (off) {
            clearLocalVideoTrack()
        } else {
            refreshLocalVideoTrack(activeRoom)
        }
        refreshParticipantsSnapshot()
    }

    fun switchCamera() {
        val track = localVideoTrack
            ?: (room?.localParticipant?.getTrackPublication(Track.Source.CAMERA)?.track as? LocalVideoTrack)
            ?: return
        val nextFront = !_isFrontCamera.value
        val targetPos = if (nextFront) CameraPosition.FRONT else CameraPosition.BACK
        runCatching {
            track.switchCamera(position = targetPos)
            _isFrontCamera.value = nextFront
        }.onFailure {
            runCatching {
                track.switchCamera()
                _isFrontCamera.value = nextFront
            }
        }
    }

    fun setSpeakerphone(enabled: Boolean) {
        val handler = audioSwitchHandler
        if (handler != null) {
            try {
                val devices = handler.availableAudioDevices
                val target = if (enabled) {
                    devices.firstOrNull { it is AudioDevice.Speakerphone }
                } else {
                    devices.firstOrNull { it is AudioDevice.BluetoothHeadset }
                        ?: devices.firstOrNull { it is AudioDevice.WiredHeadset }
                        ?: devices.firstOrNull { it is AudioDevice.Earpiece }
                }
                if (target != null) {
                    handler.selectDevice(target)
                }
            } catch (_: Exception) {
            }
        }

        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (enabled) {
                    val speaker = am.availableCommunicationDevices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    }
                    if (speaker != null) am.setCommunicationDevice(speaker)
                } else {
                    val earpiece = am.availableCommunicationDevices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                    }
                    if (earpiece != null) am.setCommunicationDevice(earpiece)
                    else am.clearCommunicationDevice()
                }
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = enabled
            }
        } catch (_: Exception) {
        }
    }

    private fun configureAudioRouting(speakerOn: Boolean) {
        val am = audioManager ?: return
        try {
            if (!hasAudioRoutingOverride) {
                previousAudioMode = am.mode
                @Suppress("DEPRECATION")
                previousSpeakerOn = am.isSpeakerphoneOn
                hasAudioRoutingOverride = true
            }
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            setSpeakerphone(speakerOn)
        } catch (_: Exception) {
        }
    }

    private fun restoreAudioRouting() {
        if (!hasAudioRoutingOverride) return
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = previousSpeakerOn
            }
            am.mode = previousAudioMode
        } catch (_: Exception) {
        } finally {
            hasAudioRoutingOverride = false
        }
    }

    fun startOutgoingRingback(speakerOn: Boolean) {
        configureAudioRouting(speakerOn)
        tonePlayer.startOutgoingRingback()
    }

    fun startIncomingRingtone(vibrate: Boolean = true) {
        tonePlayer.startIncomingRingtone(vibrate = vibrate)
    }

    fun stopRingtone() {
        tonePlayer.stopAll()
    }

    fun disposeCall(stopTones: Boolean = true) {
        if (stopTones) {
            stopRingtone()
        }
        eventsJob?.cancel()
        eventsJob = null

        clearLocalVideoTrack()
        clearRemoteVideoTrack()
        remoteVideoTracksByIdentity.forEach { (id, track) ->
            participantRenderersByIdentity[id]?.let { r -> runCatching { track.removeRenderer(r) } }
        }
        remoteVideoTracksByIdentity.clear()
        participantRenderersByIdentity.clear()
        localRenderer = null
        remoteRenderer = null
        initializedRenderers.clear()

        val oldRoom = room
        room = null
        audioSwitchHandler = null
        if (oldRoom != null) {
            runCatching { oldRoom.disconnect() }
            runCatching { oldRoom.release() }
        }

        _hasRemoteVideo.value = false
        _hasRemoteParticipant.value = false
        _participants.value = emptyList()
        _isPeerMuted.value = false
        _isPeerCameraOff.value = false
        _isFrontCamera.value = true

        if (stopTones) {
            restoreAudioRouting()
        }
    }

    fun releaseAll() {
        disposeCall(stopTones = true)
    }
}
