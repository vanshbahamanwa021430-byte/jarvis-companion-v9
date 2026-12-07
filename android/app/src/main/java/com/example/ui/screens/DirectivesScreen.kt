package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.JarvisNote
import com.example.data.JarvisTask
import com.example.data.NoteCategory
import com.example.data.TaskPriority
import com.example.data.UiState
import com.example.ui.components.HudPanelCard
import com.example.ui.components.HudSectionHeader
import com.example.viewmodel.BriefingState

@Composable
fun DirectivesScreen(
    tasksState: UiState<List<JarvisTask>>,
    notesState: UiState<List<JarvisNote>>,
    briefingState: BriefingState,
    onGenerateBriefing: (Boolean) -> Unit,
    onAddTask: (String, TaskPriority, String?) -> Unit,
    onToggleTask: (JarvisTask) -> Unit,
    onDeleteTask: (String) -> Unit,
    onAddNote: (String, String, NoteCategory) -> Unit,
    onDeleteNote: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    var selectedSection by rememberSaveable { mutableIntStateOf(0) } // 0 = Tasks, 1 = Notes
    var showAddTaskDialog by rememberSaveable { mutableStateOf(false) }
    var showAddNoteDialog by rememberSaveable { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colorScheme.background)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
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
                        text = "DIRECTIVES",
                        style = MaterialTheme.typography.headlineMedium,
                        color = colorScheme.primary
                    )
                    Text(
                        text = "CLOUD-SYNCED TASKS, BRIEFINGS & INTEL DOSSIERS",
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant
                    )
                }
            }

            // AI Situation Briefing Card
            item {
                HudPanelCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp),
                    borderColor = colorScheme.primary.copy(alpha = 0.35f)
                ) {
                    HudSectionHeader(title = "Daily AI Briefing", trailing = "GEMINI")

                    when (briefingState) {
                        is BriefingState.Idle -> {
                            Text(
                                text = "Compile a live British butler situation report covering your pending directives, time of day, and device telemetry.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                        is BriefingState.Streaming -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = colorScheme.primary
                                )
                                Text(
                                    text = briefingState.text.ifBlank { "Compiling intelligence briefing…" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colorScheme.onSurface
                                )
                            }
                        }
                        is BriefingState.Ready -> {
                            Text(
                                text = briefingState.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurface
                            )
                        }
                        is BriefingState.Error -> {
                            Text(
                                text = briefingState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.error
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onGenerateBriefing(true) },
                            enabled = briefingState !is BriefingState.Streaming,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colorScheme.primary,
                                contentColor = colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("speak_briefing_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.VolumeUp,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Speak Briefing")
                        }
                        OutlinedButton(
                            onClick = { onGenerateBriefing(false) },
                            enabled = briefingState !is BriefingState.Streaming,
                            border = BorderStroke(1.dp, colorScheme.outlineVariant),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("silent_briefing_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Text Only")
                        }
                    }
                }
            }

            // Section Switcher
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilterChip(
                        selected = selectedSection == 0,
                        onClick = { selectedSection = 0 },
                        label = { Text("Directives") },
                        leadingIcon = { Icon(Icons.Filled.TaskAlt, null, Modifier.size(16.dp)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colorScheme.primaryContainer,
                            selectedLabelColor = colorScheme.onPrimaryContainer,
                            selectedLeadingIconColor = colorScheme.primary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tab_tasks_chip")
                    )
                    FilterChip(
                        selected = selectedSection == 1,
                        onClick = { selectedSection = 1 },
                        label = { Text("Dossiers") },
                        leadingIcon = { Icon(Icons.Filled.Description, null, Modifier.size(16.dp)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colorScheme.primaryContainer,
                            selectedLabelColor = colorScheme.onPrimaryContainer,
                            selectedLeadingIconColor = colorScheme.primary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tab_notes_chip")
                    )
                }
            }

            if (selectedSection == 0) {
                when (tasksState) {
                    is UiState.Loading -> {
                        item { CircularProgressIndicator(color = colorScheme.primary) }
                    }
                    is UiState.Error -> {
                        item {
                            Text(
                                text = tasksState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.error
                            )
                        }
                    }
                    is UiState.Success -> {
                        if (tasksState.data.isEmpty()) {
                            item {
                                HudPanelCard(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .widthIn(max = 720.dp)
                                ) {
                                    Text(
                                        text = "No active directives, Sir. Tap + or say \"Jarvis, remind me to review telemetry at 7 PM.\"",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            items(tasksState.data, key = { it.id }) { task ->
                                TaskItemCard(
                                    task = task,
                                    onToggle = { onToggleTask(task) },
                                    onDelete = { onDeleteTask(task.id) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .widthIn(max = 720.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                when (notesState) {
                    is UiState.Loading -> {
                        item { CircularProgressIndicator(color = colorScheme.primary) }
                    }
                    is UiState.Error -> {
                        item {
                            Text(
                                text = notesState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.error
                            )
                        }
                    }
                    is UiState.Success -> {
                        if (notesState.data.isEmpty()) {
                            item {
                                HudPanelCard(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .widthIn(max = 720.dp)
                                ) {
                                    Text(
                                        text = "No dossiers archived yet. Tap + or say \"Jarvis, take a note about flight calibration.\"",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            items(notesState.data, key = { it.id }) { note ->
                                NoteItemCard(
                                    note = note,
                                    onDelete = { onDeleteNote(note.id) },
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

        FloatingActionButton(
            onClick = {
                if (selectedSection == 0) showAddTaskDialog = true else showAddNoteDialog = true
            },
            containerColor = colorScheme.primary,
            contentColor = colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_directive_fab")
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = if (selectedSection == 0) "Add directive" else "Add dossier"
            )
        }
    }

    if (showAddTaskDialog) {
        AddTaskDialog(
            onDismiss = { showAddTaskDialog = false },
            onConfirm = { title, priority, due ->
                showAddTaskDialog = false
                onAddTask(title, priority, due)
            }
        )
    }

    if (showAddNoteDialog) {
        AddNoteDialog(
            onDismiss = { showAddNoteDialog = false },
            onConfirm = { title, body, category ->
                showAddNoteDialog = false
                onAddNote(title, body, category)
            }
        )
    }
}

@Composable
private fun TaskItemCard(
    task: JarvisTask,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val priorityColor = when (task.parsedPriority) {
        TaskPriority.CRITICAL -> colorScheme.tertiary
        TaskPriority.NORMAL -> colorScheme.primary
        TaskPriority.LOW -> colorScheme.onSurfaceVariant
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = colorScheme.surfaceVariant.copy(alpha = 0.9f),
        border = BorderStroke(
            1.dp,
            if (task.parsedPriority == TaskPriority.CRITICAL && !task.completed) {
                colorScheme.tertiary.copy(alpha = 0.55f)
            } else {
                colorScheme.outlineVariant
            }
        ),
        modifier = modifier.testTag("task_card_${task.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = task.completed,
                onCheckedChange = { onToggle() },
                colors = CheckboxDefaults.colors(
                    checkedColor = colorScheme.primary,
                    uncheckedColor = colorScheme.onSurfaceVariant,
                    checkmarkColor = colorScheme.onPrimary
                )
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (task.completed) colorScheme.onSurfaceVariant else colorScheme.onSurface,
                    textDecoration = if (task.completed) TextDecoration.LineThrough else TextDecoration.None
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = task.parsedPriority.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = priorityColor
                    )
                    if (!task.dueLabel.isNullOrBlank()) {
                        Text(
                            text = "• ${task.dueLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = stringResource(R.string.cd_delete_item),
                    tint = colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun NoteItemCard(
    note: JarvisNote,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    HudPanelCard(modifier = modifier.testTag("note_card_${note.id}")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = note.parsedCategory.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.primary
                )
                Text(
                    text = note.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colorScheme.onSurface
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = stringResource(R.string.cd_delete_item),
                    tint = colorScheme.onSurfaceVariant
                )
            }
        }
        Text(
            text = note.body,
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AddTaskDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, TaskPriority, String?) -> Unit
) {
    var title by rememberSaveable { mutableStateOf("") }
    var dueLabel by rememberSaveable { mutableStateOf("") }
    var priority by rememberSaveable { mutableStateOf(TaskPriority.NORMAL) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Directive", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(200) },
                    label = { Text("Directive title") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_task_title")
                )
                OutlinedTextField(
                    value = dueLabel,
                    onValueChange = { dueLabel = it.take(80) },
                    label = { Text("Due time (optional)") },
                    placeholder = { Text("e.g. Tonight 8:00 PM") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TaskPriority.entries.forEach { level ->
                        FilterChip(
                            selected = priority == level,
                            onClick = { priority = level },
                            label = { Text(level.label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title.trim(), priority, dueLabel.trim().ifEmpty { null }) },
                enabled = title.isNotBlank(),
                modifier = Modifier.testTag("dialog_task_confirm")
            ) {
                Text("Log Directive")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun AddNoteDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String, NoteCategory) -> Unit
) {
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(NoteCategory.INTEL) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Dossier", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(160) },
                    label = { Text("Dossier title") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_note_title")
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it.take(4000) },
                    label = { Text("Notes / Details") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_note_body")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NoteCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title.trim(), body.trim(), category) },
                enabled = title.isNotBlank() && body.isNotBlank(),
                modifier = Modifier.testTag("dialog_note_confirm")
            ) {
                Text("Archive")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
