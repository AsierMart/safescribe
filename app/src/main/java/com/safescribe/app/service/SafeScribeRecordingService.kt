package com.safescribe.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.safescribe.app.MainActivity
import com.safescribe.app.R
import com.safescribe.app.SafeScribeApp
import com.safescribe.app.recording.CrashSafeAudioRecorder
import com.safescribe.app.recording.RecorderTelemetry
import com.safescribe.app.storage.LocalChunkSink
import com.safescribe.app.storage.SessionCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

object RecordingServiceBus {
    private val _telemetry = MutableStateFlow(RecorderTelemetry())
    val telemetry: StateFlow<RecorderTelemetry> = _telemetry.asStateFlow()

    private val _lastCompletedSessionId = MutableStateFlow<String?>(null)
    val lastCompletedSessionId: StateFlow<String?> = _lastCompletedSessionId.asStateFlow()

    internal fun publishTelemetry(value: RecorderTelemetry) {
        _telemetry.value = value
    }

    internal fun publishCompletedSession(sessionId: String) {
        _lastCompletedSessionId.value = sessionId
    }

    fun clearCompletedSessionEvent() {
        _lastCompletedSessionId.value = null
    }
}

class SafeScribeRecordingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var recorder: CrashSafeAudioRecorder
    private var telemetryJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        recorder = CrashSafeAudioRecorder(LocalChunkSink())
        telemetryJob = serviceScope.launch {
            recorder.telemetry.collect { t ->
                RecordingServiceBus.publishTelemetry(t)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (!recorder.isRecording) {
                    val title = intent.getStringExtra(EXTRA_TITLE)
                    val category = SessionCategory.fromCode(intent.getStringExtra(EXTRA_CATEGORY))
                    startForegroundRecording(title, category)
                }
            }
            ACTION_TOGGLE_PAUSE -> {
                if (recorder.isRecording) {
                    val paused = recorder.togglePause()
                    updateNotification(paused = paused)
                }
            }
            ACTION_STOP -> {
                stopRecordingAndService()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundRecording(title: String?, category: SessionCategory) {
        val notification = buildNotification(paused = false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        acquireWakeLock()

        val repo = (application as SafeScribeApp).recordingRepository
        val handle = repo.createNewSession(title = title, category = category)
        recorder.start(
            session = handle,
            chunkDurationSec = 10,
            fsyncIntervalMs = 2000L,
            onFinished = { _, finishedId ->
                RecordingServiceBus.publishCompletedSession(finishedId)
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        )
    }

    private fun stopRecordingAndService() {
        serviceScope.launch(Dispatchers.IO) {
            recorder.stop()
        }
    }

    private fun updateNotification(paused: Boolean) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(paused))
    }

    private fun buildNotification(paused: Boolean): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            this,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, SafeScribeRecordingService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPi = PendingIntent.getService(
            this,
            101,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = Intent(this, SafeScribeRecordingService::class.java).apply {
            action = ACTION_TOGGLE_PAUSE
        }
        val pausePi = PendingIntent.getService(
            this,
            102,
            pauseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (paused) {
            getString(R.string.notif_recording_paused_title)
        } else {
            getString(R.string.notif_recording_active_title)
        }
        val text = getString(R.string.notif_recording_subtitle)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mic)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPi)
            .addAction(
                0,
                if (paused) getString(R.string.action_resume) else getString(R.string.action_pause),
                pausePi
            )
            .addAction(0, getString(R.string.action_stop), stopPi)
            .build()
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SafeScribe::RecordingWakeLock").apply {
            acquire(6L * 60L * 60L * 1000L) // up to 6 hours continuous class/meeting
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    override fun onDestroy() {
        telemetryJob?.cancel()
        if (::recorder.isInitialized && recorder.isRecording) {
            recorder.stop()
        }
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "safescribe_recording"
        private const val NOTIFICATION_ID = 4201

        const val ACTION_START = "com.safescribe.app.action.START_RECORDING"
        const val ACTION_TOGGLE_PAUSE = "com.safescribe.app.action.TOGGLE_PAUSE"
        const val ACTION_STOP = "com.safescribe.app.action.STOP_RECORDING"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_CATEGORY = "extra_category"

        fun startRecording(context: Context, title: String?, category: SessionCategory) {
            val intent = Intent(context, SafeScribeRecordingService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_CATEGORY, category.code)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun togglePause(context: Context) {
            val intent = Intent(context, SafeScribeRecordingService::class.java).apply {
                action = ACTION_TOGGLE_PAUSE
            }
            context.startService(intent)
        }

        fun stopRecording(context: Context) {
            val intent = Intent(context, SafeScribeRecordingService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
