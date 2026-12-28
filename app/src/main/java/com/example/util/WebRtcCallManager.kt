package com.example.util

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

/**
 * Real peer-to-peer WebRTC audio & video call engine powered by Stream WebRTC Android.
 * Signaling packets (SDP offer/answer + ICE candidates) are forwarded through Supabase Realtime Broadcast.
 */
class WebRtcCallManager(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeakerOn: Boolean = false
    private var ringtone: Ringtone? = null

    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null

    private var localRenderer: SurfaceViewRenderer? = null
    private var remoteRenderer: SurfaceViewRenderer? = null

    private var remoteDescriptionSet = false
    private val pendingIceCandidates = mutableListOf<IceCandidate>()

    private val _hasRemoteVideo = MutableStateFlow(false)
    val hasRemoteVideo: StateFlow<Boolean> = _hasRemoteVideo.asStateFlow()

    private val _isFrontCamera = MutableStateFlow(true)
    val isFrontCamera: StateFlow<Boolean> = _isFrontCamera.asStateFlow()

    private val _connectionStatus = MutableStateFlow(PeerConnection.IceConnectionState.NEW)
    val connectionStatus: StateFlow<PeerConnection.IceConnectionState> = _connectionStatus.asStateFlow()

    var onIceCandidateReady: ((IceCandidate) -> Unit)? = null
    var onPeerConnected: (() -> Unit)? = null
    var onPeerDisconnected: (() -> Unit)? = null

    fun getEglContext(): EglBase.Context? {
        ensureFactoryInitialized()
        return eglBase?.eglBaseContext
    }

    private fun ensureFactoryInitialized(): Boolean {
        if (factory != null && eglBase != null) return true
        return try {
            val egl = EglBase.create()
            eglBase = egl
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                    .setEnableInternalTracer(false)
                    .createInitializationOptions()
            )
            val encoderFactory = DefaultVideoEncoderFactory(egl.eglBaseContext, true, true)
            val decoderFactory = DefaultVideoDecoderFactory(egl.eglBaseContext)
            factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(encoderFactory)
                .setVideoDecoderFactory(decoderFactory)
                .createPeerConnectionFactory()
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun startSession(isVideo: Boolean): Boolean {
        disposeCall()
        if (!ensureFactoryInitialized()) return false
        val pcf = factory ?: return false
        val egl = eglBase ?: return false

        configureAudioRouting(speakerOn = isVideo)

        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
        )
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        remoteDescriptionSet = false
        pendingIceCandidates.clear()
        _hasRemoteVideo.value = false

        val pc = pcf.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                if (state == null) return
                _connectionStatus.value = state
                when (state) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> {
                        stopRingtone()
                        onPeerConnected?.invoke()
                    }
                    PeerConnection.IceConnectionState.FAILED,
                    PeerConnection.IceConnectionState.CLOSED -> {
                        onPeerDisconnected?.invoke()
                    }
                    else -> Unit
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit
            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate != null) {
                    onIceCandidateReady?.invoke(candidate)
                }
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
            override fun onAddStream(stream: MediaStream?) {
                stream?.videoTracks?.firstOrNull()?.let { track ->
                    attachRemoteVideoTrack(track)
                }
            }

            override fun onRemoveStream(stream: MediaStream?) = Unit
            override fun onDataChannel(channel: DataChannel?) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                val track = receiver?.track()
                if (track is VideoTrack) {
                    attachRemoteVideoTrack(track)
                }
            }

            override fun onTrack(transceiver: RtpTransceiver?) {
                val track = transceiver?.receiver?.track()
                if (track is VideoTrack) {
                    attachRemoteVideoTrack(track)
                }
            }
        }) ?: return false

        peerConnection = pc

        // Add local audio track with echo cancellation & noise suppression
        val audioConstraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
        }
        val aSource = pcf.createAudioSource(audioConstraints)
        audioSource = aSource
        val aTrack = pcf.createAudioTrack("ARDAMSa0", aSource).apply { setEnabled(true) }
        localAudioTrack = aTrack
        pc.addTrack(aTrack, listOf("ARDAMS"))

        // Add local video track for video calls
        if (isVideo) {
            try {
                val capturer = createCameraCapturer(preferFront = true)
                if (capturer != null) {
                    videoCapturer = capturer
                    val helper = SurfaceTextureHelper.create("VibeChatCaptureThread", egl.eglBaseContext)
                    surfaceTextureHelper = helper
                    val vSource = pcf.createVideoSource(capturer.isScreencast)
                    videoSource = vSource
                    capturer.initialize(helper, context.applicationContext, vSource.capturerObserver)
                    capturer.startCapture(720, 1280, 30)
                    val vTrack = pcf.createVideoTrack("ARDAMSv0", vSource).apply { setEnabled(true) }
                    localVideoTrack = vTrack
                    localRenderer?.let { vTrack.addSink(it) }
                    pc.addTrack(vTrack, listOf("ARDAMS"))
                    _isFrontCamera.value = true
                }
            } catch (_: Throwable) {
                // Keep audio-only fallback gracefully if camera fails to initialize
            }
        }

        return true
    }

    private fun attachRemoteVideoTrack(track: VideoTrack) {
        remoteVideoTrack = track
        track.setEnabled(true)
        remoteRenderer?.let { track.addSink(it) }
        _hasRemoteVideo.value = true
    }

    fun attachLocalRenderer(renderer: SurfaceViewRenderer?) {
        localRenderer?.let { old -> localVideoTrack?.removeSink(old) }
        localRenderer = renderer
        renderer?.let { r -> localVideoTrack?.addSink(r) }
    }

    fun attachRemoteRenderer(renderer: SurfaceViewRenderer?) {
        remoteRenderer?.let { old -> remoteVideoTrack?.removeSink(old) }
        remoteRenderer = renderer
        renderer?.let { r -> remoteVideoTrack?.addSink(r) }
    }

    fun createOffer(isVideo: Boolean, onSdpCreated: (SessionDescription) -> Unit, onError: (String) -> Unit) {
        val pc = peerConnection ?: run {
            onError("Call engine not ready")
            return
        }
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideo) "true" else "false"))
        }
        pc.createOffer(object : SdpObserverAdapter() {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (desc == null) {
                    onError("Failed to create offer")
                    return
                }
                pc.setLocalDescription(object : SdpObserverAdapter() {
                    override fun onSetSuccess() = onSdpCreated(desc)
                    override fun onSetFailure(error: String?) = onError(error ?: "Failed to set local description")
                }, desc)
            }

            override fun onCreateFailure(error: String?) = onError(error ?: "Failed to create call offer")
        }, constraints)
    }

    fun setRemoteOfferAndCreateAnswer(
        sdp: String,
        isVideo: Boolean,
        onAnswerCreated: (SessionDescription) -> Unit,
        onError: (String) -> Unit
    ) {
        val pc = peerConnection ?: run {
            onError("Call engine not ready")
            return
        }
        val offer = SessionDescription(SessionDescription.Type.OFFER, sdp)
        pc.setRemoteDescription(object : SdpObserverAdapter() {
            override fun onSetSuccess() {
                remoteDescriptionSet = true
                flushPendingIceCandidates()
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideo) "true" else "false"))
                }
                pc.createAnswer(object : SdpObserverAdapter() {
                    override fun onCreateSuccess(answer: SessionDescription?) {
                        if (answer == null) {
                            onError("Failed to create answer")
                            return
                        }
                        pc.setLocalDescription(object : SdpObserverAdapter() {
                            override fun onSetSuccess() = onAnswerCreated(answer)
                            override fun onSetFailure(error: String?) = onError(error ?: "Failed to set answer")
                        }, answer)
                    }

                    override fun onCreateFailure(error: String?) = onError(error ?: "Failed to create call answer")
                }, constraints)
            }

            override fun onSetFailure(error: String?) = onError(error ?: "Failed to apply call offer")
        }, offer)
    }

    fun setRemoteAnswer(sdp: String, onError: (String) -> Unit = {}) {
        val pc = peerConnection ?: return
        val answer = SessionDescription(SessionDescription.Type.ANSWER, sdp)
        pc.setRemoteDescription(object : SdpObserverAdapter() {
            override fun onSetSuccess() {
                remoteDescriptionSet = true
                flushPendingIceCandidates()
            }

            override fun onSetFailure(error: String?) = onError(error ?: "Failed to apply call answer")
        }, answer)
    }

    fun addIceCandidate(sdpMid: String?, sdpMLineIndex: Int, candidateSdp: String) {
        val candidate = IceCandidate(sdpMid, sdpMLineIndex, candidateSdp)
        if (remoteDescriptionSet && peerConnection != null) {
            peerConnection?.addIceCandidate(candidate)
        } else {
            pendingIceCandidates.add(candidate)
        }
    }

    private fun flushPendingIceCandidates() {
        val pc = peerConnection ?: return
        pendingIceCandidates.forEach { pc.addIceCandidate(it) }
        pendingIceCandidates.clear()
    }

    fun setMicMuted(muted: Boolean) {
        localAudioTrack?.setEnabled(!muted)
    }

    fun setCameraOff(off: Boolean) {
        localVideoTrack?.setEnabled(!off)
    }

    fun switchCamera() {
        try {
            videoCapturer?.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
                override fun onCameraSwitchDone(isFront: Boolean) {
                    _isFrontCamera.value = isFront
                }

                override fun onCameraSwitchError(error: String?) = Unit
            })
        } catch (_: Exception) {
        }
    }

    fun setSpeakerphone(enabled: Boolean) {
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
            previousAudioMode = am.mode
            @Suppress("DEPRECATION")
            previousSpeakerOn = am.isSpeakerphoneOn
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            setSpeakerphone(speakerOn)
        } catch (_: Exception) {
        }
    }

    private fun restoreAudioRouting() {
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
        }
    }

    fun startIncomingRingtone() {
        stopRingtone()
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(context, uri)?.apply { play() }
        } catch (_: Exception) {
        }
    }

    fun stopRingtone() {
        try {
            ringtone?.stop()
        } catch (_: Exception) {
        }
        ringtone = null
    }

    fun disposeCall() {
        stopRingtone()
        remoteDescriptionSet = false
        pendingIceCandidates.clear()
        _hasRemoteVideo.value = false
        _connectionStatus.value = PeerConnection.IceConnectionState.NEW

        try {
            localRenderer?.let { localVideoTrack?.removeSink(it) }
            remoteRenderer?.let { remoteVideoTrack?.removeSink(it) }
        } catch (_: Exception) {
        }
        localRenderer = null
        remoteRenderer = null

        try {
            videoCapturer?.stopCapture()
        } catch (_: Exception) {
        }
        try {
            videoCapturer?.dispose()
        } catch (_: Exception) {
        }
        videoCapturer = null

        try {
            surfaceTextureHelper?.dispose()
        } catch (_: Exception) {
        }
        surfaceTextureHelper = null

        try {
            localVideoTrack?.dispose()
            localAudioTrack?.dispose()
            videoSource?.dispose()
            audioSource?.dispose()
        } catch (_: Exception) {
        }
        localVideoTrack = null
        remoteVideoTrack = null
        localAudioTrack = null
        videoSource = null
        audioSource = null

        try {
            peerConnection?.close()
            peerConnection?.dispose()
        } catch (_: Exception) {
        }
        peerConnection = null

        restoreAudioRouting()
    }

    fun releaseAll() {
        disposeCall()
        try {
            factory?.dispose()
        } catch (_: Exception) {
        }
        factory = null
        try {
            eglBase?.release()
        } catch (_: Exception) {
        }
        eglBase = null
    }

    private fun createCameraCapturer(preferFront: Boolean): CameraVideoCapturer? {
        val enumerator = Camera2Enumerator(context)
        val devices = enumerator.deviceNames
        val primary = devices.firstOrNull {
            if (preferFront) enumerator.isFrontFacing(it) else enumerator.isBackFacing(it)
        }
        val selected = primary ?: devices.firstOrNull() ?: return null
        return enumerator.createCapturer(selected, null)
    }

    private open class SdpObserverAdapter : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) = Unit
        override fun onSetFailure(error: String?) = Unit
    }
}
