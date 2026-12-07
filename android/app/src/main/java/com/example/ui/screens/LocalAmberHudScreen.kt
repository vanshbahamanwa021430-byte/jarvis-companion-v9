package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DeviceTelemetry
import com.example.data.VoiceSessionState
import com.example.device.DeviceCommandExecutor
import com.example.ui.components.ArcCoreVisualizer
import com.example.ui.components.HudPanelCard
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.DarkTitanium
import com.example.ui.theme.ElectricIce
import com.example.ui.theme.HolographicCyan
import com.example.ui.theme.HudOutline
import com.example.ui.theme.IceWhite
import com.example.ui.theme.ObsidianInk
import com.example.ui.theme.SlateCyan
import com.example.ui.theme.SurfacePanel
import com.example.ui.theme.TacticalAmber
import com.example.ui.theme.VoidObsidian
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private data class LocalApprovalItem(
    val id: String,
    val title: String,
    val detail: String,
    val actionKind: String,
    val createdAtMs: Long,
    val expiresAtMs: Long
)

private data class LocalHistoryEntry(
    val title: String,
    val status: String,
    val outcome: String,
    val timeLabel: String
)

private enum class LocalDeskTab(val label: String) {
    REQUESTS("Requests"),
    HISTORY("History"),
    ACTIVITY("Activity"),
    DEVICE("Device")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LocalAmberHudScreen() {
    val context = LocalContext.current
    val executor = remember(context) { DeviceCommandExecutor(context.applicationContext) }
    DisposableEffect(executor) {
        onDispose { executor.release() }
    }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val sessionStartMs = remember { System.currentTimeMillis() }
    var paused by remember { mutableStateOf(false) }
    var killed by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableStateOf(LocalDeskTab.REQUESTS) }
    var telemetry by remember { mutableStateOf(DeviceTelemetry()) }
    var statusNotice by remember { mutableStateOf("Tap the amber core or a quick action below to stage a one-time approval.") }
    var reqCounter by remember { mutableIntStateOf(1) }

    val pendingList = remember { mutableStateListOf<LocalApprovalItem>() }
    val historyList = remember { mutableStateListOf<LocalHistoryEntry>() }
    val activityLog = remember { mutableStateListOf<String>() }

    fun nowClockLabel(): String = SimpleDateFormat("hh:mm:ss a", Locale.getDefault()).format(Date(nowMs))

    LaunchedEffect(Unit) {
        telemetry = runCatching { executor.readTelemetry() }.getOrDefault(DeviceTelemetry())
        activityLog.add("${nowClockLabel()} · Local Amber HUD initialized · zero unused grants")
        while (true) {
            delay(1_000L)
            nowMs = System.currentTimeMillis()
            val expired = pendingList.filter { it.expiresAtMs <= nowMs }
            if (expired.isNotEmpty()) {
                pendingList.removeAll(expired)
                expired.forEach { item ->
                    historyList.add(0, LocalHistoryEntry(item.title, "EXPIRED", "Expired unused — no action ran.", nowClockLabel()))
                    activityLog.add(0, "${nowClockLabel()} · EXPIRED · ${item.title}")
                }
            }
        }
    }

    fun stageAction(title: String, detail: String, kind: String) {
        if (killed) {
            statusNotice = "Kill switch is active. Turn off Kill Switch before staging actions."
            return
        }
        if (paused) {
            statusNotice = "All access is paused. Resume access before staging requests."
            return
        }
        val id = "req-${reqCounter++}"
        val now = System.currentTimeMillis()
        pendingList.add(0, LocalApprovalItem(id, title, detail, kind, now, now + 180_000L))
        activityLog.add(0, "${nowClockLabel()} · PROPOSED · $title")
        statusNotice = "Approval required for: $title"
        selectedTab = LocalDeskTab.REQUESTS
    }

    fun approveOnce(item: LocalApprovalItem) {
        pendingList.remove(item)
        val outcomeText = when (item.actionKind) {
            "flashlight" -> {
                val res = runCatching { executor.toggleFlashlight(null) }.getOrNull()
                telemetry = runCatching { executor.readTelemetry() }.getOrDefault(telemetry)
                res?.summary ?: "Flashlight toggled."
            }
            "timer" -> {
                val res = runCatching { executor.setTimer(300, "Jarvis 5m Timer") }.getOrNull()
                res?.summary ?: "5-minute timer requested."
            }
            "settings" -> {
                val res = runCatching { executor.openSettings(null) }.getOrNull()
                res?.summary ?: "Opened Android Settings."
            }
            else -> {
                telemetry = runCatching { executor.readTelemetry() }.getOrDefault(telemetry)
                "Telemetry refreshed: Battery ${telemetry.batteryPercent}%, ${telemetry.networkLabel}, Free RAM ${telemetry.freeRamMb} MB."
            }
        }
        historyList.add(0, LocalHistoryEntry(item.title, "ALLOWED", outcomeText, nowClockLabel()))
        activityLog.add(0, "${nowClockLabel()} · ALLOWED & EXECUTED · ${item.title}")
        statusNotice = outcomeText
    }

