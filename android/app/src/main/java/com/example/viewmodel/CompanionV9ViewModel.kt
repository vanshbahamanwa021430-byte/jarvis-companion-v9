package com.example.viewmodel

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.MainActivity
import com.example.R
import com.example.ai.CompanionV9AiService
import com.example.data.ActionExecutionOutcome
import com.example.data.AnytimeWorkflow
import com.example.data.ApprovalCategory
import com.example.data.ApprovalRequest
import com.example.data.ApprovalStatus
import com.example.data.CompanionV9Repository
import com.example.data.ConsentedConversation
import com.example.data.DeviceStatus
import com.example.data.DeviceTelemetry
import com.example.data.DraftWorkflowPlan
import com.example.data.HandoffStatus
import com.example.data.JarvisAiResponse
import com.example.data.JarvisNote
import com.example.data.JarvisTask
import com.example.data.MemoryScope
import com.example.data.PairedDevice
import com.example.data.ProjectMemory
import com.example.data.ResearchGateStatus
import com.example.data.ResearchLedgerEntry
import com.example.data.SessionHandoff
import com.example.data.SubsystemHealth
import com.example.data.SubsystemStatus
import com.example.data.WorkflowRunRecord
import com.example.data.WorkflowRunStatus
import com.example.data.WorkflowStatus
import com.example.data.WorkshopBuild
import com.example.voice.JarvisVoiceCoordinator
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private const val V9_VM_TAG = "CompanionV9VM"
private const val HANDOFF_CHANNEL_ID = "jarvis_handoff_alerts"
private const val HANDOFF_NOTIF_ID = 4912
private const val APPROVAL_TTL_DEVICE_MS = 120_000L
private const val APPROVAL_TTL_WORKFLOW_MS = 300_000L
private const val HANDOFF_TTL_MS = 300_000L

data class PrivateSearchUnlock(
    val query: String,
    val matches: List<ConsentedConversation>,
    val unlockedAtEpochMs: Long
)

data class ConsentedRecorderUiState(
    val recordingActive: Boolean = false,
    val consentConfirmed: Boolean = false,
    val title: String = "",
    val participants: String = "",
    val retentionDays: Int = 30,
    val transcriptLines: List<String> = emptyList(),
    val isSummarizing: Boolean = false
)

