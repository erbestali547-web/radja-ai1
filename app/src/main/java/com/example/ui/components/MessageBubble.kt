package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.media.AttachmentHelper
import com.example.data.model.ChatMessage
import com.example.data.model.WebSource
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VioletPrimary
import com.example.ui.theme.VioletPrimaryBright
import com.example.voice.VoicePlaybackState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MessageBubble(
    message: ChatMessage,
    inMemoryBitmap: Bitmap?,
    isLastAssistantMessage: Boolean,
    isSpeakingThisMessage: Boolean,
    playbackState: VoicePlaybackState,
    onCopy: (String) -> Unit,
    onToggleSpeak: () -> Unit,
    onRegenerate: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isUser = message.role == "user"
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current

    val decodedBitmap = remember(message.id, message.generatedImageBase64, inMemoryBitmap) {
        inMemoryBitmap ?: AttachmentHelper.decodeBase64Bitmap(message.generatedImageBase64)
    }

    val sources = remember(message.sourceTitles, message.sourceUrls) {
        message.sourceUrls.mapIndexed { idx, url ->
            WebSource(
                title = message.sourceTitles.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: url,
                url = url
            )
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        if (!isUser) {
            Image(
                painter = painterResource(id = R.drawable.img_radja_logo),
                contentDescription = "Radja AI",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .size(30.dp)
                    .clip(CircleShape)
                    .border(1.dp, VioletPrimary.copy(alpha = 0.6f), CircleShape)
            )
            Spacer(modifier = Modifier.width(10.dp))
        }

        Column(
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(max = 620.dp)
        ) {
            // Attachment badges for user messages
            if (isUser && message.attachmentNames.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(bottom = 6.dp)
                ) {
                    message.attachmentNames.forEach { fileName ->
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AttachFile,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = fileName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (isUser) {
                Surface(
                    shape = RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp),
                    color = Color.Transparent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    VioletPrimary,
                                    Color(0xFF7E22CE)
                                )
                            )
                        )
                ) {
                    SelectionContainer {
                        Text(
                            text = message.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                        )
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.78f),
                    modifier = Modifier
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                            RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp)
                        )
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        if (message.usedWebSearch) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(bottom = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Public,
                                    contentDescription = null,
                                    tint = VioletPrimaryBright,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Recherche Internet vérifiée",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = VioletPrimaryBright
                                )
                            }
                        }

                        if (decodedBitmap != null) {
                            Image(
                                bitmap = decodedBitmap.asImageBitmap(),
                                contentDescription = "Image générée par Radja AI",
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 10.dp)
                                    .clip(RoundedCornerShape(14.dp))
                            )
                        }

                        FormattedAiMarkdown(
                            markdown = message.text,
                            onCopyCode = { code ->
                                clipboard.setText(AnnotatedString(code))
                                onCopy("Code copié")
                            }
                        )

                        if (sources.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            WebSourcesSection(
                                sources = sources,
                                onOpenUrl = { url ->
                                    runCatching { uriHandler.openUri(url) }
                                }
                            )
                        }
                    }
                }

                // Action toolbar: Copy, Speak/Pause/Resume, Regenerate
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    IconButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(message.text))
                            onCopy("Réponse copiée")
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("copy_message_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copier la réponse",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    val speakIcon = when {
                        isSpeakingThisMessage && playbackState == VoicePlaybackState.SPEAKING ->
                            Icons.Rounded.Pause
                        isSpeakingThisMessage && playbackState == VoicePlaybackState.PAUSED ->
                            Icons.Rounded.PlayArrow
                        else -> Icons.Rounded.VolumeUp
                    }
                    val speakDesc = when {
                        isSpeakingThisMessage && playbackState == VoicePlaybackState.SPEAKING ->
                            "Mettre la lecture en pause"
                        isSpeakingThisMessage && playbackState == VoicePlaybackState.PAUSED ->
                            "Reprendre la lecture"
                        else -> "Lire la réponse à haute voix"
                    }

                    IconButton(
                        onClick = onToggleSpeak,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("speak_message_button")
                    ) {
                        Icon(
                            imageVector = speakIcon,
                            contentDescription = speakDesc,
                            tint = if (isSpeakingThisMessage) VioletPrimaryBright else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    if (isLastAssistantMessage) {
                        IconButton(
                            onClick = onRegenerate,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("regenerate_message_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Régénérer la réponse",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StreamingAssistantBubble(
    text: String,
    isSearchingWeb: Boolean,
    isGeneratingImage: Boolean,
    sources: List<WebSource>,
    waitStatus: String? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_radja_logo),
            contentDescription = "Radja AI",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .padding(top = 4.dp)
                .size(30.dp)
                .clip(CircleShape)
                .border(1.dp, VioletPrimaryBright, CircleShape)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Surface(
            shape = RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.78f),
            modifier = Modifier
                .widthIn(max = 620.dp)
                .border(
                    1.dp,
                    VioletPrimary.copy(alpha = 0.45f),
                    RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp)
                )
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                val statusLabel = when {
                    !waitStatus.isNullOrBlank() && text.isBlank() -> waitStatus
                    isGeneratingImage -> "Création de l'image avec Radja AI..."
                    isSearchingWeb && text.isBlank() -> "Recherche sur Internet en cours..."
                    text.isBlank() -> "Radja AI réfléchit..."
                    else -> null
                }
                if (statusLabel != null) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = VioletPrimaryBright
                    )
                }
                if (text.isNotBlank()) {
                    FormattedAiMarkdown(markdown = "$text ▍", onCopyCode = {})
                }
                if (sources.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    WebSourcesSection(sources = sources, onOpenUrl = {})
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WebSourcesSection(
    sources: List<WebSource>,
    onOpenUrl: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
            .padding(10.dp)
    ) {
        Text(
            text = "Sources",
            style = MaterialTheme.typography.labelMedium,
            color = VioletPrimaryBright
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            sources.forEach { src ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onOpenUrl(src.url) }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = src.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 180.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "Ouvrir la source",
                            tint = VioletPrimaryBright,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FormattedAiMarkdown(
    markdown: String,
    onCopyCode: (String) -> Unit
) {
    val segments = remember(markdown) { parseCodeSegments(markdown) }
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            segments.forEach { segment ->
                if (segment.isCode) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0A0812))
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF171226))
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = segment.language.ifBlank { "code" },
                                style = MaterialTheme.typography.labelSmall,
                                color = VioletPrimaryBright
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onCopyCode(segment.content) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copier le code",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Copier",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp)
                        ) {
                            Text(
                                text = segment.content,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFE2E8F0)
                            )
                        }
                    }
                } else if (segment.content.isNotBlank()) {
                    Text(
                        text = buildInlineAnnotatedString(
                            segment.content,
                            MaterialTheme.colorScheme.onSurface,
                            VioletPrimaryBright
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

private data class MarkdownSegment(
    val content: String,
    val isCode: Boolean,
    val language: String = ""
)

private fun parseCodeSegments(raw: String): List<MarkdownSegment> {
    val result = mutableListOf<MarkdownSegment>()
    val regex = Regex("```([a-zA-Z0-9_+.-]*)\\n?([\\s\\S]*?)```")
    var cursor = 0
    for (match in regex.findAll(raw)) {
        if (match.range.first > cursor) {
            result.add(MarkdownSegment(raw.substring(cursor, match.range.first).trim(), isCode = false))
        }
        result.add(
            MarkdownSegment(
                content = match.groupValues[2].trimEnd(),
                isCode = true,
                language = match.groupValues[1]
            )
        )
        cursor = match.range.last + 1
    }
    if (cursor < raw.length) {
        result.add(MarkdownSegment(raw.substring(cursor).trim(), isCode = false))
    }
    if (result.isEmpty()) {
        result.add(MarkdownSegment(raw, isCode = false))
    }
    return result
}

private fun buildInlineAnnotatedString(
    text: String,
    baseColor: Color,
    accentColor: Color
): AnnotatedString {
    return buildAnnotatedString {
        val lines = text.lines()
        lines.forEachIndexed { lineIdx, rawLine ->
            val trimmed = rawLine.trimStart()
            val isHeading = trimmed.startsWith("### ") || trimmed.startsWith("## ") || trimmed.startsWith("# ")
            val cleanLine = when {
                trimmed.startsWith("### ") -> trimmed.removePrefix("### ")
                trimmed.startsWith("## ") -> trimmed.removePrefix("## ")
                trimmed.startsWith("# ") -> trimmed.removePrefix("# ")
                trimmed.startsWith("- ") -> "• " + trimmed.removePrefix("- ")
                trimmed.startsWith("* ") -> "• " + trimmed.removePrefix("* ")
                else -> rawLine
            }

            if (isHeading) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accentColor)) {
                    append(cleanLine.replace("**", ""))
                }
            } else {
                // Bold **...** and inline code `...`
                val tokenRegex = Regex("(\\*\\*[^*]+\\*\\*|`[^`]+`)")
                var pos = 0
                for (m in tokenRegex.findAll(cleanLine)) {
                    if (m.range.first > pos) {
                        append(cleanLine.substring(pos, m.range.first))
                    }
                    val token = m.value
                    if (token.startsWith("**") && token.endsWith("**")) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = baseColor)) {
                            append(token.substring(2, token.length - 2))
                        }
                    } else if (token.startsWith("`") && token.endsWith("`")) {
                        withStyle(
                            SpanStyle(
                                fontFamily = JetBrainsMonoFontFamily,
                                color = accentColor,
                                background = Color(0xFF211A36)
                            )
                        ) {
                            append(" ${token.substring(1, token.length - 1)} ")
                        }
                    }
                    pos = m.range.last + 1
                }
                if (pos < cleanLine.length) {
                    append(cleanLine.substring(pos))
                }
            }
            if (lineIdx < lines.lastIndex) append("\n")
        }
    }
}
