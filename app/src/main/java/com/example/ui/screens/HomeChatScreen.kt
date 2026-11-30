package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.media.AttachmentHelper
import com.example.data.model.ChatMessage
import com.example.ui.components.ChatComposer
import com.example.ui.components.MessageBubble
import com.example.ui.components.StreamingAssistantBubble
import com.example.ui.theme.VioletPrimary
import com.example.ui.theme.VioletPrimaryBright
import com.example.ui.viewmodel.ChatUiExtras
import com.example.ui.viewmodel.UiState
import com.example.voice.VoiceUiStatus

private data class PromptSuggestion(
    val icon: ImageVector,
    val title: String,
    val prompt: String,
    val enableWeb: Boolean = false,
    val enableImage: Boolean = false
)

private val DefaultSuggestions = listOf(
    PromptSuggestion(
        icon = Icons.Rounded.Lightbulb,
        title = "Expliquer simplement",
        prompt = "Explique-moi la physique quantique de façon simple avec des exemples du quotidien."
    ),
    PromptSuggestion(
        icon = Icons.Rounded.Code,
        title = "Assistant code",
        prompt = "Écris une fonction Kotlin propre avec coroutines pour télécharger et mettre en cache des données JSON."
    ),
    PromptSuggestion(
        icon = Icons.Rounded.School,
        title = "Aide aux devoirs",
        prompt = "Aide-moi à résoudre étape par étape l'équation : 2x² - 5x + 2 = 0."
    ),
    PromptSuggestion(
        icon = Icons.Rounded.Public,
        title = "Actualités Web",
        prompt = "Quelles sont les dernières avancées technologiques en intelligence artificielle cette semaine ?",
        enableWeb = true
    ),
    PromptSuggestion(
        icon = Icons.Rounded.AutoAwesome,
        title = "Créer une image",
        prompt = "Une ville futuriste africaine la nuit avec des lumières violettes et néon, style cinéma ultra détaillé.",
        enableImage = true
    ),
    PromptSuggestion(
        icon = Icons.Rounded.Description,
        title = "Rédiger & corriger",
        prompt = "Rédige un e-mail professionnel clair et convaincant pour présenter un nouveau projet."
    )
)

