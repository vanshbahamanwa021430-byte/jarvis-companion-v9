package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class ApprovalStatus {
    PENDING, ALLOWED, DENIED, EXPIRED, REVOKED;

    companion object {
        fun fromRaw(raw: String): ApprovalStatus =
            entries.firstOrNull { it.name == raw } ?: EXPIRED
    }
}

enum class ApprovalCategory(val label: String) {
    DEVICE_ACTION("Device Action"),
    WORKFLOW_RUN("Workflow Run"),
    PRIVATE_READ("Private Read");

    companion object {
        fun fromRaw(raw: String): ApprovalCategory =
            entries.firstOrNull { it.name == raw } ?: DEVICE_ACTION
    }
}

@Keep
@IgnoreExtraProperties
data class ApprovalRequest(
    @DocumentId val id: String = "",
    val userId: String = "",
    val status: String = ApprovalStatus.PENDING.name,
    val category: String = ApprovalCategory.DEVICE_ACTION.name,
    val target: String = "",
    val resource: String = "",
    val operation: String = "",
    val purpose: String = "",
    val payloadJson: String? = null,
    val workflowRunId: String? = null,
    val expiresAtEpochMs: Long = 0L,
    val consumed: Boolean = false,
    val outcomeSummary: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedStatus: ApprovalStatus get() = ApprovalStatus.fromRaw(status)
    val parsedCategory: ApprovalCategory get() = ApprovalCategory.fromRaw(category)

    fun effectiveStatus(nowMs: Long): ApprovalStatus {
        val current = parsedStatus
        return if (current == ApprovalStatus.PENDING && nowMs >= expiresAtEpochMs) {
            ApprovalStatus.EXPIRED
        } else {
            current
        }
    }
}

enum class WorkflowStatus {
    ACTIVE, PAUSED;

    companion object {
        fun fromRaw(raw: String): WorkflowStatus =
            entries.firstOrNull { it.name == raw } ?: ACTIVE
    }
}

enum class WorkflowRunStatus {
    AWAITING_APPROVAL, RUNNING, COMPLETED, DENIED, EXPIRED, CANCELLED, FAILED;

    companion object {
        fun fromRaw(raw: String): WorkflowRunStatus =
            entries.firstOrNull { it.name == raw } ?: FAILED
    }
}

@Keep
@IgnoreExtraProperties
data class AnytimeWorkflow(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val spokenBrief: String = "",
    val triggerSchedule: String = "",
    val timeZoneId: String = "",
    val sourceScope: String = "",
    val outputFormat: String = "",
    val destination: String = "",
    val status: String = WorkflowStatus.ACTIVE.name,
    val lastRunStatus: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedStatus: WorkflowStatus get() = WorkflowStatus.fromRaw(status)
}

@Keep
@IgnoreExtraProperties
data class WorkflowRunRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val workflowId: String = "",
    val workflowTitle: String = "",
    val occurrenceKey: String = "",
    val status: String = WorkflowRunStatus.AWAITING_APPROVAL.name,
    val lastStep: String = "",
    val decision: String = "PENDING",
    val resultSummary: String? = null,
    val citedSources: String? = null,
    val approvalId: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedStatus: WorkflowRunStatus get() = WorkflowRunStatus.fromRaw(status)
}

data class DraftWorkflowPlan(
    val title: String,
    val spokenBrief: String,
    val triggerSchedule: String,
    val timeZoneId: String,
    val sourceScope: String,
    val outputFormat: String,
    val destination: String,
    val missingDetailQuestion: String? = null
)

enum class MemoryScope(val label: String) {
    PREFERENCE("Preference"),
    PROJECT("Project"),
    CONTEXT("Context");

    companion object {
        fun fromRaw(raw: String): MemoryScope =
            entries.firstOrNull { it.name == raw } ?: PROJECT
    }
}

@Keep
@IgnoreExtraProperties
data class ProjectMemory(
    @DocumentId val id: String = "",
    val userId: String = "",
    val label: String = "",
    val fact: String = "",
    val scopeTag: String = MemoryScope.PROJECT.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedScope: MemoryScope get() = MemoryScope.fromRaw(scopeTag)
}

@Keep
@IgnoreExtraProperties
data class ConsentedConversation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val participants: String = "",
    val consentConfirmed: Boolean = true,
    val rawTranscript: String = "",
    val summary: String = "",
    val unclearFlagged: Boolean = false,
    val retentionDays: Int = 30,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

enum class BuildCheckStatus {
    PASS, WARN;

    companion object {
        fun fromRaw(raw: String): BuildCheckStatus =
            entries.firstOrNull { it.name == raw } ?: WARN
    }
}

@Keep
@IgnoreExtraProperties
data class WorkshopBuild(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val brief: String = "",
    val stack: String = "",
    val revisionNumber: Int = 1,
    val acceptanceChecks: String = "",
    val artifactCode: String = "",
    val previousCode: String? = null,
    val diffSummary: String = "",
    val checkStatus: String = BuildCheckStatus.PASS.name,
    val checkReport: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedCheckStatus: BuildCheckStatus get() = BuildCheckStatus.fromRaw(checkStatus)
}

enum class ResearchGateStatus(val label: String) {
    OPEN("Awaiting Review"),
    APPROVED("Approved"),
    STOPPED("Stopped");

    companion object {
        fun fromRaw(raw: String): ResearchGateStatus =
            entries.firstOrNull { it.name == raw } ?: OPEN
    }
}

@Keep
@IgnoreExtraProperties
data class ResearchLedgerEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val topic: String = "",
    val inputs: String = "",
    val hypothesis: String = "",
    val observedFindings: String = "",
    val confidencePercent: Int = 50,
    val uncertaintyNotes: String = "",
    val citations: String = "",
    val gateStatus: String = ResearchGateStatus.OPEN.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedGateStatus: ResearchGateStatus get() = ResearchGateStatus.fromRaw(gateStatus)
}

enum class DeviceStatus {
    ACTIVE, REVOKED;

    companion object {
        fun fromRaw(raw: String): DeviceStatus =
            entries.firstOrNull { it.name == raw } ?: ACTIVE
    }
}

@Keep
@IgnoreExtraProperties
data class PairedDevice(
    @DocumentId val id: String = "",
    val userId: String = "",
    val deviceName: String = "",
    val platform: String = "",
    val status: String = DeviceStatus.ACTIVE.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedStatus: DeviceStatus get() = DeviceStatus.fromRaw(status)
}

enum class HandoffStatus {
    PENDING, RESUMED, EXPIRED;

    companion object {
        fun fromRaw(raw: String): HandoffStatus =
            entries.firstOrNull { it.name == raw } ?: EXPIRED
    }
}

@Keep
@IgnoreExtraProperties
data class SessionHandoff(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sourceDevice: String = "",
    val sessionSummary: String = "",
    val status: String = HandoffStatus.PENDING.name,
    val expiresAtEpochMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedStatus: HandoffStatus get() = HandoffStatus.fromRaw(status)

    fun effectiveStatus(nowMs: Long): HandoffStatus {
        val current = parsedStatus
        return if (current == HandoffStatus.PENDING && nowMs >= expiresAtEpochMs) {
            HandoffStatus.EXPIRED
        } else {
            current
        }
    }
}

enum class SubsystemHealth(val label: String) {
    HEALTHY("HEALTHY"),
    STALE("STALE"),
    UNAVAILABLE("UNAVAILABLE")
}

data class SubsystemStatus(
    val name: String,
    val health: SubsystemHealth,
    val detail: String,
    val lastCheckedEpochMs: Long,
    val nextAction: String? = null
)
