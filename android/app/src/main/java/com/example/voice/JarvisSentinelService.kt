package com.example.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.ai.JarvisAiEngine
import com.example.data.JarvisActionType
import com.example.data.JarvisFirestoreRepository
import com.example.data.MessageRole
import com.example.data.NoteCategory
import com.example.data.TaskPriority
import com.example.data.VoiceSessionState
import com.example.data.WitLevel
import com.example.device.DeviceCommandExecutor
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private const val SENTINEL_TAG = "JarvisSentinelService"
private const val CHANNEL_ID = "jarvis_sentinel_channel"
private const val NOTIFICATION_ID = 7007

class JarvisSentinelService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var aiEngine: JarvisAiEngine
    private lateinit var deviceExecutor: DeviceCommandExecutor
    private lateinit var repository: JarvisFirestoreRepository

    override fun onCreate() {
        super.onCreate()
        aiEngine = JarvisAiEngine()
        deviceExecutor = DeviceCommandExecutor(this)
        repository = JarvisFirestoreRepository(this)
        JarvisVoiceCoordinator.initialize(this)
        createNotificationChannel()

        JarvisVoiceCoordinator.attachBackgroundCommandHandler { transcript ->
            handleBackgroundVoiceCommand(transcript)
        }

        serviceScope.launch {
            JarvisVoiceCoordinator.voiceState.collectLatest { state ->
                if (JarvisVoiceCoordinator.sentinelRunning.value) {
                    updateNotification(state, JarvisVoiceCoordinator.sentinelPaused.value)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                JarvisVoiceCoordinator.setSentinelState(running = false)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                JarvisVoiceCoordinator.setSentinelState(running = true, paused = true)
                updateNotification(VoiceSessionState.Standby, paused = true)
                return START_STICKY
            }
            ACTION_RESUME, ACTION_START, null -> {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    Log.w(SENTINEL_TAG, "Cannot start microphone foreground service without RECORD_AUDIO")
                    JarvisVoiceCoordinator.setSentinelState(running = false)
                    stopSelf()
                    return START_NOT_STICKY
                }
                val notification = buildNotification(
                    statusText = getString(R.string.sentinel_notif_standby),
                    paused = false
                )
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        startForeground(
                            NOTIFICATION_ID,
                            notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                        )
                    } else {
                        startForeground(NOTIFICATION_ID, notification)
                    }
                    JarvisVoiceCoordinator.setSentinelState(running = true, paused = false)
                } catch (e: Exception) {
                    Log.e(SENTINEL_TAG, "Failed to start foreground sentinel service", e)
                    JarvisVoiceCoordinator.setSentinelState(running = false)
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        JarvisVoiceCoordinator.attachBackgroundCommandHandler(null)
        JarvisVoiceCoordinator.setSentinelState(running = false)
        deviceExecutor.release()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun handleBackgroundVoiceCommand(transcript: String) {
        serviceScope.launch {
            JarvisVoiceCoordinator.markProcessing(transcript)
            val uid = Firebase.auth.currentUser?.uid
            try {
                val telemetry = deviceExecutor.readTelemetry()
                if (!uid.isNullOrBlank()) {
                    repository.addMessage(uid, MessageRole.USER, transcript)
                }
                val response = aiEngine.processCommand(
                    userInput = transcript,
                    witLevel = WitLevel.CLASSIC,
                    telemetry = telemetry,
                    recentMessages = emptyList(),
                    pendingTasks = emptyList()
                )
                val outcome = when (response.actionType) {
                    JarvisActionType.CREATE_TASK -> {
                        if (!uid.isNullOrBlank()) {
                            val title = response.actionTarget ?: transcript
                            repository.addTask(uid, title, TaskPriority.NORMAL, response.actionDetail)
                        }
                        null
                    }
                    JarvisActionType.CREATE_NOTE -> {
                        if (!uid.isNullOrBlank()) {
                            repository.addNote(
                                uid,
                                response.actionTarget ?: "Voice Memo",
                                response.actionDetail ?: transcript,
                                NoteCategory.INTEL
                            )
                        }
                        null
                    }
                    else -> deviceExecutor.executeDeviceAction(response)
                }

                if (!uid.isNullOrBlank()) {
                    repository.addMessage(
                        userId = uid,
                        role = MessageRole.JARVIS,
                        text = response.spokenReply,
                        actionTag = outcome?.tag,
                        actionSummary = outcome?.summary
                    )
                }
                JarvisVoiceCoordinator.speak(response.spokenReply, extendConversation = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(SENTINEL_TAG, "Background sentinel command failed", e)
                JarvisVoiceCoordinator.markError(e.localizedMessage ?: "Command processing interrupted.")
            }
        }
    }

    private fun updateNotification(state: VoiceSessionState, paused: Boolean) {
        val statusText = when {
            paused -> getString(R.string.sentinel_notif_paused)
            state is VoiceSessionState.Listening -> getString(R.string.sentinel_notif_listening)
            state is VoiceSessionState.Speaking -> getString(R.string.sentinel_notif_speaking)
            state is VoiceSessionState.Processing -> "Processing: ${state.transcript.take(40)}"
            else -> getString(R.string.sentinel_notif_standby)
        }
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.notify(NOTIFICATION_ID, buildNotification(statusText, paused))
    }

    private fun buildNotification(statusText: String, paused: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val toggleActionIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, JarvisSentinelService::class.java).apply {
                action = if (paused) ACTION_RESUME else ACTION_PAUSE
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, JarvisSentinelService::class.java).apply {
                action = ACTION_STOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val toggleLabel = if (paused) {
            getString(R.string.sentinel_action_resume)
        } else {
            getString(R.string.sentinel_action_pause)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(getString(R.string.sentinel_notif_title))
            .setContentText(statusText)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, toggleLabel, toggleActionIntent)
            .addAction(0, getString(R.string.sentinel_action_stop), stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.sentinel_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.sentinel_channel_desc)
                setShowBadge(false)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.createNotificationChannel(channel)
        }
    }

    companion object {
        const val ACTION_START = "com.example.voice.ACTION_SENTINEL_START"
        const val ACTION_PAUSE = "com.example.voice.ACTION_SENTINEL_PAUSE"
        const val ACTION_RESUME = "com.example.voice.ACTION_SENTINEL_RESUME"
        const val ACTION_STOP = "com.example.voice.ACTION_SENTINEL_STOP"

        fun start(context: Context) {
            val intent = Intent(context, JarvisSentinelService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, JarvisSentinelService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
                JarvisVoiceCoordinator.setSentinelState(running = false)
            }
        }
    }
}
