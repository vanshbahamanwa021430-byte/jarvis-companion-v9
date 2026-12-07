package com.example.device

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import com.example.data.ActionExecutionOutcome
import com.example.data.DeviceTelemetry
import com.example.data.JarvisActionType
import com.example.data.JarvisAiResponse
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors

private const val TAG = "DeviceCommandExecutor"

class DeviceCommandExecutor(context: Context) {

    private val appContext = context.applicationContext
    private val cameraManager = appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val cameraExecutor = Executors.newSingleThreadExecutor()

    @Volatile
    private var torchEnabled: Boolean = false

    @Volatile
    private var flashCameraIdResolved: Boolean = false

    @Volatile
    private var cachedFlashCameraId: String? = null

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            val targetId = cachedFlashCameraId
            if (targetId == null || cameraId == targetId) {
                torchEnabled = enabled
            }
        }
    }

    init {
        // Offload Camera2 HAL IPC off the main thread to prevent first-frame SurfaceSyncGroup stalls.
        cameraExecutor.execute {
            try {
                findFlashCameraId()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    cameraManager?.registerTorchCallback(cameraExecutor, torchCallback)
                } else {
                    cameraManager?.registerTorchCallback(torchCallback, Handler(Looper.getMainLooper()))
                }
            } catch (e: Exception) {
                Log.w(TAG, "Torch callback registration skipped: ${e.message}")
            }
        }
    }

    fun release() {
        cameraExecutor.execute {
            try {
                cameraManager?.unregisterTorchCallback(torchCallback)
            } catch (_: Exception) {
            }
        }
        cameraExecutor.shutdown()
    }

    fun readTelemetry(): DeviceTelemetry {
        val batteryIntent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val rawLevel = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val rawScale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val percent = if (rawLevel >= 0 && rawScale > 0) {
            ((rawLevel * 100f) / rawScale).toInt().coerceIn(0, 100)
        } else {
            100
        }
        val batteryStatus = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = batteryStatus == BatteryManager.BATTERY_STATUS_CHARGING ||
            batteryStatus == BatteryManager.BATTERY_STATUS_FULL

        val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memoryInfo)
        val availRamMb = memoryInfo.availMem / (1024L * 1024L)
        val totalRamMb = (memoryInfo.totalMem / (1024L * 1024L)).coerceAtLeast(1L)

        val storageStats = StatFs(Environment.getDataDirectory().path)
        val freeGb = storageStats.availableBytes / (1024.0 * 1024.0 * 1024.0)
        val totalGb = (storageStats.totalBytes / (1024.0 * 1024.0 * 1024.0)).coerceAtLeast(1.0)

        val maxMusicVol = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
        val curMusicVol = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
        val volPercent = ((curMusicVol * 100f) / maxMusicVol).toInt().coerceIn(0, 100)

        return DeviceTelemetry(
            batteryPercent = percent,
            charging = charging,
            networkLabel = currentNetworkLabel(),
            torchActive = torchEnabled,
            freeRamMb = availRamMb,
            totalRamMb = totalRamMb,
            freeStorageGb = freeGb,
            totalStorageGb = totalGb,
            mediaVolumePercent = volPercent
        )
    }

    fun executeDeviceAction(response: JarvisAiResponse): ActionExecutionOutcome? {
        return when (response.actionType) {
            JarvisActionType.TOGGLE_FLASHLIGHT -> toggleFlashlight(response.booleanFlag)
            JarvisActionType.SET_ALARM -> setAlarm(
                hour = (response.numericValue ?: 7).coerceIn(0, 23),
                minute = (response.secondaryValue ?: 0).coerceIn(0, 59),
                label = response.actionDetail ?: response.actionTarget ?: "Jarvis Alarm"
            )
            JarvisActionType.SET_TIMER -> setTimer(
                seconds = (response.numericValue ?: 300).coerceIn(1, 86400),
                label = response.actionDetail ?: response.actionTarget ?: "Jarvis Timer"
            )
            JarvisActionType.ADJUST_VOLUME -> adjustVolume(
                directive = response.actionTarget,
                percent = response.numericValue,
                mute = response.booleanFlag
            )
            JarvisActionType.OPEN_APP -> openApp(response.actionTarget.orEmpty())
            JarvisActionType.WEB_SEARCH_OR_URL -> openWebOrSearch(response.actionTarget.orEmpty())
            JarvisActionType.DIAL_NUMBER -> openDialer(response.actionTarget.orEmpty())
            JarvisActionType.COMPOSE_SMS -> composeSms(
                recipient = response.actionTarget.orEmpty(),
                body = response.actionDetail.orEmpty()
            )
            JarvisActionType.COMPOSE_EMAIL -> composeEmail(
                recipient = response.actionTarget.orEmpty(),
                subjectAndBody = response.actionDetail.orEmpty()
            )
            JarvisActionType.START_NAVIGATION -> startNavigation(response.actionTarget.orEmpty())
            JarvisActionType.OPEN_SETTINGS -> openSettings(response.actionTarget)
            JarvisActionType.SYSTEM_DIAGNOSTICS -> {
                val stats = readTelemetry()
                ActionExecutionOutcome(
                    tag = "DIAGNOSTICS_OK",
                    summary = "Power ${stats.batteryPercent}% | ${stats.networkLabel} | ${stats.freeRamMb} MB RAM free",
                    succeeded = true
                )
            }
            JarvisActionType.NONE,
            JarvisActionType.CREATE_TASK,
            JarvisActionType.COMPLETE_TASK,
            JarvisActionType.CREATE_NOTE,
            JarvisActionType.DAILY_BRIEFING -> null
        }
    }

    fun toggleFlashlight(desiredState: Boolean? = null): ActionExecutionOutcome {
        val manager = cameraManager ?: return ActionExecutionOutcome(
            tag = "TORCH_MISSING",
            summary = "Camera service unavailable.",
            succeeded = false
        )
        val cameraId = findFlashCameraId() ?: return ActionExecutionOutcome(
            tag = "TORCH_MISSING",
            summary = "No flashlight hardware detected on this device.",
            succeeded = false
        )
        val nextState = desiredState ?: !torchEnabled
        return try {
            manager.setTorchMode(cameraId, nextState)
            torchEnabled = nextState
            ActionExecutionOutcome(
                tag = if (nextState) "FLASHLIGHT_ON" else "FLASHLIGHT_OFF",
                summary = if (nextState) "Flashlight enabled" else "Flashlight disabled",
                succeeded = true
            )
        } catch (e: Exception) {
            Log.e(TAG, "Torch toggle error", e)
            ActionExecutionOutcome(
                tag = "TORCH_BUSY",
                summary = e.localizedMessage ?: "Flashlight hardware currently unavailable.",
                succeeded = false
            )
        }
    }

    fun setAlarm(hour: Int, minute: Int, label: String): ActionExecutionOutcome {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, safeHour)
            putExtra(AlarmClock.EXTRA_MINUTES, safeMinute)
            putExtra(AlarmClock.EXTRA_MESSAGE, label.take(60))
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val clockStr = String.format(Locale.US, "%02d:%02d", safeHour, safeMinute)
        return dispatchIntent(
            intent = intent,
            okTag = "ALARM_$clockStr",
            okSummary = "Alarm requested for $clockStr",
            failTag = "ALARM_UNSUPPORTED",
            failSummary = "No compatible clock app installed for alarms."
        )
    }

    fun setTimer(seconds: Int, label: String): ActionExecutionOutcome {
        val safeSeconds = seconds.coerceIn(1, 86400)
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, safeSeconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, label.take(60))
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val labelDuration = formatDuration(safeSeconds)
        return dispatchIntent(
            intent = intent,
            okTag = "TIMER_${labelDuration.uppercase(Locale.US)}",
            okSummary = "Timer started for $labelDuration",
            failTag = "TIMER_UNSUPPORTED",
            failSummary = "No compatible clock app installed for timers."
        )
    }

    fun adjustVolume(
        directive: String? = null,
        percent: Int? = null,
        mute: Boolean? = null
    ): ActionExecutionOutcome {
        val am = audioManager ?: return ActionExecutionOutcome(
            tag = "AUDIO_MISSING",
            summary = "Audio manager unavailable.",
            succeeded = false
        )
        val stream = AudioManager.STREAM_MUSIC
        val maxVol = am.getStreamMaxVolume(stream).coerceAtLeast(1)
        val cmd = directive?.trim()?.uppercase(Locale.US)

        return try {
            when {
                mute == true || cmd == "MUTE" -> {
                    am.setStreamVolume(stream, 0, AudioManager.FLAG_SHOW_UI)
                    ActionExecutionOutcome("VOLUME_MUTED", "Media audio muted", true)
                }
                cmd == "MAX" -> {
                    am.setStreamVolume(stream, maxVol, AudioManager.FLAG_SHOW_UI)
                    ActionExecutionOutcome("VOLUME_MAX", "Media audio set to 100%", true)
                }
                cmd == "UP" -> {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    val pct = ((am.getStreamVolume(stream) * 100f) / maxVol).toInt()
                    ActionExecutionOutcome("VOLUME_UP", "Media audio raised to $pct%", true)
                }
                cmd == "DOWN" -> {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    val pct = ((am.getStreamVolume(stream) * 100f) / maxVol).toInt()
                    ActionExecutionOutcome("VOLUME_DOWN", "Media audio lowered to $pct%", true)
                }
                percent != null -> {
                    val clamped = percent.coerceIn(0, 100)
                    val idx = ((clamped / 100f) * maxVol).toInt().coerceIn(0, maxVol)
                    am.setStreamVolume(stream, idx, AudioManager.FLAG_SHOW_UI)
                    ActionExecutionOutcome("VOLUME_$clamped%", "Media audio calibrated to $clamped%", true)
                }
                else -> {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
                    val pct = ((am.getStreamVolume(stream) * 100f) / maxVol).toInt()
                    ActionExecutionOutcome("VOLUME_MIXER", "System volume controls displayed ($pct%)", true)
                }
            }
        } catch (_: Exception) {
            ActionExecutionOutcome("VOLUME_BLOCKED", "Volume change restricted by system settings.", false)
        }
    }

    fun openApp(query: String): ActionExecutionOutcome {
        val lower = query.trim().lowercase(Locale.US)
        if (lower.isEmpty()) return openSettings("main")
        if ("setting" in lower) return openSettings("main")
        if ("camera" in lower) {
            val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return dispatchIntent(
                intent = intent,
                okTag = "LAUNCH_CAMERA",
                okSummary = "Camera opened",
                failTag = "CAMERA_MISSING",
                failSummary = "No camera app found."
            )
        }

        val packages = when {
            "youtube" in lower -> listOf("com.google.android.youtube")
            "map" in lower -> listOf("com.google.android.apps.maps")
            "spotify" in lower -> listOf("com.spotify.music")
            "chrome" in lower || "browser" in lower -> listOf("com.android.chrome")
            "whatsapp" in lower -> listOf("com.whatsapp")
            "gmail" in lower || "mail" in lower -> listOf("com.google.android.gm")
            "calendar" in lower -> listOf("com.google.android.calendar")
            "clock" in lower || "alarm" in lower -> listOf("com.google.android.deskclock", "com.android.deskclock")
            "calc" in lower -> listOf("com.google.android.calculator", "com.android.calculator2")
            else -> emptyList()
        }

        val pm = appContext.packageManager
        for (pkg in packages) {
            val launch = pm.getLaunchIntentForPackage(pkg)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                return dispatchIntent(
                    intent = launch,
                    okTag = "APP_LAUNCH",
                    okSummary = "Opened ${query.trim()}",
                    failTag = "APP_ERROR",
                    failSummary = "Failed to open ${query.trim()}."
                )
            }
        }
        return openWebOrSearch(query)
    }

    fun openWebOrSearch(queryOrUrl: String): ActionExecutionOutcome {
        val text = queryOrUrl.trim()
        if (text.isEmpty()) {
            return ActionExecutionOutcome("WEB_EMPTY", "No search query provided.", false)
        }
        val uri = if (text.startsWith("http://", ignoreCase = true) ||
            text.startsWith("https://", ignoreCase = true)
        ) {
            Uri.parse(text)
        } else {
            Uri.parse("https://www.google.com/search?q=${URLEncoder.encode(text, "UTF-8")}")
        }
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return dispatchIntent(
            intent = intent,
            okTag = "WEB_SEARCH",
            okSummary = "Opened browser for \"$text\"",
            failTag = "BROWSER_MISSING",
            failSummary = "No web browser installed."
        )
    }

    fun openDialer(number: String): ActionExecutionOutcome {
        val clean = number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$clean")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return dispatchIntent(
            intent = intent,
            okTag = "DIALER_READY",
            okSummary = if (clean.isNotEmpty()) "Dialer primed for $clean" else "Dialer opened",
            failTag = "DIALER_MISSING",
            failSummary = "No phone dialer found."
        )
    }

    fun composeSms(recipient: String, body: String): ActionExecutionOutcome {
        val digits = recipient.filter { it.isDigit() || it == '+' }
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$digits")).apply {
            putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return dispatchIntent(
            intent = intent,
            okTag = "SMS_DRAFT",
            okSummary = "SMS composer prepared${if (recipient.isNotBlank()) " for $recipient" else ""}",
            failTag = "SMS_MISSING",
            failSummary = "No SMS app available."
        )
    }

    fun composeEmail(recipient: String, subjectAndBody: String): ActionExecutionOutcome {
        val split = subjectAndBody.split("|", limit = 2)
        val subject = split.getOrNull(0)?.trim().orEmpty()
        val body = split.getOrNull(1)?.trim() ?: subject
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${recipient.trim()}")).apply {
            if (subject.isNotEmpty()) putExtra(Intent.EXTRA_SUBJECT, subject)
            if (body.isNotEmpty()) putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return dispatchIntent(
            intent = intent,
            okTag = "EMAIL_DRAFT",
            okSummary = "Email composer prepared${if (recipient.isNotBlank()) " for $recipient" else ""}",
            failTag = "EMAIL_MISSING",
            failSummary = "No email client available."
        )
    }

    fun startNavigation(destination: String): ActionExecutionOutcome {
        val place = destination.trim()
        if (place.isEmpty()) {
            return ActionExecutionOutcome("NAV_EMPTY", "No destination provided.", false)
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${URLEncoder.encode(place, "UTF-8")}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val primary = dispatchIntent(
            intent = intent,
            okTag = "NAV_ROUTE",
            okSummary = "Navigation opened for $place",
            failTag = "MAPS_MISSING",
            failSummary = "Maps unavailable."
        )
        return if (primary.succeeded) primary else openWebOrSearch("directions to $place")
    }

    fun openSettings(panel: String?): ActionExecutionOutcome {
        val key = panel?.trim()?.lowercase(Locale.US).orEmpty()
        val action = when {
            "wifi" in key || "wi-fi" in key || "internet" in key -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Settings.Panel.ACTION_INTERNET_CONNECTIVITY
                } else {
                    Settings.ACTION_WIFI_SETTINGS
                }
            }
            "blue" in key -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" in key || "bright" in key -> Settings.ACTION_DISPLAY_SETTINGS
            "battery" in key || "power" in key -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "sound" in key || "audio" in key -> Settings.ACTION_SOUND_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val label = key.ifEmpty { "system" }.replaceFirstChar { it.uppercase(Locale.US) }
        val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        return dispatchIntent(
            intent = intent,
            okTag = "SETTINGS_${label.uppercase(Locale.US)}",
            okSummary = "$label settings opened",
            failTag = "SETTINGS_UNAVAILABLE",
            failSummary = "Could not open $label settings."
        )
    }

    private fun dispatchIntent(
        intent: Intent,
        okTag: String,
        okSummary: String,
        failTag: String,
        failSummary: String
    ): ActionExecutionOutcome {
        return try {
            appContext.startActivity(intent)
            ActionExecutionOutcome(okTag, okSummary, true)
        } catch (e: Exception) {
            Log.w(TAG, "Dispatch failed ($okTag): ${e.message}")
            ActionExecutionOutcome(failTag, failSummary, false)
        }
    }

    private fun findFlashCameraId(): String? {
        if (flashCameraIdResolved) return cachedFlashCameraId
        val manager = cameraManager ?: return null
        val resolved = try {
            manager.cameraIdList.firstOrNull { id ->
                val chars = manager.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (_: Exception) {
            null
        }
        cachedFlashCameraId = resolved
        flashCameraIdResolved = true
        return resolved
    }

    private fun currentNetworkLabel(): String {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return "Unknown"
        val network = cm.activeNetwork ?: return "Offline"
        val caps = cm.getNetworkCapabilities(network) ?: return "Offline"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Connected"
        }
    }

    private fun formatDuration(totalSeconds: Int): String {
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val secs = totalSeconds % 60
        return buildString {
            if (hours > 0) append("${hours}h ")
            if (minutes > 0) append("${minutes}m ")
            if (secs > 0 || isEmpty()) append("${secs}s")
        }.trim()
    }
}
