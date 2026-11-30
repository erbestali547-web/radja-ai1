package com.example.ui.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.data.ai.EmptyAiResponseException
import com.example.data.ai.ImageGenerationUnavailableException
import com.example.data.ai.RadjaAiGateway
import com.example.data.ai.RadjaAiService
import com.example.data.ai.RadjaTimeoutException
import com.example.data.ai.mapGeminiErrorToUserMessage
import com.example.data.media.AttachmentHelper
import com.example.data.model.AttachmentKind
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.MemoryItem
import com.example.data.model.PendingAttachment
import com.example.data.model.SupportedLanguage
import com.example.data.model.UserProfile
import com.example.data.model.WebSource
import com.example.data.repository.ChatRepository
import com.example.data.repository.FirestoreRepository
import com.example.voice.RadjaVoiceController
import com.example.voice.VoiceAssistantController
import com.example.voice.VoicePlaybackState
import com.example.voice.VoiceUiStatus
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "RadjaViewModel"
private const val STOP_TIMEOUT_MS = 5000L
private const val SEND_DEBOUNCE_MS = 800L

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class LiveVoicePhase {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    MUTED
}

data class ChatUiExtras(
    val activeConversationId: String? = null,
    val isGenerating: Boolean = false,
    val isSearchingWeb: Boolean = false,
    val isGeneratingImage: Boolean = false,
    val waitStatus: String? = null,
    val streamingText: String = "",
    val streamingSources: List<WebSource> = emptyList(),
    val webSearchEnabled: Boolean = false,
    val imageGenMode: Boolean = false,
    val pendingAttachments: List<PendingAttachment> = emptyList(),
    val generatedBitmapsByMessageId: Map<String, Bitmap> = emptyMap(),
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val liveVoicePhase: LiveVoicePhase = LiveVoicePhase.IDLE,
    val liveVoiceLanguage: SupportedLanguage = SupportedLanguage.FR,
    val liveUserTranscript: String = "",
    val liveAssistantReply: String = "",
    val liveSessionActive: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class RadjaViewModel(
    private val repository: ChatRepository,
    private val aiService: RadjaAiGateway,
    private val voiceController: VoiceAssistantController,
    private val currentUserId: String
) : ViewModel() {

    private val _extras = MutableStateFlow(ChatUiExtras())
    val extras: StateFlow<ChatUiExtras> = _extras.asStateFlow()

    private val _activeConversationId = MutableStateFlow<String?>(null)
    private val _localFallbackMessages = MutableStateFlow<Map<String, List<ChatMessage>>>(emptyMap())
    val voiceStatus: StateFlow<VoiceUiStatus> = voiceController.status

    private data class QueuedMessage(
        val rawPrompt: String,
        val fromVoice: Boolean,
        val onAssistantReplyReady: ((String) -> Unit)?
    )

    private var activeGenerationJob: Job? = null
    private val messageQueue = Channel<QueuedMessage>(Channel.UNLIMITED)
    private var lastSentPrompt: String = ""
    private var lastSentAtMs: Long = -SEND_DEBOUNCE_MS

    val userProfileState: StateFlow<UiState<UserProfile?>> =
        repository.observeUserProfile(currentUserId)
            .map<UserProfile?, UiState<UserProfile?>> { profile ->
                if (profile != null) {
                    voiceController.setLanguage(SupportedLanguage.fromCode(profile.preferredLanguage))
                    if (profile.voiceName.isNotBlank()) {
                        voiceController.selectVoice(profile.voiceName)
                    }
                }
                UiState.Success(profile)
            }
            .catch { error ->
                val fsError = unwrapFirestoreError(error)
                if (fsError == null && error is CancellationException) throw error
                val root = fsError ?: error
                Log.w(TAG, "Error observing profile", root)
                emit(UiState.Error(root.message ?: "Impossible de charger le profil."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val conversationsState: StateFlow<UiState<List<Conversation>>> =
        repository.observeConversations(currentUserId)
            .map<List<Conversation>, UiState<List<Conversation>>> { UiState.Success(it) }
            .catch { error ->
                val fsError = unwrapFirestoreError(error)
                if (fsError == null && error is CancellationException) throw error
                val root = fsError ?: error
                Log.w(TAG, "Error observing conversations", root)
                emit(UiState.Error(root.message ?: "Impossible de charger l'historique."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val memoriesState: StateFlow<UiState<List<MemoryItem>>> =
        repository.observeMemories(currentUserId)
            .map<List<MemoryItem>, UiState<List<MemoryItem>>> { UiState.Success(it) }
            .catch { error ->
                val fsError = unwrapFirestoreError(error)
                if (fsError == null && error is CancellationException) throw error
                val root = fsError ?: error
                Log.w(TAG, "Error observing memories", root)
                emit(UiState.Error(root.message ?: "Impossible de charger la mémoire."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val messagesState: StateFlow<UiState<List<ChatMessage>>> =
        combine(_activeConversationId, _localFallbackMessages) { convId, fallbackMap ->
            convId to fallbackMap[convId].orEmpty()
        }
            .flatMapLatest { (convId, localFallback) ->
                when {
                    convId.isNullOrBlank() ->
                        flowOf<UiState<List<ChatMessage>>>(UiState.Success(emptyList()))
                    convId.startsWith("local_conv_") ->
                        flowOf<UiState<List<ChatMessage>>>(UiState.Success(localFallback))
                    else ->
                        repository.observeMessages(currentUserId, convId)
                            .map<List<ChatMessage>, UiState<List<ChatMessage>>> { firestoreMsgs ->
                                val merged = if (localFallback.isEmpty()) {
                                    firestoreMsgs
                                } else {
                                    val existingIds = firestoreMsgs.map { it.id }.toSet()
                                    firestoreMsgs + localFallback.filterNot { it.id in existingIds }
                                }
                                UiState.Success(merged)
                            }
                            .catch { error ->
                                val fsError = unwrapFirestoreError(error)
                                if (fsError == null && error is CancellationException) throw error
                                val root = fsError ?: error
                                Log.w(TAG, "Error observing messages", root)
                                emit(UiState.Error(root.message ?: "Impossible de charger les messages."))
                            }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Success(emptyList())
            )

    init {
        viewModelScope.launch {
            runCatching { Firebase.auth.currentUser }
                .getOrNull()
                ?.let { user -> repository.ensureUserProfile(user) }
        }
        viewModelScope.launch {
            for (queued in messageQueue) {
                val job = viewModelScope.launch {
                    executeSendMessage(
                        rawPrompt = queued.rawPrompt,
                        fromVoice = queued.fromVoice,
                        onAssistantReplyReady = queued.onAssistantReplyReady
                    )
                }
                activeGenerationJob = job
                job.join()
            }
        }
    }

    private fun currentProfile(): UserProfile =
        (userProfileState.value as? UiState.Success)?.data ?: UserProfile(userId = currentUserId)

    private fun currentMemories(): List<MemoryItem> =
        (memoriesState.value as? UiState.Success)?.data.orEmpty()

    private fun currentMessages(): List<ChatMessage> =
        (messagesState.value as? UiState.Success)?.data.orEmpty()

    private fun currentConversations(): List<Conversation> =
        (conversationsState.value as? UiState.Success)?.data.orEmpty()

    // --- NAVIGATION & CONVERSATIONS ---

    fun startNewConversation() {
        stopGeneration()
        _activeConversationId.value = null
        _extras.value = _extras.value.copy(
            activeConversationId = null,
            streamingText = "",
            streamingSources = emptyList(),
            pendingAttachments = emptyList(),
            errorMessage = null
        )
    }

    fun selectConversation(conversationId: String) {
        stopGeneration()
        _activeConversationId.value = conversationId
        _extras.value = _extras.value.copy(
            activeConversationId = conversationId,
            streamingText = "",
            streamingSources = emptyList(),
            errorMessage = null
        )
    }

    fun renameConversation(conversationId: String, newTitle: String) {
        viewModelScope.launch {
            repository.renameConversation(currentUserId, conversationId, newTitle)
                .onFailure { e ->
                    _extras.value = _extras.value.copy(
                        errorMessage = e.localizedMessage ?: "Échec du renommage."
                    )
                }
        }
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            repository.deleteConversation(currentUserId, conversationId)
                .onSuccess {
                    if (_activeConversationId.value == conversationId) {
                        startNewConversation()
                    }
                    _extras.value = _extras.value.copy(infoMessage = "Conversation supprimée.")
                }
                .onFailure { e ->
                    _extras.value = _extras.value.copy(
                        errorMessage = e.localizedMessage ?: "Échec de la suppression."
                    )
                }
        }
    }

    // --- COMPOSER TOGGLES & ATTACHMENTS ---

    fun toggleWebSearch() {
        val next = !_extras.value.webSearchEnabled
        _extras.value = _extras.value.copy(
            webSearchEnabled = next,
            imageGenMode = if (next) false else _extras.value.imageGenMode
        )
    }

    fun toggleImageGenMode() {
        val next = !_extras.value.imageGenMode
        _extras.value = _extras.value.copy(
            imageGenMode = next,
            webSearchEnabled = if (next) false else _extras.value.webSearchEnabled
        )
    }

    fun addImageAttachment(context: Context, uri: Uri) {
        if (_extras.value.pendingAttachments.size >= 5) {
            _extras.value = _extras.value.copy(errorMessage = "Maximum 5 pièces jointes par message.")
            return
        }
        viewModelScope.launch {
            AttachmentHelper.loadImageAttachment(context, uri)
                .onSuccess { att ->
                    _extras.value = _extras.value.copy(
                        pendingAttachments = _extras.value.pendingAttachments + att,
                        errorMessage = null
                    )
                }
                .onFailure { e ->
                    _extras.value = _extras.value.copy(
                        errorMessage = e.localizedMessage ?: "Impossible d'importer l'image."
                    )
                }
        }
    }

    fun addDocumentAttachment(context: Context, uri: Uri) {
        if (_extras.value.pendingAttachments.size >= 5) {
            _extras.value = _extras.value.copy(errorMessage = "Maximum 5 pièces jointes par message.")
            return
        }
        viewModelScope.launch {
            AttachmentHelper.loadDocumentAttachment(context, uri)
                .onSuccess { att ->
                    _extras.value = _extras.value.copy(
                        pendingAttachments = _extras.value.pendingAttachments + att,
                        errorMessage = null
                    )
                }
                .onFailure { e ->
                    _extras.value = _extras.value.copy(
                        errorMessage = e.localizedMessage ?: "Impossible d'importer le document."
                    )
                }
        }
    }

    fun removePendingAttachment(attachmentId: String) {
        _extras.value = _extras.value.copy(
            pendingAttachments = _extras.value.pendingAttachments.filterNot { it.id == attachmentId }
        )
    }

    fun clearBannerMessages() {
        _extras.value = _extras.value.copy(errorMessage = null, infoMessage = null)
    }

    // --- CHAT & MULTIMODAL AI ---

    fun stopGeneration() {
        while (messageQueue.tryReceive().isSuccess) {
            // Vide la file d'attente lorsque l'utilisateur arrête manuellement la génération
        }
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        _extras.value = _extras.value.copy(
            isGenerating = false,
            isSearchingWeb = false,
            isGeneratingImage = false,
            waitStatus = null,
            streamingText = "",
            streamingSources = emptyList()
        )
    }

    fun enqueueMessage(
        rawPrompt: String,
        fromVoice: Boolean = false,
        onAssistantReplyReady: ((String) -> Unit)? = null
    ) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty() && _extras.value.pendingAttachments.isEmpty()) return
        messageQueue.trySend(
            QueuedMessage(
                rawPrompt = prompt,
                fromVoice = fromVoice,
                onAssistantReplyReady = onAssistantReplyReady
            )
        )
    }

    fun sendMessage(
        rawPrompt: String,
        fromVoice: Boolean = false,
        onAssistantReplyReady: ((String) -> Unit)? = null
    ) {
        val prompt = rawPrompt.trim()
        val attachments = _extras.value.pendingAttachments
        if (prompt.isEmpty() && attachments.isEmpty()) {
            Log.d(TAG, "Envoi ignoré : message vide sans pièce jointe.")
            return
        }
        if (_extras.value.isGenerating) {
            Log.w(TAG, "Double envoi ignoré : une requête Gemini est déjà en cours.")
            return
        }
        val nowMs = runCatching { SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() }
        if (attachments.isEmpty() && prompt == lastSentPrompt && nowMs - lastSentAtMs in 0 until SEND_DEBOUNCE_MS) {
            Log.w(TAG, "Double clic rapide ignoré (${nowMs - lastSentAtMs}ms).")
            return
        }
        lastSentPrompt = prompt
        lastSentAtMs = nowMs

        activeGenerationJob = viewModelScope.launch {
            executeSendMessage(
                rawPrompt = prompt,
                fromVoice = fromVoice,
                onAssistantReplyReady = onAssistantReplyReady
            )
        }
    }

    private suspend fun executeSendMessage(
        rawPrompt: String,
        fromVoice: Boolean,
        onAssistantReplyReady: ((String) -> Unit)?
    ) {
        val prompt = rawPrompt.trim()
        val attachments = _extras.value.pendingAttachments
        if (prompt.isEmpty() && attachments.isEmpty()) return

        val profile = currentProfile()
        val isImageMode = _extras.value.imageGenMode
        val explicitWeb = _extras.value.webSearchEnabled || profile.webSearchDefault
        // Pas d'activation automatique de Google Search Grounding sur les conversations simples
        val useWebSearch = !isImageMode && attachments.isEmpty() && explicitWeb

        _extras.value = _extras.value.copy(
            isGenerating = true,
            isSearchingWeb = useWebSearch,
            isGeneratingImage = isImageMode,
            waitStatus = null,
            streamingText = "",
            streamingSources = emptyList(),
            pendingAttachments = emptyList(),
            errorMessage = null
        )

        try {
            // 1. Capturer l'historique AVANT d'ajouter le nouveau message utilisateur
            val historySnapshot = currentMessages()
            val existingConvId = _activeConversationId.value
            val isNewConv = existingConvId.isNullOrBlank()
            val convId = if (isNewConv) {
                val initialTitle = buildLocalTitle(
                    prompt.ifBlank { attachments.firstOrNull()?.name ?: "Nouvelle discussion" }
                )
                val created = repository.createConversation(currentUserId, initialTitle)
                val newId = created.getOrElse { fsErr ->
                    Log.w(TAG, "Création conversation Firestore indisponible, bascule locale : ${fsErr.message}")
                    "local_conv_${System.currentTimeMillis()}"
                }
                _activeConversationId.value = newId
                _extras.value = _extras.value.copy(activeConversationId = newId)
                newId
            } else {
                existingConvId
            }

            // 2. Sauvegarder et afficher immédiatement le message utilisateur
            val userDisplayText = prompt.ifBlank {
                "Analyse des pièces jointes (${attachments.joinToString { it.name }})"
            }
            val userMsg = ChatMessage(
                userId = currentUserId,
                role = "user",
                text = userDisplayText,
                attachmentNames = attachments.map { it.name },
                hasImageAttachment = attachments.any { it.kind == AttachmentKind.IMAGE }
            )
            if (convId.startsWith("local_conv_")) {
                appendLocalMessage(convId, userMsg.copy(id = "local_user_${System.currentTimeMillis()}"))
            } else {
                val userSaveResult = repository.addMessage(currentUserId, convId, userMsg)
                userSaveResult.onFailure { fsErr ->
                    Log.w(TAG, "Échec sauvegarde message utilisateur Firestore, affichage local immédiat : ${fsErr.message}")
                    appendLocalMessage(convId, userMsg.copy(id = "local_user_${System.currentTimeMillis()}"))
                }
            }

            val baseCount = historySnapshot.size.toLong() + 1L

            // 3. Une seule requête Gemini par message utilisateur (image OU texte)
            if (isImageMode) {
                val refBitmap = attachments.firstOrNull { it.kind == AttachmentKind.IMAGE }?.bitmap
                val generatedBitmap = aiService.generateImage(
                    prompt = userDisplayText,
                    referenceBitmap = refBitmap
                )
                val b64 = AttachmentHelper.compressGeneratedBitmapToBase64(generatedBitmap)
                val replyText = "Voici l'image générée pour : « $userDisplayText »"
                val aiMsg = ChatMessage(
                    userId = currentUserId,
                    role = "assistant",
                    text = replyText,
                    hasGeneratedImage = b64 != null,
                    generatedImageBase64 = b64
                )
                val msgId = persistAssistantMessage(convId, aiMsg)
                _extras.value = _extras.value.copy(
                    generatedBitmapsByMessageId = _extras.value.generatedBitmapsByMessageId + (msgId to generatedBitmap),
                    isGenerating = false,
                    isGeneratingImage = false,
                    waitStatus = null,
                    imageGenMode = false
                )
                if (!convId.startsWith("local_conv_")) {
                    repository.updateConversationMeta(
                        userId = currentUserId,
                        conversationId = convId,
                        preview = replyText,
                        messageCount = baseCount + 1L
                    )
                }
                onAssistantReplyReady?.invoke(replyText)
            } else {
                var finalReply = ""
                var finalSources: List<WebSource> = emptyList()

                Log.d(TAG, "Envoi unique vers Gemini (convId=$convId, isNewConv=$isNewConv, history=${historySnapshot.size}, webSearch=$useWebSearch)")
                val replyLanguage = if (fromVoice) {
                    _extras.value.liveVoiceLanguage
                } else {
                    SupportedLanguage.fromCode(profile.preferredLanguage)
                }
                aiService.streamChatResponse(
                    userPrompt = userDisplayText,
                    history = historySnapshot,
                    attachments = attachments,
                    activeMemories = currentMemories(),
                    memoryEnabled = profile.memoryEnabled,
                    preferredLanguage = replyLanguage,
                    userName = profile.displayName,
                    useWebSearch = useWebSearch
                ).collect { update ->
                    if (update.accumulatedText.isNotEmpty()) {
                        finalReply = update.accumulatedText
                    }
                    if (update.sources.isNotEmpty()) {
                        finalSources = update.sources
                    }
                    _extras.value = _extras.value.copy(
                        streamingText = update.accumulatedText,
                        streamingSources = update.sources,
                        waitStatus = update.waitStatus,
                        isSearchingWeb = useWebSearch && update.accumulatedText.isEmpty() && update.waitStatus == null
                    )
                }

                if (finalReply.isBlank()) {
                    throw EmptyAiResponseException("Radja AI a renvoyé une réponse vide.")
                }

                val aiMsg = ChatMessage(
                    userId = currentUserId,
                    role = "assistant",
                    text = finalReply,
                    usedWebSearch = useWebSearch || finalSources.isNotEmpty(),
                    sourceTitles = finalSources.map { it.title },
                    sourceUrls = finalSources.map { it.url }
                )

                val savedMsgId = persistAssistantMessage(convId, aiMsg)

                _extras.value = _extras.value.copy(
                    isGenerating = false,
                    isSearchingWeb = false,
                    waitStatus = null,
                    streamingText = "",
                    streamingSources = emptyList()
                )

                if (!fromVoice && profile.voiceAutoSpeak) {
                    voiceController.speak(
                        text = finalReply,
                        messageId = savedMsgId,
                        language = SupportedLanguage.fromCode(profile.preferredLanguage)
                    )
                }
                onAssistantReplyReady?.invoke(finalReply)

                if (!convId.startsWith("local_conv_")) {
                    val needsTitle = isNewConv ||
                        currentConversations().firstOrNull { it.id == convId }?.title == "Nouvelle discussion"
                    repository.updateConversationMeta(
                        userId = currentUserId,
                        conversationId = convId,
                        preview = finalReply,
                        messageCount = baseCount + 1L,
                        newTitle = if (needsTitle) buildLocalTitle(userDisplayText) else null
                    )
                }
            }
        } catch (e: ImageGenerationUnavailableException) {
            Log.w(TAG, "Génération d'image indisponible sur le forfait gratuit : ${e.message}")
            _extras.value = _extras.value.copy(
                isGenerating = false,
                isSearchingWeb = false,
                isGeneratingImage = false,
                imageGenMode = false,
                waitStatus = null,
                streamingText = "",
                liveVoicePhase = if (_extras.value.liveSessionActive) LiveVoicePhase.IDLE else _extras.value.liveVoicePhase,
                errorMessage = mapGeminiErrorToUserMessage(e)
            )
        } catch (e: RadjaTimeoutException) {
            Log.e(TAG, "ERREUR CHAT (Timeout) : ${e.message}", e)
            e.printStackTrace()
            _extras.value = _extras.value.copy(
                isGenerating = false,
                isSearchingWeb = false,
                isGeneratingImage = false,
                waitStatus = null,
                streamingText = "",
                liveVoicePhase = if (_extras.value.liveSessionActive) LiveVoicePhase.IDLE else _extras.value.liveVoicePhase,
                errorMessage = mapGeminiErrorToUserMessage(e)
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "ERREUR CHAT (TimeoutCancellationException) : ${e.message}", e)
            e.printStackTrace()
            _extras.value = _extras.value.copy(
                isGenerating = false,
                isSearchingWeb = false,
                isGeneratingImage = false,
                waitStatus = null,
                streamingText = "",
                liveVoicePhase = if (_extras.value.liveSessionActive) LiveVoicePhase.IDLE else _extras.value.liveVoicePhase,
                errorMessage = mapGeminiErrorToUserMessage(e)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "ERREUR CHAT (${e::class.java.simpleName}) : ${e.message}", e)
            e.printStackTrace()
            _extras.value = _extras.value.copy(
                isGenerating = false,
                isSearchingWeb = false,
                isGeneratingImage = false,
                waitStatus = null,
                streamingText = "",
                liveVoicePhase = if (_extras.value.liveSessionActive) LiveVoicePhase.IDLE else _extras.value.liveVoicePhase,
                errorMessage = mapGeminiErrorToUserMessage(e)
            )
        }
    }

    fun regenerateLastResponse() {
        if (_extras.value.isGenerating) return
        val convId = _activeConversationId.value ?: return
        val messages = currentMessages()
        val lastUserIndex = messages.indexOfLast { it.role == "user" }
        if (lastUserIndex < 0) return

        val lastUserMsg = messages[lastUserIndex]
        val trailingAi = messages.drop(lastUserIndex + 1).filter { it.role == "assistant" }
        val priorHistory = messages.take(lastUserIndex)
        val profile = currentProfile()
        val useWeb = _extras.value.webSearchEnabled || trailingAi.any { it.usedWebSearch }

        activeGenerationJob = viewModelScope.launch {
            _extras.value = _extras.value.copy(
                isGenerating = true,
                isSearchingWeb = useWeb,
                waitStatus = null,
                streamingText = "",
                streamingSources = emptyList(),
                errorMessage = null
            )
            try {
                var finalReply = ""
                var finalSources: List<WebSource> = emptyList()

                aiService.streamChatResponse(
                    userPrompt = lastUserMsg.text,
                    history = priorHistory,
                    attachments = emptyList(),
                    activeMemories = currentMemories(),
                    memoryEnabled = profile.memoryEnabled,
                    preferredLanguage = SupportedLanguage.fromCode(profile.preferredLanguage),
                    userName = profile.displayName,
                    useWebSearch = useWeb
                ).collect { update ->
                    if (update.accumulatedText.isNotEmpty()) {
                        finalReply = update.accumulatedText
                    }
                    if (update.sources.isNotEmpty()) {
                        finalSources = update.sources
                    }
                    _extras.value = _extras.value.copy(
                        streamingText = update.accumulatedText,
                        streamingSources = update.sources,
                        waitStatus = update.waitStatus,
                        isSearchingWeb = useWeb && update.accumulatedText.isEmpty() && update.waitStatus == null
                    )
                }

                if (finalReply.isBlank()) {
                    throw EmptyAiResponseException("Radja AI a renvoyé une réponse vide.")
                }

                val targetAiMsg = trailingAi.lastOrNull()
                if (!convId.startsWith("local_conv_") && targetAiMsg != null && !targetAiMsg.id.startsWith("local_ai_")) {
                    repository.updateMessage(
                        userId = currentUserId,
                        conversationId = convId,
                        messageId = targetAiMsg.id,
                        text = finalReply,
                        usedWebSearch = useWeb || finalSources.isNotEmpty(),
                        sourceTitles = finalSources.map { it.title },
                        sourceUrls = finalSources.map { it.url }
                    ).onFailure { fsErr ->
                        Log.e(TAG, "Échec mise à jour message régénéré Firestore", fsErr)
                        appendLocalMessage(
                            convId,
                            ChatMessage(
                                id = "local_ai_${System.currentTimeMillis()}",
                                userId = currentUserId,
                                role = "assistant",
                                text = finalReply,
                                usedWebSearch = useWeb || finalSources.isNotEmpty(),
                                sourceTitles = finalSources.map { it.title },
                                sourceUrls = finalSources.map { it.url }
                            )
                        )
                    }
                } else {
                    persistAssistantMessage(
                        convId,
                        ChatMessage(
                            userId = currentUserId,
                            role = "assistant",
                            text = finalReply,
                            usedWebSearch = useWeb || finalSources.isNotEmpty(),
                            sourceTitles = finalSources.map { it.title },
                            sourceUrls = finalSources.map { it.url }
                        )
                    )
                }

                if (!convId.startsWith("local_conv_")) {
                    repository.updateConversationMeta(
                        userId = currentUserId,
                        conversationId = convId,
                        preview = finalReply,
                        messageCount = messages.size.toLong()
                    )
                }

                _extras.value = _extras.value.copy(
                    isGenerating = false,
                    isSearchingWeb = false,
                    waitStatus = null,
                    streamingText = "",
                    streamingSources = emptyList()
                )
            } catch (e: RadjaTimeoutException) {
                Log.e(TAG, "ERREUR REGENERATE (Timeout 30s) : ${e.message}", e)
                e.printStackTrace()
                _extras.value = _extras.value.copy(
                    isGenerating = false,
                    isSearchingWeb = false,
                    waitStatus = null,
                    streamingText = "",
                    errorMessage = mapGeminiErrorToUserMessage(e)
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "ERREUR REGENERATE (TimeoutCancellationException) : ${e.message}", e)
                e.printStackTrace()
                _extras.value = _extras.value.copy(
                    isGenerating = false,
                    isSearchingWeb = false,
                    waitStatus = null,
                    streamingText = "",
                    errorMessage = mapGeminiErrorToUserMessage(e)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "ERREUR REGENERATE (${e::class.java.simpleName}) : ${e.message}", e)
                e.printStackTrace()
                _extras.value = _extras.value.copy(
                    isGenerating = false,
                    isSearchingWeb = false,
                    waitStatus = null,
                    streamingText = "",
                    errorMessage = mapGeminiErrorToUserMessage(e)
                )
            }
        }
    }

    private fun appendLocalMessage(convId: String, message: ChatMessage) {
        val existingList = _localFallbackMessages.value[convId].orEmpty()
        _localFallbackMessages.value = _localFallbackMessages.value + (
            convId to (existingList + message)
            )
    }

    private suspend fun persistAssistantMessage(convId: String, aiMsg: ChatMessage): String {
        if (convId.startsWith("local_conv_")) {
            val localId = "local_ai_${System.currentTimeMillis()}"
            appendLocalMessage(convId, aiMsg.copy(id = localId))
            return localId
        }
        return repository.addMessage(currentUserId, convId, aiMsg).getOrElse { fsErr ->
            Log.e(TAG, "Erreur Firestore lors de l'enregistrement de la réponse IA (affichage local conservé)", fsErr)
            fsErr.printStackTrace()
            val localId = "local_ai_${System.currentTimeMillis()}"
            appendLocalMessage(convId, aiMsg.copy(id = localId))
            localId
        }
    }

    private fun buildLocalTitle(sourceText: String): String {
        val cleaned = sourceText.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isBlank()) return "Nouvelle discussion"
        val words = cleaned.split(" ").take(5).joinToString(" ")
        return words.take(48).trimEnd('.', ',', ';', ':').ifBlank { "Nouvelle discussion" }
    }

    // --- VOICE DICTATION & TTS PLAYBACK ---

    fun startDictation(onResult: (String) -> Unit) {
        val lang = SupportedLanguage.fromCode(currentProfile().preferredLanguage)
        voiceController.startListening(lang, onResult)
    }

    fun stopDictation() {
        voiceController.stopListening()
    }

    fun toggleMessageSpeech(message: ChatMessage) {
        val status = voiceController.status.value
        val lang = SupportedLanguage.fromCode(currentProfile().preferredLanguage)
        when {
            status.speakingMessageId == message.id && status.playbackState == VoicePlaybackState.SPEAKING -> {
                voiceController.pauseSpeaking()
            }
            status.speakingMessageId == message.id && status.playbackState == VoicePlaybackState.PAUSED -> {
                voiceController.resumeSpeaking()
            }
            else -> {
                voiceController.speak(message.text, messageId = message.id, language = lang)
            }
        }
    }

    fun stopSpeech() {
        voiceController.stopSpeaking()
    }

    fun selectVoice(voiceName: String) {
        voiceController.selectVoice(voiceName)
        val profile = currentProfile()
        viewModelScope.launch {
            repository.updateUserSettings(
                userId = currentUserId,
                preferredLanguage = profile.preferredLanguage,
                darkThemeEnabled = profile.darkThemeEnabled,
                memoryEnabled = profile.memoryEnabled,
                voiceAutoSpeak = profile.voiceAutoSpeak,
                voiceName = voiceName,
                webSearchDefault = profile.webSearchDefault
            )
        }
    }

    // --- LIVE VOICE CONVERSATION MODE ---

    fun startLiveVoiceSession() {
        voiceController.clearError()
        voiceController.setLanguage(SupportedLanguage.FR)
        _extras.value = _extras.value.copy(
            liveSessionActive = true,
            liveVoicePhase = LiveVoicePhase.LISTENING,
            liveVoiceLanguage = SupportedLanguage.FR,
            liveUserTranscript = "",
            liveAssistantReply = "",
            errorMessage = null
        )
        listenNextLiveTurn()
    }

    fun retryLiveListen() {
        voiceController.clearError()
        if (!_extras.value.liveSessionActive) {
            startLiveVoiceSession()
            return
        }
        if (_extras.value.liveVoicePhase == LiveVoicePhase.IDLE ||
            _extras.value.liveVoicePhase == LiveVoicePhase.MUTED
        ) {
            listenNextLiveTurn()
        }
    }

    private fun listenNextLiveTurn() {
        if (!_extras.value.liveSessionActive) return
        if (_extras.value.liveVoicePhase == LiveVoicePhase.MUTED) return

        val lang = _extras.value.liveVoiceLanguage
        voiceController.setLanguage(lang)
        _extras.value = _extras.value.copy(liveVoicePhase = LiveVoicePhase.LISTENING)
        voiceController.startListening(
            language = lang,
            onResult = { spokenText ->
                if (!_extras.value.liveSessionActive) return@startListening
                _extras.value = _extras.value.copy(
                    liveVoicePhase = LiveVoicePhase.THINKING,
                    liveUserTranscript = spokenText
                )
                sendMessage(
                    rawPrompt = spokenText,
                    fromVoice = true,
                    onAssistantReplyReady = { reply ->
                        if (!_extras.value.liveSessionActive) return@sendMessage
                        val speakLang = _extras.value.liveVoiceLanguage
                        _extras.value = _extras.value.copy(
                            liveVoicePhase = LiveVoicePhase.SPEAKING,
                            liveAssistantReply = reply
                        )
                        voiceController.speak(
                            text = reply,
                            messageId = "live_turn",
                            language = speakLang,
                            onDone = {
                                viewModelScope.launch {
                                    if (_extras.value.liveSessionActive &&
                                        _extras.value.liveVoicePhase != LiveVoicePhase.MUTED
                                    ) {
                                        listenNextLiveTurn()
                                    }
                                }
                            }
                        )
                    }
                )
            },
            onError = { _ ->
                if (_extras.value.liveSessionActive &&
                    _extras.value.liveVoicePhase == LiveVoicePhase.LISTENING
                ) {
                    _extras.value = _extras.value.copy(liveVoicePhase = LiveVoicePhase.IDLE)
                }
            }
        )
    }

    fun toggleLiveVoiceMute() {
        val current = _extras.value.liveVoicePhase
        if (current == LiveVoicePhase.MUTED) {
            _extras.value = _extras.value.copy(liveVoicePhase = LiveVoicePhase.LISTENING)
            listenNextLiveTurn()
        } else {
            voiceController.stopListening()
            _extras.value = _extras.value.copy(liveVoicePhase = LiveVoicePhase.MUTED)
        }
    }

    fun interruptOrResumeLiveSpeech() {
        val playback = voiceController.status.value.playbackState
        when (playback) {
            VoicePlaybackState.SPEAKING -> {
                voiceController.pauseSpeaking()
            }
            VoicePlaybackState.PAUSED -> {
                voiceController.resumeSpeaking()
            }
            VoicePlaybackState.IDLE -> {
                if (_extras.value.liveVoicePhase != LiveVoicePhase.MUTED) {
                    listenNextLiveTurn()
                }
            }
        }
    }

    fun stopLiveSpeakingAndListen() {
        voiceController.stopSpeaking()
        if (_extras.value.liveSessionActive) {
            listenNextLiveTurn()
        }
    }

    fun setLiveLanguage(language: SupportedLanguage) {
        _extras.value = _extras.value.copy(liveVoiceLanguage = language)
        voiceController.setLanguage(language)
        val profile = currentProfile()
        viewModelScope.launch {
            repository.updateUserSettings(
                userId = currentUserId,
                preferredLanguage = language.code,
                darkThemeEnabled = profile.darkThemeEnabled,
                memoryEnabled = profile.memoryEnabled,
                voiceAutoSpeak = profile.voiceAutoSpeak,
                voiceName = profile.voiceName,
                webSearchDefault = profile.webSearchDefault
            )
        }
        if (_extras.value.liveSessionActive && _extras.value.liveVoicePhase == LiveVoicePhase.LISTENING) {
            listenNextLiveTurn()
        }
    }

    fun endLiveVoiceSession() {
        voiceController.stopListening()
        voiceController.stopSpeaking()
        _extras.value = _extras.value.copy(
            liveSessionActive = false,
            liveVoicePhase = LiveVoicePhase.IDLE
        )
    }

    // --- SMART MEMORY MANAGEMENT ---

    fun addMemory(content: String, category: String) {
        viewModelScope.launch {
            repository.addMemory(currentUserId, content, category)
                .onSuccess {
                    _extras.value = _extras.value.copy(infoMessage = "Souvenir ajouté.")
                }
                .onFailure { e ->
                    _extras.value = _extras.value.copy(
                        errorMessage = e.localizedMessage ?: "Échec de l'ajout."
                    )
                }
        }
    }

    fun updateMemory(memoryId: String, content: String, category: String, active: Boolean) {
        viewModelScope.launch {
            repository.updateMemory(currentUserId, memoryId, content, category, active)
                .onFailure { e ->
                    _extras.value = _extras.value.copy(
                        errorMessage = e.localizedMessage ?: "Échec de la mise à jour."
                    )
                }
        }
    }

    fun deleteMemory(memoryId: String) {
        viewModelScope.launch {
            repository.deleteMemory(currentUserId, memoryId)
                .onSuccess {
                    _extras.value = _extras.value.copy(infoMessage = "Souvenir supprimé.")
                }
                .onFailure { e ->
                    _extras.value = _extras.value.copy(
                        errorMessage = e.localizedMessage ?: "Échec de la suppression."
                    )
                }
        }
    }

    fun toggleGlobalMemory(enabled: Boolean) {
        val profile = currentProfile()
        viewModelScope.launch {
            repository.updateUserSettings(
                userId = currentUserId,
                preferredLanguage = profile.preferredLanguage,
                darkThemeEnabled = profile.darkThemeEnabled,
                memoryEnabled = enabled,
                voiceAutoSpeak = profile.voiceAutoSpeak,
                voiceName = profile.voiceName,
                webSearchDefault = profile.webSearchDefault
            )
        }
    }

    // --- PROFILE & SETTINGS ---

    fun updateProfileInfo(displayName: String, photoUri: Uri?, context: Context) {
        viewModelScope.launch {
            val encodedPhoto = if (photoUri != null) {
                AttachmentHelper.encodeAvatarDataUrl(context, photoUri).getOrElse { e ->
                    _extras.value = _extras.value.copy(
                        errorMessage = e.localizedMessage ?: "Photo invalide."
                    )
                    return@launch
                }
            } else null

            repository.updateUserProfileInfo(currentUserId, displayName, encodedPhoto)
                .onSuccess {
                    _extras.value = _extras.value.copy(infoMessage = "Profil mis à jour.")
                }
                .onFailure { e ->
                    _extras.value = _extras.value.copy(
                        errorMessage = e.localizedMessage ?: "Échec de la mise à jour du profil."
                    )
                }
        }
    }

    fun updateSettings(
        preferredLanguage: String? = null,
        darkThemeEnabled: Boolean? = null,
        memoryEnabled: Boolean? = null,
        voiceAutoSpeak: Boolean? = null,
        voiceName: String? = null,
        webSearchDefault: Boolean? = null
    ) {
        val profile = currentProfile()
        viewModelScope.launch {
            repository.updateUserSettings(
                userId = currentUserId,
                preferredLanguage = preferredLanguage ?: profile.preferredLanguage,
                darkThemeEnabled = darkThemeEnabled ?: profile.darkThemeEnabled,
                memoryEnabled = memoryEnabled ?: profile.memoryEnabled,
                voiceAutoSpeak = voiceAutoSpeak ?: profile.voiceAutoSpeak,
                voiceName = voiceName ?: profile.voiceName,
                webSearchDefault = webSearchDefault ?: profile.webSearchDefault
            ).onFailure { e ->
                _extras.value = _extras.value.copy(
                    errorMessage = e.localizedMessage ?: "Impossible d'enregistrer les paramètres."
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceController.release()
    }

    private fun unwrapFirestoreError(error: Throwable): FirebaseFirestoreException? {
        return generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
    }

    companion object {
        fun provideFactory(
            appContext: Context,
            userId: String
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val db = FirebaseFirestore.getInstance(
                    appContext.getString(R.string.firestore_database_id)
                )
                RadjaViewModel(
                    repository = FirestoreRepository(db),
                    aiService = RadjaAiService(),
                    voiceController = RadjaVoiceController(appContext),
                    currentUserId = userId
                )
            }
        }
    }
}
