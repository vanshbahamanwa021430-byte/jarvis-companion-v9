package com.example.data

import android.content.Context
import com.example.R
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class CompanionV9Repository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        run {
            val appCtx = context.applicationContext
            val resId = appCtx.resources.getIdentifier("firestore_database_id", "string", appCtx.packageName)
            val dbId = if (resId != 0) appCtx.getString(resId) else "(default)"
            FirebaseFirestore.getInstance(dbId)
        }
    )

    private fun requireUserId(expectedUid: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("Google Sign-In required before accessing workspace.")
        if (expectedUid != null) {
            check(uid == expectedUid) { "Active user mismatch; refusing cross-user access." }
        }
        return uid
    }

    private fun userDoc(uid: String) = db.collection("users").document(uid)

    private inline fun <reified T> observeUserCollection(
        userId: String,
        collectionName: String,
        limitCount: Long = 100L,
        crossinline timestampSelector: (T) -> Timestamp?
    ): Flow<List<T>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/$collectionName"
        emitAll(
            userDoc(uid).collection(collectionName)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(limitCount)
                .snapshots()
                .map { snap ->
                    snap.toObjects(T::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { timestampSelector(it) ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    // --- APPROVALS ---

    fun observeApprovals(userId: String): Flow<List<ApprovalRequest>> =
        observeUserCollection(userId, "approvals", 80L) { it.createdAt }

    suspend fun createApproval(
        userId: String,
        category: ApprovalCategory,
        target: String,
        resource: String,
        operation: String,
        purpose: String,
        expiresAtEpochMs: Long,
        payloadJson: String? = null,
        workflowRunId: String? = null
    ): Result<String> {
        var path = "users/$userId/approvals"
        return try {
            val uid = requireUserId(userId)
            val docRef = userDoc(uid).collection("approvals").document()
            path = docRef.path
            val payload: Map<String, Any> = mapOf(
                "userId" to uid,
                "status" to ApprovalStatus.PENDING.name,
                "category" to category.name,
                "target" to target.trim().take(160).ifEmpty { "Device" },
                "resource" to resource.trim().take(240).ifEmpty { "Workspace" },
                "operation" to operation.trim().take(120).ifEmpty { "ACTION" },
                "purpose" to purpose.trim().take(400).ifEmpty { "User requested action" },
                "payloadJson" to payloadJson?.take(2000)?.ifEmpty { null },
                "workflowRunId" to workflowRunId?.take(128)?.ifEmpty { null },
                "expiresAtEpochMs" to expiresAtEpochMs,
                "consumed" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }.mapValues { it.value!! }
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun resolveApproval(
        userId: String,
        approvalId: String,
        newStatus: ApprovalStatus,
        consumed: Boolean,
        outcomeSummary: String? = null
    ): Result<Unit> {
        val path = "users/$userId/approvals/$approvalId"
        return try {
            val uid = requireUserId(userId)
            val updates: Map<String, Any> = mapOf(
                "status" to newStatus.name,
                "consumed" to (consumed || newStatus == ApprovalStatus.ALLOWED),
                "outcomeSummary" to outcomeSummary?.trim()?.take(400)?.ifEmpty { null },
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }.mapValues { it.value!! }
            userDoc(uid).collection("approvals").document(approvalId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun revokeAllPendingApprovals(userId: String, pendingIds: List<String>): Result<Int> {
        val path = "users/$userId/approvals"
        return try {
            val uid = requireUserId(userId)
            var count = 0
            for (id in pendingIds) {
                val res = resolveApproval(
                    userId = uid,
                    approvalId = id,
                    newStatus = ApprovalStatus.REVOKED,
                    consumed = false,
                    outcomeSummary = "Revoked by emergency pause"
                )
                if (res.isSuccess) count++
            }
            Result.success(count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- ANYTIME WORKFLOWS & RUNS ---

    fun observeWorkflows(userId: String): Flow<List<AnytimeWorkflow>> =
        observeUserCollection(userId, "workflows", 50L) { it.createdAt }

    fun observeWorkflowRuns(userId: String): Flow<List<WorkflowRunRecord>> =
        observeUserCollection(userId, "workflowRuns", 80L) { it.createdAt }

    suspend fun createWorkflow(userId: String, plan: DraftWorkflowPlan): Result<String> {
        var path = "users/$userId/workflows"
        return try {
            val uid = requireUserId(userId)
            val docRef = userDoc(uid).collection("workflows").document()
            path = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "title" to plan.title.trim().take(160).ifEmpty { "Scheduled Workflow" },
                "spokenBrief" to plan.spokenBrief.trim().take(600).ifEmpty { plan.title.take(600) },
                "triggerSchedule" to plan.triggerSchedule.trim().take(120).ifEmpty { "On demand" },
                "timeZoneId" to plan.timeZoneId.trim().take(64).ifEmpty { "UTC" },
                "sourceScope" to plan.sourceScope.trim().take(240).ifEmpty { "Workspace Dossiers" },
                "outputFormat" to plan.outputFormat.trim().take(120).ifEmpty { "Concise summary" },
                "destination" to plan.destination.trim().take(120).ifEmpty { "Show in Jarvis" },
                "status" to WorkflowStatus.ACTIVE.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateWorkflowStatus(
        userId: String,
        workflowId: String,
        status: WorkflowStatus,
        lastRunStatus: String? = null
    ): Result<Unit> {
        val path = "users/$userId/workflows/$workflowId"
        return try {
            val uid = requireUserId(userId)
            val updates: Map<String, Any> = mapOf(
                "status" to status.name,
                "lastRunStatus" to lastRunStatus?.take(64)?.ifEmpty { null },
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }.mapValues { it.value!! }
            userDoc(uid).collection("workflows").document(workflowId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteWorkflow(userId: String, workflowId: String): Result<Unit> =
        deleteUserDoc(userId, "workflows", workflowId)

    suspend fun createWorkflowRun(
        userId: String,
        workflowId: String,
        workflowTitle: String,
        occurrenceKey: String,
        approvalId: String?
    ): Result<String> {
        var path = "users/$userId/workflowRuns"
        return try {
            val uid = requireUserId(userId)
            val docRef = userDoc(uid).collection("workflowRuns").document()
            path = docRef.path
            val payload: Map<String, Any> = mapOf(
                "userId" to uid,
                "workflowId" to workflowId.take(128),
                "workflowTitle" to workflowTitle.trim().take(160),
                "occurrenceKey" to occurrenceKey.take(128),
                "status" to WorkflowRunStatus.AWAITING_APPROVAL.name,
                "lastStep" to "Awaiting one-time run approval before reading private scope",
                "decision" to "PENDING",
                "approvalId" to approvalId?.take(128),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }.mapValues { it.value!! }
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateWorkflowRun(
        userId: String,
        runId: String,
        status: WorkflowRunStatus,
        lastStep: String,
        decision: String,
        resultSummary: String? = null,
        citedSources: String? = null,
        approvalId: String? = null
    ): Result<Unit> {
        val path = "users/$userId/workflowRuns/$runId"
        return try {
            val uid = requireUserId(userId)
            val updates: Map<String, Any> = mapOf(
                "status" to status.name,
                "lastStep" to lastStep.trim().take(200),
                "decision" to decision,
                "resultSummary" to resultSummary?.trim()?.take(4000)?.ifEmpty { null },
                "citedSources" to citedSources?.trim()?.take(600)?.ifEmpty { null },
                "approvalId" to approvalId?.take(128)?.ifEmpty { null },
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }.mapValues { it.value!! }
            userDoc(uid).collection("workflowRuns").document(runId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- PROJECT MEMORY ("TELL JARVIS ONCE") ---

    fun observeMemories(userId: String): Flow<List<ProjectMemory>> =
        observeUserCollection(userId, "memories", 60L) { it.createdAt }

    suspend fun addMemory(
        userId: String,
        label: String,
        fact: String,
        scope: MemoryScope
    ): Result<String> {
        var path = "users/$userId/memories"
        return try {
            val uid = requireUserId(userId)
            val docRef = userDoc(uid).collection("memories").document()
            path = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "label" to label.trim().take(120),
                "fact" to fact.trim().take(1000),
                "scopeTag" to scope.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateMemory(
        userId: String,
        memoryId: String,
        label: String,
        fact: String,
        scope: MemoryScope
    ): Result<Unit> {
        val path = "users/$userId/memories/$memoryId"
        return try {
            val uid = requireUserId(userId)
            userDoc(uid).collection("memories").document(memoryId).update(
                mapOf(
                    "label" to label.trim().take(120),
                    "fact" to fact.trim().take(1000),
                    "scopeTag" to scope.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMemory(userId: String, memoryId: String): Result<Unit> =
        deleteUserDoc(userId, "memories", memoryId)

    // --- CONSENTED CONVERSATION MEMORY ---

    fun observeConversations(userId: String): Flow<List<ConsentedConversation>> =
        observeUserCollection(userId, "conversations", 50L) { it.createdAt }

    suspend fun addConversation(
        userId: String,
        title: String,
        participants: String,
        consentConfirmed: Boolean,
        rawTranscript: String,
        summary: String,
        unclearFlagged: Boolean,
        retentionDays: Int
    ): Result<String> {
        if (!consentConfirmed) {
            return Result.failure(IllegalArgumentException("Participant consent must be confirmed before saving."))
        }
        var path = "users/$userId/conversations"
        return try {
            val uid = requireUserId(userId)
            val docRef = userDoc(uid).collection("conversations").document()
            path = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "title" to title.trim().take(160).ifEmpty { "Recorded Session" },
                "participants" to participants.trim().take(240).ifEmpty { "Confirmed participants" },
                "consentConfirmed" to true,
                "rawTranscript" to rawTranscript.trim().take(8000),
                "summary" to summary.trim().take(4000),
                "unclearFlagged" to unclearFlagged,
                "retentionDays" to retentionDays.coerceIn(1, 365),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteConversation(userId: String, convId: String): Result<Unit> =
        deleteUserDoc(userId, "conversations", convId)

    // --- WORKSHOP BUILD MODE ---

    fun observeBuilds(userId: String): Flow<List<WorkshopBuild>> =
        observeUserCollection(userId, "builds", 30L) { it.createdAt }

    suspend fun createBuild(userId: String, build: WorkshopBuild): Result<String> {
        var path = "users/$userId/builds"
        return try {
            val uid = requireUserId(userId)
            val docRef = userDoc(uid).collection("builds").document()
            path = docRef.path
            val payload: Map<String, Any> = mapOf(
                "userId" to uid,
                "title" to build.title.trim().take(160),
                "brief" to build.brief.trim().take(1000),
                "stack" to build.stack.trim().take(120),
                "revisionNumber" to build.revisionNumber.coerceIn(1, 999),
                "acceptanceChecks" to build.acceptanceChecks.trim().take(2000),
                "artifactCode" to build.artifactCode.trim().take(12000),
                "previousCode" to build.previousCode?.trim()?.take(12000)?.ifEmpty { null },
                "diffSummary" to build.diffSummary.trim().take(2000),
                "checkStatus" to build.parsedCheckStatus.name,
                "checkReport" to build.checkReport.trim().take(2000),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }.mapValues { it.value!! }
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateBuildRevision(userId: String, buildId: String, updated: WorkshopBuild): Result<Unit> {
        val path = "users/$userId/builds/$buildId"
        return try {
            val uid = requireUserId(userId)
            val updates: Map<String, Any> = mapOf(
                "title" to updated.title.trim().take(160),
                "brief" to updated.brief.trim().take(1000),
                "stack" to updated.stack.trim().take(120),
                "revisionNumber" to updated.revisionNumber.coerceIn(1, 999),
                "acceptanceChecks" to updated.acceptanceChecks.trim().take(2000),
                "artifactCode" to updated.artifactCode.trim().take(12000),
                "previousCode" to updated.previousCode?.trim()?.take(12000)?.ifEmpty { null },
                "diffSummary" to updated.diffSummary.trim().take(2000),
                "checkStatus" to updated.parsedCheckStatus.name,
                "checkReport" to updated.checkReport.trim().take(2000),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }.mapValues { it.value!! }
            userDoc(uid).collection("builds").document(buildId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteBuild(userId: String, buildId: String): Result<Unit> =
        deleteUserDoc(userId, "builds", buildId)

    // --- RESEARCH EXPERIMENT LEDGER ---

    fun observeResearch(userId: String): Flow<List<ResearchLedgerEntry>> =
        observeUserCollection(userId, "research", 40L) { it.createdAt }

    suspend fun createResearch(userId: String, entry: ResearchLedgerEntry): Result<String> {
        var path = "users/$userId/research"
        return try {
            val uid = requireUserId(userId)
            val docRef = userDoc(uid).collection("research").document()
            path = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "topic" to entry.topic.trim().take(200),
                "inputs" to entry.inputs.trim().take(1500),
                "hypothesis" to entry.hypothesis.trim().take(1000),
                "observedFindings" to entry.observedFindings.trim().take(4000),
                "confidencePercent" to entry.confidencePercent.coerceIn(0, 100),
                "uncertaintyNotes" to entry.uncertaintyNotes.trim().take(2000),
                "citations" to entry.citations.trim().take(2000),
                "gateStatus" to ResearchGateStatus.OPEN.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateResearchGate(
        userId: String,
        entryId: String,
        gateStatus: ResearchGateStatus
    ): Result<Unit> {
        val path = "users/$userId/research/$entryId"
        return try {
            val uid = requireUserId(userId)
            userDoc(uid).collection("research").document(entryId).update(
                mapOf(
                    "gateStatus" to gateStatus.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteResearch(userId: String, entryId: String): Result<Unit> =
        deleteUserDoc(userId, "research", entryId)

    // --- PAIRED DEVICES & SESSION HANDOFFS ---

    fun observeDevices(userId: String): Flow<List<PairedDevice>> =
        observeUserCollection(userId, "devices", 20L) { it.createdAt }

    suspend fun enrollDevice(
        userId: String,
        deviceId: String,
        deviceName: String,
        platform: String
    ): Result<Unit> {
        val safeId = deviceId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(120)
        val path = "users/$userId/devices/$safeId"
        return try {
            val uid = requireUserId(userId)
            val docRef = userDoc(uid).collection("devices").document(safeId)
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "deviceName" to deviceName.trim().take(120),
                        "status" to DeviceStatus.ACTIVE.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "deviceName" to deviceName.trim().take(120),
                        "platform" to platform.trim().take(64),
                        "status" to DeviceStatus.ACTIVE.name,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun revokeDevice(userId: String, deviceId: String): Result<Unit> {
        val path = "users/$userId/devices/$deviceId"
        return try {
            val uid = requireUserId(userId)
            userDoc(uid).collection("devices").document(deviceId).update(
                mapOf(
                    "status" to DeviceStatus.REVOKED.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeHandoffs(userId: String): Flow<List<SessionHandoff>> =
        observeUserCollection(userId, "handoffs", 20L) { it.createdAt }

    suspend fun createHandoff(
        userId: String,
        sourceDevice: String,
        sessionSummary: String,
        expiresAtEpochMs: Long
    ): Result<String> {
        var path = "users/$userId/handoffs"
        return try {
            val uid = requireUserId(userId)
            val docRef = userDoc(uid).collection("handoffs").document()
            path = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "sourceDevice" to sourceDevice.trim().take(120),
                    "sessionSummary" to sessionSummary.trim().take(600),
                    "status" to HandoffStatus.PENDING.name,
                    "expiresAtEpochMs" to expiresAtEpochMs,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateHandoffStatus(
        userId: String,
        handoffId: String,
        status: HandoffStatus
    ): Result<Unit> {
        val path = "users/$userId/handoffs/$handoffId"
        return try {
            val uid = requireUserId(userId)
            userDoc(uid).collection("handoffs").document(handoffId).update(
                mapOf(
                    "status" to status.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    private suspend fun deleteUserDoc(userId: String, collection: String, docId: String): Result<Unit> {
        val path = "users/$userId/$collection/$docId"
        return try {
            val uid = requireUserId(userId)
            userDoc(uid).collection(collection).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private fun logStreamErrorIfActive(
        error: Throwable,
        uid: String,
        operationType: OperationType,
        path: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
    }
}