class CompanionV9ViewModel(
    private val userId: String,
    context: Context,
    private val repository: CompanionV9Repository = CompanionV9Repository(context),
    private val aiService: CompanionV9AiService = CompanionV9AiService()
) : ViewModel() {

    private val appContext = context.applicationContext

    private val _nowEpochMs = MutableStateFlow(System.currentTimeMillis())
    val nowEpochMs: StateFlow<Long> = _nowEpochMs.asStateFlow()

    val approvals: StateFlow<List<ApprovalRequest>> = repository.observeApprovals(userId)
        .safeStateIn(emptyList())
    val workflows: StateFlow<List<AnytimeWorkflow>> = repository.observeWorkflows(userId)
        .safeStateIn(emptyList())
    val workflowRuns: StateFlow<List<WorkflowRunRecord>> = repository.observeWorkflowRuns(userId)
        .safeStateIn(emptyList())
    val memories: StateFlow<List<ProjectMemory>> = repository.observeMemories(userId)
        .safeStateIn(emptyList())
    val conversations: StateFlow<List<ConsentedConversation>> = repository.observeConversations(userId)
        .safeStateIn(emptyList())
    val builds: StateFlow<List<WorkshopBuild>> = repository.observeBuilds(userId)
        .safeStateIn(emptyList())
    val researchEntries: StateFlow<List<ResearchLedgerEntry>> = repository.observeResearch(userId)
        .safeStateIn(emptyList())
    val devices: StateFlow<List<PairedDevice>> = repository.observeDevices(userId)
        .safeStateIn(emptyList())
    val handoffs: StateFlow<List<SessionHandoff>> = repository.observeHandoffs(userId)
        .safeStateIn(emptyList())

    val pendingApprovalsCount: StateFlow<Int> = combine(approvals, nowEpochMs) { list, now ->
        list.count { !it.consumed && it.effectiveStatus(now) == ApprovalStatus.PENDING }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val activeValidHandoff: StateFlow<SessionHandoff?> = combine(handoffs, nowEpochMs) { list, now ->
        list.firstOrNull { it.effectiveStatus(now) == HandoffStatus.PENDING }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _draftWorkflow = MutableStateFlow<DraftWorkflowPlan?>(null)
    val draftWorkflow: StateFlow<DraftWorkflowPlan?> = _draftWorkflow.asStateFlow()

    private val _isDraftingWorkflow = MutableStateFlow(false)
    val isDraftingWorkflow: StateFlow<Boolean> = _isDraftingWorkflow.asStateFlow()

    private val _isBuildingArtifact = MutableStateFlow(false)
    val isBuildingArtifact: StateFlow<Boolean> = _isBuildingArtifact.asStateFlow()

    private val _isResearching = MutableStateFlow(false)
    val isResearching: StateFlow<Boolean> = _isResearching.asStateFlow()

    private val _recorderState = MutableStateFlow(ConsentedRecorderUiState())
    val recorderState: StateFlow<ConsentedRecorderUiState> = _recorderState.asStateFlow()

    private val _unlockedSearch = MutableStateFlow<PrivateSearchUnlock?>(null)
    val unlockedSearch: StateFlow<PrivateSearchUnlock?> = _unlockedSearch.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    val currentDeviceId: String = "${Build.MANUFACTURER}_${Build.MODEL}_${Build.BOARD}"
        .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        .take(64)

    val currentDeviceLabel: String = listOf(Build.MANUFACTURER, Build.MODEL)
        .filter { it.isNotBlank() }
        .joinToString(" ")
        .ifBlank { "Android Device" }

    init {
        viewModelScope.launch {
            while (isActive) {
                _nowEpochMs.value = System.currentTimeMillis()
                delay(1_000L)
            }
        }
        enrollCurrentDevice()
    }

    fun dismissStatus() {
        _statusMessage.value = null
    }

    // --- APPROVAL GATE ---

    suspend fun stageDeviceActionApproval(response: JarvisAiResponse, rawInput: String): Result<String> {
        val payload = JSONObject().apply {
            put("spokenReply", response.spokenReply)
            put("actionType", response.actionType.name)
            if (response.actionTarget != null) put("actionTarget", response.actionTarget)
            if (response.actionDetail != null) put("actionDetail", response.actionDetail)
            if (response.numericValue != null) put("numericValue", response.numericValue)
            if (response.secondaryValue != null) put("secondaryValue", response.secondaryValue)
            if (response.booleanFlag != null) put("booleanFlag", response.booleanFlag)
        }.toString()

        val targetDesc = response.actionTarget?.ifBlank { null } ?: currentDeviceLabel
        val resourceDesc = when {
            response.actionDetail != null -> "${response.actionType.name}: ${response.actionDetail.take(120)}"
            response.numericValue != null -> "${response.actionType.name} (${response.numericValue})"
            response.booleanFlag != null -> "${response.actionType.name} (${if (response.booleanFlag) "ON" else "OFF"})"
            else -> response.actionType.name
        }

        return repository.createApproval(
            userId = userId,
            category = ApprovalCategory.DEVICE_ACTION,
            target = targetDesc,
            resource = resourceDesc,
            operation = response.actionType.name,
            purpose = "Requested by operator: ${rawInput.take(160)}",
            expiresAtEpochMs = System.currentTimeMillis() + APPROVAL_TTL_DEVICE_MS,
            payloadJson = payload
        )
    }

    fun allowApprovalOnce(
        approval: ApprovalRequest,
        notes: List<JarvisNote>,
        tasks: List<JarvisTask>,
        executeDeviceAction: suspend (String) -> ActionExecutionOutcome
    ) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            if (approval.consumed || approval.parsedStatus != ApprovalStatus.PENDING) {
                _statusMessage.value = "Approval already used or closed; replay blocked."
                return@launch
            }
            if (now >= approval.expiresAtEpochMs) {
                repository.resolveApproval(userId, approval.id, ApprovalStatus.EXPIRED, false, "Expired before approval")
                approval.workflowRunId?.let { runId ->
                    repository.updateWorkflowRun(userId, runId, WorkflowRunStatus.EXPIRED, "Approval expired", "EXPIRED")
                }
                _statusMessage.value = "Approval expired; no action was executed."
                return@launch
            }

            val resolved = repository.resolveApproval(
                userId = userId,
                approvalId = approval.id,
                newStatus = ApprovalStatus.ALLOWED,
                consumed = true,
                outcomeSummary = "Allowed once by operator"
            )
            if (resolved.isFailure) {
                _statusMessage.value = resolved.exceptionOrNull()?.localizedMessage ?: "Approval could not be confirmed."
                return@launch
            }

            when (approval.parsedCategory) {
                ApprovalCategory.DEVICE_ACTION -> {
                    val payload = approval.payloadJson.orEmpty()
                    val outcome = executeDeviceAction(payload)
                    _statusMessage.value = outcome.summary
                    JarvisVoiceCoordinator.speak(outcome.summary, extendConversation = false)
                }
                ApprovalCategory.WORKFLOW_RUN -> {
                    executeApprovedWorkflowRun(approval, notes, tasks)
                }
                ApprovalCategory.PRIVATE_READ -> {
                    val query = runCatching { JSONObject(approval.payloadJson.orEmpty()).optString("query") }
                        .getOrDefault("").trim()
                    val matches = conversations.value.filter { conv ->
                        query.isEmpty() ||
                            conv.title.contains(query, ignoreCase = true) ||
                            conv.summary.contains(query, ignoreCase = true) ||
                            conv.participants.contains(query, ignoreCase = true) ||
                            conv.rawTranscript.contains(query, ignoreCase = true)
                    }
                    _unlockedSearch.value = PrivateSearchUnlock(query, matches, System.currentTimeMillis())
                    _statusMessage.value = "Private read allowed once: ${matches.size} consented conversation(s) matched."
                }
            }
        }
    }

    fun denyApproval(approval: ApprovalRequest) {
        viewModelScope.launch {
            if (approval.parsedStatus != ApprovalStatus.PENDING) return@launch
            repository.resolveApproval(userId, approval.id, ApprovalStatus.DENIED, false, "Denied by operator")
            approval.workflowRunId?.let { runId ->
                repository.updateWorkflowRun(userId, runId, WorkflowRunStatus.DENIED, "Run denied by operator", "DENIED")
            }
            _statusMessage.value = "Approval denied. No access or action occurred."
        }
    }

    fun pauseAndRevokeAllUnused() {
        viewModelScope.launch {
            val pendingIds = approvals.value
                .filter { it.parsedStatus == ApprovalStatus.PENDING && !it.consumed }
                .map { it.id }
            val revokedCount = repository.revokeAllPendingApprovals(userId, pendingIds).getOrDefault(0)
            var pausedCount = 0
            workflows.value.filter { it.parsedStatus == WorkflowStatus.ACTIVE }.forEach { wf ->
                if (repository.updateWorkflowStatus(userId, wf.id, WorkflowStatus.PAUSED, "PAUSED").isSuccess) {
                    pausedCount++
                }
            }
            workflowRuns.value.filter { it.parsedStatus == WorkflowRunStatus.AWAITING_APPROVAL }.forEach { run ->
                repository.updateWorkflowRun(userId, run.id, WorkflowRunStatus.CANCELLED, "Revoked by emergency pause", "REVOKED")
            }
            _unlockedSearch.value = null
            _statusMessage.value = "Emergency pause complete: $revokedCount pending grant(s) revoked, $pausedCount workflow(s) paused."
        }
    }

    // --- ANYTIME WORKFLOWS ---

    fun draftWorkflowFromText(spokenOutcome: String) {
        val cleaned = spokenOutcome.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            _isDraftingWorkflow.value = true
            try {
                val tz = TimeZone.getDefault().id
                _draftWorkflow.value = aiService.draftWorkflowPlan(cleaned, tz)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(V9_VM_TAG, "Workflow draft failed", e)
                _statusMessage.value = e.localizedMessage ?: "Unable to draft workflow plan."
            } finally {
                _isDraftingWorkflow.value = false
            }
        }
    }

    fun clearDraftWorkflow() {
        _draftWorkflow.value = null
    }

    fun confirmCreateWorkflow(plan: DraftWorkflowPlan) {
        viewModelScope.launch {
            repository.createWorkflow(userId, plan)
                .onSuccess {
                    _draftWorkflow.value = null
                    _statusMessage.value = "Workflow saved. No permissions were granted yet; each run requests Allow Once."
                }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Unable to save workflow." }
        }
    }

    fun triggerWorkflowRun(workflow: AnytimeWorkflow) {
        viewModelScope.launch {
            if (workflow.parsedStatus == WorkflowStatus.PAUSED) {
                _statusMessage.value = "Workflow is paused. Resume it before triggering a run."
                return@launch
            }
            val now = System.currentTimeMillis()
            val occurrenceKey = "${workflow.id}_${now / 60_000L}_${now % 1000L}"
            val runResult = repository.createWorkflowRun(
                userId = userId,
                workflowId = workflow.id,
                workflowTitle = workflow.title,
                occurrenceKey = occurrenceKey,
                approvalId = null
            )
            val runId = runResult.getOrElse {
                _statusMessage.value = it.localizedMessage ?: "Unable to stage workflow run."
                return@launch
            }
            val payload = JSONObject().put("workflowId", workflow.id).toString()
            val approvalResult = repository.createApproval(
                userId = userId,
                category = ApprovalCategory.WORKFLOW_RUN,
                target = workflow.title,
                resource = workflow.sourceScope,
                operation = "READ_AND_SUMMARIZE_WORKFLOW",
                purpose = "Run ${workflow.title} (${workflow.outputFormat}) -> ${workflow.destination}",
                expiresAtEpochMs = now + APPROVAL_TTL_WORKFLOW_MS,
                payloadJson = payload,
                workflowRunId = runId
            )
            approvalResult.onSuccess { approvalId ->
                repository.updateWorkflowRun(
                    userId = userId,
                    runId = runId,
                    status = WorkflowRunStatus.AWAITING_APPROVAL,
                    lastStep = "Approval requested before reading ${workflow.sourceScope}",
                    decision = "PENDING",
                    approvalId = approvalId
                )
                _statusMessage.value = "Run staged. Review and Allow Once in Approvals before data is read."
            }.onFailure {
                _statusMessage.value = it.localizedMessage ?: "Failed to create run approval."
            }
        }
    }

    private suspend fun executeApprovedWorkflowRun(
        approval: ApprovalRequest,
        notes: List<JarvisNote>,
        tasks: List<JarvisTask>
    ) {
        val runId = approval.workflowRunId ?: return
        val wfId = runCatching { JSONObject(approval.payloadJson.orEmpty()).optString("workflowId") }.getOrDefault("")
        val workflow = workflows.value.firstOrNull { it.id == wfId } ?: AnytimeWorkflow(
            id = wfId,
            title = approval.target,
            sourceScope = approval.resource,
            outputFormat = "Structured summary with citations",
            destination = "Show in Jarvis"
        )
        repository.updateWorkflowRun(userId, runId, WorkflowRunStatus.RUNNING, "Reading approved workspace scope", "ALLOWED")

        val scopeItems = buildList {
            tasks.take(10).forEach { t ->
                val state = if (t.completed) "DONE" else "OPEN"
                add("Directive [$state/${t.priority}]: ${t.title}${t.dueLabel?.let { " (due $it)" } ?: ""}")
            }
            notes.take(10).forEach { n ->
                add("Dossier [${n.category}] ${n.title}: ${n.body.take(240)}")
            }
            memories.value.take(6).forEach { m ->
                add("Memory [${m.scopeTag}] ${m.label}: ${m.fact.take(160)}")
            }
        }

        try {
            val (summary, cited) = aiService.executeScopedWorkflowSummary(workflow, scopeItems)
            repository.updateWorkflowRun(
                userId = userId,
                runId = runId,
                status = WorkflowRunStatus.COMPLETED,
                lastStep = "Delivered to ${workflow.destination}",
                decision = "ALLOWED",
                resultSummary = summary,
                citedSources = cited
            )
            if (workflow.id.isNotBlank()) {
                repository.updateWorkflowStatus(userId, workflow.id, workflow.parsedStatus, "COMPLETED")
            }
            _statusMessage.value = "Workflow completed: ${workflow.title}"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            repository.updateWorkflowRun(
                userId = userId,
                runId = runId,
                status = WorkflowRunStatus.FAILED,
                lastStep = e.localizedMessage ?: "Execution error",
                decision = "ALLOWED"
            )
            _statusMessage.value = e.localizedMessage ?: "Workflow run failed."
        }
    }

    fun toggleWorkflowPause(workflow: AnytimeWorkflow) {
        val next = if (workflow.parsedStatus == WorkflowStatus.ACTIVE) WorkflowStatus.PAUSED else WorkflowStatus.ACTIVE
        viewModelScope.launch {
            repository.updateWorkflowStatus(userId, workflow.id, next)
                .onSuccess { _statusMessage.value = "Workflow ${next.name.lowercase(Locale.US)}." }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Unable to update workflow." }
        }
    }

    fun cancelWorkflowRun(run: WorkflowRunRecord) {
        viewModelScope.launch {
            repository.updateWorkflowRun(userId, run.id, WorkflowRunStatus.CANCELLED, "Cancelled by operator", "CANCELLED")
            run.approvalId?.let { appId ->
                val pending = approvals.value.firstOrNull { it.id == appId && it.parsedStatus == ApprovalStatus.PENDING }
                if (pending != null) {
                    repository.resolveApproval(userId, appId, ApprovalStatus.REVOKED, false, "Run cancelled")
                }
            }
            _statusMessage.value = "Workflow run cancelled."
        }
    }

    fun deleteWorkflow(workflowId: String) {
        viewModelScope.launch {
            repository.deleteWorkflow(userId, workflowId)
                .onSuccess { _statusMessage.value = "Workflow deleted." }
        }
    }

    // --- WORKSHOP BUILD MODE ---

    fun generateOrReviseBuild(brief: String, existingBuild: WorkshopBuild? = null) {
        val cleaned = brief.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            _isBuildingArtifact.value = true
            try {
                val generated = aiService.generateWorkshopBuild(cleaned, existingBuild)
                val res = if (existingBuild == null) {
                    repository.createBuild(userId, generated).map { Unit }
                } else {
                    repository.updateBuildRevision(userId, existingBuild.id, generated)
                }
                res.onSuccess {
                    _statusMessage.value = "Workshop artifact v${generated.revisionNumber} saved (${generated.checkStatus})."
                }.onFailure {
                    _statusMessage.value = it.localizedMessage ?: "Failed to save build artifact."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(V9_VM_TAG, "Workshop build failed", e)
                _statusMessage.value = e.localizedMessage ?: "Build generation failed."
            } finally {
                _isBuildingArtifact.value = false
            }
        }
    }

    fun deleteBuild(buildId: String) {
        viewModelScope.launch { repository.deleteBuild(userId, buildId) }
    }

    // --- RESEARCH LEDGER ---

    fun createResearchEntry(topic: String, inputs: String) {
        val cleanTopic = topic.trim()
        val cleanInputs = inputs.trim()
        if (cleanTopic.isEmpty() || cleanInputs.isEmpty()) return
        viewModelScope.launch {
            _isResearching.value = true
            try {
                val entry = aiService.generateResearchLedger(cleanTopic, cleanInputs)
                repository.createResearch(userId, entry)
                    .onSuccess { _statusMessage.value = "Research ledger entry recorded. Review before proceeding." }
                    .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to save research ledger." }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(V9_VM_TAG, "Research generation failed", e)
                _statusMessage.value = e.localizedMessage ?: "Research analysis failed."
            } finally {
                _isResearching.value = false
            }
        }
    }

    fun setResearchGate(entryId: String, status: ResearchGateStatus) {
        viewModelScope.launch {
            repository.updateResearchGate(userId, entryId, status)
                .onSuccess { _statusMessage.value = "Research gate updated: ${status.label}" }
        }
    }

    fun deleteResearch(entryId: String) {
        viewModelScope.launch { repository.deleteResearch(userId, entryId) }
    }

    // --- PROJECT MEMORY ("TELL JARVIS ONCE") ---

    fun addMemory(label: String, fact: String, scope: MemoryScope) {
        if (label.isBlank() || fact.isBlank()) return
        viewModelScope.launch {
            repository.addMemory(userId, label, fact, scope)
                .onSuccess { _statusMessage.value = "Memory saved. Jarvis will reuse this fact automatically." }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to save memory." }
        }
    }

    fun updateMemory(memoryId: String, label: String, fact: String, scope: MemoryScope) {
        if (label.isBlank() || fact.isBlank()) return
        viewModelScope.launch {
            repository.updateMemory(userId, memoryId, label, fact, scope)
                .onSuccess { _statusMessage.value = "Project memory updated." }
        }
    }

    fun deleteMemory(memoryId: String) {
        viewModelScope.launch {
            repository.deleteMemory(userId, memoryId)
                .onSuccess { _statusMessage.value = "Project memory removed." }
        }
    }

    // --- CONSENTED CONVERSATION MEMORY ---

    fun updateRecorderDraft(
        title: String = _recorderState.value.title,
        participants: String = _recorderState.value.participants,
        consentConfirmed: Boolean = _recorderState.value.consentConfirmed,
        retentionDays: Int = _recorderState.value.retentionDays
    ) {
        _recorderState.value = _recorderState.value.copy(
            title = title,
            participants = participants,
            consentConfirmed = consentConfirmed,
            retentionDays = retentionDays.coerceIn(1, 365)
        )
    }

    fun startConsentedRecording() {
        val s = _recorderState.value
        if (!s.consentConfirmed) {
            _statusMessage.value = "Confirm participant consent before starting a visible recording."
            return
        }
        _recorderState.value = s.copy(
            recordingActive = true,
            title = s.title.ifBlank { "Consented Session" },
            participants = s.participants.ifBlank { "Operator, Participant" },
            transcriptLines = emptyList()
        )
        _statusMessage.value = "Visible recording active. All participants informed."
    }

    fun appendConsentedTranscriptLine(speaker: String, line: String) {
        val text = line.trim()
        if (text.isEmpty() || !_recorderState.value.recordingActive) return
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val formatted = "[$stamp] ${speaker.ifBlank { "Speaker" }}: $text"
        _recorderState.value = _recorderState.value.copy(
            transcriptLines = _recorderState.value.transcriptLines + formatted
        )
    }

    fun cancelConsentedRecording() {
        _recorderState.value = _recorderState.value.copy(
            recordingActive = false,
            transcriptLines = emptyList(),
            isSummarizing = false
        )
        _statusMessage.value = "Visible recording discarded without saving."
    }

    fun stopAndSaveConsentedConversation() {
        val s = _recorderState.value
        if (!s.recordingActive || !s.consentConfirmed) return
        val raw = s.transcriptLines.joinToString("\n").trim()
        if (raw.isEmpty()) {
            _statusMessage.value = "Add at least one transcript line before saving."
            return
        }
        viewModelScope.launch {
            _recorderState.value = s.copy(isSummarizing = true)
            try {
                val (summary, unclear) = aiService.summarizeConsentedConversation(s.title, s.participants, raw)
                repository.addConversation(
                    userId = userId,
                    title = s.title,
                    participants = s.participants,
                    consentConfirmed = true,
                    rawTranscript = raw,
                    summary = summary,
                    unclearFlagged = unclear,
                    retentionDays = s.retentionDays
                ).onSuccess {
                    _recorderState.value = ConsentedRecorderUiState(retentionDays = s.retentionDays)
                    _statusMessage.value = "Consented conversation saved with ${s.retentionDays}-day retention."
                }.onFailure {
                    _recorderState.value = s.copy(isSummarizing = false)
                    _statusMessage.value = it.localizedMessage ?: "Failed to save conversation."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _recorderState.value = s.copy(isSummarizing = false)
                _statusMessage.value = e.localizedMessage ?: "Summarization failed."
            }
        }
    }

    fun deleteConversation(convId: String) {
        viewModelScope.launch {
            repository.deleteConversation(userId, convId)
                .onSuccess {
                    _unlockedSearch.value = _unlockedSearch.value?.let { unlock ->
                        unlock.copy(matches = unlock.matches.filterNot { it.id == convId })
                    }
                    _statusMessage.value = "Recorded conversation deleted."
                }
        }
    }

    fun requestPrivateConversationSearch(query: String) {
        val cleaned = query.trim()
        viewModelScope.launch {
            val payload = JSONObject().put("query", cleaned).toString()
            repository.createApproval(
                userId = userId,
                category = ApprovalCategory.PRIVATE_READ,
                target = "Consented Conversation Memory",
                resource = if (cleaned.isEmpty()) "All saved consented summaries" else "Search query: \"$cleaned\"",
                operation = "PRIVATE_CONVERSATION_READ",
                purpose = "One-time scoped search across saved participant-consented conversations.",
                expiresAtEpochMs = System.currentTimeMillis() + APPROVAL_TTL_DEVICE_MS,
                payloadJson = payload
            ).onSuccess {
                _statusMessage.value = "Private read approval created. Tap Allow Once in Approvals to view matches."
            }.onFailure {
                _statusMessage.value = it.localizedMessage ?: "Unable to request read approval."
            }
        }
    }

    fun clearUnlockedSearch() {
        _unlockedSearch.value = null
    }

    // --- MONITOR MODE HONESTY ---

    fun computeSubsystemStatuses(
        telemetry: DeviceTelemetry,
        lastTelemetryEpochMs: Long,
        sentinelRunning: Boolean,
        hasMicPermission: Boolean,
        hasNotifPermission: Boolean,
        nowMs: Long
    ): List<SubsystemStatus> {
        val telemetryAgeMs = if (lastTelemetryEpochMs == 0L) Long.MAX_VALUE else nowMs - lastTelemetryEpochMs
        val telemetryHealth = when {
            lastTelemetryEpochMs == 0L -> SubsystemHealth.UNAVAILABLE
            telemetryAgeMs > 60_000L -> SubsystemHealth.STALE
            else -> SubsystemHealth.HEALTHY
        }
        val sentinelHealth = when {
            !hasMicPermission -> SubsystemHealth.UNAVAILABLE
            sentinelRunning -> SubsystemHealth.HEALTHY
            else -> SubsystemHealth.UNAVAILABLE
        }
        val notifHealth = if (hasNotifPermission) SubsystemHealth.HEALTHY else SubsystemHealth.UNAVAILABLE
        val approvalHealth = if (pendingApprovalsCount.value > 0) SubsystemHealth.STALE else SubsystemHealth.HEALTHY
        val activeDevices = devices.value.count { it.parsedStatus == DeviceStatus.ACTIVE }

        return listOf(
            SubsystemStatus(
                name = "Device Telemetry Link",
                health = telemetryHealth,
                detail = if (lastTelemetryEpochMs == 0L) "No sensor sample received yet" else "Battery ${telemetry.batteryPercent}% • ${telemetry.networkLabel}",
                lastCheckedEpochMs = lastTelemetryEpochMs,
                nextAction = if (telemetryHealth != SubsystemHealth.HEALTHY) "Tap refresh telemetry" else null
            ),
            SubsystemStatus(
                name = "24/7 Voice Sentinel",
                health = sentinelHealth,
                detail = when {
                    !hasMicPermission -> "Microphone permission not granted"
                    sentinelRunning -> "Foreground wake-word service active"
                    else -> "Sentinel disengaged (standby)"
                },
                lastCheckedEpochMs = nowMs,
                nextAction = when {
                    !hasMicPermission -> "Grant microphone access in Protocol"
                    !sentinelRunning -> "Enable 24/7 Sentinel if hands-free wake is desired"
                    else -> null
                }
            ),
            SubsystemStatus(
                name = "Approval Gate Queue",
                health = approvalHealth,
                detail = "${pendingApprovalsCount.value} pending one-use request(s)",
                lastCheckedEpochMs = nowMs,
                nextAction = if (pendingApprovalsCount.value > 0) "Review pending grants in Approvals" else null
            ),
            SubsystemStatus(
                name = "Handoff Alerts & Devices",
                health = if (activeDevices > 0 && notifHealth == SubsystemHealth.HEALTHY) SubsystemHealth.HEALTHY else SubsystemHealth.STALE,
                detail = "$activeDevices paired device(s) • Generic alerts ${if (hasNotifPermission) "ready" else "blocked"}",
                lastCheckedEpochMs = nowMs,
                nextAction = if (!hasNotifPermission) "Grant notification permission in Protocol" else null
            )
        )
    }

    // --- PAIRED DEVICES & SESSION HANDOFF ---

    fun enrollCurrentDevice() {
        viewModelScope.launch {
            repository.enrollDevice(
                userId = userId,
                deviceId = currentDeviceId,
                deviceName = currentDeviceLabel,
                platform = "Android ${Build.VERSION.RELEASE}"
            )
        }
    }

    fun revokeDevice(deviceId: String) {
        viewModelScope.launch {
            repository.revokeDevice(userId, deviceId)
                .onSuccess { _statusMessage.value = "Device access revoked." }
        }
    }

    fun createSessionHandoff(sessionSummary: String) {
        val summary = sessionSummary.trim().ifBlank { "Continue active Jarvis Companion session on Android." }
        viewModelScope.launch {
            val expiresAt = System.currentTimeMillis() + HANDOFF_TTL_MS
            repository.createHandoff(userId, currentDeviceLabel, summary, expiresAt)
                .onSuccess {
                    postGenericHandoffNotification()
                    _statusMessage.value = "Session handoff created (valid 5 min). Generic alert posted with no private details."
                }
                .onFailure {
                    _statusMessage.value = it.localizedMessage ?: "Failed to create session handoff."
                }
        }
    }

    fun resumeHandoff(handoff: SessionHandoff, onResumed: (String) -> Unit) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            if (handoff.parsedStatus != HandoffStatus.PENDING) {
                _statusMessage.value = "Handoff already ${handoff.parsedStatus.name.lowercase(Locale.US)}."
                return@launch
            }
            if (now >= handoff.expiresAtEpochMs) {
                repository.updateHandoffStatus(userId, handoff.id, HandoffStatus.EXPIRED)
                _statusMessage.value = "Session handoff expired before resume."
                return@launch
            }
            repository.updateHandoffStatus(userId, handoff.id, HandoffStatus.RESUMED)
                .onSuccess {
                    _statusMessage.value = "Same-session handoff resumed from ${handoff.sourceDevice}."
                    onResumed(handoff.sessionSummary)
                }
                .onFailure {
                    _statusMessage.value = it.localizedMessage ?: "Unable to resume session handoff."
                }
        }
    }

    private fun postGenericHandoffNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                HANDOFF_CHANNEL_ID,
                "Jarvis Session Handoff",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Generic privacy-safe alerts when a Jarvis session handoff is ready to resume."
            }
            manager.createNotificationChannel(channel)
        }
        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            HANDOFF_NOTIF_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Specification v9: Generic notification only — never leak private content on lock screen.
        val notification = NotificationCompat.Builder(appContext, HANDOFF_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Jarvis Companion")
            .setContentText("Session handoff ready — tap to review")
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(pendingIntent)
            .build()
        manager.notify(HANDOFF_NOTIF_ID, notification)
    }

    private fun <T> Flow<List<T>>.safeStateIn(initial: List<T>): StateFlow<List<T>> =
        this.catch { error ->
            val fsError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsError == null && error is CancellationException) throw error
            Log.e(V9_VM_TAG, "Firestore stream error", error)
            emit(initial)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)
}
