package com.example.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.VoiceSessionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

private const val TAG = "JarvisVoiceCoordinator"

object JarvisVoiceCoordinator {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ttsInitExecutor = Executors.newSingleThreadExecutor()

    private val _voiceState = MutableStateFlow<VoiceSessionState>(VoiceSessionState.Standby)
    val voiceState: StateFlow<VoiceSessionState> = _voiceState.asStateFlow()

    private val _sentinelRunning = MutableStateFlow(false)
    val sentinelRunning: StateFlow<Boolean> = _sentinelRunning.asStateFlow()

    private val _sentinelPaused = MutableStateFlow(false)
    val sentinelPaused: StateFlow<Boolean> = _sentinelPaused.asStateFlow()

    private val _ttsReady = MutableStateFlow(false)
    val ttsReady: StateFlow<Boolean> = _ttsReady.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var speechRecognizer: SpeechRecognizer? = null

    @Volatile
    private var textToSpeech: TextToSpeech? = null

    @Volatile
    private var continuousMode: Boolean = true

    @Volatile
    private var wakeWordOnlyCycle: Boolean = false

    @Volatile
    private var activeFollowUpUntilMs: Long = 0L

    @Volatile
    private var speechRate: Float = 1.0f

    @Volatile
    private var speechPitch: Float = 0.96f

    @Volatile
    private var commandHandler: ((String) -> Unit)? = null

    @Volatile
    private var fallbackBackgroundHandler: ((String) -> Unit)? = null

    private var pendingRestartRunnable: Runnable? = null