    fun denyRequest(item: LocalApprovalItem) {
        pendingList.remove(item)
        historyList.add(0, LocalHistoryEntry(item.title, "DENIED", "Denied by owner — nothing ran.", nowClockLabel()))
        activityLog.add(0, "${nowClockLabel()} · DENIED · ${item.title}")
        statusNotice = "Denied: ${item.title}"
    }

    val timeStr = remember(nowMs) { SimpleDateFormat("hh:mm:ss a", Locale.getDefault()).format(Date(nowMs)) }
    val dateStr = remember(nowMs) { SimpleDateFormat("EEE, MMM dd", Locale.getDefault()).format(Date(nowMs)).uppercase(Locale.getDefault()) }
    val sessionRemainingSec = remember(nowMs) {
        val elapsed = (nowMs - sessionStartMs) / 1000L
        val mod = 3600L - (elapsed % 3600L)
        mod.coerceAtLeast(0L)
    }
    val sessionCountdown = remember(sessionRemainingSec) {
        val m = sessionRemainingSec / 60L
        val s = sessionRemainingSec % 60L
        String.format(Locale.getDefault(), "%02d:%02d", m, s)
    }
    val greeting = remember(nowMs) {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        when {
            hour < 12 -> "Good morning. All systems online."
            hour < 18 -> "Good afternoon. All systems online."
            else -> "Good evening. All systems online."
        }
    }