@Composable
fun HomeChatScreen(
    conversationTitle: String?,
    messagesState: UiState<List<ChatMessage>>,
    extras: ChatUiExtras,
    voiceStatus: VoiceUiStatus,
    showDrawerMenuButton: Boolean,
    onOpenDrawer: () -> Unit,
    onNewChat: () -> Unit,
    onOpenLiveVoice: () -> Unit,
    onSendMessage: (String) -> Unit,
    onStopGeneration: () -> Unit,
    onRegenerate: () -> Unit,
    onToggleWebSearch: () -> Unit,
    onToggleImageGenMode: () -> Unit,
    onAddImageAttachment: (Uri) -> Unit,
    onAddDocumentAttachment: (Uri) -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onStartDictation: ((String) -> Unit) -> Unit,
    onStopDictation: () -> Unit,
    onToggleSpeakMessage: (ChatMessage) -> Unit,
    onClearBanners: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var inputText by rememberSaveable { mutableStateOf("") }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    // Photo Picker (zero-permission Play-compliant multiple image picker)
    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5)
    ) { uris ->
        uris.forEach { uri -> onAddImageAttachment(uri) }
    }

    // Camera capture launcher
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) {
            pendingCameraUri?.let { onAddImageAttachment(it) }
        }
        pendingCameraUri = null
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = AttachmentHelper.createCameraCaptureUri(context)
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        } else {
            Toast.makeText(context, "Permission caméra refusée.", Toast.LENGTH_SHORT).show()
        }
    }

    // Document / PDF picker via Storage Access Framework (zero broad storage permissions)
    val documentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onAddDocumentAttachment(uri)
        }
    }

    // Microphone permission for speech dictation & live voice
    var pendingVoiceAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingVoiceAction?.invoke()
        } else {
            Toast.makeText(context, "Permission microphone refusée.", Toast.LENGTH_SHORT).show()
        }
        pendingVoiceAction = null
    }

    fun runWithMicPermission(action: () -> Unit) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            action()
        } else {
            pendingVoiceAction = action
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(extras.errorMessage, extras.infoMessage) {
        val err = extras.errorMessage
        val info = extras.infoMessage
        val msg = err ?: info
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(
                message = msg,
                duration = if (err != null) androidx.compose.material3.SnackbarDuration.Long else androidx.compose.material3.SnackbarDuration.Short
            )
            onClearBanners()
        }
    }

    LaunchedEffect(voiceStatus.voiceError) {
        val err = voiceStatus.voiceError
        if (!err.isNullOrBlank()) {
            snackbarHostState.showSnackbar(err)
        }
    }

    val messages = (messagesState as? UiState.Success)?.data.orEmpty()
    LaunchedEffect(messages.size, extras.streamingText.length, extras.isGenerating) {
        if (messages.isNotEmpty() || extras.isGenerating) {
            val totalItems = messages.size + (if (extras.isGenerating) 1 else 0)
            val targetIndex = (totalItems - 1).coerceAtLeast(0)
            if (targetIndex >= 0) {
                runCatching { listState.animateScrollToItem(targetIndex) }
            }
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    modifier = Modifier.padding(12.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ) {
                    Text(
                        text = data.visuals.message,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                tonalElevation = 2.dp
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    if (showDrawerMenuButton) {
                        IconButton(
                            onClick = onOpenDrawer,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("open_drawer_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Menu,
                                contentDescription = "Ouvrir l'historique"
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_radja_logo),
                            contentDescription = "Logo Radja AI",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = conversationTitle?.takeIf { it.isNotBlank() } ?: "Radja AI",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    IconButton(
                        onClick = { runWithMicPermission { onOpenLiveVoice() } },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("top_live_voice_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = "Mode conversation vocale",
                            tint = VioletPrimaryBright
                        )
                    }

                    IconButton(
                        onClick = onNewChat,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("top_new_chat_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Nouvelle conversation"
                        )
                    }
                }
            }
        },
        bottomBar = {
            ChatComposer(
                inputText = inputText,
                onInputTextChange = { inputText = it },
                pendingAttachments = extras.pendingAttachments,
                onRemoveAttachment = onRemoveAttachment,
                webSearchEnabled = extras.webSearchEnabled,
                imageGenMode = extras.imageGenMode,
                isGenerating = extras.isGenerating,
                isListeningDictation = voiceStatus.isListening,
                onToggleWebSearch = onToggleWebSearch,
                onToggleImageGenMode = onToggleImageGenMode,
                onCameraClick = {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        val uri = AttachmentHelper.createCameraCaptureUri(context)
                        pendingCameraUri = uri
                        cameraLauncher.launch(uri)
                    } else {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                onGalleryClick = {
                    galleryLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onDocumentClick = {
                    documentLauncher.launch(
                        arrayOf(
                            "application/pdf",
                            "text/plain",
                            "text/csv",
                            "text/markdown",
                            "application/json",
                            "text/*"
                        )
                    )
                },
                onMicDictationClick = {
                    if (voiceStatus.isListening) {
                        onStopDictation()
                    } else {
                        runWithMicPermission {
                            onStartDictation { spoken ->
                                inputText = if (inputText.isBlank()) spoken else "$inputText $spoken"
                            }
                        }
                    }
                },
                onOpenLiveVoice = { runWithMicPermission { onOpenLiveVoice() } },
                onSendClick = {
                    val text = inputText
                    inputText = ""
                    onSendMessage(text)
                },
                onStopClick = onStopGeneration
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            when (messagesState) {
                is UiState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = VioletPrimary)
                    }
                }
                is UiState.Error -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = messagesState.message,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                is UiState.Success -> {
                    if (messages.isEmpty() && !extras.isGenerating) {
                        HomeWelcomeEmptyState(
                            onSelectSuggestion = { suggestion ->
                                if (!extras.isGenerating) {
                                    if (suggestion.enableWeb && !extras.webSearchEnabled) {
                                        onToggleWebSearch()
                                    }
                                    if (suggestion.enableImage && !extras.imageGenMode) {
                                        onToggleImageGenMode()
                                    }
                                    onSendMessage(suggestion.prompt)
                                }
                            }
                        )
                    } else {
                        val lastAssistantIdx = messages.indexOfLast { it.role == "assistant" }
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(vertical = 12.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 860.dp)
                                .testTag("chat_message_list")
                        ) {
                            itemsIndexed(messages, key = { _, item -> item.id }) { idx, msg ->
                                MessageBubble(
                                    message = msg,
                                    inMemoryBitmap = extras.generatedBitmapsByMessageId[msg.id],
                                    isLastAssistantMessage = idx == lastAssistantIdx && !extras.isGenerating,
                                    isSpeakingThisMessage = voiceStatus.speakingMessageId == msg.id,
                                    playbackState = voiceStatus.playbackState,
                                    onCopy = { toast ->
                                        Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
                                    },
                                    onToggleSpeak = { onToggleSpeakMessage(msg) },
                                    onRegenerate = onRegenerate
                                )
                            }

                            if (extras.isGenerating) {
                                item(key = "streaming_assistant") {
                                    StreamingAssistantBubble(
                                        text = extras.streamingText,
                                        isSearchingWeb = extras.isSearchingWeb,
                                        isGeneratingImage = extras.isGeneratingImage,
                                        sources = extras.streamingSources,
                                        waitStatus = extras.waitStatus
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
private fun HomeWelcomeEmptyState(
    onSelectSuggestion: (PromptSuggestion) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(RoundedCornerShape(24.dp))
                .border(
                    width = 1.5.dp,
                    brush = Brush.linearGradient(
                        listOf(VioletPrimaryBright, VioletPrimary.copy(alpha = 0.25f))
                    ),
                    shape = RoundedCornerShape(24.dp)
                )
                .background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_radja_logo),
                contentDescription = "Logo Radja AI",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(24.dp))
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        Text(
            text = "Bonjour ! Comment puis-je t'aider aujourd'hui ?",
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 520.dp)
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "Posez une question, envoyez une photo ou un PDF, activez la recherche Internet ou parlez en direct.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 460.dp)
        )

        Spacer(modifier = Modifier.height(26.dp))

        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.widthIn(max = 680.dp)
        ) {
            DefaultSuggestions.chunked(2).forEach { pair ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    pair.forEach { suggestion ->
                        SuggestionCard(
                            suggestion = suggestion,
                            onClick = { onSelectSuggestion(suggestion) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionCard(
    suggestion: PromptSuggestion,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .border(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(VioletPrimary.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = suggestion.icon,
                    contentDescription = null,
                    tint = VioletPrimaryBright,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = suggestion.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = suggestion.prompt,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
