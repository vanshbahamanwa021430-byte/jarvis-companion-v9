package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import com.example.data.ConsentedConversation
import com.example.data.MemoryScope
import com.example.data.ProjectMemory
import com.example.data.ResearchGateStatus
import com.example.data.ResearchLedgerEntry
import com.example.ui.components.HudPanelCard
import com.example.ui.components.HudSectionHeader
import com.example.viewmodel.ConsentedRecorderUiState
import com.example.viewmodel.PrivateSearchUnlock

@Composable
fun StudioResearchPanel(
    entries: List<ResearchLedgerEntry>,
    isResearching: Boolean,
    onCreateResearch: (String, String) -> Unit,
    onSetGate: (String, ResearchGateStatus) -> Unit,
    onDeleteEntry: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    var topic by rememberSaveable { mutableStateOf("") }
    var inputs by rememberSaveable { mutableStateOf("") }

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
                HudSectionHeader(title = "Research Mode Ledger", trailing = "UNCERTAINTY-FIRST")
                OutlinedTextField(
                    value = topic,
                    onValueChange = { topic = it.take(200) },
                    label = { Text("Experiment / Research topic") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("research_topic_input")
                )
                OutlinedTextField(
                    value = inputs,
                    onValueChange = { inputs = it.take(1500) },
                    label = { Text("Observed clues, data, or constraints") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("research_inputs_field")
                )
                Button(
                    onClick = {
                        onCreateResearch(topic, inputs)
                        topic = ""
                        inputs = ""
                    },
                    enabled = !isResearching && topic.isNotBlank() && inputs.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("run_research_button")
                ) {
                    if (isResearching) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = colorScheme.onPrimary)
                        Spacer(Modifier.size(8.dp))
                        Text("Compiling Experiment Ledger…")
                    } else {
                        Icon(Icons.Filled.Science, null, Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("Log Experiment & Analyze")
                    }
                }
            }
        }

        if (entries.isEmpty()) {
            item {
                HudPanelCard(modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp)) {
                    Text(
                        text = "No research entries yet. Record inputs above to generate hypotheses, observed findings, calibrated confidence, explicit uncertainties, and a Proceed/Stop gate.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(entries, key = { it.id }) { entry ->
                ResearchLedgerCard(
                    entry = entry,
                    onApprove = { onSetGate(entry.id, ResearchGateStatus.APPROVED) },
                    onStop = { onSetGate(entry.id, ResearchGateStatus.STOPPED) },
                    onDelete = { onDeleteEntry(entry.id) },
                    modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp)
                )
            }
        }
    }
}

@Composable
private fun ResearchLedgerCard(
    entry: ResearchLedgerEntry,
    onApprove: () -> Unit,
    onStop: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val gate = entry.parsedGateStatus
    val gateColor = when (gate) {
        ResearchGateStatus.APPROVED -> colorScheme.primary
        ResearchGateStatus.STOPPED -> colorScheme.error
        ResearchGateStatus.OPEN -> colorScheme.tertiary
    }
    HudPanelCard(
        modifier = modifier.testTag("research_card_${entry.id}"),
        borderColor = gateColor.copy(alpha = 0.45f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("${gate.label.uppercase()} • CONFIDENCE ${entry.confidencePercent}%", style = MaterialTheme.typography.labelSmall, color = gateColor)
                Text(entry.topic, style = MaterialTheme.typography.titleMedium, color = colorScheme.onSurface)
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.DeleteOutline, stringResource(R.string.cd_delete_item), tint = colorScheme.onSurfaceVariant)
            }
        }
        LinearProgressIndicator(
            progress = { (entry.confidencePercent / 100f).coerceIn(0f, 1f) },
            color = gateColor,
            trackColor = colorScheme.surface,
            modifier = Modifier.fillMaxWidth().height(5.dp)
        )
        Text("Hypothesis: ${entry.hypothesis}", style = MaterialTheme.typography.bodySmall)
        Text("Observed Findings: ${entry.observedFindings}", style = MaterialTheme.typography.bodySmall, color = colorScheme.onSurfaceVariant)
        Text("Uncertainties & Limits: ${entry.uncertaintyNotes}", style = MaterialTheme.typography.bodySmall, color = colorScheme.tertiary)
        Text("Citations: ${entry.citations}", style = MaterialTheme.typography.labelSmall, color = colorScheme.primary)

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onApprove,
                enabled = gate != ResearchGateStatus.APPROVED,
                modifier = Modifier.weight(1f).height(48.dp).testTag("research_approve_${entry.id}")
            ) {
                Icon(Icons.Filled.CheckCircle, null, Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Proceed")
            }
            OutlinedButton(
                onClick = onStop,
                enabled = gate != ResearchGateStatus.STOPPED,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colorScheme.error),
                border = BorderStroke(1.dp, colorScheme.error.copy(alpha = 0.6f)),
                modifier = Modifier.weight(1f).height(48.dp).testTag("research_stop_${entry.id}")
            ) {
                Icon(Icons.Filled.Stop, null, Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Stop")
            }
        }
    }
}

