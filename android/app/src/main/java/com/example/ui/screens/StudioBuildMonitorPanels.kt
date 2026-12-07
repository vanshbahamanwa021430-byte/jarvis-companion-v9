package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.BuildCheckStatus
import com.example.data.DeviceTelemetry
import com.example.data.SubsystemHealth
import com.example.data.SubsystemStatus
import com.example.data.WorkshopBuild
import com.example.ui.components.HudPanelCard
import com.example.ui.components.HudSectionHeader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun StudioBuildPanel(
    builds: List<WorkshopBuild>,
    isBuilding: Boolean,
    onGenerateOrRevise: (String, WorkshopBuild?) -> Unit,
    onDeleteBuild: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    var briefInput by rememberSaveable { mutableStateOf("") }
    var activeRevisionTargetId by rememberSaveable { mutableStateOf<String?>(null) }
    val targetBuild = builds.firstOrNull { it.id == activeRevisionTargetId }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            HudPanelCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp),
                borderColor = colorScheme.primary.copy(alpha = 0.4f)
            ) {
                HudSectionHeader(
                    title = if (targetBuild == null) "Workshop Build Mode" else "Revise: ${targetBuild.title}",
                    trailing = if (targetBuild == null) "NEW ARTIFACT" else "v${targetBuild.revisionNumber} -> v${targetBuild.revisionNumber + 1}"
                )
                OutlinedTextField(
                    value = briefInput,
                    onValueChange = { briefInput = it.take(1000) },
                    label = {
                        Text(
                            if (targetBuild == null) "Describe what to build"
                            else "Shorthand revision request"
                        )
                    },
                    placeholder = {
                        Text(
                            if (targetBuild == null) "e.g. Build a Kotlin rate limiter with unit checks"
                            else "e.g. Add burst allowance and clearer error types"
                        )
                    },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("build_brief_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            val text = briefInput.trim()
                            if (text.isNotEmpty()) {
                                onGenerateOrRevise(text, targetBuild)
                                briefInput = ""
                                activeRevisionTargetId = null
                            }
                        },
                        enabled = !isBuilding && briefInput.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("generate_build_button")
                    ) {
                        if (isBuilding) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = colorScheme.onPrimary
                            )
                            Spacer(Modifier.size(8.dp))
                            Text("Building & Verifying…")
                        } else {
                            Icon(Icons.Filled.Build, null, Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(if (targetBuild == null) "Generate Build" else "Apply Revision")
                        }
                    }
                    if (targetBuild != null) {
                        OutlinedButton(
                            onClick = { activeRevisionTargetId = null },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("New")
                        }
                    }
                }
            }
        }

        if (builds.isEmpty()) {
            item {
                HudPanelCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                ) {
                    Text(
                        text = "No Workshop builds yet. Enter a mobile brief above to generate a stack, acceptance checks, code artifact, and before/after revision diff.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(builds, key = { it.id }) { build ->
                WorkshopBuildCard(
                    build = build,
                    onRevise = { activeRevisionTargetId = build.id },
                    onDelete = {
                        if (activeRevisionTargetId == build.id) activeRevisionTargetId = null
                        onDeleteBuild(build.id)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                )
            }
        }
    }
}

@Composable
private fun WorkshopBuildCard(
    build: WorkshopBuild,
    onRevise: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    var showCode by rememberSaveable(build.id) { mutableStateOf(false) }
    val passed = build.parsedCheckStatus == BuildCheckStatus.PASS

    HudPanelCard(
        modifier = modifier.testTag("build_card_${build.id}"),
        borderColor = if (passed) colorScheme.primary.copy(alpha = 0.45f) else colorScheme.tertiary
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "REV v${build.revisionNumber} • ${build.stack} • CHECKS ${build.checkStatus}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (passed) colorScheme.primary else colorScheme.tertiary
                )
                Text(
                    text = build.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colorScheme.onSurface
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = stringResource(R.string.cd_delete_item),
                    tint = colorScheme.onSurfaceVariant
                )
            }
        }

        Text("Diff Summary: ${build.diffSummary}", style = MaterialTheme.typography.bodySmall, color = colorScheme.onSurface)
        Text("Acceptance Checks:\n${build.acceptanceChecks}", style = MaterialTheme.typography.bodySmall, color = colorScheme.onSurfaceVariant)
        Text("Verification Report: ${build.checkReport}", style = MaterialTheme.typography.bodySmall, color = if (passed) colorScheme.primary else colorScheme.tertiary)

        if (showCode) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = colorScheme.background,
                border = BorderStroke(1.dp, colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = build.artifactCode,
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurface,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { showCode = !showCode },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("toggle_code_${build.id}")
            ) {
                Icon(Icons.Filled.Code, null, Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text(if (showCode) "Hide Code" else "Inspect Code")
            }
            Button(
                onClick = onRevise,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("revise_build_${build.id}")
            ) {
                Text("Revise Artifact")
            }
        }
    }
}

@Composable
fun StudioMonitorPanel(
    subsystemStatuses: List<SubsystemStatus>,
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
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colorScheme.background),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HudPanelCard(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            borderColor = colorScheme.primary.copy(alpha = 0.35f)
        ) {
            HudSectionHeader(title = "Subsystem Honesty Board", trailing = "NO FAKE HEALTH")
            subsystemStatuses.forEach { sub ->
                val (accent, icon) = when (sub.health) {
                    SubsystemHealth.HEALTHY -> colorScheme.primary to Icons.Filled.CheckCircle
                    SubsystemHealth.STALE -> colorScheme.tertiary to Icons.Filled.Warning
                    SubsystemHealth.UNAVAILABLE -> colorScheme.error to Icons.Filled.ErrorOutline
                }
                val checkedTime = if (sub.lastCheckedEpochMs == 0L) {
                    "Never"
                } else {
                    SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(sub.lastCheckedEpochMs))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(icon, null, tint = accent, modifier = Modifier.size(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${sub.name} • ${sub.health.label}", style = MaterialTheme.typography.labelMedium, color = accent)
                        Text("${sub.detail} (checked $checkedTime)", style = MaterialTheme.typography.bodySmall, color = colorScheme.onSurfaceVariant)
                        if (!sub.nextAction.isNullOrBlank()) {
                            Text("Next: ${sub.nextAction}", style = MaterialTheme.typography.labelSmall, color = colorScheme.onSurface)
                        }
                    }
                }
            }
        }

        SystemsDeckScreen(
            telemetry = telemetry,
            onRefreshTelemetry = onRefreshTelemetry,
            onToggleFlashlight = onToggleFlashlight,
            onAdjustVolume = onAdjustVolume,
            onQuickTimer = onQuickTimer,
            onQuickAlarm = onQuickAlarm,
            onOpenSettings = onOpenSettings,
            onOpenApp = onOpenApp,
            onRunDiagnosticsVoice = onRunDiagnosticsVoice,
            modifier = Modifier.weight(1f)
        )
    }
}
