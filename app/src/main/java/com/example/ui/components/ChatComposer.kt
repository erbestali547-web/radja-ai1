package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AttachmentKind
import com.example.data.model.PendingAttachment
import com.example.ui.theme.VioletPrimary
import com.example.ui.theme.VioletPrimaryBright

@Composable
fun ChatComposer(
    inputText: String,
    onInputTextChange: (String) -> Unit,
    pendingAttachments: List<PendingAttachment>,
    onRemoveAttachment: (String) -> Unit,
    webSearchEnabled: Boolean,
    imageGenMode: Boolean,
    isGenerating: Boolean,
    isListeningDictation: Boolean,
    onToggleWebSearch: () -> Unit,
    onToggleImageGenMode: () -> Unit,
    onCameraClick: () -> Unit,
    onGalleryClick: () -> Unit,
    onDocumentClick: () -> Unit,
    onMicDictationClick: () -> Unit,
    onOpenLiveVoice: () -> Unit,
    onSendClick: () -> Unit,
    onStopClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.widthIn(max = 820.dp)) {
                // Pending image/document previews with remove X
                AnimatedVisibility(visible = pendingAttachments.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 8.dp)
                    ) {
                        pendingAttachments.forEach { att ->
                            PendingAttachmentPreview(
                                attachment = att,
                                onRemove = { onRemoveAttachment(att.id) }
                            )
                        }
                    }
                }

                // Feature mode pills: Web Search, Image Gen, Live Voice
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 8.dp)
                ) {
                    ComposerModePill(
                        icon = Icons.Rounded.Public,
                        label = "Recherche Internet",
                        selected = webSearchEnabled,
                        tag = "toggle_web_search_button",
                        onClick = onToggleWebSearch
                    )
                    ComposerModePill(
                        icon = Icons.Rounded.AutoAwesome,
                        label = "Générer une image",
                        selected = imageGenMode,
                        tag = "toggle_image_gen_button",
                        onClick = onToggleImageGenMode
                    )
                    ComposerModePill(
                        icon = Icons.Rounded.GraphicEq,
                        label = "Mode vocal",
                        selected = false,
                        tag = "open_live_voice_button",
                        onClick = onOpenLiveVoice
                    )
                }

                // Main input card
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            width = 1.dp,
                            color = when {
                                isListeningDictation -> VioletPrimaryBright
                                imageGenMode || webSearchEnabled -> VioletPrimary.copy(alpha = 0.7f)
                                else -> MaterialTheme.colorScheme.outline
                            },
                            shape = RoundedCornerShape(24.dp)
                        )
                ) {
                    Column {
                        TextField(
                            value = inputText,
                            onValueChange = onInputTextChange,
                            placeholder = {
                                Text(
                                    text = when {
                                        isListeningDictation -> "Écoute vocale en cours..."
                                        imageGenMode -> "Décrivez l'image à créer avec Radja AI..."
                                        webSearchEnabled -> "Posez une question à rechercher sur Internet..."
                                        else -> "Posez une question à Radja AI..."
                                    },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            maxLines = 5,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (!isGenerating && (inputText.isNotBlank() || pendingAttachments.isNotEmpty())) {
                                        onSendClick()
                                    }
                                }
                            ),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("chat_input_field")
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 6.dp, end = 6.dp, bottom = 6.dp)
                        ) {
                            // Multimodal attachment & voice controls
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = onCameraClick,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("camera_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CameraAlt,
                                        contentDescription = "Prendre une photo",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = onGalleryClick,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("gallery_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Image,
                                        contentDescription = "Choisir une image dans la galerie",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = onDocumentClick,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("attach_document_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AttachFile,
                                        contentDescription = "Joindre un fichier PDF ou document",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = onMicDictationClick,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("mic_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Mic,
                                        contentDescription = "Dicter un message",
                                        tint = if (isListeningDictation) VioletPrimaryBright else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                val canSend = !isGenerating && (inputText.isNotBlank() || pendingAttachments.isNotEmpty())
                                val lastSendTapMs = androidx.compose.runtime.remember {
                                    androidx.compose.runtime.mutableLongStateOf(-1_000L)
                                }
                                val lastSubmittedInput = androidx.compose.runtime.remember {
                                    androidx.compose.runtime.mutableStateOf("")
                                }
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .padding(4.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                isGenerating -> MaterialTheme.colorScheme.errorContainer
                                                canSend -> VioletPrimary
                                                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                            }
                                        )
                                        .clickable(enabled = isGenerating || canSend) {
                                            if (isGenerating) {
                                                onStopClick()
                                            } else if (canSend) {
                                                val now = android.os.SystemClock.elapsedRealtime()
                                                val isDuplicateDoubleTap =
                                                    inputText == lastSubmittedInput.value &&
                                                        now - lastSendTapMs.longValue < 700L
                                                if (!isDuplicateDoubleTap) {
                                                    lastSendTapMs.longValue = now
                                                    lastSubmittedInput.value = inputText
                                                    onSendClick()
                                                }
                                            }
                                        }
                                        .testTag("send_message_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (isGenerating) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.Send,
                                        contentDescription = if (isGenerating) "Arrêter" else "Envoyer",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComposerModePill(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) VioletPrimary.copy(alpha = 0.24f) else MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .border(
                1.dp,
                if (selected) VioletPrimaryBright else MaterialTheme.colorScheme.outline,
                RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) VioletPrimaryBright else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) VioletPrimaryBright else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun PendingAttachmentPreview(
    attachment: PendingAttachment,
    onRemove: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
    ) {
        if (attachment.kind == AttachmentKind.IMAGE && attachment.bitmap != null) {
            Image(
                bitmap = attachment.bitmap.asImageBitmap(),
                contentDescription = attachment.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(14.dp))
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .height(52.dp)
                    .padding(start = 10.dp, end = 34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Description,
                    contentDescription = null,
                    tint = VioletPrimaryBright,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = attachment.name,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 140.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(3.dp)
                .size(22.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.72f))
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Supprimer la pièce jointe",
                tint = Color.White,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}