@Composable
fun StudioMemoryPanel(
    memories: List<ProjectMemory>,
    conversations: List<ConsentedConversation>,
    recorderState: ConsentedRecorderUiState,
    unlockedSearch: PrivateSearchUnlock?,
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
    var memLabel by rememberSaveable { mutableStateOf("") }
    var memFact by rememberSaveable { mutableStateOf("") }
    var memScope by rememberSaveable { mutableStateOf(MemoryScope.PROJECT) }
    var speakerInput by rememberSaveable { mutableStateOf("Operator") }
    var lineInput by rememberSaveable { mutableStateOf("") }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Tell Jarvis Once (Project Memory)
        item {
            HudPanelCard(
                modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp),
                borderColor = colorScheme.primary.copy(alpha = 0.4f)
            ) {
                HudSectionHeader(title = "Tell Jarvis Once (Project Memory)", trailing = "${memories.size} SAVED")
                OutlinedTextField(
                    value = memLabel,
                    onValueChange = { memLabel = it.take(120) },
                    label = { Text("Fact label (e.g. Timezone, Preferred Stack)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("memory_label_input")
                )
                OutlinedTextField(
                    value = memFact,
                    onValueChange = { memFact = it.take(1000) },
                    label = { Text("Durable fact Jarvis should remember automatically") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("memory_fact_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MemoryScope.entries.forEach { scope ->
                        FilterChip(
                            selected = memScope == scope,
                            onClick = { memScope = scope },
                            label = { Text(scope.label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                Button(
                    onClick = {
                        onAddMemory(memLabel, memFact, memScope)
                        memLabel = ""
                        memFact = ""
                    },
                    enabled = memLabel.isNotBlank() && memFact.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_memory_button")
                ) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Save Project Memory")
                }
            }
        }

        items(memories, key = { "mem_${it.id}" }) { mem ->
            Surface(
                shape = MaterialTheme.shapes.small,
                color = colorScheme.surfaceVariant.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${mem.parsedScope.label.uppercase()} • ${mem.label}", style = MaterialTheme.typography.labelMedium, color = colorScheme.primary)
                        Text(mem.fact, style = MaterialTheme.typography.bodySmall, color = colorScheme.onSurface)
                    }
                    IconButton(onClick = { onDeleteMemory(mem.id) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.DeleteOutline, stringResource(R.string.cd_delete_item), tint = colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // 2. Visible Consented Conversation Recorder
        item {
            HudPanelCard(
                modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp),
                borderColor = if (recorderState.recordingActive) colorScheme.error else colorScheme.tertiary.copy(alpha = 0.5f)
            ) {
                HudSectionHeader(
                    title = "Consented Conversation Recorder",
                    trailing = if (recorderState.recordingActive) "RECORDING VISIBLE" else "NEVER COVERT"
                )
                if (!recorderState.recordingActive) {
                    OutlinedTextField(
                        value = recorderState.title,
                        onValueChange = { onUpdateRecorderDraft(it.take(120), recorderState.participants, recorderState.consentConfirmed, recorderState.retentionDays) },
                        label = { Text("Session title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("recorder_title_input")
                    )
                    OutlinedTextField(
                        value = recorderState.participants,
                        onValueChange = { onUpdateRecorderDraft(recorderState.title, it.take(200), recorderState.consentConfirmed, recorderState.retentionDays) },
                        label = { Text("Confirmed participants (e.g. Alex, Jordan)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("recorder_participants_input")
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = recorderState.consentConfirmed,
                            onCheckedChange = { checked ->
                                onUpdateRecorderDraft(recorderState.title, recorderState.participants, checked, recorderState.retentionDays)
                            },
                            modifier = Modifier.testTag("recorder_consent_checkbox")
                        )
                        Text(
                            text = "All participants have explicitly consented to visible recording and retention (${recorderState.retentionDays} days).",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurface
                        )
                    }
                    Button(
                        onClick = onStartRecording,
                        enabled = recorderState.consentConfirmed,
                        colors = ButtonDefaults.buttonColors(containerColor = colorScheme.tertiary, contentColor = colorScheme.onTertiary),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("start_consented_recording_button")
                    ) {
                        Icon(Icons.Filled.FiberManualRecord, null, Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Start Visible Recording Session")
                    }
                } else {
                    Text(
                        text = "VISIBLE RECORDING ACTIVE — ${recorderState.title} (${recorderState.participants})",
                        style = MaterialTheme.typography.labelMedium,
                        color = colorScheme.error
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = speakerInput,
                            onValueChange = { speakerInput = it.take(40) },
                            label = { Text("Speaker") },
                            singleLine = true,
                            modifier = Modifier.weight(0.38f)
                        )
                        OutlinedTextField(
                            value = lineInput,
                            onValueChange = { lineInput = it.take(400) },
                            label = { Text("Transcript entry") },
                            singleLine = true,
                            modifier = Modifier.weight(0.62f).testTag("recorder_line_input")
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            onAppendLine(speakerInput, lineInput)
                            lineInput = ""
                        },
                        enabled = lineInput.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("append_transcript_line_button")
                    ) {
                        Text("Log Timestamped Line (${recorderState.transcriptLines.size} logged)")
                    }
                    if (recorderState.transcriptLines.isNotEmpty()) {
                        Text(
                            text = recorderState.transcriptLines.takeLast(4).joinToString("\n"),
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onStopAndSaveRecording,
                            enabled = !recorderState.isSummarizing && recorderState.transcriptLines.isNotEmpty(),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("stop_save_recording_button")
                        ) {
                            Text(if (recorderState.isSummarizing) "Summarizing…" else "Stop & Save")
                        }
                        OutlinedButton(
                            onClick = onCancelRecording,
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Discard")
                        }
                    }
                }
            }
        }

        // 3. Approval-Gated Private Conversation Search
        item {
            HudPanelCard(
                modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp),
                borderColor = colorScheme.primary.copy(alpha = 0.35f)
            ) {
                HudSectionHeader(title = "Saved Conversation Vault", trailing = "${conversations.size} LOCKED")
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Filled.Lock, null, tint = colorScheme.tertiary, modifier = Modifier.size(16.dp))
                    Text(
                        text = "Searching or reading saved transcripts requires a one-time Allow Once approval.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it.take(120) },
                    label = { Text("Search consented conversations (keyword or blank for all)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("private_search_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onRequestPrivateSearch(searchQuery) },
                        modifier = Modifier.weight(1f).height(48.dp).testTag("request_private_search_button")
                    ) {
                        Icon(Icons.Filled.Search, null, Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Request Read Approval")
                    }
                    OutlinedButton(onClick = onOpenApprovals, modifier = Modifier.height(48.dp)) {
                        Text("Approvals")
                    }
                }

                if (unlockedSearch != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "UNLOCKED ONCE (${unlockedSearch.matches.size} match${if (unlockedSearch.matches.size == 1) "" else "es"})",
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.primary
                        )
                        OutlinedButton(onClick = onClearUnlockedSearch) { Text("Re-Lock") }
                    }
                    unlockedSearch.matches.forEach { conv ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = colorScheme.surface,
                            border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(conv.title, style = MaterialTheme.typography.titleSmall, color = colorScheme.primary)
                                    IconButton(onClick = { onDeleteConversation(conv.id) }, modifier = Modifier.size(48.dp)) {
                                        Icon(Icons.Filled.DeleteOutline, stringResource(R.string.cd_delete_item), tint = colorScheme.onSurfaceVariant)
                                    }
                                }
                                Text("Participants: ${conv.participants} • Retention ${conv.retentionDays}d", style = MaterialTheme.typography.labelSmall, color = colorScheme.onSurfaceVariant)
                                if (conv.unclearFlagged) {
                                    Text("Flagged: contains [unclear audio] segments", style = MaterialTheme.typography.labelSmall, color = colorScheme.tertiary)
                                }
                                Text(conv.summary, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
