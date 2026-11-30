package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.core.diagnoseAppCheckToken
import com.example.data.model.AttachmentKind
import com.example.data.model.ChatMessage
import com.example.data.model.MemoryCategory
import com.example.data.model.MemoryItem
import com.example.data.model.PendingAttachment
import com.example.data.model.SupportedLanguage
import com.example.data.model.WebSource
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

private const val TAG = "RadjaAiService"
// Modèle principal gratuit (sans facturation Blaze) optimisé pour les conversations rapides, photos et PDF
private const val MODEL_CHAT = "gemini-3.5-flash-lite"
const val IMAGE_GENERATION_FREE_TIER_AVAILABLE = false
private const val AI_TIMEOUT_MS = 30_000L
private const val AI_MULTIMODAL_TIMEOUT_MS = 45_000L
private const val MAX_TOTAL_ATTACHMENT_BYTES = 12 * 1024 * 1024 // 12 Mo max cumulé par requête
private const val MAX_RETRIES = 2 // 1 tentative initiale + maximum 2 nouvelles tentatives (aucune boucle infinie)
private const val MIN_RPM_INTERVAL_MS = 4_000L // Espacement RPM prudent pour le forfait gratuit (<= 15 RPM)
private const val MAX_HISTORY_EXCHANGES = 6 // Limite stricte aux 6 derniers échanges (user + model)
private const val MAX_OUTPUT_TOKENS_CHAT = 1024

class RadjaTimeoutException(
    message: String,
    cause: Throwable
) : Exception(message, cause)

class EmptyAiResponseException(
    message: String = "Radja AI a renvoyé une réponse vide."
) : IllegalStateException(message)

class RadjaAuthOrAppCheckException(
    message: String,
    cause: Throwable
) : Exception(message, cause)

class ImageGenerationUnavailableException(
    message: String = "La génération d'images est temporairement indisponible sur le forfait gratuit (les modèles d'image Gemini nécessitent la facturation Blaze). Le chat, la recherche Web gratuite, la voix, les photos et les PDF restent disponibles."
) : IllegalStateException(message)

data class AiStreamUpdate(
    val accumulatedText: String,
    val sources: List<WebSource> = emptyList(),
    val waitStatus: String? = null,
    val isDone: Boolean = false
)

data class ExtractedMemoryCandidate(
    val content: String,
    val category: String
)

data class ConversationEnrichment(
    val suggestedTitle: String?,
    val extractedMemories: List<ExtractedMemoryCandidate>
)

interface RadjaAiGateway {
    fun shouldAutoTriggerWebSearch(prompt: String): Boolean
    fun streamChatResponse(
        userPrompt: String,
        history: List<ChatMessage>,
        attachments: List<PendingAttachment>,
        activeMemories: List<MemoryItem>,
        memoryEnabled: Boolean,
        preferredLanguage: SupportedLanguage,
        userName: String,
        useWebSearch: Boolean
    ): Flow<AiStreamUpdate>

    suspend fun generateImage(
        prompt: String,
        referenceBitmap: Bitmap? = null
    ): Bitmap

    suspend fun extractTitleAndMemories(
        userMessage: String,
        assistantReply: String,
        needsTitle: Boolean,
        memoryEnabled: Boolean,
        existingMemories: List<MemoryItem>
    ): ConversationEnrichment
}

fun extractRetryDelayMs(throwable: Throwable): Long? {
    val combined = generateSequence(throwable) { it.cause }
        .take(6)
        .joinToString(" ") { it.message.orEmpty() }
    if (combined.isBlank()) return null

    val secPatterns = listOf(
        Regex("retryDelay[\"']?\\s*[:=]\\s*[\"']?(\\d+(?:\\.\\d+)?)s", RegexOption.IGNORE_CASE),
        Regex("retry\\s+(?:in|after)\\s+(\\d+(?:\\.\\d+)?)\\s*(?:s|sec|seconds|secondes)", RegexOption.IGNORE_CASE)
    )
    for (pattern in secPatterns) {
        val match = pattern.find(combined) ?: continue
        val seconds = match.groupValues[1].toDoubleOrNull() ?: continue
        return (seconds * 1000.0).toLong().coerceIn(1_000L, 60_000L)
    }

    val msMatch = Regex("retryDelay[\"']?\\s*[:=]\\s*[\"']?(\\d+)ms", RegexOption.IGNORE_CASE).find(combined)
    if (msMatch != null) {
        val ms = msMatch.groupValues[1].toLongOrNull()
        if (ms != null) return ms.coerceIn(1_000L, 60_000L)
    }
    return null
}

