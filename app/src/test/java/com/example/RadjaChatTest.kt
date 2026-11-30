package com.example

import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ai.AiStreamUpdate
import com.example.data.ai.ConversationEnrichment
import com.example.data.ai.EmptyAiResponseException
import com.example.data.ai.ImageGenerationUnavailableException
import com.example.data.ai.RadjaAiGateway
import com.example.data.ai.RadjaAiService
import com.example.data.ai.RadjaTimeoutException
import com.example.data.ai.extractRetryDelayMs
import com.example.data.ai.isRateLimitError
import com.example.data.ai.mapGeminiErrorToUserMessage
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.MemoryItem
import com.example.data.model.PendingAttachment
import com.example.data.model.SupportedLanguage
import com.example.data.model.UserProfile
import com.example.data.repository.ChatRepository
import com.example.ui.screens.HomeChatScreen
import com.example.ui.theme.RadjaAiTheme
import com.example.ui.viewmodel.RadjaViewModel
import com.example.voice.VoiceAssistantController
import com.example.voice.VoiceUiStatus
import com.google.firebase.auth.FirebaseUser
import java.net.UnknownHostException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RadjaChatTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class InMemoryChatRepository(
        private val failWrites: Boolean = false
    ) : ChatRepository {
        private val profileFlow = MutableStateFlow<UserProfile?>(
            UserProfile(userId = "user-1", displayName = "Testeur", preferredLanguage = "fr")
        )
        private val conversationsFlow = MutableStateFlow<List<Conversation>>(emptyList())
        private val messagesByConv = MutableStateFlow<Map<String, List<ChatMessage>>>(emptyMap())
        private val memoriesFlow = MutableStateFlow<List<MemoryItem>>(emptyList())
        private var seq = 0

        override fun observeUserProfile(userId: String): Flow<UserProfile?> = profileFlow
        override suspend fun ensureUserProfile(user: FirebaseUser): Result<Unit> = Result.success(Unit)
        override suspend fun updateUserProfileInfo(userId: String, displayName: String, photoUrl: String?): Result<Unit> = Result.success(Unit)
        override suspend fun updateUserSettings(
            userId: String,
            preferredLanguage: String,
            darkThemeEnabled: Boolean,
            memoryEnabled: Boolean,
            voiceAutoSpeak: Boolean,
            voiceName: String,
            webSearchDefault: Boolean
        ): Result<Unit> = Result.success(Unit)

        override fun observeConversations(userId: String): Flow<List<Conversation>> = conversationsFlow

        override suspend fun createConversation(userId: String, title: String): Result<String> {
            if (failWrites) return Result.failure(IllegalStateException("Firestore offline"))
            val id = "conv_${++seq}"
            conversationsFlow.value = listOf(Conversation(id = id, userId = userId, title = title)) + conversationsFlow.value
            return Result.success(id)
        }

        override suspend fun renameConversation(userId: String, conversationId: String, newTitle: String): Result<Unit> = Result.success(Unit)
        override suspend fun updateConversationMeta(
            userId: String,
            conversationId: String,
            preview: String,
            messageCount: Long,
            newTitle: String?
        ): Result<Unit> = Result.success(Unit)

        override suspend fun deleteConversation(userId: String, conversationId: String): Result<Unit> = Result.success(Unit)

        override fun observeMessages(userId: String, conversationId: String): Flow<List<ChatMessage>> =
            messagesByConv.map { it[conversationId].orEmpty() }

        override suspend fun addMessage(userId: String, conversationId: String, message: ChatMessage): Result<String> {
            if (failWrites) return Result.failure(IllegalStateException("Firestore write failed"))
            val msgId = "msg_${++seq}"
            val saved = message.copy(id = msgId)
            val current = messagesByConv.value[conversationId].orEmpty()
            messagesByConv.value = messagesByConv.value + (conversationId to (current + saved))
            return Result.success(msgId)
        }

        override suspend fun updateMessage(
            userId: String,
            conversationId: String,
            messageId: String,
            text: String,
            hasGeneratedImage: Boolean,
            generatedImageBase64: String?,
            usedWebSearch: Boolean,
            sourceTitles: List<String>,
            sourceUrls: List<String>
        ): Result<Unit> = Result.success(Unit)

        override suspend fun deleteMessage(userId: String, conversationId: String, messageId: String): Result<Unit> = Result.success(Unit)
        override fun observeMemories(userId: String): Flow<List<MemoryItem>> = memoriesFlow
        override suspend fun addMemory(userId: String, content: String, category: String): Result<Unit> = Result.success(Unit)
        override suspend fun updateMemory(userId: String, memoryId: String, content: String, category: String, active: Boolean): Result<Unit> = Result.success(Unit)
        override suspend fun deleteMemory(userId: String, memoryId: String): Result<Unit> = Result.success(Unit)
    }

    private class FakeVoiceController : VoiceAssistantController {
        private val _status = MutableStateFlow(VoiceUiStatus())
        override val status: StateFlow<VoiceUiStatus> = _status.asStateFlow()
        override fun setLanguage(language: SupportedLanguage) {}
        override fun selectVoice(voiceName: String) {}
        override fun startListening(
            language: SupportedLanguage,
            onResult: (String) -> Unit,
            onError: ((String) -> Unit)?
        ) {}
        override fun stopListening() {}
        override fun speak(text: String, messageId: String?, language: SupportedLanguage, onDone: (() -> Unit)?) {}
        override fun pauseSpeaking() {}
        override fun resumeSpeaking() {}
        override fun stopSpeaking() {}
        override fun clearError() {}
        override fun release() {}
    }

    private class TestAiGateway(
        private val gate: CompletableDeferred<Unit>? = null,
        private val perPromptGates: Map<String, CompletableDeferred<Unit>> = emptyMap(),
        private val waitStatusToEmit: String? = null,
        private val errorToThrow: Throwable? = null,
        private val replyProvider: (prompt: String, history: List<ChatMessage>) -> String
    ) : RadjaAiGateway {
        val capturedPrompts = mutableListOf<String>()
        val capturedHistories = mutableListOf<List<ChatMessage>>()
        val capturedWebSearchFlags = mutableListOf<Boolean>()
        var enrichmentCalls = 0
            private set

        override fun shouldAutoTriggerWebSearch(prompt: String): Boolean = false

        override fun streamChatResponse(
            userPrompt: String,
            history: List<ChatMessage>,
            attachments: List<PendingAttachment>,
            activeMemories: List<MemoryItem>,
            memoryEnabled: Boolean,
            preferredLanguage: SupportedLanguage,
            userName: String,
            useWebSearch: Boolean
        ): Flow<AiStreamUpdate> = flow {
            capturedPrompts.add(userPrompt)
            capturedHistories.add(history)
            capturedWebSearchFlags.add(useWebSearch)
            waitStatusToEmit?.let { status ->
                emit(AiStreamUpdate(accumulatedText = "", waitStatus = status, isDone = false))
            }
            perPromptGates[userPrompt]?.await() ?: gate?.await()
            errorToThrow?.let { throw it }
            val reply = replyProvider(userPrompt, history)
            emit(AiStreamUpdate(accumulatedText = reply, waitStatus = null, isDone = false))
            emit(AiStreamUpdate(accumulatedText = reply, waitStatus = null, isDone = true))
        }

        override suspend fun generateImage(prompt: String, referenceBitmap: Bitmap?): Bitmap {
            throw UnsupportedOperationException()
        }

        override suspend fun extractTitleAndMemories(
            userMessage: String,
            assistantReply: String,
            needsTitle: Boolean,
            memoryEnabled: Boolean,
            existingMemories: List<MemoryItem>
        ): ConversationEnrichment {
            enrichmentCalls++
            return ConversationEnrichment(null, emptyList())
        }
    }

    private fun mountChatScreen(viewModel: RadjaViewModel) {
        composeRule.setContent {
            RadjaAiTheme(darkTheme = true) {
                val messagesState = viewModel.messagesState.collectAsStateWithLifecycle().value
                val extras = viewModel.extras.collectAsStateWithLifecycle().value
                val voiceStatus = viewModel.voiceStatus.collectAsStateWithLifecycle().value
                HomeChatScreen(
                    conversationTitle = "Radja AI",
                    messagesState = messagesState,
                    extras = extras,
                    voiceStatus = voiceStatus,
                    showDrawerMenuButton = true,
                    onOpenDrawer = {},
                    onNewChat = viewModel::startNewConversation,
                    onOpenLiveVoice = {},
                    onSendMessage = { viewModel.sendMessage(it) },
                    onStopGeneration = viewModel::stopGeneration,
                    onRegenerate = viewModel::regenerateLastResponse,
                    onToggleWebSearch = viewModel::toggleWebSearch,
                    onToggleImageGenMode = viewModel::toggleImageGenMode,
                    onAddImageAttachment = {},
                    onAddDocumentAttachment = {},
                    onRemoveAttachment = viewModel::removePendingAttachment,
                    onStartDictation = viewModel::startDictation,
                    onStopDictation = viewModel::stopDictation,
                    onToggleSpeakMessage = viewModel::toggleMessageSpeech,
                    onClearBanners = viewModel::clearBannerMessages
                )
            }
        }
    }

    @Test
    fun sendBonjourRadjaAi_showsThinkingIndicator_blocksDoubleSend_andDisplaysResponseInUi() {
        val gate = CompletableDeferred<Unit>()
        val ai = TestAiGateway(gate = gate) { prompt, _ ->
            "Bonjour ! Je suis Radja AI. Comment puis-je vous aider avec « $prompt » ?"
        }
        val vm = RadjaViewModel(InMemoryChatRepository(), ai, FakeVoiceController(), "user-1")
        mountChatScreen(vm)

        composeRule.onNodeWithTag("chat_input_field").performTextInput("Bonjour Radja AI")
        composeRule.onNodeWithTag("send_message_button").performClick()
        composeRule.waitForIdle()

        // L'indicateur de réflexion est affiché et le message utilisateur est visible immédiatement
        composeRule.onNodeWithText("Bonjour Radja AI").assertIsDisplayed()
        composeRule.onNodeWithText("Radja AI réfléchit...").assertIsDisplayed()
        assertTrue(vm.extras.value.isGenerating)

        // Un double envoi pendant la génération est bloqué
        vm.sendMessage("Double envoi bloqué")
        assertEquals(1, ai.capturedPrompts.size)

        // Débloque la réponse de Gemini
        gate.complete(Unit)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(
            "Bonjour ! Je suis Radja AI. Comment puis-je vous aider avec « Bonjour Radja AI » ?"
        ).assertIsDisplayed()
        assertFalse(vm.extras.value.isGenerating)
        // Strictement 1 appel Gemini par message utilisateur (aucun appel d'enrichissement ou de recherche auto)
        assertEquals(1, ai.capturedPrompts.size)
        assertEquals(0, ai.enrichmentCalls)
        assertEquals(listOf(false), ai.capturedWebSearchFlags)
    }

    @Test
    fun corePromptsAndConversationalMemoryWorkAcrossTurns() {
        val ai = TestAiGateway { prompt, history ->
            when (prompt) {
                "Bonjour" -> "Bonjour ! Ravi de discuter avec toi."
                "Qui es-tu ?" -> "Je suis Radja AI, ton assistant intelligent."
                "Explique-moi l'intelligence artificielle" ->
                    "L'intelligence artificielle permet aux systèmes d'analyser et de générer des réponses utiles."
                "Je m'appelle Amara." -> "Enchanté Amara !"
                "Quel est mon prénom ?" -> {
                    val remembered = history.any { it.text.contains("Amara") }
                    if (remembered) "Tu t'appelles Amara." else "Je ne sais pas encore."
                }
                else -> "Réponse générique"
            }
        }
        val vm = RadjaViewModel(InMemoryChatRepository(), ai, FakeVoiceController(), "user-1")
        mountChatScreen(vm)

        val singleTurnPrompts = listOf(
            "Bonjour" to "Bonjour ! Ravi de discuter avec toi.",
            "Qui es-tu ?" to "Je suis Radja AI, ton assistant intelligent.",
            "Explique-moi l'intelligence artificielle" to
                "L'intelligence artificielle permet aux systèmes d'analyser et de générer des réponses utiles."
        )

        singleTurnPrompts.forEach { (question, expectedReply) ->
            vm.startNewConversation()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("chat_input_field").performTextInput(question)
            composeRule.onNodeWithTag("send_message_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(question).assertIsDisplayed()
            composeRule.onNodeWithText(expectedReply).assertIsDisplayed()
        }

        // Test mémoire conversationnelle sur 2 messages successifs
        vm.startNewConversation()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("chat_input_field").performTextInput("Je m'appelle Amara.")
        composeRule.onNodeWithTag("send_message_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Enchanté Amara !").assertIsDisplayed()

        composeRule.onNodeWithTag("chat_input_field").performTextInput("Quel est mon prénom ?")
        composeRule.onNodeWithTag("send_message_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Tu t'appelles Amara.").assertIsDisplayed()

        // Vérifie que l'historique du 2e message contient bien le 1er tour complet
        val secondTurnHistory = ai.capturedHistories.last()
        assertEquals(2, secondTurnHistory.size)
        assertEquals("Je m'appelle Amara.", secondTurnHistory[0].text)
        assertEquals("Enchanté Amara !", secondTurnHistory[1].text)
    }

    @Test
    fun networkErrorIsSurfacedClearlyInUi_andFirestoreFailureStillDisplaysGeminiReply() {
        // 1. Erreur réseau propagée dans l'état d'erreur UI
        val failingAi = TestAiGateway(
            errorToThrow = UnknownHostException("Unable to resolve host")
        ) { _, _ -> "" }
        val errVm = RadjaViewModel(InMemoryChatRepository(), failingAi, FakeVoiceController(), "user-1")
        mountChatScreen(errVm)

        composeRule.onNodeWithTag("chat_input_field").performTextInput("Bonjour")
        composeRule.onNodeWithTag("send_message_button").performClick()
        composeRule.waitForIdle()

        val displayedError = errVm.extras.value.errorMessage.orEmpty()
        assertTrue(displayedError.contains("connexion Internet", ignoreCase = true))
    }

    @Test
    fun firestoreFailureStillDisplaysUserAndGeminiReplyInUi() {
        val workingAi = TestAiGateway { _, _ -> "Réponse affichée même sans Firestore" }
        val localVm = RadjaViewModel(InMemoryChatRepository(failWrites = true), workingAi, FakeVoiceController(), "user-1")
        mountChatScreen(localVm)

        composeRule.onNodeWithTag("chat_input_field").performTextInput("Salut sans Firestore")
        composeRule.onNodeWithTag("send_message_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Salut sans Firestore").assertIsDisplayed()
        composeRule.onNodeWithText("Réponse affichée même sans Firestore").assertIsDisplayed()
        val uiMessages = (localVm.messagesState.value as com.example.ui.viewmodel.UiState.Success).data
        assertEquals(2, uiMessages.size)
    }

    @Test
    fun errorMapperCoversAllSixRequiredErrorCategories() {
        assertTrue(
            mapGeminiErrorToUserMessage(IllegalStateException("HTTP 403 App Check attestation failed"))
                .contains("Clé API invalide")
        )
        assertTrue(
            mapGeminiErrorToUserMessage(RadjaTimeoutException("timeout", UnknownHostException("offline")))
                .contains("Connexion Internet indisponible")
        )
        assertTrue(
            mapGeminiErrorToUserMessage(IllegalStateException("429 RESOURCE_EXHAUSTED quota exceeded"))
                .contains("Quota temporairement dépassé")
        )
        assertTrue(
            mapGeminiErrorToUserMessage(IllegalStateException("""429 RESOURCE_EXHAUSTED {"retryDelay": "12s"}"""))
                .contains("12s")
        )
        assertTrue(
            mapGeminiErrorToUserMessage(IllegalStateException("404 Model not found"))
                .contains("Modèle indisponible", ignoreCase = true)
        )
        assertTrue(
            mapGeminiErrorToUserMessage(IllegalStateException("503 Service Unavailable"))
                .contains("serveur Gemini", ignoreCase = true)
        )
        assertTrue(
            mapGeminiErrorToUserMessage(EmptyAiResponseException())
                .contains("réponse vide")
        )
        assertTrue(
            mapGeminiErrorToUserMessage(IllegalStateException("HTTP 413 Payload Too Large"))
                .contains("trop volumineux", ignoreCase = true)
        )
        assertTrue(
            mapGeminiErrorToUserMessage(ImageGenerationUnavailableException())
                .contains("forfait gratuit", ignoreCase = true)
        )
    }

    @Test
    fun extractRetryDelayParsesSecondsAndDetectsRateLimit() {
        assertEquals(12_000L, extractRetryDelayMs(IllegalStateException("""{"retryDelay": "12s"}""")))
        assertEquals(7_500L, extractRetryDelayMs(IllegalStateException("Rate limit exceeded. Retry in 7.5s.")))
        assertEquals(5_000L, extractRetryDelayMs(IllegalStateException("""{"retryDelay": "5000ms"}""")))
        assertTrue(isRateLimitError(IllegalStateException("HTTP 429 Too Many Requests")))
    }

    @Test
    fun serviceHistoryBuilderMergesAdjacentSameRoleTurnsAndCapsAtSixExchanges() {
        val service = RadjaAiService()
        val adjacentHistory = listOf(
            ChatMessage(id = "1", role = "assistant", text = "Ignore leading model"),
            ChatMessage(id = "2", role = "user", text = "Premier message"),
            ChatMessage(id = "3", role = "user", text = "Deuxième message sans réponse"),
            ChatMessage(id = "4", role = "assistant", text = "Réponse modèle"),
            ChatMessage(id = "5", role = "user", text = "Dernier message en cours")
        )
        val mergedContents = service.buildHistoryContents(adjacentHistory)
        assertEquals(2, mergedContents.size)
        assertEquals("user", mergedContents[0].role)
        assertEquals("model", mergedContents[1].role)

        val longHistory = (1..10).flatMap { i ->
            listOf(
                ChatMessage(id = "u$i", role = "user", text = "Question $i"),
                ChatMessage(id = "a$i", role = "assistant", text = "Réponse $i")
            )
        }
        val capped = service.buildHistoryContents(longHistory)
        assertEquals(12, capped.size)
        assertEquals("user", capped.first().role)
        assertEquals("model", capped.last().role)
    }

    @Test
    fun enqueueMessageProcessesSuccessiveMessagesInFifoOrderAndSurfacesWaitStatus() {
        val firstGate = CompletableDeferred<Unit>()
        val secondGate = CompletableDeferred<Unit>()
        val waitText = "Respect de la limite gratuite : envoi dans 4s..."
        val ai = TestAiGateway(
            perPromptGates = mapOf(
                "Premier message" to firstGate,
                "Deuxième message" to secondGate
            ),
            waitStatusToEmit = waitText
        ) { prompt, _ ->
            "Réponse à : $prompt"
        }
        val vm = RadjaViewModel(InMemoryChatRepository(), ai, FakeVoiceController(), "user-1")
        mountChatScreen(vm)

        vm.enqueueMessage("Premier message")
        vm.enqueueMessage("Deuxième message")
        composeRule.waitForIdle()

        // Seul le premier message est en cours, et le statut d'attente est affiché dans l'UI
        assertEquals(listOf("Premier message"), ai.capturedPrompts)
        assertEquals(waitText, vm.extras.value.waitStatus)
        composeRule.onNodeWithText(waitText).assertIsDisplayed()

        // Fin du premier message -> déclenche le deuxième dans la file FIFO
        firstGate.complete(Unit)
        composeRule.waitForIdle()

        assertEquals(listOf("Premier message", "Deuxième message"), ai.capturedPrompts)
        secondGate.complete(Unit)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("chat_message_list")
            .performScrollToNode(hasText("Réponse à : Premier message"))
        composeRule.onNodeWithText("Réponse à : Premier message").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_message_list")
            .performScrollToNode(hasText("Réponse à : Deuxième message"))
        composeRule.onNodeWithText("Réponse à : Deuxième message").assertIsDisplayed()
        val finalMessages = (vm.messagesState.value as com.example.ui.viewmodel.UiState.Success).data
        assertEquals(
            listOf(
                "Premier message",
                "Réponse à : Premier message",
                "Deuxième message",
                "Réponse à : Deuxième message"
            ),
            finalMessages.map { it.text }
        )
        assertFalse(vm.extras.value.isGenerating)
        assertEquals(null, vm.extras.value.waitStatus)
        assertEquals(0, ai.enrichmentCalls)
    }

    @Test
    fun homeWelcomeBannerAvatarActionsHistoryAndPersistenceWorkProperly() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val sourceFile = java.io.File(context.cacheDir, "test_school_group.jpg")
        val sampleBmp = Bitmap.createBitmap(800, 440, Bitmap.Config.ARGB_8888)
        sampleBmp.eraseColor(android.graphics.Color.MAGENTA)
        sourceFile.outputStream().use { sampleBmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }

        val saveRes = kotlinx.coroutines.runBlocking {
            com.example.data.media.AttachmentHelper.saveHomeBannerImage(
                context,
                android.net.Uri.fromFile(sourceFile)
            )
        }
        assertTrue(saveRes.isSuccess)
        val persistedPath = com.example.data.media.AttachmentHelper.loadSavedHomeBannerPath(context)
        assertEquals(saveRes.getOrNull(), persistedPath)
        val decoded = com.example.data.media.AttachmentHelper.decodeFileBitmap(persistedPath)
        assertTrue(decoded != null && decoded.width > 0 && decoded.height > 0)

        var newChatClicked = false
        var memoryClicked = false
        var selectedConvId: String? = null
        val sampleConversations = listOf(
            Conversation(
                id = "conv_lubumbashi",
                userId = "user-1",
                title = "Projet Lubumbashi",
                lastMessagePreview = "Voici le plan complet..."
            )
        )

        val vm = RadjaViewModel(InMemoryChatRepository(), TestAiGateway { _, _ -> "ok" }, FakeVoiceController(), "user-1")
        composeRule.setContent {
            RadjaAiTheme(darkTheme = true) {
                val messagesState = vm.messagesState.collectAsStateWithLifecycle().value
                val extras = vm.extras.collectAsStateWithLifecycle().value
                val voiceStatus = vm.voiceStatus.collectAsStateWithLifecycle().value
                HomeChatScreen(
                    conversationTitle = "Radja AI",
                    messagesState = messagesState,
                    extras = extras,
                    voiceStatus = voiceStatus,
                    showDrawerMenuButton = true,
                    onOpenDrawer = {},
                    onNewChat = { newChatClicked = true },
                    onOpenLiveVoice = {},
                    onSendMessage = {},
                    onStopGeneration = {},
                    onRegenerate = {},
                    onToggleWebSearch = {},
                    onToggleImageGenMode = {},
                    onAddImageAttachment = {},
                    onAddDocumentAttachment = {},
                    onRemoveAttachment = {},
                    onStartDictation = {},
                    onStopDictation = {},
                    onToggleSpeakMessage = {},
                    onClearBanners = {},
                    userProfile = UserProfile(userId = "user-1", displayName = "Ninho Deben's"),
                    conversations = sampleConversations,
                    onSelectConversation = { selectedConvId = it },
                    onOpenMemory = { memoryClicked = true }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_banner_image").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Ninho Deben's 👑").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("RADJA AI - Lubumbashi").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("home_profile_avatar").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Ninho Deben's").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Roi de Radja").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("change_home_banner_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("📸 Changer ma photo d'accueil").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("home_new_chat_button").performScrollTo().performClick()
        assertTrue(newChatClicked)

        composeRule.onNodeWithText("Conversation vocale en direct").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("home_memory_button").performScrollTo().performClick()
        assertTrue(memoryClicked)

        composeRule.onNodeWithText("Historique").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Projet Lubumbashi").performScrollTo().performClick()
        assertEquals("conv_lubumbashi", selectedConvId)
    }
}
