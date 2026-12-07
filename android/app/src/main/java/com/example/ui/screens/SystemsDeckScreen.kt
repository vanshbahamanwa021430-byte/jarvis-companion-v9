package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DeviceTelemetry
import com.example.ui.components.HudPanelCard
import com.example.ui.components.HudSectionHeader
import java.util.Locale

@Composable
fun SystemsDeckScreen(
    telemetry: DeviceTelemetry,
    onRefreshTelemetry: () -> Unit,
    onToggleFlashlight: () -> Unit,
    onAdjustVolume: (String) -> Unit,
    onQuickTimer: (Int, String) -> Unit,
    onQuickAlarm: (Int, Int, String) -> Unit,
    onOpenSettings: (String) -> Unit,
    onOpenApp: (String) -> Unit,
    onRunDiagnosticsVoice: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val ramUsedFraction = if (telemetry.totalRamMb > 0L) {
        ((telemetry.totalRamMb - telemetry.freeRamMb).toFloat() / telemetry.totalRamMb.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val storageUsedFraction = if (telemetry.totalStorageGb > 0.0) {
        ((telemetry.totalStorageGb - telemetry.freeStorageGb) / telemetry.totalStorageGb).toFloat().coerceIn(0f, 1f)
    } else 0f

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "SYSTEMS DECK",
                        style = MaterialTheme.typography.headlineMedium,
                        color = colorScheme.primary
                    )
                    Text(
                        text = "LIVE DEVICE TELEMETRY & HARDWARE CONTROL",
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onRefreshTelemetry,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("refresh_telemetry_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh_telemetry),
                        tint = colorScheme.primary
                    )
                }
            }
        }

        // Live Telemetry Panel
        item {
            HudPanelCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp),
                borderColor = colorScheme.primary.copy(alpha = 0.3f)
            ) {
                HudSectionHeader(
                    title = "Hardware Telemetry",
                    trailing = telemetry.networkLabel.uppercase()
                )

                TelemetryGaugeRow(
                    icon = if (telemetry.charging) Icons.Filled.BatteryChargingFull else Icons.Filled.BatteryStd,
                    label = if (telemetry.charging) "Power Core (Charging)" else "Power Core",
                    valueText = "${telemetry.batteryPercent}%",
                    progress = telemetry.batteryPercent / 100f,
                    highlightAmber = telemetry.batteryPercent <= 20
                )

                TelemetryGaugeRow(
                    icon = Icons.Filled.Memory,
                    label = "Memory Allocation",
                    valueText = "${telemetry.freeRamMb} MB FREE",
                    progress = ramUsedFraction
                )

                TelemetryGaugeRow(
                    icon = Icons.Filled.Storage,
                    label = "Storage Array",
                    valueText = String.format(Locale.US, "%.1f GB FREE", telemetry.freeStorageGb),
                    progress = storageUsedFraction
                )

                TelemetryGaugeRow(
                    icon = Icons.Filled.VolumeUp,
                    label = "Media Audio Output",
                    valueText = "${telemetry.mediaVolumePercent}%",
                    progress = telemetry.mediaVolumePercent / 100f
                )

                Spacer(modifier = Modifier.height(2.dp))

                Button(
                    onClick = onRunDiagnosticsVoice,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorScheme.primaryContainer,
                        contentColor = colorScheme.onPrimaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("run_diagnostics_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.MonitorHeart,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Run Spoken System Diagnostics", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // Hardware Controls
        item {
            HudPanelCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
            ) {
                HudSectionHeader(title = "Direct Hardware Actuators", trailing = "REAL-TIME")

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CommandTile(
                        icon = if (telemetry.torchActive) Icons.Filled.FlashlightOn else Icons.Filled.FlashlightOff,
                        title = if (telemetry.torchActive) "Torch ON" else "Torch OFF",
                        subtitle = "Rear LED",
                        highlighted = telemetry.torchActive,
                        onClick = onToggleFlashlight,
                        testTagName = "cmd_toggle_torch",
                        modifier = Modifier.weight(1f)
                    )
                    CommandTile(
                        icon = Icons.Filled.Timer,
                        title = "5 Min Timer",
                        subtitle = "Clock intent",
                        onClick = { onQuickTimer(300, "Jarvis 5m Timer") },
                        testTagName = "cmd_quick_timer",
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CommandTile(
                        icon = Icons.Filled.VolumeDown,
                        title = "Vol -",
                        subtitle = "Lower",
                        onClick = { onAdjustVolume("DOWN") },
                        testTagName = "cmd_vol_down",
                        modifier = Modifier.weight(1f)
                    )
                    CommandTile(
                        icon = Icons.Filled.VolumeOff,
                        title = "Mute",
                        subtitle = "Silence",
                        onClick = { onAdjustVolume("MUTE") },
                        testTagName = "cmd_vol_mute",
                        modifier = Modifier.weight(1f)
                    )
                    CommandTile(
                        icon = Icons.Filled.VolumeUp,
                        title = "Vol +",
                        subtitle = "Raise",
                        onClick = { onAdjustVolume("UP") },
                        testTagName = "cmd_vol_up",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // System Intents & Apps
        item {
            HudPanelCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
            ) {
                HudSectionHeader(title = "System Panels & Dispatch", trailing = "INTENTS")

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CommandTile(
                        icon = Icons.Filled.Wifi,
                        title = "Internet",
                        subtitle = "Connectivity",
                        onClick = { onOpenSettings("wifi") },
                        testTagName = "cmd_settings_wifi",
                        modifier = Modifier.weight(1f)
                    )
                    CommandTile(
                        icon = Icons.Filled.Bluetooth,
                        title = "Bluetooth",
                        subtitle = "Pairings",
                        onClick = { onOpenSettings("bluetooth") },
                        testTagName = "cmd_settings_bt",
                        modifier = Modifier.weight(1f)
                    )
                    CommandTile(
                        icon = Icons.Filled.Settings,
                        title = "Settings",
                        subtitle = "Device OS",
                        onClick = { onOpenSettings("main") },
                        testTagName = "cmd_settings_main",
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CommandTile(
                        icon = Icons.Filled.Alarm,
                        title = "07:00 Alarm",
                        subtitle = "Morning",
                        onClick = { onQuickAlarm(7, 0, "Jarvis Morning Wakeup") },
                        testTagName = "cmd_morning_alarm",
                        modifier = Modifier.weight(1f)
                    )
                    CommandTile(
                        icon = Icons.Filled.CameraAlt,
                        title = "Camera",
                        subtitle = "Optical",
                        onClick = { onOpenApp("camera") },
                        testTagName = "cmd_open_camera",
                        modifier = Modifier.weight(1f)
                    )
                    CommandTile(
                        icon = Icons.Filled.Map,
                        title = "Maps",
                        subtitle = "Navigation",
                        onClick = { onOpenApp("maps") },
                        testTagName = "cmd_open_maps",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryGaugeRow(
    icon: ImageVector,
    label: String,
    valueText: String,
    progress: Float,
    highlightAmber: Boolean = false
) {
    val colorScheme = MaterialTheme.colorScheme
    val barColor = if (highlightAmber) colorScheme.tertiary else colorScheme.primary

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = barColor,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurface
                )
            }
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = barColor
            )
        }
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            color = barColor,
            trackColor = colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
        )
    }
}

@Composable
private fun CommandTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTagName: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false
) {
    val colorScheme = MaterialTheme.colorScheme
    val border = if (highlighted) colorScheme.tertiary else colorScheme.outlineVariant
    val bg = if (highlighted) colorScheme.tertiaryContainer else colorScheme.surface

    Surface(
        shape = MaterialTheme.shapes.small,
        color = bg,
        border = BorderStroke(1.dp, border),
        modifier = modifier
            .clickable(onClick = onClick)
            .testTag(testTagName)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (highlighted) colorScheme.tertiary else colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}