fun isRateLimitError(throwable: Throwable): Boolean {
    val combined = generateSequence(throwable) { it.cause }
        .take(6)
        .joinToString(" | ") { "${it::class.java.simpleName}: ${it.message.orEmpty()}" }
        .lowercase()
    return combined.contains("429") ||
        combined.contains("quota") ||
        combined.contains("rate limit") ||
        combined.contains("resource_exhausted") ||
        combined.contains("too many requests") ||
        combined.contains("retrydelay")
}

private fun isFatalNonRetryableError(throwable: Throwable): Boolean {
    if (throwable is ImageGenerationUnavailableException || throwable is IllegalArgumentException) {
        return true
    }
    val combined = generateSequence(throwable) { it.cause }
        .take(6)
        .joinToString(" | ") { "${it::class.java.simpleName}: ${it.message.orEmpty()}" }
        .lowercase()
    return combined.contains("api key") ||
        combined.contains("api_key") ||
        combined.contains("app check") ||
        combined.contains("appcheck") ||
        combined.contains("attestation") ||
        combined.contains("unauthenticated") ||
        combined.contains("permission_denied") ||
        combined.contains("billing") ||
        combined.contains("401") ||
        combined.contains("403") ||
        combined.contains("404") ||
        combined.contains("413") ||
        combined.contains("payload too large") ||
        combined.contains("request entity too large") ||
        combined.contains("not_found") ||
        combined.contains("not found") ||
        combined.contains("is not supported")
}

