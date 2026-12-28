package com.example.homewatch

import android.Manifest
import android.app.Activity
import android.media.projection.MediaProjectionManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.webrtc.SurfaceViewRenderer

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { HomeWatchScreen() } }
    }
}

@Composable
private fun HomeWatchScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Choose a phone role to begin.") }
    var error by remember { mutableStateOf<String?>(null) }
    var pairingCode by remember { mutableStateOf("") }
    var sessionId by remember { mutableStateOf<String?>(null) }
    var sessionToken by remember { mutableStateOf<String?>(null) }
    var ownerMode by remember { mutableStateOf(false) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var controller by remember { mutableStateOf<WebRtcController?>(null) }
    var pendingOwnerStart by remember { mutableStateOf(false) }
    var micEnabled by remember { mutableStateOf(true) }
    var videoEnabled by remember { mutableStateOf(true) }
    var screenSharing by remember { mutableStateOf(false) }
    var afterId by remember { mutableStateOf(0L) }
    var renderer by remember { mutableStateOf(SurfaceViewRenderer(context)) }

    fun stopSession() {
        val id = sessionId
        val token = sessionToken
        val current = controller
        controller = null
        if (ownerMode) context.startService(Intent(context, CameraShareService::class.java).setAction(CameraShareService.ACTION_STOP))
        else if (current != null) current.dispose() else renderer.release()
        renderer = SurfaceViewRenderer(context)
        if (id != null && token != null && ownerMode && current != null) {
            scope.launch(Dispatchers.IO) { runCatching { SignalApi.close(id, token) } }
        }
        sessionId = null
        sessionToken = null
        pairingCode = ""
        qrBitmap = null
        afterId = 0L
        screenSharing = false
        videoEnabled = true
        status = "Sharing stopped. Camera is OFF."
    }

    suspend fun createOwnerSession() {
        try {
            error = null
            status = "Preparing a secure pairing code…"
            val session = withContext(Dispatchers.IO) { SignalApi.create() }
            ownerMode = true
            afterId = 0L
            sessionId = session.id
            sessionToken = session.token
            pairingCode = session.pairingCode.orEmpty()
            qrBitmap = makeQr("HOMEWATCH:${session.pairingCode}")
            val serviceIntent = Intent(context, CameraShareService::class.java).apply {
                action = CameraShareService.ACTION_START
                putExtra(CameraShareService.EXTRA_SESSION_ID, session.id)
                putExtra(CameraShareService.EXTRA_SESSION_TOKEN, session.token)
            }
            androidx.core.content.ContextCompat.startForegroundService(context, serviceIntent)
            status = "Camera and microphone sharing started. Use the ongoing notification to stop."
        } catch (e: Exception) {
            controller?.dispose()
            controller = null
            renderer = SurfaceViewRenderer(context)
            error = e.message ?: "Could not start sharing"
            status = "Camera sharing did not start."
            ownerMode = false
            sessionId = null
            sessionToken = null
            qrBitmap = null
        }
    }

    suspend fun joinViewer(code: String) {
        try {
            error = null
            status = "Checking pairing code…"
            val session = withContext(Dispatchers.IO) { SignalApi.join(code) }
            sessionId = session.id
            sessionToken = session.token
            ownerMode = false
            afterId = 0L
            val rtc = WebRtcController(context, false, { payload ->
                scope.launch(Dispatchers.IO) {
                    runCatching { SignalApi.send(session.id, session.token, payload) }
                        .onFailure { failure -> scope.launch(Dispatchers.Main.immediate) { error = failure.message ?: "Signal could not be sent" } }
                }
            }, { message -> scope.launch(Dispatchers.Main.immediate) { status = message } })
            controller = rtc
            rtc.attachRenderer(renderer)
            rtc.startViewer()
        } catch (e: Exception) {
            controller?.dispose()
            controller = null
            renderer = SurfaceViewRenderer(context)
            error = e.message ?: "Could not join this session"
            status = "Pairing failed."
            sessionId = null
            sessionToken = null
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.CAMERA] == true &&
            grants[Manifest.permission.RECORD_AUDIO] == true
        if (granted && pendingOwnerStart) {
            pendingOwnerStart = false
            scope.launch { createOwnerSession() }
        } else if (!granted) {
            pendingOwnerStart = false
            error = "Camera and microphone permissions are required for audio/video sharing."
        }
    }

    val projectionManager = remember { context.getSystemService(MediaProjectionManager::class.java) }
    val screenCaptureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val screenIntent = Intent(context, CameraShareService::class.java).apply {
                action = CameraShareService.ACTION_SCREEN_START
                putExtra(CameraShareService.EXTRA_PROJECTION_RESULT, result.resultCode)
                putExtra(CameraShareService.EXTRA_PROJECTION_DATA, data)
            }
            context.startService(screenIntent)
            screenSharing = true
            videoEnabled = true
            status = "Screen sharing started. Android will show its screen-capture indicator."
        } else {
            error = "Screen sharing was cancelled. No screen content is being shared."
        }
    }

    val scanner = remember { GmsBarcodeScanning.getClient(context) }

    LaunchedEffect(sessionId, sessionToken, ownerMode) {
        if (ownerMode) return@LaunchedEffect
        val id = sessionId ?: return@LaunchedEffect
        val token = sessionToken ?: return@LaunchedEffect
        while (true) {
            val result = withContext(Dispatchers.IO) {
                runCatching { SignalApi.poll(id, token, afterId) }
            }
            result.onSuccess { response ->
                val signals = response.optJSONArray("signals")
                if (signals != null) {
                    for (i in 0 until signals.length()) {
                        val item = signals.getJSONObject(i)
                        afterId = maxOf(afterId, item.optLong("id"))
                        if (item.optString("sender_role") != if (ownerMode) "owner" else "viewer") {
                            controller?.handleSignal(item.getJSONObject("payload"))
                        }
                    }
                }
            }.onFailure { failure -> error = failure.message ?: "Connection check failed" }
            delay(1500)
        }
    }

    val latestController by rememberUpdatedState(controller)
    val latestRenderer by rememberUpdatedState(renderer)
    DisposableEffect(Unit) {
        onDispose {
            val active = latestController
            if (active != null) active.dispose() else latestRenderer.release()
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Home Watch", style = MaterialTheme.typography.headlineLarge)
            Text("Camera sharing is visible and starts only after the phone owner taps Start sharing.")
            Text(status, style = MaterialTheme.typography.titleMedium)

            if (sessionId == null) {
                Button(
                    onClick = {
                        val cameraGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                        val micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                        if (cameraGranted && micGranted) {
                            scope.launch { createOwnerSession() }
                        } else {
                            pendingOwnerStart = true
                            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Start sharing this phone's camera") }

                Text("Or view a camera from another phone:")
                OutlinedTextField(
                    value = pairingCode,
                    onValueChange = { pairingCode = it.filter { c -> c.isLetterOrDigit() }.uppercase().take(12) },
                    label = { Text("12-character pairing code") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { scope.launch { joinViewer(pairingCode) } },
                        enabled = pairingCode.length == 12,
                        modifier = Modifier.weight(1f)
                    ) { Text("Connect") }
                    OutlinedButton(
                        onClick = {
                            scanner.startScan()
                                .addOnSuccessListener { barcode ->
                                    val raw = barcode.rawValue.orEmpty()
                                    val code = raw.removePrefix("HOMEWATCH:").trim().uppercase()
                                    if (code.matches(Regex("[A-HJ-NP-Z2-9]{12}"))) {
                                        pairingCode = code
                                        scope.launch { joinViewer(code) }
                                    } else error = "That QR code is not a Home Watch pairing code."
                                }
                                .addOnFailureListener { error = it.message ?: "QR scan cancelled or failed" }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Scan QR") }
                }
            } else {
                if (ownerMode) {
                    Text("CAMERA ON — sharing is active on this phone.")
                    Text(if (micEnabled) "MICROPHONE ON — audio is being shared." else "MICROPHONE OFF — no audio is shared.")
                    OutlinedButton(onClick = {
                        micEnabled = !micEnabled
                        val micIntent = Intent(context, CameraShareService::class.java).apply {
                            action = if (micEnabled) CameraShareService.ACTION_MIC_ON else CameraShareService.ACTION_MIC_OFF
                        }
                        context.startService(micIntent)
                    }) { Text(if (micEnabled) "Turn microphone OFF" else "Turn microphone ON") }
                    Text(if (videoEnabled) "VIDEO SHARING ON" else "VIDEO SHARING OFF")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                videoEnabled = !videoEnabled
                                val videoIntent = Intent(context, CameraShareService::class.java).apply {
                                    action = if (videoEnabled) CameraShareService.ACTION_VIDEO_ON else CameraShareService.ACTION_VIDEO_OFF
                                }
                                context.startService(videoIntent)
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (videoEnabled) "Turn video OFF" else "Turn video ON") }
                        OutlinedButton(
                            onClick = {
                                if (screenSharing) {
                                    context.startService(Intent(context, CameraShareService::class.java).setAction(CameraShareService.ACTION_SCREEN_STOP))
                                    screenSharing = false
                                    status = "Camera video sharing resumed."
                                } else {
                                    screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (screenSharing) "Stop screen share" else "Share screen") }
                    }
                    Text("Pairing code: $pairingCode", style = MaterialTheme.typography.titleLarge)
                    qrBitmap?.let { Image(bitmap = it.asImageBitmap(), contentDescription = "Home Watch pairing QR code",
                        modifier = Modifier.fillMaxWidth().height(220.dp)) }
                    Text("Scan this QR on the viewing phone, or enter the code manually.")
                } else {
                    Text("Viewer connected. Waiting for the camera phone to send video.")
                }
                key(renderer) {
                    AndroidView(
                        factory = { renderer },
                        modifier = Modifier.fillMaxWidth().height(280.dp)
                    )
                }
                Button(onClick = { stopSession() }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (ownerMode) "Stop sharing and turn camera off" else "Disconnect")
                }
            }

            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Text(
                "Privacy: the camera phone must be unlocked and its owner must start sharing. " +
                    "The camera indicator stays visible; Stop sharing ends the session. " +
                    "Pairing codes expire after 30 minutes and can be used once.",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                "Network note: live video is LAN-only. Both phones must be connected to the same Wi-Fi; STUN/TURN relay servers are disabled. Internet is still needed for secure pairing and signaling through Supabase.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

private fun makeQr(value: String): Bitmap {
    val matrix = MultiFormatWriter().encode(value, BarcodeFormat.QR_CODE, 520, 520)
    val bitmap = Bitmap.createBitmap(520, 520, Bitmap.Config.RGB_565)
    for (x in 0 until 520) for (y in 0 until 520) {
        bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    }
    return bitmap
}
