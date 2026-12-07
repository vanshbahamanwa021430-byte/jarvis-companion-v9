package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.foundation.clickable
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DeviceTelemetry
import com.example.data.JarvisMessage
import com.example.data.MessageRole
import com.example.data.SessionHandoff
import com.example.data.UiState
import com.example.data.VoiceSessionState
import com.example.ui.components.ArcCoreVisualizer
import com.example.ui.components.HudPanelCard

private val quickCommands = listOf(
    "Diagnostics" to "Run full system diagnostics on my phone",
    "Torch" to "Toggle the flashlight",
    "5m Timer" to "Set a timer for 5 minutes",
    "Briefing" to "Give me my daily briefing",
    "Open Maps" to "Open Google Maps"
)

@Composable
fun CoreHudScreen(
    messagesState: UiState<List<JarvisMessage>>,
    voiceState: VoiceSessionState,
    telemetry: DeviceTelemetry,
    sentinelRunning: Boolean,
    pendingApprovalsCount: Int,
    activeHandoff: SessionHandoff?,
    onOpenApprovals: () -> Unit,
    onResumeHandoff: (SessionHandoff) -> Unit,
    onArcCoreTap: () -> Unit,
    onToggleSentinel: (Boolean) -> Unit,
    onSendText: (String) -> Unit,
    onAnalyzePhoto: (Uri, String) -> Unit,
    onClearConversation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    var commandInput by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val prompt = commandInput.trim()
            commandInput = ""
            onAnalyzePhoto(uri, prompt)
        }
    }

    val messages = (messagesState as? UiState.Success)?.data.orEmpty()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        colorScheme.background,
                        colorScheme.surface.copy(alpha = 0.72f),
                        colorScheme.background
                    )
                )
            )
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top HUD Telemetry Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .padding(top = 8.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "JARVIS",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colorScheme.primary
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.BatteryStd,
                            contentDescription = null,
                            tint = if (telemetry.batteryPercent <= 20) colorScheme.tertiary else colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "${telemetry.batteryPercent}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Wifi,
                            contentDescription = null,
                            tint = colorScheme.secondary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = telemetry.networkLabel.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = sentinelRunning,
                    onClick = { onToggleSentinel(!sentinelRunning) },
                    label = {
                        Text(
                            text = if (sentinelRunning) "24/7 LIVE" else "24/7 OFF",
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Hearing,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colorScheme.tertiaryContainer,
                        selectedLabelColor = colorScheme.tertiary,
                        selectedLeadingIconColor = colorScheme.tertiary,
                        containerColor = colorScheme.surfaceVariant,
                        labelColor = colorScheme.onSurfaceVariant,
                        iconColor = colorScheme.onSurfaceVariant
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = sentinelRunning,
                        borderColor = colorScheme.outline,
                        selectedBorderColor = colorScheme.tertiary.copy(alpha = 0.65f)
                    ),
                    modifier = Modifier.testTag("sentinel_hud_toggle")
                )

                if (messages.isNotEmpty()) {
                    IconButton(
                        onClick = onClearConversation,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("clear_transcript_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteSweep,
                            contentDescription = stringResource(R.string.cd_clear_transcript),
                            tint = colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Arc Reactor Centerpiece
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ArcCoreVisualizer(
                    voiceState = voiceState,
                    sentinelActive = sentinelRunning,
                    onTap = onArcCoreTap,
                    diameter = 172.dp
                )

                VoiceStatusCaption(voiceState = voiceState, sentinelRunning = sentinelRunning)
            }
        }

        // Inline Zero-Wit Pending Approval Alert Banner
        if (pendingApprovalsCount > 0) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = colorScheme.tertiaryContainer.copy(alpha = 0.9f),
                border = BorderStroke(1.dp, colorScheme.tertiary),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .padding(vertical = 4.dp)
                    .clickable(onClick = onOpenApprovals)
                    .testTag("core_pending_approval_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.GppMaybe,
                        contentDescription = null,
                        tint = colorScheme.tertiary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "APPROVAL REQUIRED ($pendingApprovalsCount PENDING)",
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.tertiary
                        )
                        Text(
                            text = "Tap to review exact scope and Allow Once or Deny.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Inline Expiring Session Handoff Resume Banner
        if (activeHandoff != null) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = colorScheme.primaryContainer.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .padding(vertical = 4.dp)
                    .clickable { onResumeHandoff(activeHandoff) }
                    .testTag("core_resume_handoff_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhoneAndroid,
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SESSION HANDOFF READY",
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.primary
                        )
                        Text(
                            text = "Tap to resume session from ${activeHandoff.sourceDevice}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Quick Voice-Equivalent Action Chips
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(quickCommands) { (label, prompt) ->
                AssistChip(
                    onClick = { onSendText(prompt) },
                    label = {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium
                        )
                    },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = colorScheme.surfaceVariant,
                        labelColor = colorScheme.primary
                    ),
                    border = BorderStroke(1.dp, colorScheme.outlineVariant),
                    modifier = Modifier.testTag("quick_chip_${label.lowercase().replace(" ", "_")}")
                )
            }
        }

        // Conversation Transcript Feed
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 720.dp)
        ) {
            when (messagesState) {
                is UiState.Loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = colorScheme.primary)
                    }
                }
                is UiState.Error -> {
                    HudPanelCard(
                        borderColor = colorScheme.error.copy(alpha = 0.6f),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Text(
                            text = "SYNC INTERRUPTED",
                            style = MaterialTheme.typography.titleSmall,
                            color = colorScheme.error
                        )
                        Text(
                            text = messagesState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.onSurface
                        )
                    }
                }
                is UiState.Success -> {
                    if (messages.isEmpty()) {
                        HudPanelCard(
                            borderColor = colorScheme.primary.copy(alpha = 0.25f),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(vertical = 8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    tint = colorScheme.primary
                                )
                                Text(
                                    text = "SYSTEMS ONLINE",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colorScheme.primary
                                )
                            }
                            Text(
                                text = "Good day, Sir. Tap the Arc Core or enable 24/7 Sentinel and say \"Jarvis\" to control alarms, timers, flashlight, volume, navigation, directives, or analyze photos.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("conversation_list")
                        ) {
                            items(messages, key = { it.id.ifEmpty { "${it.role}_${it.text.hashCode()}" } }) { msg ->
                                TranscriptMessageBubble(message = msg)
                            }
                        }
                    }
                }
            }
        }

        // Bottom Multimodal Input Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .padding(top = 6.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(colorScheme.surfaceVariant)
                    .border(1.dp, colorScheme.outlineVariant, CircleShape)
                    .testTag("attach_photo_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Image,
                    contentDescription = stringResource(R.string.cd_attach_photo),
                    tint = colorScheme.primary
                )
            }

            OutlinedTextField(
                value = commandInput,
                onValueChange = { commandInput = it },
                placeholder = {
                    Text(
                        text = "Issue directive or ask Jarvis…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colorScheme.primary,
                    unfocusedBorderColor = colorScheme.outline,
                    focusedContainerColor = colorScheme.surfaceVariant.copy(alpha = 0.85f),
                    unfocusedContainerColor = colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    cursorColor = colorScheme.primary,
                    focusedTextColor = colorScheme.onSurface,
                    unfocusedTextColor = colorScheme.onSurface
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (commandInput.isNotBlank()) {
                            val text = commandInput
                            commandInput = ""
                            onSendText(text)
                        }
                    }
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("command_text_input")
            )

            IconButton(
                onClick = {
                    if (commandInput.isNotBlank()) {
                        val text = commandInput
                        commandInput = ""
                        onSendText(text)
                    }
                },
                enabled = commandInput.isNotBlank(),
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(
                        if (commandInput.isNotBlank()) colorScheme.primary else colorScheme.surfaceVariant
                    )
                    .testTag("send_command_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = stringResource(R.string.cd_send_command),
                    tint = if (commandInput.isNotBlank()) colorScheme.onPrimary else colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun VoiceStatusCaption(
    voiceState: VoiceSessionState,
    sentinelRunning: Boolean
) {
    val colorScheme = MaterialTheme.colorScheme
    val (headline, detail, accent) = when (voiceState) {
        is VoiceSessionState.Standby -> Triple(
            if (sentinelRunning) "SENTINEL ARMED" else "CORE STANDBY",
            "Tap Arc Core to speak",
            colorScheme.onSurfaceVariant
        )
        is VoiceSessionState.SentinelWakeWait -> Triple(
            "24/7 SENTINEL LISTENING",
            "Say \"Jarvis\" followed by any command",
            colorScheme.tertiary
        )
        is VoiceSessionState.Listening -> Triple(
            "RECEIVING AUDIO",
            voiceState.partialTranscript.ifBlank { "Speak your command…" },
            colorScheme.primary
        )
        is VoiceSessionState.Processing -> Triple(
            "ANALYZING DIRECTIVE",
            voiceState.transcript.take(72),
            colorScheme.onPrimaryContainer
        )
        is VoiceSessionState.Speaking -> Triple(
            "JARVIS RESPONDING",
            "Tap Core to interrupt",
            colorScheme.primary
        )
        is VoiceSessionState.Error -> Triple(
            "VOICE NOTICE",
            voiceState.message,
            colorScheme.error
        )
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.padding(horizontal = 12.dp)
    ) {
        Text(
            text = headline,
            style = MaterialTheme.typography.labelMedium,
            color = accent
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TranscriptMessageBubble(message: JarvisMessage) {
    val colorScheme = MaterialTheme.colorScheme
    val isUser = message.parsedRole == MessageRole.USER

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = if (isUser) {
                colorScheme.primaryContainer.copy(alpha = 0.85f)
            } else {
                colorScheme.surfaceVariant.copy(alpha = 0.92f)
            },
            border = BorderStroke(
                width = 1.dp,
                color = if (isUser) {
                    colorScheme.primary.copy(alpha = 0.45f)
                } else {
                    colorScheme.outlineVariant
                }
            ),
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isUser) "OPERATOR" else "JARVIS",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUser) colorScheme.onPrimaryContainer else colorScheme.primary
                    )
                    if (message.hasImage) {
                        Text(
                            text = "• OPTICAL INPUT",
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.tertiary
                        )
                    }
                }

                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurface
                )

                AnimatedVisibility(visible = !message.actionTag.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                color = colorScheme.surface.copy(alpha = 0.85f),
                                shape = MaterialTheme.shapes.small
                            )
                            .border(
                                width = 1.dp,
                                color = colorScheme.primary.copy(alpha = 0.35f),
                                shape = MaterialTheme.shapes.small
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Column {
                            Text(
                                text = "[${message.actionTag.orEmpty()}]",
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.primary
                            )
                            if (!message.actionSummary.isNullOrBlank()) {
                                Text(
                                    text = message.actionSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
