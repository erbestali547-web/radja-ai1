package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.example.data.model.SupportedLanguage
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "RadjaVoice"

enum class VoicePlaybackState {
    IDLE,
    SPEAKING,
    PAUSED
}

data class VoiceUiStatus(
    val isListening: Boolean = false,
    val partialTranscript: String = "",
    val rmsDb: Float = 0f,
    val playbackState: VoicePlaybackState = VoicePlaybackState.IDLE,
    val speakingMessageId: String? = null,
    val availableVoices: List<VoiceInfo> = emptyList(),
    val selectedVoiceName: String = "",
    val speechRecognitionAvailable: Boolean = true,
    val voiceError: String? = null
)

data class VoiceInfo(
    val name: String,
    val label: String,
    val languageTag: String
)

interface VoiceAssistantController {
    val status: StateFlow<VoiceUiStatus>
    fun setLanguage(language: SupportedLanguage)
    fun selectVoice(voiceName: String)
    fun startListening(
        language: SupportedLanguage,
        onResult: (String) -> Unit,
        onError: ((String) -> Unit)? = null
    )
    fun stopListening()
    fun speak(
        text: String,
        messageId: String? = null,
        language: SupportedLanguage = SupportedLanguage.FR,
        onDone: (() -> Unit)? = null
    )
    fun pauseSpeaking()
    fun resumeSpeaking()
    fun stopSpeaking()
    fun clearError()
    fun release()
}

class RadjaVoiceController(context: Context) : VoiceAssistantController {
    private data class PendingSpeakRequest(
        val text: String,
        val messageId: String?,
        val language: SupportedLanguage,
        val onDone: (() -> Unit)?
    )

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsInitFailed = false
    private var pendingSpeakRequest: PendingSpeakRequest? = null
    private var manualStopRequested = false

    private var currentSpeechText: String = ""
    private var currentSpeechOffset: Int = 0
    private var currentSpeakingMsgId: String? = null
    private var activeLanguage: SupportedLanguage = SupportedLanguage.FR

    private val _status = MutableStateFlow(
        VoiceUiStatus(
            speechRecognitionAvailable = SpeechRecognizer.isRecognitionAvailable(appContext)
        )
    )
    override val status: StateFlow<VoiceUiStatus> = _status.asStateFlow()