    val coreVoiceState: VoiceSessionState = when {
        killed -> VoiceSessionState.Error("Killed")
        pendingList.isNotEmpty() -> VoiceSessionState.Listening(rmsNormalized = 0.55f)
        paused -> VoiceSessionState.Standby
        else -> VoiceSessionState.Standby
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VoidObsidian)
    ) {
        // Subtle amber holographic HUD grid backdrop
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 44.dp.toPx()
            val gridColor = HolographicCyan.copy(alpha = 0.06f)
            var x = 0f
            while (x < size.width) {
                drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                x += step
            }
            var y = 0f
            while (y < size.height) {
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                y += step
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top HUD Header — clean multi-row layout so headings never collapse or collide
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DarkTitanium.copy(alpha = 0.92f), RoundedCornerShape(12.dp))
                    .border(1.dp, HudOutline, RoundedCornerShape(12.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "JARVIS COMPANION",
                        style = MaterialTheme.typography.titleLarge.copy(
                            letterSpacing = 2.sp,
                            lineHeight = 26.sp
                        ),
                        color = IceWhite
                    )
                    Text(
                        text = "V9 · ONE APPROVAL PER ACCESS",
                        style = MaterialTheme.typography.labelSmall.copy(
                            letterSpacing = 1.4.sp,
                            lineHeight = 16.sp
                        ),
                        color = SlateCyan
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = timeStr,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            ),
                            color = HolographicCyan
                        )
                        Text(
                            text = dateStr,
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateCyan
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusChip(
                            text = if (killed) "KILLED" else if (paused) "PAUSED" else "LINK ONLINE",
                            accent = if (killed) AlertCrimson else if (paused) HolographicCyan else TacticalAmber
                        )
                        StatusChip(
                            text = "MODE AUTOMATIC",
                            accent = HolographicCyan
                        )
                    }
                }
            }

            // Center Holographic Amber Core
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    ArcCoreVisualizer(
                        voiceState = coreVoiceState,
                        sentinelActive = !paused && !killed,
                        onTap = {
                            stageAction(
                                title = "Read Device Telemetry",
                                detail = "Inspect battery, memory, storage & network state on this device",
                                kind = "telemetry"
                            )
                        },
                        diameter = 228.dp
                    )
                    Surface(
                        color = VoidObsidian.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, HolographicCyan.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 26.dp)
                    ) {
                        Text(
                            text = when {
                                killed -> "KILLED"
                                paused -> "PAUSED"
                                pendingList.isNotEmpty() -> "AWAITING APPROVAL"
                                else -> "STANDBY"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.6.sp),
                            color = if (killed) AlertCrimson else ElectricIce,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                // 4 Circular Summary Gauges (2x2 clean grid matching final_step_20.png)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HudGaugeCard(
                        count = pendingList.size,
                        label = "PENDING",
                        sublabel = "WAITING FOR YOU",
                        accent = HolographicCyan,
                        modifier = Modifier.weight(1f)
                    )
                    HudGaugeCard(
                        count = if (paused || killed) 0 else 1,
                        label = "RUNNING",
                        sublabel = if (paused || killed) "WORKER PAUSED" else "WORKER AUTOMATIC",
                        accent = HolographicCyan,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HudGaugeCard(
                        count = historyList.count { it.status == "ALLOWED" },
                        label = "APPROVED",
                        sublabel = "ALLOWED ONCE",
                        accent = ElectricIce,
                        modifier = Modifier.weight(1f)
                    )
                    HudGaugeCard(
                        count = historyList.size,
                        label = "HISTORY",
                        sublabel = "CLOSED REQUESTS",
                        accent = TacticalAmber,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = greeting,
                    style = MaterialTheme.typography.headlineMedium.copy(lineHeight = 32.sp),
                    color = IceWhite,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "You decide what Jarvis can access, one request at a time.",
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                    color = SlateCyan,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "SESSION ENDS IN $sessionCountdown",
                    style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.6.sp),
                    color = HolographicCyan
                )
            }

            // Pause All Access & Kill Switch Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        paused = !paused
                        if (paused) {
                            val revoked = pendingList.toList()
                            pendingList.clear()
                            revoked.forEach {
                                historyList.add(0, LocalHistoryEntry(it.title, "REVOKED", "Revoked when access was paused.", nowClockLabel()))
                            }
                            activityLog.add(0, "${nowClockLabel()} · PAUSED · All access paused")
                            statusNotice = "All access paused. Pending requests revoked."
                        } else {
                            killed = false
                            activityLog.add(0, "${nowClockLabel()} · RESUMED · Access resumed")
                            statusNotice = "Access resumed. Every action still needs Allow Once."
                        }
                    },
                    border = BorderStroke(1.dp, if (paused) TacticalAmber else AlertCrimson.copy(alpha = 0.7f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (paused) TacticalAmber.copy(alpha = 0.14f) else AlertCrimson.copy(alpha = 0.14f),
                        contentColor = if (paused) TacticalAmber else AlertCrimson
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = if (paused) "RESUME ACCESS" else "PAUSE ALL ACCESS",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
                OutlinedButton(
                    onClick = {
                        killed = !killed
                        if (killed) {
                            paused = true
                            pendingList.clear()
                            activityLog.add(0, "${nowClockLabel()} · KILL SWITCH ENGAGED")
                            statusNotice = "Kill switch active — all operations halted."
                        } else {
                            paused = false
                            activityLog.add(0, "${nowClockLabel()} · KILL SWITCH CLEARED")
                            statusNotice = "Kill switch cleared. Systems back online."
                        }
                    },
                    border = BorderStroke(1.dp, AlertCrimson),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (killed) AlertCrimson else AlertCrimson.copy(alpha = 0.12f),
                        contentColor = if (killed) ObsidianInk else AlertCrimson
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(0.75f)
                ) {
                    Text(
                        text = if (killed) "RESET KILL" else "KILL SWITCH",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
            }

            // Live Notice Banner
            HudPanelCard(
                borderColor = HolographicCyan.copy(alpha = 0.35f),
                containerColor = SurfacePanel
            ) {
                Text(
                    text = statusNotice,
                    style = MaterialTheme.typography.bodyMedium,
                    color = IceWhite
                )
            }

            // Desk Tabs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LocalDeskTab.entries.forEach { tab ->
                    val active = tab == selectedTab
                    Surface(
                        color = if (active) HolographicCyan.copy(alpha = 0.18f) else DarkTitanium,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (active) HolographicCyan else HudOutline),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { selectedTab = tab }
                    ) {
                        Text(
                            text = if (tab == LocalDeskTab.REQUESTS && pendingList.isNotEmpty()) "${tab.label} (${pendingList.size})" else tab.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (active) HolographicCyan else SlateCyan,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp)
                        )
                    }
                }
            }

            // Tab Content
            when (selectedTab) {
                LocalDeskTab.REQUESTS -> {
                    HudPanelCard(borderColor = HudOutline, containerColor = SurfacePanel) {
                        Text(
                            text = "QUICK DEVICE ACTIONS (REQUIRES ALLOW ONCE)",
                            style = MaterialTheme.typography.titleSmall,
                            color = HolographicCyan
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            QuickStageButton("Flashlight") {
                                stageAction("Toggle Flashlight", "Toggle camera torch on this phone", "flashlight")
                            }
                            QuickStageButton("5m Timer") {
                                stageAction("Set 5-Minute Timer", "Start a 5-minute countdown timer", "timer")
                            }
                            QuickStageButton("Settings") {
                                stageAction("Open Settings", "Launch Android system settings", "settings")
                            }
                            QuickStageButton("Diagnostics") {
                                stageAction("Read Telemetry", "Check battery, RAM, storage & network", "telemetry")
                            }
                        }
                    }

                    if (pendingList.isEmpty()) {
                        HudPanelCard(borderColor = HudOutline, containerColor = DarkTitanium) {
                            Text(
                                text = "Permission queue · 0 pending",
                                style = MaterialTheme.typography.titleMedium,
                                color = IceWhite
                            )
                            Text(
                                text = "No requests waiting. Tap the amber core or a quick action above to stage a one-time approval.",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateCyan
                            )
                        }
                    } else {
                        pendingList.forEach { item ->
                            val secs = ((item.expiresAtMs - nowMs) / 1000L).coerceAtLeast(0L)
                            HudPanelCard(
                                borderColor = HolographicCyan.copy(alpha = 0.7f),
                                containerColor = SurfacePanel
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = IceWhite
                                    )
                                    Text(
                                        text = "${secs}s",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = HolographicCyan
                                    )
                                }
                                Text(
                                    text = item.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateCyan
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = { approveOnce(item) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = HolographicCyan,
                                            contentColor = ObsidianInk
                                        ),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Allow Once", fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = { denyRequest(item) },
                                        border = BorderStroke(1.dp, AlertCrimson),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AlertCrimson),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Deny")
                                    }
                                }
                            }
                        }
                    }
                }

                LocalDeskTab.HISTORY -> {
                    if (historyList.isEmpty()) {
                        HudPanelCard(borderColor = HudOutline, containerColor = DarkTitanium) {
                            Text("No closed requests yet.", style = MaterialTheme.typography.bodyMedium, color = SlateCyan)
                        }
                    } else {
                        historyList.forEach { h ->
                            HudPanelCard(borderColor = HudOutline, containerColor = SurfacePanel) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(h.title, style = MaterialTheme.typography.titleMedium, color = IceWhite)
                                    StatusChip(
                                        text = h.status,
                                        accent = if (h.status == "ALLOWED") TacticalAmber else AlertCrimson
                                    )
                                }
                                Text(h.outcome, style = MaterialTheme.typography.bodySmall, color = SlateCyan)
                                Text(h.timeLabel, style = MaterialTheme.typography.labelSmall, color = SlateCyan)
                            }
                        }
                    }
                }

                LocalDeskTab.ACTIVITY -> {
                    HudPanelCard(borderColor = HudOutline, containerColor = SurfacePanel) {
                        Text("AUDIT TRAIL", style = MaterialTheme.typography.titleSmall, color = HolographicCyan)
                        activityLog.take(20).forEach { line ->
                            Text(line, style = MaterialTheme.typography.labelSmall, color = IceWhite)
                        }
                    }
                }

                LocalDeskTab.DEVICE -> {
                    HudPanelCard(borderColor = HudOutline, containerColor = SurfacePanel) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("LIVE ANDROID TELEMETRY", style = MaterialTheme.typography.titleSmall, color = HolographicCyan)
                            OutlinedButton(
                                onClick = {
                                    telemetry = runCatching { executor.readTelemetry() }.getOrDefault(telemetry)
                                    statusNotice = "Device telemetry refreshed."
                                },
                                border = BorderStroke(1.dp, HolographicCyan.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Refresh", color = HolographicCyan)
                            }
                        }
                        TelemetryRow("Battery", "${telemetry.batteryPercent}% ${if (telemetry.charging) "(Charging)" else "(Discharging)"}")
                        TelemetryRow("Network", telemetry.networkLabel)
                        TelemetryRow("RAM", "${telemetry.freeRamMb} MB free / ${telemetry.totalRamMb} MB")
                        TelemetryRow("Storage", String.format(Locale.getDefault(), "%.1f GB free / %.1f GB", telemetry.freeStorageGb, telemetry.totalStorageGb))
                        TelemetryRow("Media Volume", "${telemetry.mediaVolumePercent}%")
                        TelemetryRow("Flashlight", if (telemetry.torchActive) "ON" else "OFF")
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun StatusChip(text: String, accent: Color) {
    Surface(
        color = accent.copy(alpha = 0.14f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.7f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.sp),
            color = accent,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun HudGaugeCard(
    count: Int,
    label: String,
    sublabel: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SurfacePanel.copy(alpha = 0.85f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, HudOutline),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(44.dp)) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        color = accent.copy(alpha = 0.22f),
                        style = Stroke(width = 3.dp.toPx())
                    )
                    drawArc(
                        color = accent,
                        startAngle = -90f,
                        sweepAngle = if (count > 0) 240f else 45f,
                        useCenter = false,
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = accent
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.sp),
                    color = IceWhite
                )
                Text(
                    text = sublabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateCyan
                )
            }
        }
    }
}

@Composable
private fun QuickStageButton(label: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, HolographicCyan.copy(alpha = 0.6f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = HolographicCyan.copy(alpha = 0.1f),
            contentColor = ElectricIce
        ),
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(text = label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun TelemetryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = SlateCyan)
        Text(value, style = MaterialTheme.typography.labelMedium, color = IceWhite)
    }
}
