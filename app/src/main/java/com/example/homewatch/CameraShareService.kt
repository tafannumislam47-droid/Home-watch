package com.example.homewatch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class CameraShareService : Service() {
    companion object {
        const val ACTION_START = "com.example.homewatch.START"
        const val ACTION_STOP = "com.example.homewatch.STOP"
        const val ACTION_MIC_ON = "com.example.homewatch.MIC_ON"
        const val ACTION_MIC_OFF = "com.example.homewatch.MIC_OFF"
        const val ACTION_VIDEO_ON = "com.example.homewatch.VIDEO_ON"
        const val ACTION_VIDEO_OFF = "com.example.homewatch.VIDEO_OFF"
        const val ACTION_SCREEN_START = "com.example.homewatch.SCREEN_START"
        const val ACTION_SCREEN_STOP = "com.example.homewatch.SCREEN_STOP"
        const val EXTRA_PROJECTION_RESULT = "projection_result"
        const val EXTRA_PROJECTION_DATA = "projection_data"
        const val EXTRA_SESSION_ID = "session_id"
        const val EXTRA_SESSION_TOKEN = "session_token"
        private const val CHANNEL_ID = "home_watch_sharing"
        private const val NOTIFICATION_ID = 4107
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var controller: WebRtcController? = null
    private var sessionId: String? = null
    private var sessionToken: String? = null
    private var pollJob: kotlinx.coroutines.Job? = null
    private var afterId = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startSharing(intent)
            ACTION_STOP -> stopSharing()
            ACTION_MIC_ON -> controller?.setMicrophoneEnabled(true)
            ACTION_MIC_OFF -> controller?.setMicrophoneEnabled(false)
            ACTION_VIDEO_ON -> controller?.setVideoEnabled(true)
            ACTION_VIDEO_OFF -> controller?.setVideoEnabled(false)
            ACTION_SCREEN_START -> startScreenSharing(intent)
            ACTION_SCREEN_STOP -> runCatching { controller?.stopScreenShareAndResumeCamera() }
                .onFailure { stopSharing() }
        }
        return START_NOT_STICKY
    }

    private fun startSharing(intent: Intent) {
        val id = intent.getStringExtra(EXTRA_SESSION_ID) ?: run { stopSelf(); return }
        val token = intent.getStringExtra(EXTRA_SESSION_TOKEN) ?: run { stopSelf(); return }
        if (controller != null) return
        createNotificationChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                buildNotification("Camera and microphone sharing is active"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, buildNotification("Camera and microphone sharing is active"))
        }
        sessionId = id
        sessionToken = token
        try {
            val rtc = WebRtcController(applicationContext, true, { payload ->
                serviceScope.launch { runCatching { SignalApi.send(id, token, payload) } }
            }, { message ->
                getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, buildNotification(message))
            })
            controller = rtc
            rtc.startPublisher()
            pollJob = serviceScope.launch {
                while (isActive) {
                    runCatching { SignalApi.poll(id, token, afterId) }
                        .onSuccess { response ->
                            val signals = response.optJSONArray("signals")
                            if (signals != null) {
                                for (i in 0 until signals.length()) {
                                    val item = signals.getJSONObject(i)
                                    afterId = maxOf(afterId, item.optLong("id"))
                                    if (item.optString("sender_role") == "viewer") {
                                        rtc.handleSignal(item.getJSONObject("payload"))
                                    }
                                }
                            }
                        }
                    delay(1200)
                }
            }
        } catch (_: Exception) {
            stopSharing()
        }
    }

    private fun startScreenSharing(intent: Intent) {
        val resultCode = intent.getIntExtra(EXTRA_PROJECTION_RESULT, android.app.Activity.RESULT_CANCELED)
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_PROJECTION_DATA)
        }
        if (resultCode != android.app.Activity.RESULT_OK || data == null) {
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    buildNotification("Screen sharing is active"),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            }
            controller?.startScreenShare(data)
        } catch (_: Exception) {
            controller?.let { runCatching { it.stopScreenShareAndResumeCamera() } }
        }
    }

    private fun buildNotification(message: String): Notification {
        val stopIntent = Intent(this, CameraShareService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this, 4108, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openPending = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 4109, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("Home Watch — sharing is ON")
            .setContentText(message)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_media_pause, "Stop sharing", stopPending)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Home Watch active sharing", NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Visible status and stop control while camera and microphone sharing is active."
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun stopSharing() {
        pollJob?.cancel()
        pollJob = null
        controller?.dispose()
        controller = null
        val id = sessionId
        val token = sessionToken
        sessionId = null
        sessionToken = null
        if (id != null && token != null) {
            serviceScope.launch { runCatching { SignalApi.close(id, token) } }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        pollJob?.cancel()
        controller?.dispose()
        controller = null
        serviceScope.cancel()
        super.onDestroy()
    }
}
