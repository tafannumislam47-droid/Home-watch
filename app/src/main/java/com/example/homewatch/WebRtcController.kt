package com.example.homewatch

import android.content.Context
import android.content.Intent
import org.json.JSONObject
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.VideoCapturer
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceViewRenderer
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

class WebRtcController(
    private val context: Context,
    private val publisher: Boolean,
    private val onSignal: (JSONObject) -> Unit,
    private val onStatus: (String) -> Unit
) {
    private val egl = EglBase.create()
    private var factory: PeerConnectionFactory
    private var peer: PeerConnection? = null
    private var capturer: VideoCapturer? = null
    private var usingScreenCapture = false
    private var videoSource: VideoSource? = null
    private var textureHelper: SurfaceTextureHelper? = null
    private var localTrack: VideoTrack? = null
    private var audioSource: org.webrtc.AudioSource? = null
    private var audioTrack: org.webrtc.AudioTrack? = null
    private var renderer: SurfaceViewRenderer? = null
    private var remoteDescriptionSet = false
    private val pendingCandidates = mutableListOf<IceCandidate>()

    init {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions()
        )
        factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .createPeerConnectionFactory()
    }

    fun attachRenderer(view: SurfaceViewRenderer) {
        renderer = view
        view.init(egl.eglBaseContext, null)
        view.setEnableHardwareScaler(true)
        view.setMirror(publisher)
        view.setScalingType(org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FIT)
    }

    private fun ensurePeer() {
        if (peer != null) return
        // LAN-only mode: host ICE candidates only. No STUN/TURN servers are used.
        // Both phones must be on the same Wi-Fi/LAN, and the router must allow
        // devices to communicate with one another.
        val config = PeerConnection.RTCConfiguration(emptyList()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }
        peer = factory.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                onStatus(when (state) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> "Connected — live video active"
                    PeerConnection.IceConnectionState.CHECKING -> "Connecting to the other phone…"
                    PeerConnection.IceConnectionState.DISCONNECTED -> "Connection interrupted"
                    PeerConnection.IceConnectionState.FAILED -> "LAN connection failed. Check that both phones use the same Wi-Fi and device isolation is OFF."
                    else -> "Waiting for the other phone…"
                })
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
            override fun onIceCandidate(candidate: IceCandidate) {
                onSignal(JSONObject().put("type", "ice").put("sdpMid", candidate.sdpMid)
                    .put("sdpMLineIndex", candidate.sdpMLineIndex).put("candidate", candidate.sdp))
            }
            override fun onIceCandidatesRemoved(candidates: Array<IceCandidate>) {}
            override fun onAddStream(stream: org.webrtc.MediaStream) {
                renderer?.let { sink -> stream.videoTracks.firstOrNull()?.addSink(sink) }
            }
            override fun onRemoveStream(stream: org.webrtc.MediaStream) {}
            override fun onDataChannel(channel: org.webrtc.DataChannel) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: org.webrtc.RtpReceiver, streams: Array<out org.webrtc.MediaStream>) {}
            override fun onTrack(transceiver: RtpTransceiver) {
                renderer?.let { sink -> (transceiver.receiver.track() as? VideoTrack)?.addSink(sink) }
            }
            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {}
            override fun onStandardizedIceConnectionChange(newState: PeerConnection.IceConnectionState) {}
        }) ?: throw IllegalStateException("Could not start WebRTC")
    }

    fun startPublisher() {
        ensurePeer()
        val enumerator = Camera2Enumerator(context)
        val device = enumerator.deviceNames.firstOrNull { enumerator.isBackFacing(it) }
            ?: enumerator.deviceNames.firstOrNull()
            ?: throw IllegalStateException("No camera was found")
        capturer = enumerator.createCapturer(device, null)
            ?: throw IllegalStateException("Could not open the camera")
        textureHelper = SurfaceTextureHelper.create("HomeWatchCamera", egl.eglBaseContext)
        videoSource = factory.createVideoSource(false)
        capturer!!.initialize(textureHelper!!, context, videoSource!!.capturerObserver)
        capturer!!.startCapture(1280, 720, 24)
        localTrack = factory.createVideoTrack("homewatch-camera", videoSource!!)
        localTrack?.setEnabled(true)
        renderer?.let { sink -> localTrack?.addSink(sink) }
        localTrack?.let { peer!!.addTrack(it, listOf("homewatch-stream")) }
        val microphoneSource = factory.createAudioSource(MediaConstraints())
        audioSource = microphoneSource
        audioTrack = factory.createAudioTrack("homewatch-microphone", microphoneSource)
        audioTrack?.setEnabled(true)
        audioTrack?.let { peer!!.addTrack(it, listOf("homewatch-stream")) }
        createDescription(SessionDescription.Type.OFFER)
        onStatus("Camera sharing is ON. Keep this screen visible; tap Stop sharing to end.")
    }

    fun setVideoEnabled(enabled: Boolean) {
        val current = capturer ?: return
        localTrack?.setEnabled(enabled)
        try {
            if (enabled) current.startCapture(1280, 720, if (usingScreenCapture) 15 else 24)
            else current.stopCapture()
        } catch (e: Exception) {
            onStatus("Could not change video sharing: ${e.message}")
        }
    }

    fun startScreenShare(permissionData: Intent) {
        ensurePeer()
        val source = videoSource ?: throw IllegalStateException("Video source is not ready")
        val helper = textureHelper ?: throw IllegalStateException("Video capture is not ready")
        try { capturer?.stopCapture() } catch (_: Exception) {}
        capturer?.dispose()
        val screen = ScreenCapturerAndroid(permissionData, object : android.media.projection.MediaProjection.Callback() {
            override fun onStop() {
                onStatus("Screen sharing permission ended.")
            }
        })
        capturer = screen
        usingScreenCapture = true
        screen.initialize(helper, context, source.capturerObserver)
        screen.startCapture(1280, 720, 15)
        localTrack?.setEnabled(true)
        onStatus("Screen sharing is ON. Android shows a screen-capture indicator.")
    }

    fun stopScreenShareAndResumeCamera() {
        if (!usingScreenCapture) return
        try { capturer?.stopCapture() } catch (_: Exception) {}
        capturer?.dispose()
        val enumerator = Camera2Enumerator(context)
        val device = enumerator.deviceNames.firstOrNull { enumerator.isBackFacing(it) }
            ?: enumerator.deviceNames.firstOrNull()
            ?: throw IllegalStateException("No camera was found")
        val camera = enumerator.createCapturer(device, null)
            ?: throw IllegalStateException("Could not reopen the camera")
        capturer = camera
        usingScreenCapture = false
        val helper = textureHelper ?: throw IllegalStateException("Video capture is not ready")
        val source = videoSource ?: throw IllegalStateException("Video source is not ready")
        camera.initialize(helper, context, source.capturerObserver)
        camera.startCapture(1280, 720, 24)
        localTrack?.setEnabled(true)
        onStatus("Camera video sharing is ON again.")
    }

    fun startViewer() {
        ensurePeer()
        onStatus("Connected to pairing service. Waiting for the camera phone…")
    }

    private fun createDescription(type: SessionDescription.Type) {
        val pc = peer ?: return
        val observer = object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription) {
                pc.setLocalDescription(object : SdpObserver {
                    override fun onSetSuccess() {
                        onSignal(JSONObject().put("type", type.canonicalForm())
                            .put("sdp", description.description))
                    }
                    override fun onSetFailure(error: String) { onStatus("Could not set local connection: $error") }
                    override fun onCreateSuccess(p0: SessionDescription) {}
                    override fun onCreateFailure(p0: String) {}
                }, description)
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(error: String) { onStatus("Could not create connection: $error") }
            override fun onSetFailure(error: String) { onStatus("Could not set connection: $error") }
        }
        if (type == SessionDescription.Type.OFFER) pc.createOffer(observer, MediaConstraints())
        else pc.createAnswer(observer, MediaConstraints())
    }

    fun handleSignal(signal: JSONObject) {
        when (signal.optString("type")) {
            "offer", "answer" -> {
                val type = SessionDescription.Type.fromCanonicalForm(signal.getString("type"))
                val description = SessionDescription(type, signal.getString("sdp"))
                peer?.setRemoteDescription(object : SdpObserver {
                    override fun onSetSuccess() {
                        remoteDescriptionSet = true
                        synchronized(pendingCandidates) {
                            pendingCandidates.forEach { peer?.addIceCandidate(it) }
                            pendingCandidates.clear()
                        }
                        if (type == SessionDescription.Type.OFFER) createDescription(SessionDescription.Type.ANSWER)
                    }
                    override fun onSetFailure(error: String) { onStatus("Remote connection error: $error") }
                    override fun onCreateSuccess(p0: SessionDescription) {}
                    override fun onCreateFailure(p0: String) {}
                }, description)
            }
            "ice" -> {
                val candidate = IceCandidate(signal.optString("sdpMid"),
                    signal.optInt("sdpMLineIndex"), signal.optString("candidate"))
                if (remoteDescriptionSet) peer?.addIceCandidate(candidate)
                else synchronized(pendingCandidates) { pendingCandidates.add(candidate) }
            }
        }
    }

    fun setMicrophoneEnabled(enabled: Boolean) { audioTrack?.setEnabled(enabled) }

    fun stop() {
        try { capturer?.stopCapture() } catch (_: Exception) {}
        capturer?.dispose()
        capturer = null
        localTrack?.dispose()
        localTrack = null
        audioTrack?.dispose()
        audioTrack = null
        audioSource?.dispose()
        audioSource = null
        videoSource?.dispose()
        videoSource = null
        textureHelper?.dispose()
        textureHelper = null
        peer?.close()
        peer?.dispose()
        peer = null
        renderer?.clearImage()
        onStatus("Sharing stopped. Camera is OFF.")
    }

    fun dispose() {
        stop()
        renderer?.release()
        renderer = null
        factory.dispose()
        egl.release()
    }
}