fun mapGeminiErrorToUserMessage(throwable: Throwable): String {
    val chain = generateSequence(throwable) { it.cause }.take(6).toList()
    val combinedMsg = chain.joinToString(" | ") {
        "${it::class.java.simpleName}: ${it.message.orEmpty()}"
    }.lowercase()

    chain.firstOrNull { it is ImageGenerationUnavailableException }?.let { ex ->
        return ex.message ?: "La génération d'images est temporairement indisponible sur le forfait gratuit."
    }

    return when {
        chain.any { it is EmptyAiResponseException } ||
            combinedMsg.contains("réponse vide") ||
            combinedMsg.contains("aucune réponse") ||
            combinedMsg.contains("contentblocked") ||
            combinedMsg.contains("responsestopped") ||
            combinedMsg.contains("safety") ->
            "Radja AI a reçu une réponse vide du modèle. Essayez de reformuler votre question."

        combinedMsg.contains("413") ||
            combinedMsg.contains("payload too large") ||
            combinedMsg.contains("request entity too large") ||
            combinedMsg.contains("file size exceeds") ||
            combinedMsg.contains("dépasse") ||
            combinedMsg.contains("trop volumineux") ->
            "Le fichier ou l'image est trop volumineux pour être traité (limite recommandée : 10 Mo par PDF, 12 Mo au total)."

        combinedMsg.contains("api key") ||
            combinedMsg.contains("api_key") ||
            combinedMsg.contains("app check") ||
            combinedMsg.contains("appcheck") ||
            combinedMsg.contains("attestation") ||
            combinedMsg.contains("unauthenticated") ||
            combinedMsg.contains("permission_denied") ||
            combinedMsg.contains("401") ||
            combinedMsg.contains("403") -> {
            val detail = chain
                .mapNotNull { it.message?.trim()?.takeIf { m -> m.isNotEmpty() } }
                .distinct()
                .joinToString(" | ")
                .take(260)
            if (detail.isNotEmpty()) {
                "Clé API invalide ou accès Firebase refusé (App Check). Vérifiez la configuration côté serveur. [$detail]"
            } else {
                "Clé API invalide ou accès Firebase refusé (App Check). Vérifiez la configuration côté serveur."
            }
        }

        isRateLimitError(throwable) -> {
            val retrySec = extractRetryDelayMs(throwable)?.let { (it + 999L) / 1000L }
            if (retrySec != null) {
                "Quota temporairement dépassé. Veuillez patienter environ ${retrySec}s avant de réessayer."
            } else {
                "Quota temporairement dépassé sur le forfait gratuit. Veuillez patienter quelques instants avant de réessayer."
            }
        }

        combinedMsg.contains("404") ||
            combinedMsg.contains("not_found") ||
            combinedMsg.contains("not found") ||
            combinedMsg.contains("is not supported") ||
            combinedMsg.contains("unavailable model") ->
            "Modèle indisponible ($MODEL_CHAT). Vérifiez la disponibilité du modèle sur votre projet Firebase."

        combinedMsg.contains("500") ||
            combinedMsg.contains("502") ||
            combinedMsg.contains("503") ||
            combinedMsg.contains("service unavailable") ||
            combinedMsg.contains("overloaded") ||
            combinedMsg.contains("serverexception") ||
            combinedMsg.contains("internal error") ->
            "Erreur temporaire du serveur Gemini. Veuillez patienter un instant avant de réessayer."

        chain.any {
            it is RadjaTimeoutException ||
                it is TimeoutCancellationException ||
                it is UnknownHostException ||
                it is ConnectException ||
                it is SocketTimeoutException ||
                it is SSLException ||
                it is IOException
        } ||
            combinedMsg.contains("délai dépassé") ||
            combinedMsg.contains("timeout") ||
            combinedMsg.contains("unable to resolve host") ||
            combinedMsg.contains("failed to connect") ||
            combinedMsg.contains("network") ->
            "Connexion Internet indisponible ou délai dépassé. Vérifiez votre réseau et réessayez."

        else ->
            throwable.localizedMessage?.takeIf { it.isNotBlank() }
                ?: "Erreur lors de la réponse de Radja AI (${throwable::class.java.simpleName})."
    }
}

