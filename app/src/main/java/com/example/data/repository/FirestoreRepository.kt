package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.core.OperationType
import com.example.core.handleFirestoreError
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.MemoryCategory
import com.example.data.model.MemoryItem
import com.example.data.model.SupportedLanguage
import com.example.data.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

interface ChatRepository {
    fun observeUserProfile(userId: String): Flow<UserProfile?>
    suspend fun ensureUserProfile(user: FirebaseUser): Result<Unit>
    suspend fun updateUserProfileInfo(userId: String, displayName: String, photoUrl: String?): Result<Unit>
    suspend fun updateUserSettings(
        userId: String,
        preferredLanguage: String,
        darkThemeEnabled: Boolean,
        memoryEnabled: Boolean,
        voiceAutoSpeak: Boolean,
        voiceName: String,
        webSearchDefault: Boolean
    ): Result<Unit>
    fun observeConversations(userId: String): Flow<List<Conversation>>
    suspend fun createConversation(userId: String, title: String): Result<String>
    suspend fun renameConversation(userId: String, conversationId: String, newTitle: String): Result<Unit>
    suspend fun updateConversationMeta(
        userId: String,
        conversationId: String,
        preview: String,
        messageCount: Long,
        newTitle: String? = null
    ): Result<Unit>
    suspend fun deleteConversation(userId: String, conversationId: String): Result<Unit>
    fun observeMessages(userId: String, conversationId: String): Flow<List<ChatMessage>>
    suspend fun addMessage(userId: String, conversationId: String, message: ChatMessage): Result<String>
    suspend fun updateMessage(
        userId: String,
        conversationId: String,
        messageId: String,
        text: String,
        hasGeneratedImage: Boolean = false,
        generatedImageBase64: String? = null,
        usedWebSearch: Boolean = false,
        sourceTitles: List<String> = emptyList(),
        sourceUrls: List<String> = emptyList()
    ): Result<Unit>
    suspend fun deleteMessage(userId: String, conversationId: String, messageId: String): Result<Unit>
    fun observeMemories(userId: String): Flow<List<MemoryItem>>
    suspend fun addMemory(userId: String, content: String, category: String): Result<Unit>
    suspend fun updateMemory(userId: String, memoryId: String, content: String, category: String, active: Boolean): Result<Unit>
    suspend fun deleteMemory(userId: String, memoryId: String): Result<Unit>
}

class FirestoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) : ChatRepository {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("L'utilisateur doit être connecté avec Google.")
    }

    // --- USER PROFILE & SETTINGS ---

    override fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            UserProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else null
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    val toLog = fsError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    override suspend fun ensureUserProfile(user: FirebaseUser): Result<Unit> {
        val uid = user.uid
        val path = "users/$uid"
        return try {
            val currentUid = requireUserId()
            check(currentUid == uid) { "Signed-in user mismatch" }
            val docRef = db.collection("users").document(uid)
            val existing = docRef.get().await()
            if (!existing.exists()) {
                val safeName = (user.displayName?.takeIf { it.isNotBlank() } ?: "Utilisateur Radja")
                    .take(60)
                val safePhoto = user.photoUrl?.toString()?.takeIf { it.isNotBlank() }?.take(200000)
                val safeEmail = user.email?.takeIf { it.isNotBlank() }?.take(120)
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "photoUrl" to safePhoto,
                    "email" to safeEmail,
                    "preferredLanguage" to SupportedLanguage.FR.code,
                    "darkThemeEnabled" to true,
                    "memoryEnabled" to true,
                    "voiceAutoSpeak" to false,
                    "voiceName" to "",
                    "webSearchDefault" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    override suspend fun updateUserProfileInfo(
        userId: String,
        displayName: String,
        photoUrl: String?
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user profile update" }
            val cleanName = displayName.trim().take(60)
            require(cleanName.isNotEmpty()) { "Le nom ne peut pas être vide." }
            val docRef = db.collection("users").document(uid)
            val updates = mutableMapOf<String, Any>(
                "displayName" to cleanName,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!photoUrl.isNullOrBlank()) {
                require(photoUrl.length <= 200000) { "La photo sélectionnée est trop volumineuse." }
                updates["photoUrl"] = photoUrl
            }
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    override suspend fun updateUserSettings(
        userId: String,
        preferredLanguage: String,
        darkThemeEnabled: Boolean,
        memoryEnabled: Boolean,
        voiceAutoSpeak: Boolean,
        voiceName: String,
        webSearchDefault: Boolean
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user settings update" }
            val validLang = SupportedLanguage.fromCode(preferredLanguage).code
            val cleanVoice = voiceName.take(120)
            db.collection("users").document(uid).update(
                mapOf(
                    "preferredLanguage" to validLang,
                    "darkThemeEnabled" to darkThemeEnabled,
                    "memoryEnabled" to memoryEnabled,
                    "voiceAutoSpeak" to voiceAutoSpeak,
                    "voiceName" to cleanVoice,
                    "webSearchDefault" to webSearchDefault,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- CONVERSATIONS ---

    override fun observeConversations(userId: String): Flow<List<Conversation>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "users/$userId/conversations"
        emitAll(
            db.collection("users").document(userId)
                .collection("conversations")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Conversation::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    val toLog = fsError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override suspend fun createConversation(userId: String, title: String): Result<String> {
        val path = "users/$userId/conversations"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val cleanTitle = title.trim().ifBlank { "Nouvelle discussion" }.take(120)
            val docRef = db.collection("users").document(uid)
                .collection("conversations").document()
            val payload = mapOf(
                "userId" to uid,
                "title" to cleanTitle,
                "lastMessagePreview" to "",
                "messageCount" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    override suspend fun renameConversation(
        userId: String,
        conversationId: String,
        newTitle: String
    ): Result<Unit> {
        val path = "users/$userId/conversations/$conversationId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            require(conversationId.isNotBlank())
            val cleanTitle = newTitle.trim().take(120)
            require(cleanTitle.isNotEmpty()) { "Le titre ne peut pas être vide." }
            db.collection("users").document(uid)
                .collection("conversations").document(conversationId)
                .update(
                    mapOf(
                        "title" to cleanTitle,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    override suspend fun updateConversationMeta(
        userId: String,
        conversationId: String,
        preview: String,
        messageCount: Long,
        newTitle: String?
    ): Result<Unit> {
        val path = "users/$userId/conversations/$conversationId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val updates = mutableMapOf<String, Any>(
                "lastMessagePreview" to preview.take(240),
                "messageCount" to messageCount.coerceAtLeast(0L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!newTitle.isNullOrBlank()) {
                updates["title"] = newTitle.trim().take(120)
            }
            db.collection("users").document(uid)
                .collection("conversations").document(conversationId)
                .update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    override suspend fun deleteConversation(userId: String, conversationId: String): Result<Unit> {
        val path = "users/$userId/conversations/$conversationId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val convRef = db.collection("users").document(uid)
                .collection("conversations").document(conversationId)
            val messages = convRef.collection("messages").get().await()
            if (!messages.isEmpty) {
                messages.documents.chunked(400).forEach { chunk ->
                    val batch = db.batch()
                    chunk.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
            }
            convRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- MESSAGES ---

    override fun observeMessages(userId: String, conversationId: String): Flow<List<ChatMessage>> = flow {
        require(userId.isNotBlank() && conversationId.isNotBlank())
        val path = "users/$userId/conversations/$conversationId/messages"
        emitAll(
            db.collection("users").document(userId)
                .collection("conversations").document(conversationId)
                .collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    val toLog = fsError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override suspend fun addMessage(
        userId: String,
        conversationId: String,
        message: ChatMessage
    ): Result<String> {
        val path = "users/$userId/conversations/$conversationId/messages"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val docRef = db.collection("users").document(uid)
                .collection("conversations").document(conversationId)
                .collection("messages").document()
            val safeRole = if (message.role == "assistant") "assistant" else "user"
            val safeImageBase64 = message.generatedImageBase64?.takeIf { it.length <= 350000 }
            val payload = mapOf(
                "userId" to uid,
                "role" to safeRole,
                "text" to message.text.take(32000),
                "attachmentNames" to message.attachmentNames.take(5),
                "hasImageAttachment" to message.hasImageAttachment,
                "hasGeneratedImage" to (message.hasGeneratedImage && safeImageBase64 != null),
                "generatedImageBase64" to safeImageBase64,
                "usedWebSearch" to message.usedWebSearch,
                "sourceTitles" to message.sourceTitles.take(10),
                "sourceUrls" to message.sourceUrls.take(10),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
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
    ): Result<Unit> {
        val path = "users/$userId/conversations/$conversationId/messages/$messageId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val safeImageBase64 = generatedImageBase64?.takeIf { it.length <= 350000 }
            val updates = mutableMapOf<String, Any>(
                "text" to text.take(32000),
                "hasGeneratedImage" to (hasGeneratedImage && safeImageBase64 != null),
                "usedWebSearch" to usedWebSearch,
                "sourceTitles" to sourceTitles.take(10),
                "sourceUrls" to sourceUrls.take(10),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (safeImageBase64 != null) {
                updates["generatedImageBase64"] = safeImageBase64
            }
            db.collection("users").document(uid)
                .collection("conversations").document(conversationId)
                .collection("messages").document(messageId)
                .update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    override suspend fun deleteMessage(
        userId: String,
        conversationId: String,
        messageId: String
    ): Result<Unit> {
        val path = "users/$userId/conversations/$conversationId/messages/$messageId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(uid)
                .collection("conversations").document(conversationId)
                .collection("messages").document(messageId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- SMART MEMORY ---

    override fun observeMemories(userId: String): Flow<List<MemoryItem>> = flow {
        require(userId.isNotBlank())
        val path = "users/$userId/memories"
        emitAll(
            db.collection("users").document(userId)
                .collection("memories")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        MemoryItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    val toLog = fsError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override suspend fun addMemory(
        userId: String,
        content: String,
        category: String
    ): Result<Unit> {
        val path = "users/$userId/memories"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val cleanContent = content.trim().take(500)
            require(cleanContent.isNotEmpty()) { "Le souvenir ne peut pas être vide." }
            val validCat = MemoryCategory.fromKey(category).key
            val docRef = db.collection("users").document(uid)
                .collection("memories").document()
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "content" to cleanContent,
                    "category" to validCat,
                    "active" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    override suspend fun updateMemory(
        userId: String,
        memoryId: String,
        content: String,
        category: String,
        active: Boolean
    ): Result<Unit> {
        val path = "users/$userId/memories/$memoryId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val cleanContent = content.trim().take(500)
            require(cleanContent.isNotEmpty()) { "Le souvenir ne peut pas être vide." }
            val validCat = MemoryCategory.fromKey(category).key
            db.collection("users").document(uid)
                .collection("memories").document(memoryId)
                .update(
                    mapOf(
                        "content" to cleanContent,
                        "category" to validCat,
                        "active" to active,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    override suspend fun deleteMemory(userId: String, memoryId: String): Result<Unit> {
        val path = "users/$userId/memories/$memoryId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(uid)
                .collection("memories").document(memoryId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