    private var onFinalResultCallback: ((String) -> Unit)? = null
    private var onSpeechErrorCallback: ((String) -> Unit)? = null
    private var onSpeechFinishedCallback: (() -> Unit)? = null

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    init {
        tts = TextToSpeech(appContext) { initStatus ->
            runOnMain {
                if (initStatus == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    ttsInitFailed = false
                    applyLanguageToTts(activeLanguage)
                    refreshAvailableVoices(activeLanguage)
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            runOnMain {
                                _status.value = _status.value.copy(
                                    playbackState = VoicePlaybackState.SPEAKING,
                                    speakingMessageId = currentSpeakingMsgId,
                                    voiceError = null
                                )
                            }
                        }

                        override fun onRangeStart(
                            utteranceId: String?,
                            start: Int,
                            end: Int,
                            frame: Int
                        ) {
                            runOnMain {
                                currentSpeechOffset = (currentSpeechOffset + start).coerceAtMost(currentSpeechText.length)
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            runOnMain {
                                currentSpeechOffset = 0
                                currentSpeechText = ""
                                currentSpeakingMsgId = null
                                _status.value = _status.value.copy(
                                    playbackState = VoicePlaybackState.IDLE,
                                    speakingMessageId = null
                                )
                                onSpeechFinishedCallback?.invoke()
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            runOnMain {
                                currentSpeechOffset = 0
                                currentSpeechText = ""
                                currentSpeakingMsgId = null
                                _status.value = _status.value.copy(
                                    playbackState = VoicePlaybackState.IDLE,
                                    speakingMessageId = null,
                                    voiceError = "Erreur lors de la lecture vocale."
                                )
                            }
                        }
                    })
                    val queued = pendingSpeakRequest
                    pendingSpeakRequest = null
                    if (queued != null) {
                        speak(queued.text, queued.messageId, queued.language, queued.onDone)
                    }
                } else {
                    ttsReady = false
                    ttsInitFailed = true
                    pendingSpeakRequest = null
                    Log.w(TAG, "TextToSpeech initialization failed with code $initStatus")
                    _status.value = _status.value.copy(
                        voiceError = "Synthèse vocale indisponible sur cet appareil."
                    )
                }
            }
        }
    }

    override fun setLanguage(language: SupportedLanguage) {
        activeLanguage = language
        if (ttsReady) {
            val currentSelected = _status.value.selectedVoiceName
            if (currentSelected.isNotBlank()) {
                val match = tts?.voices?.firstOrNull { it.name == currentSelected }
                if (match != null && !match.locale.language.equals(language.code, ignoreCase = true)) {
                    _status.value = _status.value.copy(selectedVoiceName = "")
                }
            }
            applyLanguageToTts(language)
            refreshAvailableVoices(language)
        }
    }

    override fun selectVoice(voiceName: String) {
        _status.value = _status.value.copy(selectedVoiceName = voiceName)
        if (ttsReady && voiceName.isNotBlank()) {
            val match = tts?.voices?.firstOrNull { it.name == voiceName }
            if (match != null) {
                tts?.voice = match
            }
        }
    }

    private fun applyLanguageToTts(language: SupportedLanguage) {
        val locale = Locale.forLanguageTag(language.bcp47)
        val res = tts?.setLanguage(locale)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            val langOnlyRes = tts?.setLanguage(Locale(language.code))
            if (langOnlyRes == TextToSpeech.LANG_MISSING_DATA || langOnlyRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                val fallback = if (language == SupportedLanguage.LN) Locale.FRENCH else Locale.ENGLISH
                tts?.setLanguage(fallback)
            }
        }
        val selected = _status.value.selectedVoiceName
        val voices = runCatching { tts?.voices }.getOrNull().orEmpty()
        val selectedMatchesLang = selected.isNotBlank() && voices.any {
            it.name == selected && it.locale.language.equals(language.code, ignoreCase = true)
        }
        if (!selectedMatchesLang) {
            val preferredVoice = voices
                .filter { it.locale.language.equals(language.code, ignoreCase = true) }
                .sortedWith(
                    compareByDescending<Voice> { it.locale.toLanguageTag().equals(language.bcp47, ignoreCase = true) }
                        .thenByDescending { !it.isNetworkConnectionRequired }
                        .thenBy { it.name }
                )
                .firstOrNull()
            if (preferredVoice != null) {
                tts?.voice = preferredVoice
            }
        }
    }

    private fun refreshAvailableVoices(language: SupportedLanguage) {
        val voices = try {
            tts?.voices?.filter { voice ->
                !voice.isNetworkConnectionRequired || voice.locale.language == language.code
            }?.sortedWith(
                compareByDescending<Voice> { it.locale.language == language.code }
                    .thenBy { it.name }
            )?.take(18)?.map { voice ->
                val tag = voice.locale.toLanguageTag()
                val shortName = voice.name.substringAfterLast("-").take(14)
                VoiceInfo(
                    name = voice.name,
                    label = "${voice.locale.displayLanguage.replaceFirstChar { it.uppercase() }} ($shortName)",
                    languageTag = tag
                )
            } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        _status.value = _status.value.copy(availableVoices = voices)
    }

    override fun startListening(
        language: SupportedLanguage,
        onResult: (String) -> Unit,
        onError: ((String) -> Unit)?
    ) {
        runOnMain {
            activeLanguage = language
            manualStopRequested = false
            if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                val unavailableMsg = "La reconnaissance vocale n'est pas disponible sur cet appareil."
                _status.value = _status.value.copy(
                    speechRecognitionAvailable = false,
                    isListening = false,
                    voiceError = unavailableMsg
                )
                onError?.invoke(unavailableMsg)
                return@runOnMain
            }

            // Stopper la lecture TTS avant d'écouter pour éviter l'écho
            stopSpeaking()
            onFinalResultCallback = onResult
            onSpeechErrorCallback = onError

            try {
                speechRecognizer?.destroy()
                val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
                speechRecognizer = recognizer

                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _status.value = _status.value.copy(
                            isListening = true,
                            partialTranscript = "",
                            voiceError = null
                        )
                    }

                    override fun onBeginningOfSpeech() {}

                    override fun onRmsChanged(rmsdB: Float) {
                        _status.value = _status.value.copy(rmsDb = rmsdB.coerceIn(0f, 12f))
                    }

                    override fun onBufferReceived(buffer: ByteArray?) {}

                    override fun onEndOfSpeech() {
                        _status.value = _status.value.copy(isListening = false, rmsDb = 0f)
                    }

                    override fun onError(error: Int) {
                        if (manualStopRequested && (error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_NO_MATCH)) {
                            _status.value = _status.value.copy(isListening = false, rmsDb = 0f)
                            return
                        }
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH -> "Aucune parole détectée. Appuyez sur le micro pour réessayer."
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Temps d'écoute écoulé. Appuyez sur le micro pour parler."
                            SpeechRecognizer.ERROR_AUDIO -> "Erreur audio du microphone."
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                "Erreur réseau lors de la reconnaissance vocale."
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                                "Autorisation microphone requise."
                            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                                "Pack vocal indisponible pour cette langue sur cet appareil."
                            else -> "Reconnaissance vocale interrompue (code $error)."
                        }
                        _status.value = _status.value.copy(
                            isListening = false,
                            rmsDb = 0f,
                            voiceError = msg
                        )
                        onSpeechErrorCallback?.invoke(msg)
                    }

                    override fun onResults(results: Bundle?) {
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val spoken = matches?.firstOrNull()?.trim().orEmpty()
                        _status.value = _status.value.copy(
                            isListening = false,
                            partialTranscript = spoken,
                            rmsDb = 0f
                        )
                        if (spoken.isNotBlank()) {
                            onFinalResultCallback?.invoke(spoken)
                        } else if (!manualStopRequested) {
                            val msg = "Aucune parole détectée. Appuyez sur le micro pour réessayer."
                            _status.value = _status.value.copy(voiceError = msg)
                            onSpeechErrorCallback?.invoke(msg)
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val partial = matches?.firstOrNull().orEmpty()
                        if (partial.isNotBlank()) {
                            _status.value = _status.value.copy(partialTranscript = partial)
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.bcp47)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.bcp47)
                    putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, true)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                recognizer.startListening(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start speech recognizer", e)
                val msg = e.localizedMessage ?: "Impossible d'activer le microphone."
                _status.value = _status.value.copy(
                    isListening = false,
                    voiceError = msg
                )
                onError?.invoke(msg)
            }
        }
    }

    override fun stopListening() {
        runOnMain {
            manualStopRequested = true
            try {
                speechRecognizer?.stopListening()
                speechRecognizer?.cancel()
            } catch (_: Exception) {
            }
            _status.value = _status.value.copy(isListening = false, rmsDb = 0f)
        }
    }

    override fun speak(
        text: String,
        messageId: String?,
        language: SupportedLanguage,
        onDone: (() -> Unit)?
    ) {
        val cleanText = cleanMarkdownForSpeech(text)
        if (cleanText.isBlank()) return

        if (ttsInitFailed) {
            _status.value = _status.value.copy(
                voiceError = "Synthèse vocale indisponible sur cet appareil."
            )
            return
        }
        if (!ttsReady) {
            pendingSpeakRequest = PendingSpeakRequest(cleanText, messageId, language, onDone)
            return
        }

        onSpeechFinishedCallback = onDone
        activeLanguage = language
        applyLanguageToTts(language)
        val selectedVoice = _status.value.selectedVoiceName
        if (selectedVoice.isNotBlank()) {
            val match = runCatching { tts?.voices }.getOrNull()?.firstOrNull { it.name == selectedVoice }
            if (match != null && match.locale.language.equals(language.code, ignoreCase = true)) {
                tts?.voice = match
            }
        }

        currentSpeechText = cleanText
        currentSpeechOffset = 0
        currentSpeakingMsgId = messageId

        _status.value = _status.value.copy(
            playbackState = VoicePlaybackState.SPEAKING,
            speakingMessageId = messageId,
            voiceError = null
        )
        tts?.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, "radja_${System.currentTimeMillis()}")
    }

    override fun pauseSpeaking() {
        if (_status.value.playbackState == VoicePlaybackState.SPEAKING) {
            tts?.stop()
            _status.value = _status.value.copy(playbackState = VoicePlaybackState.PAUSED)
        }
    }

    override fun resumeSpeaking() {
        if (_status.value.playbackState == VoicePlaybackState.PAUSED && currentSpeechText.isNotBlank()) {
            val remaining = if (currentSpeechOffset in 0 until currentSpeechText.length) {
                currentSpeechText.substring(currentSpeechOffset)
            } else {
                currentSpeechText
            }
            if (remaining.isNotBlank()) {
                _status.value = _status.value.copy(playbackState = VoicePlaybackState.SPEAKING)
                tts?.speak(remaining, TextToSpeech.QUEUE_FLUSH, null, "radja_resume_${System.currentTimeMillis()}")
            } else {
                stopSpeaking()
            }
        }
    }

    override fun stopSpeaking() {
        tts?.stop()
        currentSpeechText = ""
        currentSpeechOffset = 0
        currentSpeakingMsgId = null
        onSpeechFinishedCallback = null
        _status.value = _status.value.copy(
            playbackState = VoicePlaybackState.IDLE,
            speakingMessageId = null
        )
    }

    override fun clearError() {
        _status.value = _status.value.copy(voiceError = null)
    }

    override fun release() {
        try {
            speechRecognizer?.destroy()
            speechRecognizer = null
        } catch (_: Exception) {
        }
        try {
            tts?.stop()
            tts?.shutdown()
            tts = null
        } catch (_: Exception) {
        }
    }

    private fun cleanMarkdownForSpeech(raw: String): String {
        return raw
            .replace(Regex("```[\\s\\S]*?```"), " bloc de code ")
            .replace(Regex("[*#>`_~]"), " ")
            .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(3800)
    }
}