class RadjaAiService(
    private val webSearchService: FreeWebSearchGateway = FreeWebSearchService()
) : RadjaAiGateway {

    // Connexion exclusivement via le backend sécurisé Firebase AI Logic + App Check (aucune clé API côté frontend)
    private val aiBackend by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI())
    }

    // Une seule requête Gemini à la fois + respect de l'intervalle RPM du forfait gratuit
    private val requestMutex = Mutex()
    private var lastRequestCompletedAtMs: Long = 0L

    private fun buildChatModel(systemPrompt: String): GenerativeModel {
        val systemContent = content { text(systemPrompt) }
        val config = generationConfig {
            maxOutputTokens = MAX_OUTPUT_TOKENS_CHAT
            temperature = 0.7f
        }
        // Aucun Tool.googleSearch() activé (facturation/restriction sur forfait gratuit)
        return aiBackend.generativeModel(
            modelName = MODEL_CHAT,
            generationConfig = config,
            systemInstruction = systemContent
        )
    }

    // Ne jamais activer de recherche Internet automatiquement sur les conversations simples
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
        val totalPayloadBytes = attachments.sumOf { att ->
            when (att.kind) {
                AttachmentKind.PDF -> att.rawBytes?.size ?: 0
                AttachmentKind.TEXT_DOCUMENT -> att.extractedText?.length ?: 0
                AttachmentKind.IMAGE -> att.bitmap?.allocationByteCount?.div(4) ?: 0
            }
        }
        if (totalPayloadBytes > MAX_TOTAL_ATTACHMENT_BYTES) {
            throw IllegalArgumentException(
                "Le total des pièces jointes est trop volumineux (limite maximale : 12 Mo)."
            )
        }

        // Recherche Web gratuite séparée de Gemini (Wikipedia / DuckDuckGo sans facturation)
        var verifiedSources: List<WebSource> = emptyList()
        var effectivePrompt = userPrompt
        if (useWebSearch && userPrompt.isNotBlank()) {
            emit(
                AiStreamUpdate(
                    accumulatedText = "",
                    waitStatus = "Recherche gratuite sur le Web (Wikipedia / DuckDuckGo)..."
                )
            )
            val searchOutcome = runCatching {
                webSearchService.search(userPrompt, preferredLanguage)
            }.getOrElse { err ->
                Log.w(TAG, "Recherche Web gratuite échouée (poursuite via Gemini seul) : ${err.message}")
                FreeWebSearchOutcome(
                    snippets = emptyList(),
                    sources = emptyList(),
                    errorNote = "Recherche Web gratuite temporairement inaccessible."
                )
            }

            if (searchOutcome.snippets.isNotEmpty()) {
                verifiedSources = searchOutcome.sources
                effectivePrompt = buildPromptWithVerifiedSources(userPrompt, searchOutcome.snippets)
                emit(
                    AiStreamUpdate(
                        accumulatedText = "",
                        sources = verifiedSources,
                        waitStatus = null
                    )
                )
            } else {
                Log.d(TAG, "Aucun résultat Web gratuit exploitable (${searchOutcome.errorNote ?: "0 résultat"})")
                effectivePrompt = buildPromptWithoutWebResults(userPrompt, searchOutcome.errorNote)
            }
        }

        val systemInstruction = buildSystemPrompt(
            userName = userName,
            preferredLanguage = preferredLanguage,
            activeMemories = selectRelevantMemories(userPrompt, activeMemories),
            memoryEnabled = memoryEnabled,
            useWebSearch = useWebSearch
        )
        val model = buildChatModel(systemInstruction)
        val chatHistory = buildHistoryContents(history)
        val userContent = buildUserContent(effectivePrompt, attachments)
        val attemptTimeoutMs = if (attachments.isNotEmpty()) AI_MULTIMODAL_TIMEOUT_MS else AI_TIMEOUT_MS

        Log.d(
            TAG,
            "Requête Gemini via Firebase AI Logic (modèle=$MODEL_CHAT [gratuit], freeSearch=$useWebSearch, verifiedSources=${verifiedSources.size}, attachments=${attachments.size}, historyTurns=${chatHistory.size})"
        )

        var finalText = ""
        var succeeded = false
        var lastError: Throwable? = null
        val maxAttempts = 1 + MAX_RETRIES

        requestMutex.withLock {
            // Respect de l'intervalle RPM entre requêtes successives
            val now = System.currentTimeMillis()
            val elapsed = now - lastRequestCompletedAtMs
            if (lastRequestCompletedAtMs > 0L && elapsed in 0 until MIN_RPM_INTERVAL_MS) {
                val waitMs = MIN_RPM_INTERVAL_MS - elapsed
                val waitSec = ((waitMs + 999L) / 1000L).coerceAtLeast(1L)
                Log.d(TAG, "Espacement RPM actif : attente ${waitMs}ms avant appel Gemini.")
                emit(
                    AiStreamUpdate(
                        accumulatedText = "",
                        sources = verifiedSources,
                        waitStatus = "Respect de la limite gratuite : envoi dans ${waitSec}s..."
                    )
                )
                delay(waitMs)
            }

            for (attempt in 1..maxAttempts) {
                if (attempt > 1) {
                    val prevError = lastError
                    val retryNumber = attempt - 1
                    val progressiveMs = 2_000L * retryNumber
                    val googleDelayMs = prevError?.let { extractRetryDelayMs(it) }
                    val waitMs = maxOf(googleDelayMs ?: 0L, progressiveMs).coerceAtMost(60_000L)
                    val waitSec = ((waitMs + 999L) / 1000L).coerceAtLeast(1L)
                    val waitLabel = if (prevError != null && isRateLimitError(prevError)) {
                        "Quota temporairement dépassé — nouvelle tentative ($retryNumber/$MAX_RETRIES) dans ${waitSec}s..."
                    } else {
                        "Nouvelle tentative ($retryNumber/$MAX_RETRIES) dans ${waitSec}s..."
                    }
                    Log.w(TAG, "Attente avant tentative $attempt/$maxAttempts : ${waitMs}ms (googleRetryDelay=${googleDelayMs}ms)")
                    emit(
                        AiStreamUpdate(
                            accumulatedText = "",
                            sources = verifiedSources,
                            waitStatus = waitLabel
                        )
                    )
                    delay(waitMs)
                }

                // Tentative 1 en streaming SSE ; nouvelles tentatives en mode unaire fiable
                val useStreaming = attempt == 1
                val modeLabel = if (useStreaming) "stream" else "unary"
                val attemptAccumulated = StringBuilder()

                try {
                    Log.d(TAG, "Appel Gemini #$attempt/$maxAttempts ($modeLabel, modèle=$MODEL_CHAT, timeout=${attemptTimeoutMs / 1000}s)...")
                    withTimeout(attemptTimeoutMs) {
                        if (useStreaming) {
                            val streamFlow = if (chatHistory.isEmpty()) {
                                model.generateContentStream(userContent)
                            } else {
                                model.startChat(history = chatHistory).sendMessageStream(userContent)
                            }
                            streamFlow.collect { chunk ->
                                val chunkText = chunk.text.orEmpty()
                                if (chunkText.isNotEmpty()) {
                                    attemptAccumulated.append(chunkText)
                                }
                                if (attemptAccumulated.isNotEmpty()) {
                                    emit(
                                        AiStreamUpdate(
                                            accumulatedText = attemptAccumulated.toString(),
                                            sources = verifiedSources,
                                            waitStatus = null,
                                            isDone = false
                                        )
                                    )
                                }
                            }
                        } else {
                            val response = if (chatHistory.isEmpty()) {
                                model.generateContent(userContent)
                            } else {
                                model.startChat(history = chatHistory).sendMessage(userContent)
                            }
                            val responseText = response.text.orEmpty()
                            if (responseText.isNotEmpty()) {
                                attemptAccumulated.append(responseText)
                            }
                            if (attemptAccumulated.isNotEmpty()) {
                                emit(
                                    AiStreamUpdate(
                                        accumulatedText = attemptAccumulated.toString(),
                                        sources = verifiedSources,
                                        waitStatus = null,
                                        isDone = false
                                    )
                                )
                            }
                        }
                    }

                    lastRequestCompletedAtMs = System.currentTimeMillis()

                    if (attemptAccumulated.isBlank()) {
                        throw EmptyAiResponseException("Le modèle Gemini a renvoyé une réponse vide ($modeLabel).")
                    }

                    finalText = attemptAccumulated.toString()
                    succeeded = true
                    Log.d(TAG, "Succès Gemini à la tentative $attempt/$maxAttempts ($modeLabel, ${finalText.length} caractères).")
                    break
                } catch (e: TimeoutCancellationException) {
                    currentCoroutineContext().ensureActive()
                    lastRequestCompletedAtMs = System.currentTimeMillis()
                    lastError = e
                    Log.e(
                        TAG,
                        "ERREUR GEMINI [Tentative $attempt/$maxAttempts - $modeLabel] Délai dépassé (${attemptTimeoutMs / 1000}s) : ${formatErrorChain(e)}",
                        e
                    )
                    e.printStackTrace()
                    Log.e(TAG, "Diagnostic App Check (tentative $attempt) : ${diagnoseAppCheckToken()}")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastRequestCompletedAtMs = System.currentTimeMillis()
                    val appCheckDiag = diagnoseAppCheckToken()
                    Log.e(
                        TAG,
                        "ERREUR GEMINI [Tentative $attempt/$maxAttempts - $modeLabel] : ${formatErrorChain(e)}",
                        e
                    )
                    e.printStackTrace()
                    Log.e(TAG, "Diagnostic App Check (tentative $attempt) : $appCheckDiag")
                    lastError = if (isFatalNonRetryableError(e)) {
                        RadjaAuthOrAppCheckException(appCheckDiag, e)
                    } else {
                        e
                    }
                    if (isFatalNonRetryableError(e)) {
                        Log.w(TAG, "Erreur non réessayable détectée ; arrêt immédiat sans consommer de quota supplémentaire.")
                        break
                    }
                }
            }
        }

        if (!succeeded) {
            val err = lastError
            val unwrapped = (err as? RadjaAuthOrAppCheckException)?.cause ?: err
            val details = unwrapped?.let { formatErrorChain(it) } ?: "Erreur inconnue"
            if (unwrapped is TimeoutCancellationException) {
                throw RadjaTimeoutException(
                    "Délai dépassé (${attemptTimeoutMs / 1000}s) ($details)",
                    unwrapped
                )
            }
            throw err ?: IllegalStateException("Radja AI n'a reçu aucune réponse du modèle.")
        }

        emit(
            AiStreamUpdate(
                accumulatedText = finalText,
                sources = verifiedSources,
                waitStatus = null,
                isDone = true
            )
        )
    }

    override suspend fun generateImage(
        prompt: String,
        referenceBitmap: Bitmap?
    ): Bitmap {
        // Aucun modèle d'image Gemini n'est accessible sans facturation Firebase Blaze :
        // ne jamais lancer d'appel payant ni renvoyer d'image simulée.
        throw ImageGenerationUnavailableException()
    }

    // Conservé pour compatibilité interface ; n'est plus appelé automatiquement après chaque message
    override suspend fun extractTitleAndMemories(
        userMessage: String,
        assistantReply: String,
        needsTitle: Boolean,
        memoryEnabled: Boolean,
        existingMemories: List<MemoryItem>
    ): ConversationEnrichment = ConversationEnrichment(null, emptyList())

    private fun selectRelevantMemories(
        prompt: String,
        activeMemories: List<MemoryItem>
    ): List<MemoryItem> {
        val enabled = activeMemories.filter { it.active }
        if (enabled.size <= 5) return enabled
        val words = prompt.lowercase().split(Regex("\\W+")).filter { it.length >= 3 }.toSet()
        val identityOrPrefs = enabled.filter {
            it.category == MemoryCategory.IDENTITY.key ||
                it.category == MemoryCategory.PREFERENCE.key ||
                it.category == MemoryCategory.LANGUAGE.key
        }
        val contextual = enabled.filterNot { it in identityOrPrefs }
            .sortedByDescending { mem ->
                words.count { word -> mem.content.lowercase().contains(word) }
            }
            .take(3)
        return (identityOrPrefs.take(3) + contextual).distinctBy { it.id }.take(5)
    }

    internal fun buildSystemPrompt(
        userName: String,
        preferredLanguage: SupportedLanguage,
        activeMemories: List<MemoryItem>,
        memoryEnabled: Boolean,
        useWebSearch: Boolean
    ): String {
        return buildString {
            append("Tu es Radja AI, assistant IA clair, concis et polyvalent. ")
            append("Réponds dans la langue de l'utilisateur (sinon ${preferredLanguage.label}). ")
            append("Aide à expliquer, rédiger, corriger, traduire, coder (```langage) et analyser images/PDF sans inventer si illisible.")
            if (useWebSearch) {
                append(" Appuie-toi uniquement sur les extraits Web vérifiés fournis dans le message sans jamais inventer de sources ni d'URL.")
            }
            if (userName.isNotBlank()) {
                append(" Utilisateur : ${userName.take(40)}.")
            }
            if (memoryEnabled && activeMemories.isNotEmpty()) {
                append("\nContexte utilisateur :")
                activeMemories.take(5).forEach { mem ->
                    append("\n- ${mem.content.take(140)}")
                }
            }
        }
    }

    internal fun buildHistoryContents(history: List<ChatMessage>): List<Content> {
        // Limiter strictement aux 6 derniers échanges (max 12 messages fusionnés) pour économiser les tokens
        val recent = history.takeLast(MAX_HISTORY_EXCHANGES * 2)
        val mergedTurns = mutableListOf<Pair<String, StringBuilder>>()
        for (msg in recent) {
            if (msg.text.isBlank()) continue
            val role = if (msg.role == "assistant") "model" else "user"
            if (mergedTurns.isEmpty() && role == "model") continue
            val cleanText = msg.text.take(1500)
            if (mergedTurns.isNotEmpty() && mergedTurns.last().first == role) {
                mergedTurns.last().second.append("\n\n").append(cleanText)
            } else {
                mergedTurns.add(role to StringBuilder(cleanText))
            }
        }
        // L'historique startChat doit se terminer par un tour model pour alterner avec le nouveau message user
        if (mergedTurns.isNotEmpty() && mergedTurns.last().first == "user") {
            mergedTurns.removeAt(mergedTurns.lastIndex)
        }
        val cappedTurns = if (mergedTurns.size > MAX_HISTORY_EXCHANGES * 2) {
            mergedTurns.takeLast(MAX_HISTORY_EXCHANGES * 2).let { list ->
                if (list.isNotEmpty() && list.first().first == "model") list.drop(1) else list
            }
        } else {
            mergedTurns
        }
        return cappedTurns.map { (role, textBuilder) ->
            content(role) {
                text(textBuilder.toString())
            }
        }
    }

    private fun buildUserContent(
        userPrompt: String,
        attachments: List<PendingAttachment>
    ): Content {
        return content("user") {
            for (att in attachments) {
                when (att.kind) {
                    AttachmentKind.IMAGE -> {
                        att.bitmap?.let { image(it) }
                    }
                    AttachmentKind.PDF -> {
                        att.rawBytes?.let { bytes ->
                            inlineData(bytes, "application/pdf")
                        }
                    }
                    AttachmentKind.TEXT_DOCUMENT -> {
                        att.extractedText?.let { docText ->
                            text("Document '${att.name}':\n${docText.take(12000)}")
                        }
                    }
                }
            }
            val effectivePrompt = userPrompt.ifBlank {
                if (attachments.any { it.kind == AttachmentKind.PDF || it.kind == AttachmentKind.TEXT_DOCUMENT }) {
                    "Résume ce document de façon claire et structurée."
                } else {
                    "Analyse cette image et explique ce que tu observes."
                }
            }
            text(effectivePrompt)
        }
    }

    private fun buildPromptWithVerifiedSources(
        userPrompt: String,
        snippets: List<WebSearchSnippet>
    ): String = buildString {
        append(userPrompt)
        append("\n\n[Extraits Web vérifiés (Wikipedia / DuckDuckGo) — utilise uniquement ces faits et n'invente aucune URL :]")
        snippets.forEachIndexed { idx, item ->
            append("\n${idx + 1}. ${item.title} (${item.url}) : ${item.snippet}")
        }
    }

    private fun buildPromptWithoutWebResults(
        userPrompt: String,
        errorNote: String?
    ): String = buildString {
        append(userPrompt)
        append("\n\n[Note système : Aucune source Web récente n'a pu être récupérée")
        if (!errorNote.isNullOrBlank()) {
            append(" ($errorNote)")
        }
        append(". Réponds avec tes connaissances générales en précisant honnêtement si une information temps réel n'est pas disponible, et n'invente aucun lien URL.]")
    }

    private fun formatErrorChain(throwable: Throwable): String {
        return generateSequence(throwable) { it.cause }
            .take(5)
            .joinToString(" -> ") { t ->
                val msg = t.message?.takeIf { it.isNotBlank() } ?: "(sans message)"
                "${t::class.java.simpleName}: $msg"
            }
    }
}
