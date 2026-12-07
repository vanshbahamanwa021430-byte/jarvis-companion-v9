package com.example.ai

import android.util.Log
import com.example.data.AnytimeWorkflow
import com.example.data.BuildCheckStatus
import com.example.data.DraftWorkflowPlan
import com.example.data.ResearchLedgerEntry
import com.example.data.WorkshopBuild
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.Locale

private const val V9_AI_TAG = "CompanionV9AiService"
private const val V9_PRIMARY = "gemini-4-hydrogen"
private const val V9_FALLBACK = "gemini-3.5-flash-lite"
private const val V9_PRIMARY_TIMEOUT_MS = 25_000L
private const val V9_FALLBACK_TIMEOUT_MS = 35_000L

private val V9_TRANSIENT_STATUS = Regex("\\b(?:429|503|504)\\b")
private val V9_NON_TRANSIENT_STATUS = Regex("\\b(?:400|401|403)\\b")
private val V9_TRANSIENT_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

class CompanionV9AiService {

    // 1. Speech-to-Workflow Plan Schema
    private val workflowPlanSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Short 3-6 word workflow title."),
            "triggerSchedule" to Schema.string(description = "Readable schedule e.g. Every Friday at 18:00 or On demand."),
            "sourceScope" to Schema.string(description = "Exact workspace scope to read upon approval e.g. Dossiers (last 7 days), Open Directives."),
            "outputFormat" to Schema.string(description = "Output format e.g. Bullet summary with citations."),
            "destination" to Schema.string(description = "Delivery destination e.g. Show in Jarvis."),
            "missingDetailQuestion" to Schema.string(
                description = "Only if a material detail is genuinely ambiguous; otherwise null.",
                nullable = true
            )
        ),
        optionalProperties = listOf("missingDetailQuestion")
    )

    // 2. Scoped Workflow Execution Summary Schema
    private val workflowSummarySchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string(description = "Factual summary generated strictly from the provided approved source items."),
            "citedSources" to Schema.string(description = "Semicolon-separated exact titles of source items referenced.")
        )
    )

    // 3. Workshop Build Mode Schema
    private val buildArtifactSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Concise software artifact title."),
            "stack" to Schema.string(description = "Chosen modern technology stack."),
            "acceptanceChecks" to Schema.string(description = "Numbered list of 3-5 verifiable acceptance checks."),
            "artifactCode" to Schema.string(description = "Clean, self-contained runnable source code snippet implementing the brief."),
            "diffSummary" to Schema.string(description = "Clear before-and-after change summary compared to the prior revision or initial build."),
            "checkStatus" to Schema.enumeration(values = listOf("PASS", "WARN"), description = "PASS if all checks are satisfied cleanly, WARN if any caveat or regression exists."),
            "checkReport" to Schema.string(description = "Honest verification report mapping each acceptance check to PASS or WARN.")
        )
    )

    // 4. Research Mode Experiment Ledger Schema
    private val researchLedgerSchema = Schema.obj(
        properties = mapOf(
            "hypothesis" to Schema.string(description = "Clear testable hypothesis."),
            "observedFindings" to Schema.string(description = "Reproducible observations and calculations separating observed clues from estimates."),
            "confidencePercent" to Schema.integer(description = "Calibrated integer confidence 0..100 (never 100 unless mathematically certain)."),
            "uncertaintyNotes" to Schema.string(description = "Explicit remaining uncertainties, assumptions, and measurement limits."),
            "citations" to Schema.string(description = "Cited sources or dataset references.")
        )
    )

    // 5. Consented Conversation Memory Summary Schema
    private val conversationSummarySchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string(description = "Accurate timestamped summary using confirmed participant labels. Explicitly mark unclear audio as [unclear audio] rather than guessing."),
            "unclearFlagged" to Schema.boolean(description = "True if any portion of the transcript appeared ambiguous, cut off, or unclear.")
        )
    )

    private fun buildModel(modelName: String, level: ThinkingLevel, schema: Schema): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            }
        )

    private val primaryWorkflowModel by lazy { buildModel(V9_PRIMARY, ThinkingLevel.LOW, workflowPlanSchema) }
    private val fallbackWorkflowModel by lazy { buildModel(V9_FALLBACK, ThinkingLevel.MINIMAL, workflowPlanSchema) }

    private val primaryRunModel by lazy { buildModel(V9_PRIMARY, ThinkingLevel.LOW, workflowSummarySchema) }
    private val fallbackRunModel by lazy { buildModel(V9_FALLBACK, ThinkingLevel.MINIMAL, workflowSummarySchema) }

    private val primaryBuildModel by lazy { buildModel(V9_PRIMARY, ThinkingLevel.LOW, buildArtifactSchema) }
    private val fallbackBuildModel by lazy { buildModel(V9_FALLBACK, ThinkingLevel.MINIMAL, buildArtifactSchema) }

    private val primaryResearchModel by lazy { buildModel(V9_PRIMARY, ThinkingLevel.LOW, researchLedgerSchema) }
    private val fallbackResearchModel by lazy { buildModel(V9_FALLBACK, ThinkingLevel.MINIMAL, researchLedgerSchema) }

    private val primaryConvModel by lazy { buildModel(V9_PRIMARY, ThinkingLevel.LOW, conversationSummarySchema) }
    private val fallbackConvModel by lazy { buildModel(V9_FALLBACK, ThinkingLevel.MINIMAL, conversationSummarySchema) }

    suspend fun draftWorkflowPlan(spokenOutcome: String, timeZoneId: String): DraftWorkflowPlan {
        val prompt = """
            Convert this user request into an Anytime Workflow plan for Jarvis Companion.
            Time zone: $timeZoneId
            User outcome: "$spokenOutcome"
            Rules:
            - Choose sensible defaults for routine details (e.g., destination = "Show in Jarvis", outputFormat = "Bullet summary with citations").
            - Only set missingDetailQuestion if a material detail is genuinely missing.
            - Reminder: scheduling grants NO permission; each run requests one-time approval at run time.
        """.trimIndent()

        val json = JSONObject(streamStructured(primaryWorkflowModel, fallbackWorkflowModel, prompt))
        return DraftWorkflowPlan(
            title = json.optString("title").ifBlank { "Scheduled Workflow" },
            spokenBrief = spokenOutcome,
            triggerSchedule = json.optString("triggerSchedule").ifBlank { "On demand" },
            timeZoneId = timeZoneId,
            sourceScope = json.optString("sourceScope").ifBlank { "Workspace Directives & Dossiers" },
            outputFormat = json.optString("outputFormat").ifBlank { "Structured summary with citations" },
            destination = json.optString("destination").ifBlank { "Show in Jarvis" },
            missingDetailQuestion = if (json.has("missingDetailQuestion") && !json.isNull("missingDetailQuestion")) {
                json.optString("missingDetailQuestion").trim().ifEmpty { null }
            } else null
        )
    }

    suspend fun executeScopedWorkflowSummary(
        workflow: AnytimeWorkflow,
        approvedScopeItems: List<String>
    ): Pair<String, String> {
        val sourcesBlock = if (approvedScopeItems.isEmpty()) {
            "No records found inside the approved scope."
        } else {
            approvedScopeItems.joinToString("\n")
        }
        val prompt = """
            Execute this approved Anytime Workflow run strictly on the approved source items below.
            Workflow: ${workflow.title}
            Requested format: ${workflow.outputFormat}
            Approved scope: ${workflow.sourceScope}
            Source items:
            $sourcesBlock
            Never fabricate items outside the provided list. Cite exact source titles used.
        """.trimIndent()

        val json = JSONObject(streamStructured(primaryRunModel, fallbackRunModel, prompt))
        val summary = json.optString("summary").ifBlank { "No matching source items found in approved scope." }
        val cited = json.optString("citedSources").ifBlank { "None" }
        return summary to cited
    }

    suspend fun generateWorkshopBuild(
        brief: String,
        existingBuild: WorkshopBuild? = null
    ): WorkshopBuild {
        val prompt = if (existingBuild == null) {
            """
            You are Jarvis Workshop Build Mode. Turn this mobile brief into a clean, self-contained software revision v1.
            Brief: "$brief"
            Choose an appropriate modern stack, define 3-5 acceptance checks, write concise readable code, and produce an honest checkReport.
            """.trimIndent()
        } else {
            """
            You are Jarvis Workshop Build Mode. Apply this shorthand follow-up revision to the existing artifact.
            Existing Title: ${existingBuild.title}
            Existing Stack: ${existingBuild.stack}
            Existing Revision: v${existingBuild.revisionNumber}
            Previous Code:
            ${existingBuild.artifactCode.take(5000)}
            Requested Change: "$brief"
            Return updated artifactCode, clear before-and-after diffSummary, updated acceptanceChecks, and an honest checkReport (use WARN if any trade-off or regression exists).
            """.trimIndent()
        }

        val json = JSONObject(streamStructured(primaryBuildModel, fallbackBuildModel, prompt))
        val nextRevision = (existingBuild?.revisionNumber ?: 0) + 1
        return WorkshopBuild(
            id = existingBuild?.id.orEmpty(),
            title = json.optString("title").ifBlank { existingBuild?.title ?: "Workspace Artifact" },
            brief = brief,
            stack = json.optString("stack").ifBlank { existingBuild?.stack ?: "Kotlin + Jetpack Compose" },
            revisionNumber = nextRevision,
            acceptanceChecks = json.optString("acceptanceChecks").ifBlank { "1. Core brief satisfied" },
            artifactCode = json.optString("artifactCode").ifBlank { "// Artifact code generated" },
            previousCode = existingBuild?.artifactCode,
            diffSummary = json.optString("diffSummary").ifBlank { "Revision v$nextRevision generated." },
            checkStatus = BuildCheckStatus.fromRaw(json.optString("checkStatus")).name,
            checkReport = json.optString("checkReport").ifBlank { "Checks evaluated." }
        )
    }

    suspend fun generateResearchLedger(topic: String, inputs: String): ResearchLedgerEntry {
        val prompt = """
            You are Jarvis Research Mode (Griot-inspired experiment ledger).
            Topic: "$topic"
            Provided Inputs / Data: "$inputs"
            Rules:
            - Clearly distinguish observed clues/calculations from estimates.
            - Never imply confidence is certainty; include explicit measurement limits and assumptions in uncertaintyNotes.
            - Provide transparent citations/references.
        """.trimIndent()

        val json = JSONObject(streamStructured(primaryResearchModel, fallbackResearchModel, prompt))
        return ResearchLedgerEntry(
            topic = topic,
            inputs = inputs,
            hypothesis = json.optString("hypothesis").ifBlank { "Evaluate stated inputs against objective criteria." },
            observedFindings = json.optString("observedFindings").ifBlank { "No decisive findings from supplied inputs." },
            confidencePercent = json.optInt("confidencePercent", 60).coerceIn(0, 100),
            uncertaintyNotes = json.optString("uncertaintyNotes").ifBlank { "Limited to provided inputs; independent verification advised." },
            citations = json.optString("citations").ifBlank { "User-supplied dataset" }
        )
    }

    suspend fun summarizeConsentedConversation(
        title: String,
        participants: String,
        rawTranscript: String
    ): Pair<String, Boolean> {
        val prompt = """
            Summarize this participant-consented conversation accurately.
            Session Title: $title
            Confirmed Participants: $participants
            Transcript:
            $rawTranscript
            Rules:
            - Use confirmed participant labels only.
            - Preserve any timestamps present.
            - If any line appears fragmented, garbled, or incomplete, explicitly mark [unclear audio] and set unclearFlagged=true rather than guessing.
        """.trimIndent()

        val json = JSONObject(streamStructured(primaryConvModel, fallbackConvModel, prompt))
        val summary = json.optString("summary").ifBlank { rawTranscript.take(500) }
        val unclear = json.optBoolean("unclearFlagged", false) ||
            summary.contains("[unclear", ignoreCase = true)
        return summary to unclear
    }

    private suspend fun streamStructured(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        prompt: String
    ): String {
        val raw = runWithFallback(primary, fallback) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }
        if (raw.isBlank()) {
            throw IllegalStateException("AI service returned an empty structured response.")
        }
        return raw
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(V9_PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(V9_AI_TAG, "Primary v9 model timed out; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransient(e)) throw e
            Log.w(V9_AI_TAG, "Primary v9 model transient failure; failing over", e)
        }
        return withTimeout(V9_FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    private fun isTransient(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase(Locale.ROOT)
            if ("app check" in msg || V9_NON_TRANSIENT_STATUS.containsMatchIn(msg)) return false
            return V9_TRANSIENT_STATUS.containsMatchIn(msg) || V9_TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }
}
