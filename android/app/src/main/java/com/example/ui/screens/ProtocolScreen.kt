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
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.SendToMobile
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.example.data.DeviceStatus
import com.example.data.HandoffStatus
import com.example.data.JarvisPreferences
import com.example.data.PairedDevice
import com.example.data.SessionHandoff
import com.example.data.WitLevel
import com.example.ui.components.HudPanelCard
import com.example.ui.components.HudSectionHeader
import java.util.Locale

@Composable
fun ProtocolScreen(
    userDisplayName: String?,
    userEmail: String?,
    preferences: JarvisPreferences,
    sentinelRunning: Boolean,
    hasMicPermission: Boolean,
    hasNotificationPermission: Boolean,
    pairedDevices: List<PairedDevice>,
    handoffs: List<SessionHandoff>,
    nowEpochMs: Long,
    onRequestMicPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onToggleSentinel: (Boolean) -> Unit,
    onUpdatePreferences: (Boolean, Boolean, WitLevel, Float, Float) -> Unit,
    onTestVoice: () -> Unit,
    onEnrollCurrentDevice: () -> Unit,
    onRevokeDevice: (String) -> Unit,
    onCreateHandoff: (String) -> Unit,
    onResumeHandoff: (SessionHandoff) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    var sliderRate by remember { mutableFloatStateOf(preferences.speechRate.toFloat()) }
    var sliderPitch by remember { mutableFloatStateOf(preferences.speechPitch.toFloat()) }
    var handoffNote by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(preferences.speechRate, preferences.speechPitch) {
        sliderRate = preferences.speechRate.toFloat().coerceIn(0.75f, 1.35f)
        sliderPitch = preferences.speechPitch.toFloat().coerceIn(0.75f, 1.20f)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
            ) {
                Text(
                    text = "PROTOCOL",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colorScheme.primary
                )
                Text(
                    text = "24/7 SENTINEL, BRITISH VOICE & CLEARANCE SETTINGS",
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant
                )
            }
        }

        // 24/7 Sentinel & Continuous Voice Settings
        item {
            HudPanelCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp),
                borderColor = if (sentinelRunning) {
                    colorScheme.tertiary.copy(alpha = 0.5f)
                } else {
                    colorScheme.outlineVariant
                }
            ) {
                HudSectionHeader(
                    title = "Voice Sentinel & Loop",
                    trailing = if (sentinelRunning) "ACTIVE" else "STANDBY"
                )

                ProtocolToggleRow(
                    icon = Icons.Filled.Hearing,
                    title = "24/7 Wake-Word Sentinel",
                    subtitle = "Runs a persistent microphone foreground service listening for \"Jarvis\" with pause/stop notification controls.",
                    checked = sentinelRunning,
                    onCheckedChange = onToggleSentinel,
                    testTagName = "protocol_sentinel_switch"
                )

                ProtocolToggleRow(
                    icon = Icons.Filled.Mic,
                    title = "Continuous Conversation Loop",
                    subtitle = "Automatically resume listening after Jarvis finishes speaking for hands-free back-and-forth dialogue.",
                    checked = preferences.continuousConversation,
                    onCheckedChange = { enabled ->
                        onUpdatePreferences(
                            enabled,
                            sentinelRunning,
                            preferences.parsedWitLevel,
                            sliderRate,
                            sliderPitch
                        )
                    },
                    testTagName = "protocol_continuous_switch"
                )
            }
        }

        // Butler Wit & British TTS Calibration
        item {
            HudPanelCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
            ) {
                HudSectionHeader(title = "British Butler Calibration", trailing = "EN-GB")
                Text(
                    text = "Dry wit is automatically disabled on approval cards, privacy prompts, and urgent alerts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant
                )

                WitLevel.entries.forEach { level ->
                    val selected = preferences.parsedWitLevel == level
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (selected) colorScheme.primaryContainer else colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            if (selected) colorScheme.primary else colorScheme.outline
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onUpdatePreferences(
                                    preferences.continuousConversation,
                                    sentinelRunning,
                                    level,
                                    sliderRate,
                                    sliderPitch
                                )
                            }
                            .testTag("wit_level_${level.name.lowercase(Locale.US)}")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = level.label.uppercase(),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) colorScheme.primary else colorScheme.onSurface
                            )
                            Text(
                                text = level.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Speech Cadence", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = String.format(Locale.US, "%.2fx", sliderRate),
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.primary
                        )
                    }
                    Slider(
                        value = sliderRate,
                        onValueChange = { sliderRate = it },
                        onValueChangeFinished = {
                            onUpdatePreferences(
                                preferences.continuousConversation,
                                sentinelRunning,
                                preferences.parsedWitLevel,
                                sliderRate,
                                sliderPitch
                            )
                        },
                        valueRange = 0.75f..1.35f,
                        colors = SliderDefaults.colors(
                            thumbColor = colorScheme.primary,
                            activeTrackColor = colorScheme.primary
                        )
                    )
                }

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Vocal Pitch", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = String.format(Locale.US, "%.2f", sliderPitch),
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.primary
                        )
                    }
                    Slider(
                        value = sliderPitch,
                        onValueChange = { sliderPitch = it },
                        onValueChangeFinished = {
                            onUpdatePreferences(
                                preferences.continuousConversation,
                                sentinelRunning,
                                preferences.parsedWitLevel,
                                sliderRate,
                                sliderPitch
                            )
                        },
                        valueRange = 0.75f..1.20f,
                        colors = SliderDefaults.colors(
                            thumbColor = colorScheme.primary,
                            activeTrackColor = colorScheme.primary
                        )
                    )
                }

                Button(
                    onClick = onTestVoice,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorScheme.primaryContainer,
                        contentColor = colorScheme.onPrimaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("test_butler_voice_button")
                ) {
                    Icon(Icons.Filled.RecordVoiceOver, null, Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Test British Voice Calibration")
                }
            }
        }

        // Permissions Matrix
        item {
            HudPanelCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
            ) {
                HudSectionHeader(title = "System Permissions", trailing = "ANDROID OS")

                PermissionStatusRow(
                    icon = Icons.Filled.Mic,
                    title = "Microphone Access",
                    granted = hasMicPermission,
                    onRequest = onRequestMicPermission,
                    testTagName = "perm_mic_button"
                )
                PermissionStatusRow(
                    icon = Icons.Filled.Notifications,
                    title = "Sentinel & Handoff Notifications",
                    granted = hasNotificationPermission,
                    onRequest = onRequestNotificationPermission,
                    testTagName = "perm_notif_button"
                )
            }
        }

        // Paired Devices & Expiring Session Handoff
        item {
            HudPanelCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp),
                borderColor = colorScheme.primary.copy(alpha = 0.35f)
            ) {
                HudSectionHeader(
                    title = "Paired Devices & Session Handoff",
                    trailing = "${pairedDevices.count { it.parsedStatus == DeviceStatus.ACTIVE }} ACTIVE"
                )
                Text(
                    text = "Pairing a device never grants automatic data access. Handoffs expire in 5 minutes and post generic privacy-safe alerts with no private details.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant
                )

                pairedDevices.forEach { dev ->
                    val revoked = dev.parsedStatus == DeviceStatus.REVOKED
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = colorScheme.surface,
                        border = BorderStroke(1.dp, if (revoked) colorScheme.outline else colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Devices, null, tint = if (revoked) colorScheme.onSurfaceVariant else colorScheme.primary, modifier = Modifier.size(18.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(dev.deviceName, style = MaterialTheme.typography.titleSmall)
                                Text("${dev.platform} • ${dev.status}", style = MaterialTheme.typography.labelSmall, color = colorScheme.onSurfaceVariant)
                            }
                            if (!revoked) {
                                OutlinedButton(
                                    onClick = { onRevokeDevice(dev.id) },
                                    border = BorderStroke(1.dp, colorScheme.error.copy(alpha = 0.6f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colorScheme.error),
                                    modifier = Modifier.testTag("revoke_device_${dev.id}")
                                ) {
                                    Text("Revoke", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = onEnrollCurrentDevice,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("enroll_current_device_button")
                ) {
                    Icon(Icons.Filled.PhoneAndroid, null, Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Enroll / Refresh This Android Device")
                }

                OutlinedTextField(
                    value = handoffNote,
                    onValueChange = { handoffNote = it.take(300) },
                    label = { Text("Session context note (optional)") },
                    placeholder = { Text("e.g. Review Workshop Build v2 on phone") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("handoff_note_input")
                )

                Button(
                    onClick = {
                        onCreateHandoff(handoffNote)
                        handoffNote = ""
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("switch_to_android_handoff_button")
                ) {
                    Icon(Icons.Filled.SendToMobile, null, Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Switch to My Android (5m Handoff)")
                }

                handoffs.take(4).forEach { ho ->
                    val status = ho.effectiveStatus(nowEpochMs)
                    val remainingSecs = ((ho.expiresAtEpochMs - nowEpochMs) / 1000L).coerceAtLeast(0L)
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${status.name}${if (status == HandoffStatus.PENDING) " • ${remainingSecs}s" else ""} • ${ho.sourceDevice}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (status == HandoffStatus.PENDING) colorScheme.primary else colorScheme.onSurfaceVariant
                                )
                                Text(ho.sessionSummary, style = MaterialTheme.typography.bodySmall)
                            }
                            if (status == HandoffStatus.PENDING) {
                                Button(
                                    onClick = { onResumeHandoff(ho) },
                                    modifier = Modifier.testTag("resume_handoff_${ho.id}")
                                ) {
                                    Text("Resume", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Operator Profile & Sign Out
        item {
            HudPanelCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
            ) {
                HudSectionHeader(title = "Operator Clearance", trailing = "GOOGLE AUTH")
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.AccountCircle,
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(40.dp)
                    )
                    Column {
                        Text(
                            text = userDisplayName?.takeIf { it.isNotBlank() } ?: "Authorized Operator",
                            style = MaterialTheme.typography.titleMedium,
                            color = colorScheme.onSurface
                        )
                        Text(
                            text = userEmail?.takeIf { it.isNotBlank() } ?: "Cloud Sync Enabled",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }

                OutlinedButton(
                    onClick = onSignOut,
                    border = BorderStroke(1.dp, colorScheme.error.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colorScheme.error),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Logout, null, Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Revoke Session & Sign Out")
                }
            }
        }
    }
}

@Composable
private fun ProtocolToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTagName: String
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (checked) colorScheme.primary else colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = colorScheme.onSurface)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colorScheme.onPrimary,
                checkedTrackColor = colorScheme.primary
            ),
            modifier = Modifier.testTag(testTagName)
        )
    }
}

@Composable
private fun PermissionStatusRow(
    icon: ImageVector,
    title: String,
    granted: Boolean,
    onRequest: () -> Unit,
    testTagName: String
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, null, tint = colorScheme.secondary, modifier = Modifier.size(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (granted) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Filled.CheckCircle, null, tint = colorScheme.primary, modifier = Modifier.size(16.dp))
                Text("GRANTED", style = MaterialTheme.typography.labelSmall, color = colorScheme.primary)
            }
        } else {
            OutlinedButton(
                onClick = onRequest,
                border = BorderStroke(1.dp, colorScheme.tertiary),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colorScheme.tertiary),
                modifier = Modifier.testTag(testTagName)
            ) {
                Icon(Icons.Filled.Warning, null, Modifier.size(14.dp))
                Spacer(Modifier.size(4.dp))
                Text("Grant", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
