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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AnytimeWorkflow
import com.example.data.DraftWorkflowPlan
import com.example.data.JarvisNote
import com.example.data.JarvisTask
import com.example.data.NoteCategory
import com.example.data.TaskPriority
import com.example.data.UiState
import com.example.data.WorkflowRunRecord
import com.example.data.WorkflowRunStatus
import com.example.data.WorkflowStatus
import com.example.ui.components.HudPanelCard
import com.example.ui.components.HudSectionHeader
import com.example.viewmodel.BriefingState

@Composable
fun WorkflowsScreen(
    workflows: List<AnytimeWorkflow>,
    workflowRuns: List<WorkflowRunRecord>,
    draftWorkflow: DraftWorkflowPlan?,
    isDraftingWorkflow: Boolean,
    tasksState: UiState<List<JarvisTask>>,
    notesState: UiState<List<JarvisNote>>,
    briefingState: BriefingState,
    onDraftWorkflow: (String) -> Unit,
    onConfirmWorkflow: (DraftWorkflowPlan) -> Unit,
    onDiscardDraft: () -> Unit,
    onTriggerWorkflowRun: (AnytimeWorkflow) -> Unit,
    onToggleWorkflowPause: (AnytimeWorkflow) -> Unit,
    onDeleteWorkflow: (String) -> Unit,
    onCancelWorkflowRun: (WorkflowRunRecord) -> Unit,
    onOpenApprovals: () -> Unit,
    onGenerateBriefing: (Boolean) -> Unit,
    onAddTask: (String, TaskPriority, String?) -> Unit,
    onToggleTask: (JarvisTask) -> Unit,
    onDeleteTask: (String) -> Unit,
    onAddNote: (String, String, NoteCategory) -> Unit,
    onDeleteNote: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    var selectedMode by rememberSaveable { mutableIntStateOf(0) } // 0 = Anytime Workflows, 1 = Directives & Dossiers
    var spokenOutcomeInput by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colorScheme.background),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FilterChip(
                selected = selectedMode == 0,
                onClick = { selectedMode = 0 },
                label = { Text("Anytime Workflows") },
                leadingIcon = { Icon(Icons.Filled.Schedule, null, Modifier.size(16.dp)) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colorScheme.primaryContainer,
                    selectedLabelColor = colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = colorScheme.primary
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("workflows_mode_chip")
            )
            FilterChip(
                selected = selectedMode == 1,
                onClick = { selectedMode = 1 },
                label = { Text("Directives & Intel") },
                leadingIcon = { Icon(Icons.Filled.TaskAlt, null, Modifier.size(16.dp)) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colorScheme.primaryContainer,
                    selectedLabelColor = colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = colorScheme.primary
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("directives_mode_chip")
            )
        }

        if (selectedMode == 1) {
            DirectivesScreen(
                tasksState = tasksState,
                notesState = notesState,
                briefingState = briefingState,
                onGenerateBriefing = onGenerateBriefing,
                onAddTask = onAddTask,
                onToggleTask = onToggleTask,
                onDeleteTask = onDeleteTask,
                onAddNote = onAddNote,
                onDeleteNote = onDeleteNote,
                modifier = Modifier.weight(1f)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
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
                            text = "ANYTIME WORKFLOWS",
                            style = MaterialTheme.typography.headlineMedium,
                            color = colorScheme.primary
                        )
                        Text(
                            text = "PLAIN-SPEECH PLANNING • RUN-TIME ALLOW ONCE • CITED RUN HISTORY",
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Composer Card
                item {
                    HudPanelCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp),
                        borderColor = colorScheme.primary.copy(alpha = 0.35f)
                    ) {
                        HudSectionHeader(title = "Create Repeatable Workflow", trailing = "SPEECH-TO-PLAN")
                        OutlinedTextField(
                            value = spokenOutcomeInput,
                            onValueChange = { spokenOutcomeInput = it.take(500) },
                            label = { Text("Describe the repeatable outcome") },
                            placeholder = { Text("e.g. Every Friday at 6 PM summarize my open directives and dossiers with citations") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("workflow_brief_input")
                        )
                        Button(
                            onClick = {
                                val text = spokenOutcomeInput.trim()
                                if (text.isNotEmpty()) {
                                    onDraftWorkflow(text)
                                }
                            },
                            enabled = !isDraftingWorkflow && spokenOutcomeInput.isNotBlank(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("draft_workflow_button")
                        ) {
                            if (isDraftingWorkflow) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = colorScheme.onPrimary
                                )
                                Spacer(Modifier.size(8.dp))
                                Text("Planning Workflow…")
                            } else {
                                Icon(Icons.Filled.AutoAwesome, null, Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text("Draft Workflow Plan")
                            }
                        }
                    }
                }

                // Draft Plan Review Card
                if (draftWorkflow != null) {
                    item {
                        DraftPlanReviewCard(
                            plan = draftWorkflow,
                            onSave = {
                                spokenOutcomeInput = ""
                                onConfirmWorkflow(draftWorkflow)
                            },
                            onDiscard = onDiscardDraft,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                        )
                    }
                }

                // Active & Paused Workflows
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp)
                    ) {
                        HudSectionHeader(title = "Saved Workflows", trailing = "${workflows.size} TOTAL")
                    }
                }

                if (workflows.isEmpty()) {
                    item {
                        HudPanelCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                        ) {
                            Text(
                                text = "No Anytime Workflows yet. Describe an outcome above—scheduling never grants standing access; each run asks Allow Once before reading your data.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(workflows, key = { it.id }) { wf ->
                        SavedWorkflowCard(
                            workflow = wf,
                            onRunNow = { onTriggerWorkflowRun(wf) },
                            onTogglePause = { onToggleWorkflowPause(wf) },
                            onDelete = { onDeleteWorkflow(wf.id) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                        )
                    }
                }

                // Run History Timeline
                if (workflowRuns.isNotEmpty()) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                                .padding(top = 6.dp)
                        ) {
                            HudSectionHeader(title = "Run History", trailing = "${workflowRuns.size} RUNS")
                        }
                    }
                    items(workflowRuns.take(25), key = { it.id }) { run ->
                        WorkflowRunHistoryCard(
                            run = run,
                            onOpenApprovals = onOpenApprovals,
                            onCancel = { onCancelWorkflowRun(run) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DraftPlanReviewCard(
    plan: DraftWorkflowPlan,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    HudPanelCard(
        modifier = modifier.testTag("draft_workflow_review_card"),
        borderColor = colorScheme.tertiary
    ) {
        HudSectionHeader(title = "Review Workflow Plan", trailing = plan.timeZoneId)
        Text(plan.title, style = MaterialTheme.typography.titleMedium, color = colorScheme.primary)
        Text("Trigger: ${plan.triggerSchedule}", style = MaterialTheme.typography.bodySmall)
        Text("Scope: ${plan.sourceScope}", style = MaterialTheme.typography.bodySmall)
        Text("Format: ${plan.outputFormat}", style = MaterialTheme.typography.bodySmall)
        Text("Destination: ${plan.destination}", style = MaterialTheme.typography.bodySmall)
        if (!plan.missingDetailQuestion.isNullOrBlank()) {
            Text(
                text = "Clarification note: ${plan.missingDetailQuestion}",
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.tertiary
            )
        }
        Text(
            text = "Zero-trust notice: Saving this schedule grants NO data permission. Each run requests a fresh one-time approval.",
            style = MaterialTheme.typography.labelSmall,
            color = colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onSave,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("confirm_save_workflow_button")
            ) {
                Text("Save Workflow")
            }
            OutlinedButton(
                onClick = onDiscard,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("discard_workflow_button")
            ) {
                Text("Discard")
            }
        }
    }
}

@Composable
private fun SavedWorkflowCard(
    workflow: AnytimeWorkflow,
    onRunNow: () -> Unit,
    onTogglePause: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val paused = workflow.parsedStatus == WorkflowStatus.PAUSED
    HudPanelCard(
        modifier = modifier.testTag("workflow_card_${workflow.id}"),
        borderColor = if (paused) colorScheme.outline else colorScheme.primary.copy(alpha = 0.4f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${workflow.parsedStatus.name} • ${workflow.triggerSchedule}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (paused) colorScheme.onSurfaceVariant else colorScheme.primary
                )
                Text(
                    text = workflow.title,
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
        Text(
            text = "Scope: ${workflow.sourceScope} • Format: ${workflow.outputFormat} • ${workflow.destination}",
            style = MaterialTheme.typography.bodySmall,
            color = colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onRunNow,
                enabled = !paused,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("run_workflow_${workflow.id}")
            ) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text("Run (Needs Approval)")
            }
            OutlinedButton(
                onClick = onTogglePause,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("pause_workflow_${workflow.id}")
            ) {
                Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, null, Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text(if (paused) "Resume" else "Pause")
            }
        }
    }
}

@Composable
private fun WorkflowRunHistoryCard(
    run: WorkflowRunRecord,
    onOpenApprovals: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val status = run.parsedStatus
    val accent = when (status) {
        WorkflowRunStatus.COMPLETED -> colorScheme.primary
        WorkflowRunStatus.AWAITING_APPROVAL, WorkflowRunStatus.RUNNING -> colorScheme.tertiary
        WorkflowRunStatus.DENIED, WorkflowRunStatus.EXPIRED, WorkflowRunStatus.CANCELLED, WorkflowRunStatus.FAILED -> colorScheme.error
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = colorScheme.surfaceVariant.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${status.name} • ${run.decision}",
                    style = MaterialTheme.typography.labelSmall,
                    color = accent
                )
                Text(
                    text = run.workflowTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurface
                )
            }
            Text(
                text = run.lastStep,
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant
            )
            if (!run.resultSummary.isNullOrBlank()) {
                Text(
                    text = run.resultSummary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurface
                )
            }
            if (!run.citedSources.isNullOrBlank()) {
                Text(
                    text = "Sources: ${run.citedSources}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.primary
                )
            }
            if (status == WorkflowRunStatus.AWAITING_APPROVAL || status == WorkflowRunStatus.RUNNING) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (status == WorkflowRunStatus.AWAITING_APPROVAL) {
                        Button(
                            onClick = onOpenApprovals,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("review_run_approval_${run.id}")
                        ) {
                            Text("Review Approval")
                        }
                    }
                    OutlinedButton(
                        onClick = onCancel,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colorScheme.error),
                        border = BorderStroke(1.dp, colorScheme.error.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("cancel_run_${run.id}")
                    ) {
                        Icon(Icons.Filled.Cancel, null, Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Cancel")
                    }
                }
            }
        }
    }
}
