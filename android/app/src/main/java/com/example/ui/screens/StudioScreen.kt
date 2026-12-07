package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.ConsentedConversation
import com.example.data.DeviceTelemetry
import com.example.data.MemoryScope
import com.example.data.ProjectMemory
import com.example.data.ResearchGateStatus
import com.example.data.ResearchLedgerEntry
import com.example.data.SubsystemStatus
import com.example.data.WorkshopBuild
import com.example.viewmodel.ConsentedRecorderUiState
import com.example.viewmodel.PrivateSearchUnlock

private data class StudioModeTab(
    val id: String,
    val label: String,
    val icon: ImageVector
)

private val studioTabs = listOf(
    StudioModeTab("build", "Build", Icons.Filled.Build),
    StudioModeTab("monitor", "Monitor", Icons.Filled.MonitorHeart),
    StudioModeTab("research", "Research", Icons.Filled.Science),
    StudioModeTab("memory", "Memory", Icons.Filled.Psychology)
)

@Composable
fun StudioScreen(
    builds: List<WorkshopBuild>,
    isBuilding: Boolean,
    subsystemStatuses: List<SubsystemStatus>,
    telemetry: DeviceTelemetry,
    researchEntries: List<ResearchLedgerEntry>,
    isResearching: Boolean,
    memories: List<ProjectMemory>,
    conversations: List<ConsentedConversation>,
    recorderState: ConsentedRecorderUiState,
    unlockedSearch: PrivateSearchUnlock?,
    onGenerateOrReviseBuild: (String, WorkshopBuild?) -> Unit,
    onDeleteBuild: (String) -> Unit,
    onRefreshTelemetry: () -> Unit,
    onToggleFlashlight: () -> Unit,
    onAdjustVolume: (String) -> Unit,
    onQuickTimer: (Int, String) -> Unit,
    onQuickAlarm: (Int, Int, String) -> Unit,
    onOpenSettings: (String) -> Unit,
    onOpenApp: (String) -> Unit,
    onRunDiagnosticsVoice: () -> Unit,
    onCreateResearch: (String, String) -> Unit,
    onSetResearchGate: (String, ResearchGateStatus) -> Unit,
    onDeleteResearch: (String) -> Unit,
    onAddMemory: (String, String, MemoryScope) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onUpdateRecorderDraft: (String, String, Boolean, Int) -> Unit,
    onStartRecording: () -> Unit,
    onAppendLine: (String, String) -> Unit,
    onStopAndSaveRecording: () -> Unit,
    onCancelRecording: () -> Unit,
    onDeleteConversation: (String) -> Unit,
    onRequestPrivateSearch: (String) -> Unit,
    onClearUnlockedSearch: () -> Unit,
    onOpenApprovals: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    var selectedMode by rememberSaveable { mutableIntStateOf(0) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colorScheme.background),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
        ) {
            Text(
                text = "STUDIO WORKSPACE",
                style = MaterialTheme.typography.headlineMedium,
                color = colorScheme.primary
            )
            Text(
                text = "WORKSHOP BUILD • MONITOR HONESTY • RESEARCH LEDGER • MEMORY",
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.onSurfaceVariant
            )
        }

        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(studioTabs) { index, tab ->
                val selected = selectedMode == index
                FilterChip(
                    selected = selected,
                    onClick = { selectedMode = index },
                    label = { Text(tab.label, style = MaterialTheme.typography.labelMedium) },
                    leadingIcon = { Icon(tab.icon, null, Modifier.size(16.dp)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colorScheme.primaryContainer,
                        selectedLabelColor = colorScheme.onPrimaryContainer,
                        selectedLeadingIconColor = colorScheme.primary
                    ),
                    modifier = Modifier.testTag("studio_mode_${tab.id}")
                )
            }
        }

        when (selectedMode) {
            0 -> StudioBuildPanel(
                builds = builds,
                isBuilding = isBuilding,
                onGenerateOrRevise = onGenerateOrReviseBuild,
                onDeleteBuild = onDeleteBuild,
                modifier = Modifier.weight(1f)
            )
            1 -> StudioMonitorPanel(
                subsystemStatuses = subsystemStatuses,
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
            2 -> StudioResearchPanel(
                entries = researchEntries,
                isResearching = isResearching,
                onCreateResearch = onCreateResearch,
                onSetGate = onSetResearchGate,
                onDeleteEntry = onDeleteResearch,
                modifier = Modifier.weight(1f)
            )
            else -> StudioMemoryPanel(
                memories = memories,
                conversations = conversations,
                recorderState = recorderState,
                unlockedSearch = unlockedSearch,
                onAddMemory = onAddMemory,
                onDeleteMemory = onDeleteMemory,
                onUpdateRecorderDraft = onUpdateRecorderDraft,
                onStartRecording = onStartRecording,
                onAppendLine = onAppendLine,
                onStopAndSaveRecording = onStopAndSaveRecording,
                onCancelRecording = onCancelRecording,
                onDeleteConversation = onDeleteConversation,
                onRequestPrivateSearch = onRequestPrivateSearch,
                onClearUnlockedSearch = onClearUnlockedSearch,
                onOpenApprovals = onOpenApprovals,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
