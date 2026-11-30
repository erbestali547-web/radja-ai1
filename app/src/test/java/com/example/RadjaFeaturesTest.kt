package com.example

import android.graphics.Bitmap
import com.example.data.ai.AiStreamUpdate
import com.example.data.ai.ConversationEnrichment
import com.example.data.ai.FreeWebSearchService
import com.example.data.ai.IMAGE_GENERATION_FREE_TIER_AVAILABLE
import com.example.data.ai.ImageGenerationUnavailableException
import com.example.data.ai.RadjaAiGateway
import com.example.data.ai.RadjaAiService
import com.example.data.media.AttachmentHelper
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.MemoryItem
import com.example.data.model.PendingAttachment
import com.example.data.model.SupportedLanguage
import com.example.data.model.UserProfile
import com.example.data.repository.ChatRepository
import com.example.ui.viewmodel.LiveVoicePhase
import com.example.ui.viewmodel.RadjaViewModel
import com.example.ui.viewmodel.UiState
import com.example.voice.VoiceAssistantController
import com.example.voice.VoiceUiStatus
import com.google.firebase.auth.FirebaseUser
import java.io.ByteArrayInputStream
import java.net.UnknownHostException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RadjaFeaturesTest {

    private class MinimalRepo : ChatRepository {
        private val profileFlow = MutableStateFlow<UserProfile?>(
            UserProfile(userId = "u1", displayName = "Test", preferredLanguage = "fr")
        )
        private val convs = MutableStateFlow<List<Conversation>>(emptyList())
        private val msgs = MutableStateFlow<Map<String, List<ChatMessage>>>(emptyMap())
        private val mems = MutableStateFlow<List<MemoryItem>>(emptyList())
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

        override fun observeConversations(userId: String): Flow<List<Conversation>> = convs
        override suspend fun createConversation(userId: String, title: String): Result<String> = Result.success("c_${++seq}")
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
            msgs.map { it[conversationId].orEmpty() }

        override suspend fun addMessage(userId: String, conversationId: String, message: ChatMessage): Result<String> {
            val id = "m_${++seq}"
            val current = msgs.value[conversationId].orEmpty()
            msgs.value = msgs.value + (conversationId to (current + message.copy(id = id)))
            return Result.success(id)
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
        override fun observeMemories(userId: String): Flow<List<MemoryItem>> = mems
        override suspend fun addMemory(userId: String, content: String, category: String): Result<Unit> = Result.success(Unit)
        override suspend fun updateMemory(userId: String, memoryId: String, content: String, category: String, active: Boolean): Result<Unit> = Result.success(Unit)
        override suspend fun deleteMemory(userId: String, memoryId: String): Result<Unit> = Result.success(Unit)
    }

    private class ControllableVoiceController : VoiceAssistantController {
        private val _status = MutableStateFlow(VoiceUiStatus(speechRecognitionAvailable = true))
        override val status: StateFlow<VoiceUiStatus> = _status.asStateFlow()

        var lastOnResult: ((String) -> Unit)? = null
        var lastOnError: ((String) -> Unit)? = null
        var lastLanguage: SupportedLanguage? = null
        var startCount = 0

        override fun setLanguage(language: SupportedLanguage) {
            lastLanguage = language
        }
        override fun selectVoice(voiceName: String) {}
        override fun startListening(
            language: SupportedLanguage,
            onResult: (String) -> Unit,
            onError: ((String) -> Unit)?
        ) {
            startCount++
            lastLanguage = language
            lastOnResult = onResult
            lastOnError = onError
            _status.value = _status.value.copy(isListening = true, voiceError = null)
        }

        fun simulateSpeechError(message: String) {
            _status.value = _status.value.copy(isListening = false, voiceError = message)
            lastOnError?.invoke(message)
        }

        fun simulateSpeechResult(text: String) {
            _status.value = _status.value.copy(isListening = false, partialTranscript = text)
            lastOnResult?.invoke(text)
        }

        override fun stopListening() {
            _status.value = _status.value.copy(isListening = false)
        }

        override fun speak(text: String, messageId: String?, language: SupportedLanguage, onDone: (() -> Unit)?) {}
        override fun pauseSpeaking() {}
        override fun resumeSpeaking() {}
        override fun stopSpeaking() {}
        override fun clearError() {
            _status.value = _status.value.copy(voiceError = null)
        }
        override fun release() {}
    }

    @Test
    fun freeWebSearchParsesDuckDuckGoAndWikipediaSafelyWithoutFakeUrls() = runBlocking {
        val ddgJson = """
            {
              "Heading": "Kotlin",
              "AbstractText": "Kotlin est un langage de programmation moderne.",
              "AbstractURL": "https://fr.wikipedia.org/wiki/Kotlin_(langage)",
              "RelatedTopics": [
                {
                  "FirstURL": "https://duckduckgo.com/JetBrains",
                  "Text": "JetBrains - Entreprise créatrice de Kotlin"
                }
              ]
            }
        """.trimIndent()

        val wikiJson = """
            {
              "query": {
                "search": [
                  {
                    "title": "Intelligence artificielle",
                    "snippet": "L'<span class=\"searchmatch\">intelligence</span> artificielle &amp; apprentissage"
                  }
                ]
              }
            }
        """.trimIndent()

        val searchService = FreeWebSearchService { url ->
            when {
                url.contains("api.duckduckgo.com") -> ddgJson
                url.contains("wikipedia.org") -> wikiJson
                else -> "{}"
            }
        }

        val outcome = searchService.search("Kotlin intelligence artificielle", SupportedLanguage.FR)
        assertNull(outcome.errorNote)
        assertTrue(outcome.sources.any { it.url == "https://fr.wikipedia.org/wiki/Kotlin_(langage)" })
        assertTrue(outcome.sources.any { it.url == "https://fr.wikipedia.org/wiki/Intelligence_artificielle" })
        val wikiItem = outcome.snippets.first { it.provider == "Wikipedia" }
        assertFalse(wikiItem.snippet.contains("<span"))
        assertTrue(wikiItem.snippet.contains("&"))

        // En cas de panne réseau totale, retourne 0 source et un message clair (jamais de liens inventés)
        val offlineService = FreeWebSearchService { throw UnknownHostException("offline") }
        val offlineOutcome = offlineService.search("test", SupportedLanguage.FR)
        assertTrue(offlineOutcome.sources.isEmpty())
        assertTrue(offlineOutcome.snippets.isEmpty())
        assertNotNull(offlineOutcome.errorNote)
    }

    @Test
    fun imageGenerationIsMarkedUnavailableOnFreeTierAndProducesNoFakeImage() = runBlocking {
        assertFalse(IMAGE_GENERATION_FREE_TIER_AVAILABLE)

        val realService = RadjaAiService()
        var thrown: Throwable? = null
        try {
            realService.generateImage("Un coucher de soleil violet", null)
        } catch (t: Throwable) {
            thrown = t
        }
        assertTrue(thrown is ImageGenerationUnavailableException)

        val gateway = object : RadjaAiGateway {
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
            ): Flow<AiStreamUpdate> = flow {}

            override suspend fun generateImage(prompt: String, referenceBitmap: Bitmap?): Bitmap {
                throw ImageGenerationUnavailableException()
            }

            override suspend fun extractTitleAndMemories(
                userMessage: String,
                assistantReply: String,
                needsTitle: Boolean,
                memoryEnabled: Boolean,
                existingMemories: List<MemoryItem>
            ): ConversationEnrichment = ConversationEnrichment(null, emptyList())
        }

        val vm = RadjaViewModel(MinimalRepo(), gateway, ControllableVoiceController(), "u1")
        vm.toggleImageGenMode()
        assertTrue(vm.extras.value.imageGenMode)

        vm.sendMessage("Dessine une galaxie violette")
        // Laisser la coroutine ViewModel se terminer
        kotlinx.coroutines.delay(150)

        val extras = vm.extras.value
        assertFalse(extras.isGenerating)
        assertFalse(extras.isGeneratingImage)
        assertFalse(extras.imageGenMode)
        assertTrue(extras.generatedBitmapsByMessageId.isEmpty())
        assertTrue(extras.errorMessage.orEmpty().contains("forfait gratuit", ignoreCase = true))
        val msgs = (vm.messagesState.value as UiState.Success).data
        assertTrue(msgs.none { it.role == "assistant" || it.hasGeneratedImage })
    }

    @Test
    fun attachmentHelperValidatesPdfSizeSignatureBinaryTextAndImageScaling() {
        // 1. PDF valide (%PDF-...)
        val validPdf = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n".toByteArray(Charsets.US_ASCII)
        val validRes = AttachmentHelper.validateAndReadPdfBytes(
            ByteArrayInputStream(validPdf),
            reportedSize = validPdf.size.toLong()
        )
        assertTrue(validRes.isSuccess)
        assertEquals(validPdf.size, validRes.getOrThrow().size)

        // 2. PDF corrompu / mauvais format
        val corruptPdf = "NOT_A_PDF_HEADER".toByteArray(Charsets.US_ASCII)
        val corruptRes = AttachmentHelper.validateAndReadPdfBytes(
            ByteArrayInputStream(corruptPdf),
            reportedSize = corruptPdf.size.toLong()
        )
        assertTrue(corruptRes.isFailure)
        assertTrue(corruptRes.exceptionOrNull()?.message.orEmpty().contains("invalide", ignoreCase = true))

        // 3. PDF trop volumineux détecté AVANT chargement complet (reportedSize > 10 Mo)
        val oversizedReported = AttachmentHelper.validateAndReadPdfBytes(
            ByteArrayInputStream(validPdf),
            reportedSize = (AttachmentHelper.MAX_PDF_BYTES + 1).toLong()
        )
        assertTrue(oversizedReported.isFailure)
        assertTrue(oversizedReported.exceptionOrNull()?.message.orEmpty().contains("10 Mo"))

        // 4. Document texte binaire (octets nuls) rejeté proprement
        val binaryBytes = byteArrayOf(0x50, 0x4B, 0x00, 0x03, 0x04)
        val binaryRes = AttachmentHelper.readSafeTextDocument(
            ByteArrayInputStream(binaryBytes),
            reportedSize = binaryBytes.size.toLong()
        )
        assertTrue(binaryRes.isFailure)
        assertTrue(binaryRes.exceptionOrNull()?.message.orEmpty().contains("binaire", ignoreCase = true))

        // 5. Document texte UTF-8 valide
        val docText = "Résumé du cours de Kotlin et coroutines."
        val textRes = AttachmentHelper.readSafeTextDocument(
            ByteArrayInputStream(docText.toByteArray(Charsets.UTF_8)),
            reportedSize = null
        )
        assertTrue(textRes.isSuccess)
        assertEquals(docText, textRes.getOrNull())

        // 6. Mise à l'échelle image <= 1280px en gardant le ratio
        val largeBitmap = Bitmap.createBitmap(2560, 1920, Bitmap.Config.ARGB_8888)
        val scaled = AttachmentHelper.scaleBitmapIfNeeded(largeBitmap, AttachmentHelper.MAX_IMAGE_DIMENSION)
        assertEquals(1280, scaled.width)
        assertEquals(960, scaled.height)
    }

    @Test
    fun liveVoiceRecoversCleanlyFromSpeechAndNetworkErrorsInsteadOfGettingStuck() = runBlocking {
        val voice = ControllableVoiceController()
        val failingAi = object : RadjaAiGateway {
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
                throw UnknownHostException("Pas de réseau")
            }

            override suspend fun generateImage(prompt: String, referenceBitmap: Bitmap?): Bitmap {
                throw ImageGenerationUnavailableException()
            }

            override suspend fun extractTitleAndMemories(
                userMessage: String,
                assistantReply: String,
                needsTitle: Boolean,
                memoryEnabled: Boolean,
                existingMemories: List<MemoryItem>
            ): ConversationEnrichment = ConversationEnrichment(null, emptyList())
        }

        val vm = RadjaViewModel(MinimalRepo(), failingAi, voice, "u1")
        vm.startLiveVoiceSession()
        assertEquals(LiveVoicePhase.LISTENING, vm.extras.value.liveVoicePhase)
        assertEquals(SupportedLanguage.FR, vm.extras.value.liveVoiceLanguage)
        assertEquals(SupportedLanguage.FR, voice.lastLanguage)

        // Simule erreur reconnaissance vocale (ex. silence / pas de mot) -> doit sortir de LISTENING -> IDLE
        voice.simulateSpeechError("Aucune parole détectée.")
        assertEquals(LiveVoicePhase.IDLE, vm.extras.value.liveVoicePhase)

        // L'utilisateur appuie à nouveau sur l'orbe micro -> repasse en LISTENING
        vm.retryLiveListen()
        assertEquals(LiveVoicePhase.LISTENING, vm.extras.value.liveVoicePhase)
        assertEquals(2, voice.startCount)

        // Simule parole reconnue puis échec réseau Gemini -> doit sortir de THINKING -> IDLE
        voice.simulateSpeechResult("Bonjour Radja")
        kotlinx.coroutines.delay(150)
        assertEquals(LiveVoicePhase.IDLE, vm.extras.value.liveVoicePhase)
        assertTrue(vm.extras.value.errorMessage.orEmpty().contains("connexion Internet", ignoreCase = true))
    }
}
