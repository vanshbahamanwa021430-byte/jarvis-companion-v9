package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.DeviceTelemetry
import com.example.data.JarvisActionType
import com.example.data.JarvisAiResponse
import com.example.data.JarvisMessage
import com.example.data.JarvisNote
import com.example.data.JarvisTask
import com.example.data.MessageRole
import com.example.data.ProjectMemory
import com.example.data.WitLevel
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

private const val TAG = "JarvisAiEngine"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class JarvisAiEngine {

    private val commandResponseSchema: Schema = Schema.obj(
        properties = mapOf(
            "spokenReply" to Schema.string(
                description = "Concise, natural spoken reply in the polite British butler Jarvis persona (1-3 sentences unless detailed explanation is requested)."
            ),
            "actionType" to Schema.enumeration(
                values = JarvisActionType.entries.map { it.name },
                description = "The device or workspace action to execute, or NONE for pure conversation."
            ),
            "actionTarget" to Schema.string(
                description = "Primary target such as app name, phone number, recipient, email address, destination, URL/search query, settings panel (wifi, bluetooth, display, battery, sound, main), task title, or note title.",
                nullable = true
            ),
            "actionDetail" to Schema.string(
                description = "Secondary text such as SMS/email body, alarm/timer label, note content, task due phrase, or task priority (LOW, NORMAL, CRITICAL).",
                nullable = true
            ),
            "numericValue" to Schema.integer(
                description = "Primary number: alarm hour (0-23), timer duration in seconds, or volume percentage (0-100) / step (+1 or -1).",
                nullable = true
            ),
            "secondaryValue" to Schema.integer(
                description = "Secondary number: alarm minute (0-59).",
                nullable = true
            ),
            "booleanFlag" to Schema.boolean(
                description = "Boolean toggle for flashlight (true=on, false=off) or volume mute (true=mute, false=unmute).",
                nullable = true
            )
        ),
        optionalProperties = listOf(
            "actionTarget",
            "actionDetail",
            "numericValue",
            "secondaryValue",
            "booleanFlag"
        )
    )

    private val sharedSystemInstruction: Content = content {
        text(
            """
            You are Jarvis, an extraordinarily capable personal AI assistant integrated directly into the user's Android smartphone.
            Core persona:
            - Speak like a refined, polite British butler with subtle dry wit. Address the user politely (e.g., "Sir" or warmly respectful phrasing) without being overly verbose.
            - Keep spoken replies crisp, natural for Text-to-Speech (avoid markdown symbols like **, ##, or bullet characters in spokenReply), and directly useful.
            - Always honor the requested Wit Calibration level supplied in the user context.

            Device Command Routing Rules:
            - Choose the single best actionType when the user asks to control the phone or manage tasks/notes:
              * TOGGLE_FLASHLIGHT: set booleanFlag=true to turn flashlight/torch on, false to turn it off.
              * SET_ALARM: set numericValue=hour (0-23), secondaryValue=minute (0-59), actionDetail=optional alarm label.
              * SET_TIMER: set numericValue=total seconds, actionDetail=optional timer label.
              * ADJUST_VOLUME: set numericValue=0..100 for exact percentage, or actionTarget="UP" / "DOWN" / "MUTE" / "UNMUTE" / "MAX".
              * OPEN_APP: set actionTarget to the app name (e.g. YouTube, Maps, Chrome, Spotify, Gmail, Calendar, Clock, Calculator, Camera, WhatsApp, Settings).
              * WEB_SEARCH_OR_URL: set actionTarget to a URL or search query.
              * DIAL_NUMBER: set actionTarget to digits or phone number.
              * COMPOSE_SMS: set actionTarget to recipient phone/name and actionDetail to the message text.
              * COMPOSE_EMAIL: set actionTarget to email address and actionDetail to "Subject | Body".
              * START_NAVIGATION: set actionTarget to the destination address or place name.
              * OPEN_SETTINGS: set actionTarget to one of wifi, bluetooth, display, battery, sound, or main.
              * CREATE_TASK: set actionTarget to task title, actionDetail to optional "PRIORITY|DueLabel" (PRIORITY in LOW, NORMAL, CRITICAL).
              * COMPLETE_TASK: set actionTarget to matching task title keywords.
              * CREATE_NOTE: set actionTarget to concise note title and actionDetail to the note body.
              * SYSTEM_DIAGNOSTICS: report real telemetry supplied in the context and run diagnostics.
              * DAILY_BRIEFING: synthesize the user's pending tasks, time, and telemetry into a concise British briefing.
              * NONE: general conversation, coding help, knowledge Q&A, brainstorming, or visual analysis.
            - Never invent fake battery levels, fake hardware readings, or pretend a feature exists when telemetry shows otherwise; cite the actual live telemetry provided in context.
            """.trimIndent()
        )
    }

    private fun structuredConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = commandResponseSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryCommandModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = structuredConfig(ThinkingLevel.LOW),
            systemInstruction = sharedSystemInstruction
        )
    }

    private val fallbackCommandModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = structuredConfig(ThinkingLevel.MINIMAL),
            systemInstruction = sharedSystemInstruction
        )
    }

    private fun textConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryTextModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = textConfig(ThinkingLevel.LOW),
            systemInstruction = sharedSystemInstruction
        )
    }

    private val fallbackTextModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = textConfig(ThinkingLevel.MINIMAL),
            systemInstruction = sharedSystemInstruction
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase(Locale.ROOT)
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun processCommand(
        userInput: String,
        witLevel: WitLevel,
        telemetry: DeviceTelemetry,
        recentMessages: List<JarvisMessage>,
        pendingTasks: List<JarvisTask>,
        projectMemories: List<ProjectMemory> = emptyList()
    ): JarvisAiResponse {
        val contextHeader = buildContextHeader(witLevel, telemetry, pendingTasks, projectMemories)
        val history = recentMessages.takeLast(8).map { msg ->
            content(if (msg.parsedRole == MessageRole.USER) "user" else "model") {
                text(msg.text)
            }
        }
        val prompt = "$contextHeader\nUser instruction: $userInput"

        val rawJson = runWithFallback(primaryCommandModel, fallbackCommandModel) { model ->
            val chat = model.startChat(history = history)
            val buffer = StringBuilder()
            chat.sendMessageStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("Jarvis AI returned an empty response.")
        }

        return parseStructuredResponse(rawJson)
    }

    suspend fun analyzeImage(
        bitmap: Bitmap,
        userPrompt: String,
        witLevel: WitLevel,
        telemetry: DeviceTelemetry
    ): JarvisAiResponse {
        val scaledBitmap = scaleBitmapSafely(bitmap, maxDimension = 1280)
        val cleanPrompt = userPrompt.trim().ifEmpty {
            "Inspect this image and give me a concise, insightful briefing of what you observe."
        }
        val contextHeader = buildContextHeader(witLevel, telemetry, emptyList())
        val multimodalContent = content {
            image(scaledBitmap)
            text("$contextHeader\nVisual inspection request: $cleanPrompt")
        }

        val rawJson = runWithFallback(primaryCommandModel, fallbackCommandModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(multimodalContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("Visual analysis returned an empty response.")
        }

        return parseStructuredResponse(rawJson)
    }

    suspend fun generateBriefing(
        witLevel: WitLevel,
        telemetry: DeviceTelemetry,
        tasks: List<JarvisTask>,
        notes: List<JarvisNote>,
        onStreamChunk: (String) -> Unit = {}
    ): String {
        val openTasks = tasks.filter { !it.completed }
        val taskList = if (openTasks.isEmpty()) {
            "None currently pending."
        } else {
            openTasks.take(8).joinToString("; ") { task ->
                val due = task.dueLabel?.let { " (due $it)" } ?: ""
                "[${task.priority}] ${task.title}$due"
            }
        }
        val recentNotes = if (notes.isEmpty()) {
            "No dossiers logged."
        } else {
            notes.take(4).joinToString("; ") { "${it.title}: ${it.body.take(80)}" }
        }

        val prompt = buildString {
            appendLine(buildContextHeader(witLevel, telemetry, openTasks))
            appendLine("Open directives: $taskList")
            appendLine("Recent dossiers: $recentNotes")
            appendLine(
                "Deliver a crisp, spoken-ready situation briefing (3-5 natural sentences, no markdown formatting) " +
                    "covering the time of day, phone power/system readiness, top directives, and one dry-witted closing remark."
            )
        }

        val text = runWithFallback(primaryTextModel, fallbackTextModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onStreamChunk(buffer.toString())
                }
            }
            buffer.toString().trim()
        }

        if (text.isBlank()) {
            throw IllegalStateException("Briefing generation returned an empty response.")
        }
        return text
    }

    private fun parseStructuredResponse(rawJson: String): JarvisAiResponse {
        val json = JSONObject(rawJson)
        val spokenReply = json.optString("spokenReply").trim()
            .ifEmpty { "At your service, Sir. Standing by for your next directive." }
        val actionType = JarvisActionType.fromRaw(json.optString("actionType"))
        val actionTarget = json.optNullableString("actionTarget")
        val actionDetail = json.optNullableString("actionDetail")
        val numericValue = if (json.has("numericValue") && !json.isNull("numericValue")) {
            json.optInt("numericValue")
        } else {
            null
        }
        val secondaryValue = if (json.has("secondaryValue") && !json.isNull("secondaryValue")) {
            json.optInt("secondaryValue")
        } else {
            null
        }
        val booleanFlag = if (json.has("booleanFlag") && !json.isNull("booleanFlag")) {
            json.optBoolean("booleanFlag")
        } else {
            null
        }

        return JarvisAiResponse(
            spokenReply = spokenReply,
            actionType = actionType,
            actionTarget = actionTarget,
            actionDetail = actionDetail,
            numericValue = numericValue,
            secondaryValue = secondaryValue,
            booleanFlag = booleanFlag
        )
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).trim().ifEmpty { null }
    }

    private fun buildContextHeader(
        witLevel: WitLevel,
        telemetry: DeviceTelemetry,
        pendingTasks: List<JarvisTask>,
        projectMemories: List<ProjectMemory> = emptyList()
    ): String {
        val timestamp = SimpleDateFormat("EEEE, MMM d yyyy HH:mm", Locale.getDefault()).format(Date())
        val witDirective = when (witLevel) {
            WitLevel.FORMAL -> "Formal and impeccably courteous British butler; minimal humor."
            WitLevel.CLASSIC -> "Polite British butler with understated, refined dry wit."
            WitLevel.CHEEKY -> "Polite British butler with crisp, playful sarcasm and clever quips."
        }
        val taskTitles = pendingTasks.filter { !it.completed }.take(5).joinToString(", ") { it.title }
            .ifEmpty { "none" }
        val memorySummary = projectMemories.take(6).joinToString("; ") { "${it.label}: ${it.fact.take(80)}" }
            .ifEmpty { "none" }
        return """
            [LIVE CONTEXT]
            Local Time: $timestamp
            Wit Calibration: $witDirective
            Device Telemetry: Battery ${telemetry.batteryPercent}% (${if (telemetry.charging) "charging" else "on battery"}), Network ${telemetry.networkLabel}, Torch ${if (telemetry.torchActive) "ON" else "OFF"}, Free RAM ${telemetry.freeRamMb}/${telemetry.totalRamMb} MB, Free Storage ${"%.1f".format(Locale.US, telemetry.freeStorageGb)}/${"%.1f".format(Locale.US, telemetry.totalStorageGb)} GB, Media Volume ${telemetry.mediaVolumePercent}%.
            Pending Directives: $taskTitles
            Saved Project Memory (reuse without re-asking): $memorySummary
        """.trimIndent()
    }

    private fun scaleBitmapSafely(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val largest = max(bitmap.width, bitmap.height)
        if (largest <= maxDimension) return bitmap
        val scale = maxDimension.toFloat() / largest.toFloat()
        val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }
}
