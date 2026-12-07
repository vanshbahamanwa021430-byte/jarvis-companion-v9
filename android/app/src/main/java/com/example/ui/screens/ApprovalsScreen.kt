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
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.ApprovalRequest
import com.example.data.ApprovalStatus
import com.example.ui.components.HudPanelCard
import com.example.ui.components.HudSectionHeader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ApprovalsScreen(
    approvals: List<ApprovalRequest>,
    nowEpochMs: Long,
    onAllowOnce: (ApprovalRequest) -> Unit,
    onDeny: (ApprovalRequest) -> Unit,
    onPauseAndRevokeAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val pending = approvals.filter { !it.consumed && it.effectiveStatus(nowEpochMs) == ApprovalStatus.PENDING }
    val history = approvals.filter { it.consumed || it.effectiveStatus(nowEpochMs) != ApprovalStatus.PENDING }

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
                    text = "APPROVAL GATE",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colorScheme.primary
                )
                Text(
                    text = "EXACT ONE-USE GRANTS • NO RESPONSE MEANS NO ACCESS • DRY WIT DISABLED",
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            HudPanelCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp),
                borderColor = colorScheme.error.copy(alpha = 0.45f)
            ) {
                HudSectionHeader(
                    title = "Zero-Trust Controls",
                    trailing = "${pending.size} PENDING"
                )
                Text(
                    text = "Every phone command, private memory read, and workflow run requires explicit one-time confirmation before execution. Pairing or scheduling never grants standing access.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = onPauseAndRevokeAll,
                    border = BorderStroke(1.dp, colorScheme.error.copy(alpha = 0.65f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colorScheme.error),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("pause_revoke_all_button")
                ) {
                    Icon(Icons.Filled.PauseCircle, null, Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Pause Workflows & Revoke All Unused Grants")
                }
            }
        }

        if (pending.isEmpty()) {
            item {
                HudPanelCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp),
                    borderColor = colorScheme.primary.copy(alpha = 0.3f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GppGood,
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column {
                            Text(
                                text = "No pending approvals",
                                style = MaterialTheme.typography.titleMedium,
                                color = colorScheme.onSurface
                            )
                            Text(
                                text = "When Jarvis proposes a device command, workflow run, or private memory search, the exact scope will appear here for Allow Once or Deny.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            items(pending, key = { it.id }) { req ->
                PendingApprovalCard(
                    request = req,
                    nowEpochMs = nowEpochMs,
                    onAllowOnce = { onAllowOnce(req) },
                    onDeny = { onDeny(req) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                )
            }
        }

        if (history.isNotEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .padding(top = 4.dp)
                ) {
                    HudSectionHeader(title = "Approval Audit Log", trailing = "${history.size} RECORDS")
                }
            }
            items(history.take(30), key = { "hist_${it.id}" }) { record ->
                ApprovalAuditRow(
                    record = record,
                    nowEpochMs = nowEpochMs,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                )
            }
        }
    }
}

@Composable
private fun PendingApprovalCard(
    request: ApprovalRequest,
    nowEpochMs: Long,
    onAllowOnce: () -> Unit,
    onDeny: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val remainingMs = (request.expiresAtEpochMs - nowEpochMs).coerceAtLeast(0L)
    val isExpired = remainingMs <= 0L
    val remainingLabel = if (isExpired) {
        "EXPIRED"
    } else {
        val secs = (remainingMs / 1000L).toInt()
        val m = secs / 60
        val s = secs % 60
        String.format(Locale.US, "%dm %02ds LEFT", m, s)
    }

    HudPanelCard(
        modifier = modifier.testTag("pending_approval_${request.id}"),
        borderColor = if (isExpired) colorScheme.error else colorScheme.tertiary
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.GppMaybe,
                    contentDescription = null,
                    tint = colorScheme.tertiary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = request.parsedCategory.label.uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    color = colorScheme.tertiary
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Schedule,
                    contentDescription = null,
                    tint = if (remainingMs < 30_000L) colorScheme.error else colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = remainingLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (remainingMs < 30_000L) colorScheme.error else colorScheme.onSurfaceVariant
                )
            }
        }

        ApprovalDetailField("Target", request.target)
        ApprovalDetailField("Resource", request.resource)
        ApprovalDetailField("Operation", request.operation)
        ApprovalDetailField("Purpose", request.purpose)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onAllowOnce,
                enabled = !isExpired && !request.consumed,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colorScheme.primary,
                    contentColor = colorScheme.onPrimary
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("allow_once_${request.id}")
            ) {
                Icon(Icons.Filled.CheckCircle, null, Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("Allow Once")
            }
            OutlinedButton(
                onClick = onDeny,
                border = BorderStroke(1.dp, colorScheme.error.copy(alpha = 0.7f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colorScheme.error),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("deny_${request.id}")
            ) {
                Icon(Icons.Filled.Block, null, Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("Deny")
            }
        }
    }
}

@Composable
private fun ApprovalDetailField(label: String, value: String) {
    val colorScheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurface
        )
    }
}

@Composable
private fun ApprovalAuditRow(
    record: ApprovalRequest,
    nowEpochMs: Long,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val status = record.effectiveStatus(nowEpochMs)
    val accent = when (status) {
        ApprovalStatus.ALLOWED -> colorScheme.primary
        ApprovalStatus.DENIED, ApprovalStatus.REVOKED -> colorScheme.error
        ApprovalStatus.EXPIRED -> colorScheme.onSurfaceVariant
        ApprovalStatus.PENDING -> colorScheme.tertiary
    }
    val stamp = record.createdAt?.toDate()?.let {
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(it)
    } ?: SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(record.expiresAtEpochMs))

    Surface(
        shape = MaterialTheme.shapes.small,
        color = colorScheme.surfaceVariant.copy(alpha = 0.8f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${status.name} • ${record.parsedCategory.label.uppercase()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = accent
                )
                Text(
                    text = stamp,
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "${record.operation} — ${record.target}",
                style = MaterialTheme.typography.titleSmall,
                color = colorScheme.onSurface
            )
            Text(
                text = record.outcomeSummary?.ifBlank { null } ?: record.resource,
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant
            )
        }
    }
}
