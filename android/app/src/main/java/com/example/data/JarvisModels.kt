package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class MessageRole {
    USER,
    JARVIS;

    companion object {
        fun fromRaw(raw: String): MessageRole =
            entries.firstOrNull { it.name == raw } ?: JARVIS
    }
}

enum class TaskPriority(val label: String) {
    LOW("Low"),
    NORMAL("Normal"),
    CRITICAL("Critical");

    companion object {
        fun fromRaw(raw: String): TaskPriority =
            entries.firstOrNull { it.name == raw } ?: NORMAL
    }
}

enum class NoteCategory(val label: String) {
    INTEL("Intel"),
    PERSONAL("Personal"),
    REMINDER("Reminder");

    companion object {
        fun fromRaw(raw: String): NoteCategory =
            entries.firstOrNull { it.name == raw } ?: INTEL
    }
}

enum class WitLevel(val label: String, val subtitle: String) {
    FORMAL("Formal", "Polished, deferential British butler"),
    CLASSIC("Classic", "Signature dry wit and understated charm"),
    CHEEKY("Cheeky", "Sharp British sarcasm with playful banter");

    companion object {
        fun fromRaw(raw: String): WitLevel =
            entries.firstOrNull { it.name == raw } ?: CLASSIC
    }
}

@Keep
@IgnoreExtraProperties
data class JarvisMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = MessageRole.JARVIS.name,
    val text: String = "",
    val actionTag: String? = null,
    val actionSummary: String? = null,
    val hasImage: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    val parsedRole: MessageRole get() = MessageRole.fromRaw(role)
}

@Keep
@IgnoreExtraProperties
data class JarvisTask(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val priority: String = TaskPriority.NORMAL.name,
    val dueLabel: String? = null,
    val completed: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedPriority: TaskPriority get() = TaskPriority.fromRaw(priority)
}

@Keep
@IgnoreExtraProperties
data class JarvisNote(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val body: String = "",
    val category: String = NoteCategory.INTEL.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedCategory: NoteCategory get() = NoteCategory.fromRaw(category)
}

@Keep
@IgnoreExtraProperties
data class JarvisPreferences(
    @DocumentId val id: String = "preferences",
    val userId: String = "",
    val continuousConversation: Boolean = true,
    val sentinelEnabled: Boolean = false,
    val witLevel: String = WitLevel.CLASSIC.name,
    val speechRate: Double = 1.0,
    val speechPitch: Double = 0.96,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedWitLevel: WitLevel get() = WitLevel.fromRaw(witLevel)
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class DeviceTelemetry(
    val batteryPercent: Int = 100,
    val charging: Boolean = false,
    val networkLabel: String = "Online",
    val torchActive: Boolean = false,
    val freeRamMb: Long = 0L,
    val totalRamMb: Long = 1L,
    val freeStorageGb: Double = 0.0,
    val totalStorageGb: Double = 1.0,
    val mediaVolumePercent: Int = 50
)

sealed interface VoiceSessionState {
    data object Standby : VoiceSessionState
    data object SentinelWakeWait : VoiceSessionState
    data class Listening(
        val partialTranscript: String = "",
        val rmsNormalized: Float = 0f
    ) : VoiceSessionState
    data class Processing(
        val transcript: String,
        val streamingPreview: String = ""
    ) : VoiceSessionState
    data class Speaking(
        val spokenText: String
    ) : VoiceSessionState
    data class Error(val message: String) : VoiceSessionState
}

enum class JarvisActionType {
    NONE,
    SET_ALARM,
    SET_TIMER,
    TOGGLE_FLASHLIGHT,
    ADJUST_VOLUME,
    OPEN_APP,
    WEB_SEARCH_OR_URL,
    DIAL_NUMBER,
    COMPOSE_SMS,
    COMPOSE_EMAIL,
    START_NAVIGATION,
    OPEN_SETTINGS,
    CREATE_TASK,
    COMPLETE_TASK,
    CREATE_NOTE,
    SYSTEM_DIAGNOSTICS,
    DAILY_BRIEFING;

    companion object {
        fun fromRaw(raw: String?): JarvisActionType =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: NONE
    }
}

data class JarvisAiResponse(
    val spokenReply: String,
    val actionType: JarvisActionType = JarvisActionType.NONE,
    val actionTarget: String? = null,
    val actionDetail: String? = null,
    val numericValue: Int? = null,
    val secondaryValue: Int? = null,
    val booleanFlag: Boolean? = null
)

data class ActionExecutionOutcome(
    val tag: String,
    val summary: String,
    val succeeded: Boolean
)