    fun initialize(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (textToSpeech != null) return
        ttsInitExecutor.execute {
            if (textToSpeech != null) return@execute
            try {
                textToSpeech = TextToSpeech(ctx) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        ttsInitExecutor.execute {
                            configureBritishVoice(textToSpeech)
                            _ttsReady.value = true
                        }
                    } else {
                        Log.w(TAG, "TextToSpeech initialization failed with status $status")
                    }
                }.apply {
                    setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            // Speaking state already set before speak()
                        }

                        override fun onDone(utteranceId: String?) {
                            mainHandler.post { onSpeechFinished() }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            mainHandler.post { onSpeechFinished() }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            mainHandler.post { onSpeechFinished() }
                        }
                    })
                }
            } catch (e: Exception) {
                Log.w(TAG, "TextToSpeech unavailable: ${e.message}")
            }
        }
    }

    fun attachUiCommandHandler(handler: ((String) -> Unit)?) {
        commandHandler = handler
    }

    fun attachBackgroundCommandHandler(handler: ((String) -> Unit)?) {
        fallbackBackgroundHandler = handler
    }

    fun updateVoicePreferences(continuous: Boolean, rate: Float, pitch: Float) {
        continuousMode = continuous
        speechRate = rate.coerceIn(0.5f, 1.6f)
        speechPitch = pitch.coerceIn(0.5f, 1.5f)
        mainHandler.post {
            textToSpeech?.setSpeechRate(speechRate)
            textToSpeech?.setPitch(speechPitch)
        }
    }

    fun markProcessing(transcript: String, preview: String = "") {
        cancelScheduledRestart()
        stopRecognizerOnly()
        _voiceState.value = VoiceSessionState.Processing(transcript, preview)
    }

    fun markError(message: String) {
        _voiceState.value = VoiceSessionState.Error(message)
        if (_sentinelRunning.value && !_sentinelPaused.value) {
            scheduleRestart(delayMs = 1800L, wakeWordOnly = true)
        }
    }

    fun setSentinelState(running: Boolean, paused: Boolean = false) {
        _sentinelRunning.value = running
        _sentinelPaused.value = paused
        if (!running) {
            cancelScheduledRestart()
            stopRecognizerOnly()
            if (_voiceState.value is VoiceSessionState.SentinelWakeWait ||
                _voiceState.value is VoiceSessionState.Listening
            ) {
                _voiceState.value = VoiceSessionState.Standby
            }
        } else if (paused) {
            cancelScheduledRestart()
            stopRecognizerOnly()
            _voiceState.value = VoiceSessionState.Standby
        } else {
            startListening(wakeWordOnly = true)
        }
    }

    fun startInteractiveListening() {
        activeFollowUpUntilMs = System.currentTimeMillis() + 25_000L
        stopSpeakingOnly()
        startListening(wakeWordOnly = false)
    }

    fun stopAllVoiceActivity() {
        cancelScheduledRestart()
        activeFollowUpUntilMs = 0L
        stopSpeakingOnly()
        stopRecognizerOnly()
        _voiceState.value = if (_sentinelRunning.value && !_sentinelPaused.value) {
            scheduleRestart(delayMs = 900L, wakeWordOnly = true)
            VoiceSessionState.SentinelWakeWait
        } else {
            VoiceSessionState.Standby
        }
    }

    fun speak(text: String, extendConversation: Boolean = true) {
        val clean = text.trim()
        if (clean.isEmpty()) {
            onSpeechFinished()
            return
        }
        cancelScheduledRestart()
        stopRecognizerOnly()
        if (extendConversation) {
            activeFollowUpUntilMs = System.currentTimeMillis() + 25_000L
        }
        _voiceState.value = VoiceSessionState.Speaking(clean)
        mainHandler.post {
            val tts = textToSpeech
            if (tts == null || !_ttsReady.value) {
                onSpeechFinished()
                return@post
            }
            tts.setSpeechRate(speechRate)
            tts.setPitch(speechPitch)
            val utteranceId = "jarvis_${UUID.randomUUID()}"
            val result = tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                onSpeechFinished()
            }
        }
    }

    fun stopSpeakingOnly() {
        mainHandler.post {
            try {
                textToSpeech?.stop()
            } catch (_: Exception) {
            }
        }
    }

    fun shutdown() {
        cancelScheduledRestart()
        mainHandler.post {
            try {
                speechRecognizer?.destroy()
                speechRecognizer = null
            } catch (_: Exception) {
            }
            try {
                textToSpeech?.stop()
                textToSpeech?.shutdown()
                textToSpeech = null
                _ttsReady.value = false
            } catch (_: Exception) {
            }
        }
    }

    private fun startListening(wakeWordOnly: Boolean) {
        val ctx = appContext ?: return
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            _voiceState.value = VoiceSessionState.Error("Microphone permission is required for voice commands.")
            return
        }
        cancelScheduledRestart()
        wakeWordOnlyCycle = wakeWordOnly

        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
                _voiceState.value = VoiceSessionState.Error(
                    "Speech recognition service is not available on this device. You can still type commands below."
                )
                return@post
            }
            try {
                ensureRecognizer(ctx)
                val recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
                }
                _voiceState.value = if (wakeWordOnly) {
                    VoiceSessionState.SentinelWakeWait
                } else {
                    VoiceSessionState.Listening(partialTranscript = "", rmsNormalized = 0f)
                }
                speechRecognizer?.startListening(recognizerIntent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start SpeechRecognizer", e)
                _voiceState.value = VoiceSessionState.Error(
                    e.localizedMessage ?: "Unable to start microphone listening."
                )
            }
        }
    }

    private fun ensureRecognizer(ctx: Context) {
        if (speechRecognizer != null) {
            try {
                speechRecognizer?.cancel()
            } catch (_: Exception) {
            }
            return
        }
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(ctx).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    val current = _voiceState.value
                    if (current is VoiceSessionState.Listening) {
                        _voiceState.value = current.copy(rmsNormalized = normalized)
                    }
                }

                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    handleRecognizerError(error)
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val transcript = matches?.firstOrNull()?.trim().orEmpty()
                    handleFinalTranscript(transcript)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (partial.isNotEmpty() && !wakeWordOnlyCycle) {
                        val current = _voiceState.value
                        val rms = if (current is VoiceSessionState.Listening) current.rmsNormalized else 0.25f
                        _voiceState.value = VoiceSessionState.Listening(
                            partialTranscript = partial,
                            rmsNormalized = rms
                        )
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun handleFinalTranscript(transcript: String) {
        if (transcript.isBlank()) {
            resumeNextCycleAfterSilence()
            return
        }

        val lower = transcript.lowercase(Locale.US)
        val hasWakeWord = lower.contains("jarvis") || lower.contains("hey jarvis")

        if (wakeWordOnlyCycle) {
            if (!hasWakeWord) {
                // Ignore ambient background speech in 24/7 Sentinel standby
                scheduleRestart(delayMs = 450L, wakeWordOnly = true)
                return
            }
            val stripped = stripWakeWord(transcript)
            activeFollowUpUntilMs = System.currentTimeMillis() + 25_000L
            if (stripped.isBlank()) {
                speak("Yes, Sir? I am listening.", extendConversation = true)
            } else {
                dispatchRecognizedCommand(stripped)
            }
        } else {
            val cleaned = if (hasWakeWord) stripWakeWord(transcript).ifBlank { transcript } else transcript
            dispatchRecognizedCommand(cleaned)
        }
    }

    private fun dispatchRecognizedCommand(command: String) {
        val activeUiHandler = commandHandler
        val bgHandler = fallbackBackgroundHandler
        when {
            activeUiHandler != null -> activeUiHandler(command)
            bgHandler != null -> bgHandler(command)
            else -> _voiceState.value = VoiceSessionState.Standby
        }
    }

    private fun handleRecognizerError(errorCode: Int) {
        val recoverable = errorCode == SpeechRecognizer.ERROR_NO_MATCH ||
            errorCode == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
            errorCode == SpeechRecognizer.ERROR_CLIENT ||
            errorCode == SpeechRecognizer.ERROR_RECOGNIZER_BUSY

        if (recoverable) {
            if (errorCode == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                recreateRecognizer()
            }
            resumeNextCycleAfterSilence()
            return
        }

        val message = when (errorCode) {
            SpeechRecognizer.ERROR_AUDIO -> "Audio recording error detected."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Voice recognition network issue. Please try again."
            else -> "Voice recognition interrupted (code $errorCode)."
        }
        _voiceState.value = VoiceSessionState.Error(message)
        if (_sentinelRunning.value && !_sentinelPaused.value &&
            errorCode != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
        ) {
            scheduleRestart(delayMs = 2200L, wakeWordOnly = true)
        }
    }

    private fun onSpeechFinished() {
        val inFollowUpWindow = System.currentTimeMillis() < activeFollowUpUntilMs
        when {
            continuousMode && inFollowUpWindow && !_sentinelPaused.value -> {
                scheduleRestart(delayMs = 380L, wakeWordOnly = false)
            }
            _sentinelRunning.value && !_sentinelPaused.value -> {
                scheduleRestart(delayMs = 450L, wakeWordOnly = true)
            }
            else -> {
                _voiceState.value = VoiceSessionState.Standby
            }
        }
    }

    private fun resumeNextCycleAfterSilence() {
        val sentinelActive = _sentinelRunning.value && !_sentinelPaused.value
        if (sentinelActive) {
            scheduleRestart(delayMs = 550L, wakeWordOnly = true)
        } else {
            _voiceState.value = VoiceSessionState.Standby
        }
    }

    private fun scheduleRestart(delayMs: Long, wakeWordOnly: Boolean) {
        cancelScheduledRestart()
        val runnable = Runnable { startListening(wakeWordOnly = wakeWordOnly) }
        pendingRestartRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelScheduledRestart() {
        pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRestartRunnable = null
    }

    private fun stopRecognizerOnly() {
        mainHandler.post {
            try {
                speechRecognizer?.cancel()
            } catch (_: Exception) {
            }
        }
    }

    private fun recreateRecognizer() {
        mainHandler.post {
            try {
                speechRecognizer?.destroy()
            } catch (_: Exception) {
            }
            speechRecognizer = null
        }
    }

    private fun stripWakeWord(input: String): String {
        return input
            .replace(Regex("(?i)^(?:hey|ok|okay|yo|hi)?\\s*jarvis[,:.!?\\s]*"), "")
            .trim()
    }

    private fun configureBritishVoice(tts: TextToSpeech?) {
        if (tts == null) return
        val ukVoices = tts.voices?.filter { voice ->
            voice.locale.language == Locale.UK.language &&
                voice.locale.country.equals(Locale.UK.country, ignoreCase = true) &&
                !voice.isNetworkConnectionRequired
        }.orEmpty()
        val preferredVoice = ukVoices.firstOrNull {
            it.name.contains("male", ignoreCase = true) ||
                it.name.contains("gbd", ignoreCase = true) ||
                it.name.contains("gbb", ignoreCase = true)
        } ?: ukVoices.firstOrNull()

        if (preferredVoice != null) {
            tts.voice = preferredVoice
        } else {
            tts.language = Locale.UK
        }
        tts.setSpeechRate(speechRate)
        tts.setPitch(speechPitch)
    }
}
