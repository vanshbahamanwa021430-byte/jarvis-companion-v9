package com.example.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.JarvisAiEngine
import com.example.data.ActionExecutionOutcome
import com.example.data.DeviceTelemetry
import com.example.data.JarvisActionType
import com.example.data.JarvisAiResponse
import com.example.data.JarvisFirestoreRepository
import com.example.data.JarvisMessage
import com.example.data.JarvisNote
import com.example.data.JarvisPreferences
import com.example.data.JarvisTask
import com.example.data.MessageRole
import com.example.data.NoteCategory
import com.example.data.ProjectMemory
import com.example.data.TaskPriority
import com.example.data.UiState
import com.example.data.VoiceSessionState
import com.example.data.WitLevel
import com.example.device.DeviceCommandExecutor
import org.json.JSONObject
import com.example.voice.JarvisSentinelService
import com.example.voice.JarvisVoiceCoordinator
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private const val VM_TAG = "JarvisViewModel"

sealed interface BriefingState {
    data object Idle : BriefingState
    data class Streaming(val text: String) : BriefingState
    data class Ready(val text: String) : BriefingState
    data class Error(val message: String) : BriefingState
}

class JarvisViewModel(
    private val userId: String,
    context: Context,
    private val repository: JarvisFirestoreRepository = JarvisFirestoreRepository(context),
    private val aiEngine: JarvisAiEngine = JarvisAiEngine(),
    private val deviceExecutor: DeviceCommandExecutor = DeviceCommandExecutor(context)
) : ViewModel() {

    private val appContext = context.applicationContext

    val messagesState: StateFlow<UiState<List<JarvisMessage>>> = repository
        .observeMessages(userId)
        .map<List<JarvisMessage>, UiState<List<JarvisMessage>>> { UiState.Success(it) }
        .catch { error ->
            val fsError = unwrapFirestoreError(error)
            if (fsError == null && error is CancellationException) throw error
            emit(UiState.Error(fsError?.localizedMessage ?: error.localizedMessage ?: "Failed to sync conversation."))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    val tasksState: StateFlow<UiState<List<JarvisTask>>> = repository
        .observeTasks(userId)
        .map<List<JarvisTask>, UiState<List<JarvisTask>>> { UiState.Success(it) }
        .catch { error ->
            val fsError = unwrapFirestoreError(error)
            if (fsError == null && error is CancellationException) throw error
            emit(UiState.Error(fsError?.localizedMessage ?: error.localizedMessage ?: "Failed to sync directives."))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    val notesState: StateFlow<UiState<List<JarvisNote>>> = repository
        .observeNotes(userId)
        .map<List<JarvisNote>, UiState<List<JarvisNote>>> { UiState.Success(it) }
        .catch { error ->
            val fsError = unwrapFirestoreError(error)
            if (fsError == null && error is CancellationException) throw error
            emit(UiState.Error(fsError?.localizedMessage ?: error.localizedMessage ?: "Failed to sync dossiers."))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    val preferencesState: StateFlow<JarvisPreferences> = repository
        .observePreferences(userId)
        .catch { error ->
            val fsError = unwrapFirestoreError(error)
            if (fsError == null && error is CancellationException) throw error
            emit(JarvisPreferences(userId = userId))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), JarvisPreferences(userId = userId))

    val voiceState: StateFlow<VoiceSessionState> = JarvisVoiceCoordinator.voiceState
    val sentinelRunning: StateFlow<Boolean> = JarvisVoiceCoordinator.sentinelRunning
    val sentinelPaused: StateFlow<Boolean> = JarvisVoiceCoordinator.sentinelPaused

    private val _telemetry = MutableStateFlow(DeviceTelemetry())
    val telemetry: StateFlow<DeviceTelemetry> = _telemetry.asStateFlow()

    private val _lastTelemetryEpochMs = MutableStateFlow(0L)
    val lastTelemetryEpochMs: StateFlow<Long> = _lastTelemetryEpochMs.asStateFlow()

    private val _briefingState = MutableStateFlow<BriefingState>(BriefingState.Idle)
    val briefingState: StateFlow<BriefingState> = _briefingState.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    @Volatile
    var projectMemoriesProvider: () -> List<ProjectMemory> = { emptyList() }

    @Volatile
    var stageDeviceActionApproval: (suspend (JarvisAiResponse, String) -> Result<String>)? = null

    private var activeCommandJob: Job? = null

    init {
        JarvisVoiceCoordinator.initialize(appContext)
        JarvisVoiceCoordinator.attachUiCommandHandler { spokenTranscript ->
            sendCommand(spokenTranscript, speakReply = true)
        }

        viewModelScope.launch {
            preferencesState.collect { prefs ->
                JarvisVoiceCoordinator.updateVoicePreferences(
                    continuous = prefs.continuousConversation,
                    rate = prefs.speechRate.toFloat(),
                    pitch = prefs.speechPitch.toFloat()
                )
            }
        }

        // Periodic live telemetry refresh off the main thread every 12 seconds while active
        viewModelScope.launch {
            while (isActive) {
                _telemetry.value = withContext(Dispatchers.IO) { deviceExecutor.readTelemetry() }
                _lastTelemetryEpochMs.value = System.currentTimeMillis()
                delay(12_000L)
            }
        }
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    fun refreshTelemetry() {
        viewModelScope.launch {
            _telemetry.value = withContext(Dispatchers.IO) { deviceExecutor.readTelemetry() }
            _lastTelemetryEpochMs.value = System.currentTimeMillis()
        }
    }

    fun handleArcCoreTap(hasRecordAudioPermission: Boolean, onRequestMicPermission: () -> Unit) {
        when (voiceState.value) {
            is VoiceSessionState.Speaking -> {
                // Instant barge-in
                if (hasRecordAudioPermission) {
                    JarvisVoiceCoordinator.startInteractiveListening()
                } else {
                    JarvisVoiceCoordinator.stopSpeakingOnly()
                    onRequestMicPermission()
                }
            }
            is VoiceSessionState.Listening -> {
                JarvisVoiceCoordinator.stopAllVoiceActivity()
            }
            is VoiceSessionState.Processing -> {
                activeCommandJob?.cancel()
                JarvisVoiceCoordinator.stopAllVoiceActivity()
            }
            is VoiceSessionState.Standby,
            is VoiceSessionState.SentinelWakeWait,
            is VoiceSessionState.Error -> {
                if (hasRecordAudioPermission) {
                    JarvisVoiceCoordinator.startInteractiveListening()
                } else {
                    onRequestMicPermission()
                }
            }
        }
    }

    fun setSentinelEnabled(enabled: Boolean) {
        if (enabled) {
            JarvisSentinelService.start(appContext)
            _statusBanner.value = "24/7 Sentinel engaged. Say \"Jarvis\" anytime."
        } else {
            JarvisSentinelService.stop(appContext)
            _statusBanner.value = "24/7 Sentinel disengaged."
        }
        val current = preferencesState.value
        updatePreferences(
            continuousConversation = current.continuousConversation,
            sentinelEnabled = enabled,
            witLevel = current.parsedWitLevel,
            speechRate = current.speechRate.toFloat(),
            speechPitch = current.speechPitch.toFloat()
        )
    }

    fun sendCommand(rawInput: String, speakReply: Boolean = true) {
        val input = rawInput.trim()
        if (input.isEmpty()) return

        activeCommandJob?.cancel()
        activeCommandJob = viewModelScope.launch {
            JarvisVoiceCoordinator.markProcessing(input)
            val currentTelemetry = withContext(Dispatchers.IO) { deviceExecutor.readTelemetry() }
                .also { _telemetry.value = it }
            val currentPrefs = preferencesState.value
            val recentMessages = (messagesState.value as? UiState.Success)?.data.orEmpty()
            val currentTasks = (tasksState.value as? UiState.Success)?.data.orEmpty()

            repository.addMessage(userId, MessageRole.USER, input).onFailure {
                _statusBanner.value = "Cloud sync warning: ${it.localizedMessage ?: "unable to save message"}"
            }

            try {
                val aiResponse = aiEngine.processCommand(
                    userInput = input,
                    witLevel = currentPrefs.parsedWitLevel,
                    telemetry = currentTelemetry,
                    recentMessages = recentMessages,
                    pendingTasks = currentTasks,
                    projectMemories = projectMemoriesProvider()
                )

                val stager = stageDeviceActionApproval
                if (isProtectedDeviceAction(aiResponse.actionType) && stager != null) {
                    val staged = stager.invoke(aiResponse, input)
                    val neutralNotice = if (staged.isSuccess) {
                        "Approval required before executing ${aiResponse.actionType.name}. Open Approvals to Allow Once or Deny."
                    } else {
                        "Action paused: unable to create approval record (${staged.exceptionOrNull()?.localizedMessage ?: "error"})."
                    }
                    repository.addMessage(
                        userId = userId,
                        role = MessageRole.JARVIS,
                        text = neutralNotice,
                        actionTag = "APPROVAL_REQUIRED",
                        actionSummary = "${aiResponse.actionType.name} held pending Allow Once"
                    )
                    _statusBanner.value = neutralNotice
                    if (speakReply) {
                        JarvisVoiceCoordinator.speak(neutralNotice, extendConversation = false)
                    } else {
                        JarvisVoiceCoordinator.stopAllVoiceActivity()
                    }
                    return@launch
                }

                val outcome = executeRoutedAction(aiResponse, currentTasks)
                _telemetry.value = withContext(Dispatchers.IO) { deviceExecutor.readTelemetry() }
                _lastTelemetryEpochMs.value = System.currentTimeMillis()

                val finalReply = if (outcome != null && !outcome.succeeded) {
                    "${aiResponse.spokenReply} (${outcome.summary})"
                } else {
                    aiResponse.spokenReply
                }

                repository.addMessage(
                    userId = userId,
                    role = MessageRole.JARVIS,
                    text = finalReply,
                    actionTag = outcome?.tag,
                    actionSummary = outcome?.summary
                )

                if (speakReply) {
                    JarvisVoiceCoordinator.speak(finalReply, extendConversation = true)
                } else {
                    JarvisVoiceCoordinator.stopAllVoiceActivity()
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(VM_TAG, "Command inference timed out", e)
                val msg = "My apologies, Sir. The neural uplink timed out—please try once more."
                JarvisVoiceCoordinator.markError(msg)
                _statusBanner.value = msg
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "Command inference failed", e)
                val msg = e.localizedMessage ?: "AI core encountered an unexpected error."
                JarvisVoiceCoordinator.markError(msg)
                _statusBanner.value = msg
            }
        }
    }

    fun analyzePhoto(uri: Uri, userPrompt: String) {
        activeCommandJob?.cancel()
        activeCommandJob = viewModelScope.launch {
            val promptText = userPrompt.trim().ifEmpty { "Analyze this image." }
            JarvisVoiceCoordinator.markProcessing("Visual scan: $promptText")
            try {
                val bitmap = withContext(Dispatchers.IO) { decodeBitmapFromUri(uri) }
                    ?: throw IllegalStateException("Unable to read selected image.")
                val currentTelemetry = withContext(Dispatchers.IO) { deviceExecutor.readTelemetry() }
                    .also { _telemetry.value = it }
                val currentPrefs = preferencesState.value

                repository.addMessage(
                    userId = userId,
                    role = MessageRole.USER,
                    text = promptText,
                    hasImage = true
                )

                val aiResponse = aiEngine.analyzeImage(
                    bitmap = bitmap,
                    userPrompt = promptText,
                    witLevel = currentPrefs.parsedWitLevel,
                    telemetry = currentTelemetry
                )

                repository.addMessage(
                    userId = userId,
                    role = MessageRole.JARVIS,
                    text = aiResponse.spokenReply,
                    actionTag = "OPTICAL_SCAN",
                    actionSummary = "Visual analysis completed",
                    hasImage = true
                )
                JarvisVoiceCoordinator.speak(aiResponse.spokenReply, extendConversation = true)
            } catch (e: TimeoutCancellationException) {
                Log.e(VM_TAG, "Visual analysis timed out", e)
                val msg = "Optical scan timed out. Please try again with a clearer connection."
                JarvisVoiceCoordinator.markError(msg)
                _statusBanner.value = msg
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "Visual analysis failed", e)
                val msg = e.localizedMessage ?: "Visual analysis failed."
                JarvisVoiceCoordinator.markError(msg)
                _statusBanner.value = msg
            }
        }
    }

    fun generateDailyBriefing(speakAloud: Boolean = true) {
        viewModelScope.launch {
            _briefingState.value = BriefingState.Streaming("")
            val currentTelemetry = withContext(Dispatchers.IO) { deviceExecutor.readTelemetry() }
                .also { _telemetry.value = it }
            val currentTasks = (tasksState.value as? UiState.Success)?.data.orEmpty()
            val currentNotes = (notesState.value as? UiState.Success)?.data.orEmpty()
            val witLevel = preferencesState.value.parsedWitLevel
            try {
                val fullBriefing = aiEngine.generateBriefing(
                    witLevel = witLevel,
                    telemetry = currentTelemetry,
                    tasks = currentTasks,
                    notes = currentNotes,
                    onStreamChunk = { partial ->
                        _briefingState.value = BriefingState.Streaming(partial)
                    }
                )
                _briefingState.value = BriefingState.Ready(fullBriefing)
                if (speakAloud) {
                    JarvisVoiceCoordinator.speak(fullBriefing, extendConversation = false)
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(VM_TAG, "Briefing timed out", e)
                _briefingState.value = BriefingState.Error("Briefing uplink timed out. Please retry.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "Briefing generation failed", e)
                _briefingState.value = BriefingState.Error(
                    e.localizedMessage ?: "Unable to compile situation briefing."
                )
            }
        }
    }

    private suspend fun executeRoutedAction(
        response: JarvisAiResponse,
        existingTasks: List<JarvisTask>
    ): ActionExecutionOutcome? {
        return when (response.actionType) {
            JarvisActionType.CREATE_TASK -> {
                val title = response.actionTarget?.trim().orEmpty()
                if (title.isEmpty()) return null
                val parts = response.actionDetail?.split("|", limit = 2).orEmpty()
                val priority = parts.getOrNull(0)?.let { raw ->
                    TaskPriority.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
                } ?: TaskPriority.NORMAL
                val due = if (parts.size > 1) {
                    parts[1].trim().ifEmpty { null }
                } else {
                    response.actionDetail?.takeIf { raw ->
                        TaskPriority.entries.none { it.name.equals(raw.trim(), ignoreCase = true) }
                    }
                }
                val result = repository.addTask(userId, title, priority, due)
                if (result.isSuccess) {
                    ActionExecutionOutcome("DIRECTIVE_ADDED", "Logged directive: $title", true)
                } else {
                    ActionExecutionOutcome("DIRECTIVE_ERROR", result.exceptionOrNull()?.localizedMessage ?: "Save failed", false)
                }
            }
            JarvisActionType.COMPLETE_TASK -> {
                val needle = response.actionTarget?.trim()?.lowercase(Locale.US).orEmpty()
                val match = existingTasks.firstOrNull { !it.completed && it.title.lowercase(Locale.US).contains(needle) }
                    ?: existingTasks.firstOrNull { !it.completed }
                if (match != null) {
                    val res = repository.toggleTaskCompleted(userId, match.id, true)
                    if (res.isSuccess) {
                        ActionExecutionOutcome("DIRECTIVE_DONE", "Completed: ${match.title}", true)
                    } else {
                        ActionExecutionOutcome("DIRECTIVE_ERROR", "Could not update directive.", false)
                    }
                } else {
                    ActionExecutionOutcome("DIRECTIVE_NONE", "No matching open directive found.", false)
                }
            }
            JarvisActionType.CREATE_NOTE -> {
                val title = response.actionTarget?.trim()?.ifEmpty { "Field Note" } ?: "Field Note"
                val body = response.actionDetail?.trim()?.ifEmpty { title } ?: title
                val res = repository.addNote(userId, title, body, NoteCategory.INTEL)
                if (res.isSuccess) {
                    ActionExecutionOutcome("DOSSIER_SAVED", "Archived note: $title", true)
                } else {
                    ActionExecutionOutcome("DOSSIER_ERROR", "Unable to save note.", false)
                }
            }
            JarvisActionType.DAILY_BRIEFING -> {
                generateDailyBriefing(speakAloud = false)
                ActionExecutionOutcome("BRIEFING_SYNCED", "Daily briefing updated", true)
            }
            else -> deviceExecutor.executeDeviceAction(response)
        }
    }

    suspend fun executeApprovedDeviceAction(payloadJson: String): ActionExecutionOutcome {
        return try {
            val json = JSONObject(payloadJson)
            val response = JarvisAiResponse(
                spokenReply = json.optString("spokenReply", "Action executed."),
                actionType = JarvisActionType.fromRaw(json.optString("actionType")),
                actionTarget = json.optString("actionTarget").ifBlank { null },
                actionDetail = json.optString("actionDetail").ifBlank { null },
                numericValue = if (json.has("numericValue") && !json.isNull("numericValue")) json.optInt("numericValue") else null,
                secondaryValue = if (json.has("secondaryValue") && !json.isNull("secondaryValue")) json.optInt("secondaryValue") else null,
                booleanFlag = if (json.has("booleanFlag") && !json.isNull("booleanFlag")) json.optBoolean("booleanFlag") else null
            )
            val outcome = withContext(Dispatchers.IO) {
                deviceExecutor.executeDeviceAction(response)
            } ?: ActionExecutionOutcome("ACTION_SKIPPED", "No executable device action.", false)
            _telemetry.value = withContext(Dispatchers.IO) { deviceExecutor.readTelemetry() }
            _lastTelemetryEpochMs.value = System.currentTimeMillis()
            repository.addMessage(
                userId = userId,
                role = MessageRole.JARVIS,
                text = "Approved action completed: ${outcome.summary}",
                actionTag = outcome.tag,
                actionSummary = outcome.summary
            )
            outcome
        } catch (e: Exception) {
            ActionExecutionOutcome("ACTION_ERROR", e.localizedMessage ?: "Malformed action payload.", false)
        }
    }

    fun logSystemTranscriptNote(text: String, tag: String, summary: String) {
        viewModelScope.launch {
            repository.addMessage(
                userId = userId,
                role = MessageRole.JARVIS,
                text = text,
                actionTag = tag,
                actionSummary = summary
            )
        }
    }

    private fun isProtectedDeviceAction(type: JarvisActionType): Boolean = when (type) {
        JarvisActionType.TOGGLE_FLASHLIGHT,
        JarvisActionType.SET_ALARM,
        JarvisActionType.SET_TIMER,
        JarvisActionType.ADJUST_VOLUME,
        JarvisActionType.OPEN_APP,
        JarvisActionType.WEB_SEARCH_OR_URL,
        JarvisActionType.DIAL_NUMBER,
        JarvisActionType.COMPOSE_SMS,
        JarvisActionType.COMPOSE_EMAIL,
        JarvisActionType.START_NAVIGATION,
        JarvisActionType.OPEN_SETTINGS -> true
        else -> false
    }

    // --- MANUAL DEVICE DECK CONTROLS ---

    fun toggleFlashlightManual() {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) { deviceExecutor.toggleFlashlight() }
            _telemetry.value = withContext(Dispatchers.IO) { deviceExecutor.readTelemetry() }
            _statusBanner.value = outcome.summary
        }
    }

    fun adjustVolumeManual(directive: String) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) { deviceExecutor.adjustVolume(directive = directive) }
            _telemetry.value = withContext(Dispatchers.IO) { deviceExecutor.readTelemetry() }
            _statusBanner.value = outcome.summary
        }
    }

    fun setQuickTimerManual(seconds: Int, label: String) {
        val outcome = deviceExecutor.setTimer(seconds, label)
        _statusBanner.value = outcome.summary
    }

    fun setQuickAlarmManual(hour: Int, minute: Int, label: String) {
        val outcome = deviceExecutor.setAlarm(hour, minute, label)
        _statusBanner.value = outcome.summary
    }

    fun openSettingsManual(panel: String) {
        val outcome = deviceExecutor.openSettings(panel)
        _statusBanner.value = outcome.summary
    }

    fun openAppManual(appName: String) {
        val outcome = deviceExecutor.openApp(appName)
        _statusBanner.value = outcome.summary
    }

    // --- DIRECTIVES & NOTES CRUD ---

    fun addTaskManual(title: String, priority: TaskPriority, dueLabel: String?) {
        viewModelScope.launch {
            repository.addTask(userId, title, priority, dueLabel)
                .onSuccess { _statusBanner.value = "Directive logged." }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Failed to create directive." }
        }
    }

    fun toggleTaskManual(task: JarvisTask) {
        viewModelScope.launch {
            repository.toggleTaskCompleted(userId, task.id, !task.completed)
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Failed to update directive." }
        }
    }

    fun deleteTaskManual(taskId: String) {
        viewModelScope.launch {
            repository.deleteTask(userId, taskId)
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Failed to delete directive." }
        }
    }

    fun addNoteManual(title: String, body: String, category: NoteCategory) {
        viewModelScope.launch {
            repository.addNote(userId, title, body, category)
                .onSuccess { _statusBanner.value = "Dossier archived." }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Failed to save dossier." }
        }
    }

    fun deleteNoteManual(noteId: String) {
        viewModelScope.launch {
            repository.deleteNote(userId, noteId)
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Failed to delete dossier." }
        }
    }

    fun clearTranscript() {
        viewModelScope.launch {
            repository.clearConversation(userId)
                .onSuccess { _statusBanner.value = "Conversation log purged." }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Unable to clear transcript." }
        }
    }

    fun updatePreferences(
        continuousConversation: Boolean,
        sentinelEnabled: Boolean,
        witLevel: WitLevel,
        speechRate: Float,
        speechPitch: Float
    ) {
        JarvisVoiceCoordinator.updateVoicePreferences(continuousConversation, speechRate, speechPitch)
        viewModelScope.launch {
            repository.savePreferences(
                userId = userId,
                continuousConversation = continuousConversation,
                sentinelEnabled = sentinelEnabled,
                witLevel = witLevel,
                speechRate = speechRate,
                speechPitch = speechPitch
            ).onFailure {
                _statusBanner.value = it.localizedMessage ?: "Failed to sync preferences."
            }
        }
    }

    fun testButlerVoice() {
        val wit = preferencesState.value.parsedWitLevel
        val sample = when (wit) {
            WitLevel.FORMAL -> "Good day, Sir. All acoustic calibration arrays are operating within optimal tolerance."
            WitLevel.CLASSIC -> "Voice array calibrated, Sir. Do try not to break anything before tea."
            WitLevel.CHEEKY -> "Loud and clear, Sir. Though I must say, my diction remains considerably sharper than your sleep schedule."
        }
        JarvisVoiceCoordinator.speak(sample, extendConversation = false)
    }

    fun prepareForSignOut() {
        activeCommandJob?.cancel()
        JarvisSentinelService.stop(appContext)
        JarvisVoiceCoordinator.stopAllVoiceActivity()
        JarvisVoiceCoordinator.attachUiCommandHandler(null)
    }

    override fun onCleared() {
        JarvisVoiceCoordinator.attachUiCommandHandler(null)
        deviceExecutor.release()
        super.onCleared()
    }

    private fun decodeBitmapFromUri(uri: Uri): Bitmap? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(appContext.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.isMutableRequired = false
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                appContext.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }
        } catch (e: Exception) {
            Log.e(VM_TAG, "Failed to decode bitmap", e)
            null
        }
    }

    private fun unwrapFirestoreError(error: Throwable): FirebaseFirestoreException? {
        return generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
    }
}
