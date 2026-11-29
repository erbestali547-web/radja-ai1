package com.example.data.model

import android.graphics.Bitmap
import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class SupportedLanguage(
    val code: String,
    val label: String,
    val bcp47: String
) {
    FR("fr", "Français", "fr-FR"),
    EN("en", "English", "en-US"),
    ES("es", "Español", "es-ES"),
    PT("pt", "Português", "pt-BR"),
    LN("ln", "Lingala", "ln-CD"),
    SW("sw", "Kiswahili", "sw-KE");

    companion object {
        fun fromCode(code: String?): SupportedLanguage =
            entries.firstOrNull { it.code == code } ?: FR
    }
}

enum class MemoryCategory(val key: String, val labelFr: String) {
    IDENTITY("identity", "Identité"),
    PREFERENCE("preference", "Préférence"),
    PROJECT("project", "Projet"),
    GOAL("goal", "Objectif"),
    LANGUAGE("language", "Langue"),
    GENERAL("general", "Général");

    companion object {
        fun fromKey(key: String?): MemoryCategory =
            entries.firstOrNull { it.key == key } ?: GENERAL
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Utilisateur Radja",
    val photoUrl: String? = null,
    val email: String? = null,
    val preferredLanguage: String = "fr",
    val darkThemeEnabled: Boolean = true,
    val memoryEnabled: Boolean = true,
    val voiceAutoSpeak: Boolean = false,
    val voiceName: String = "",
    val webSearchDefault: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "Nouvelle conversation",
    val lastMessagePreview: String = "",
    val messageCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = "user",
    val text: String = "",
    val attachmentNames: List<String> = emptyList(),
    val hasImageAttachment: Boolean = false,
    val hasGeneratedImage: Boolean = false,
    val generatedImageBase64: String? = null,
    val usedWebSearch: Boolean = false,
    val sourceTitles: List<String> = emptyList(),
    val sourceUrls: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MemoryItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val content: String = "",
    val category: String = "general",
    val active: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class WebSource(
    val title: String,
    val url: String
)

enum class AttachmentKind {
    IMAGE,
    PDF,
    TEXT_DOCUMENT
}

data class PendingAttachment(
    val id: String,
    val name: String,
    val mimeType: String,
    val kind: AttachmentKind,
    val bitmap: Bitmap? = null,
    val rawBytes: ByteArray? = null,
    val extractedText: String? = null
)
