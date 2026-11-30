package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.SupportedLanguage
import com.example.ui.theme.NoirBackground
import com.example.ui.theme.NoirSurface
import com.example.ui.theme.NoirSurfaceVariant
import com.example.ui.theme.VioletPrimary
import com.example.ui.theme.VioletPrimaryBright
import com.example.ui.viewmodel.ChatUiExtras
import com.example.ui.viewmodel.LiveVoicePhase
import com.example.voice.VoicePlaybackState
import com.example.voice.VoiceUiStatus
import kotlin.math.sin

@Composable
fun LiveVoiceScreen(
    extras: ChatUiExtras,
    voiceStatus: VoiceUiStatus,
    currentLanguage: SupportedLanguage,
    onSelectLanguage: (SupportedLanguage) -> Unit,
    onSelectVoice: (String) -> Unit,
    onStartOrRetryListening: () -> Unit,
    onToggleMute: () -> Unit,
    onInterruptOrResume: () -> Unit,
    onEndSession: () -> Unit
) {
    BackHandler { onEndSession() }

    val context = LocalContext.current
    var showVoicePicker by remember { mutableStateOf(false) }
    var micPermissionDenied by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        micPermissionDenied = !granted
        if (granted) {
            onStartOrRetryListening()
        }
    }

    fun ensureMicAndListen() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            micPermissionDenied = false
            onStartOrRetryListening()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(Unit) {
        ensureMicAndListen()
    }

    val infiniteTransition = rememberInfiniteTransition(label = "voice_orb")
    val pulseProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse"
    )
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave"
    )

    val phase = extras.liveVoicePhase
    val statusText = when {
        micPermissionDenied ->
            "Autorisation microphone requise — appuyez sur le micro"
        !voiceStatus.speechRecognitionAvailable ->
            "Reconnaissance vocale indisponible sur cet appareil"
        phase == LiveVoicePhase.LISTENING -> "Radja AI vous écoute..."
        phase == LiveVoicePhase.THINKING -> "Radja AI réfléchit..."
        phase == LiveVoicePhase.SPEAKING && voiceStatus.playbackState == VoicePlaybackState.PAUSED ->
            "Lecture en pause"
        phase == LiveVoicePhase.SPEAKING -> "Radja AI parle..."
        phase == LiveVoicePhase.MUTED -> "Microphone coupé"
        else -> "Appuyez sur le micro pour parler"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        NoirBackground,
                        Color(0xFF140B26),
                        NoirBackground
                    )
                )
            )
            .safeDrawingPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Header & Language Chips
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Text(
                            text = "RADJA LIVE",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = VioletPrimaryBright
                        )
                        Text(
                            text = "Langue vocale : ${currentLanguage.label} (${currentLanguage.bcp47})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("live_voice_active_language")
                        )
                    }
                    IconButton(
                        onClick = { showVoicePicker = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("live_voice_picker_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RecordVoiceOver,
                            contentDescription = "Choisir une voix",
                            tint = Color.White
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    SupportedLanguage.entries.forEach { lang ->
                        val selected = lang == currentLanguage
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (selected) VioletPrimary else NoirSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .border(
                                    1.dp,
                                    if (selected) VioletPrimaryBright else MaterialTheme.colorScheme.outline,
                                    RoundedCornerShape(16.dp)
                                )
                                .clickable { onSelectLanguage(lang) }
                        ) {
                            Text(
                                text = lang.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            // Center Circular Soundwave Animation + Orb
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(240.dp)
                        .clip(CircleShape)
                        .clickable {
                            if (phase == LiveVoicePhase.IDLE || micPermissionDenied) {
                                ensureMicAndListen()
                            } else if (phase == LiveVoicePhase.MUTED) {
                                onToggleMute()
                            }
                        }
                        .testTag("live_voice_orb_button")
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val baseRadius = size.minDimension * 0.28f
                        val rmsBoost = if (phase == LiveVoicePhase.LISTENING) {
                            (voiceStatus.rmsDb / 12f) * 28f
                        } else if (phase == LiveVoicePhase.SPEAKING && voiceStatus.playbackState == VoicePlaybackState.SPEAKING) {
                            14f + 10f * sin(wavePhase)
                        } else if (phase == LiveVoicePhase.THINKING) {
                            8f + 6f * sin(wavePhase * 1.5f)
                        } else {
                            0f
                        }

                        // Expanding violet soundwave rings
                        if (phase != LiveVoicePhase.MUTED && phase != LiveVoicePhase.IDLE) {
                            for (ring in 0..2) {
                                val ringOffset = (pulseProgress + ring * 0.33f) % 1f
                                val ringRadius = baseRadius + ringOffset * (size.minDimension * 0.2f) + rmsBoost
                                val alpha = (1f - ringOffset) * 0.45f
                                drawCircle(
                                    color = VioletPrimaryBright.copy(alpha = alpha),
                                    radius = ringRadius,
                                    center = center,
                                    style = Stroke(width = 3.5f)
                                )
                            }
                        }

                        // Core glowing gradient orb
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    VioletPrimaryBright,
                                    VioletPrimary,
                                    Color(0xFF4C1D95)
                                ),
                                center = center,
                                radius = baseRadius + rmsBoost * 0.6f
                            ),
                            radius = baseRadius + rmsBoost * 0.5f,
                            center = center
                        )
                    }

                    Icon(
                        imageVector = if (phase == LiveVoicePhase.MUTED) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                        contentDescription = statusText,
                        tint = Color.White,
                        modifier = Modifier.size(44.dp)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = statusText,
                    style = MaterialTheme.typography.titleMedium,
                    color = VioletPrimaryBright,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Transcript display
                val activeTranscript = when {
                    voiceStatus.isListening && voiceStatus.partialTranscript.isNotBlank() ->
                        "« ${voiceStatus.partialTranscript} »"
                    extras.liveUserTranscript.isNotBlank() ->
                        "Vous : ${extras.liveUserTranscript}"
                    else -> null
                }

                Surface(
                    color = NoirSurface.copy(alpha = 0.8f),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp)
                        .height(140.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (activeTranscript != null) {
                            Text(
                                text = activeTranscript,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White
                            )
                        }
                        if (extras.liveAssistantReply.isNotBlank()) {
                            Text(
                                text = "Radja AI : ${extras.liveAssistantReply}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (activeTranscript == null && extras.liveAssistantReply.isBlank()) {
                            Text(
                                text = "Parlez naturellement. Vos questions et réponses sont sauvegardées dans l'historique.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        val visibleError = extras.errorMessage ?: voiceStatus.voiceError
                        if (!visibleError.isNullOrBlank()) {
                            Text(
                                text = visibleError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            // Bottom Voice Controls
            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 12.dp)
            ) {
                // Mute / Unmute Mic
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(
                            if (phase == LiveVoicePhase.MUTED) MaterialTheme.colorScheme.errorContainer
                            else NoirSurfaceVariant
                        )
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        .clickable(onClick = onToggleMute)
                        .testTag("live_voice_mute_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (phase == LiveVoicePhase.MUTED) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                        contentDescription = if (phase == LiveVoicePhase.MUTED) "Activer le micro" else "Couper le micro",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }

                // Interrupt / Resume Speech
                val isPaused = voiceStatus.playbackState == VoicePlaybackState.PAUSED
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(VioletPrimary.copy(alpha = 0.25f))
                        .border(1.dp, VioletPrimaryBright, CircleShape)
                        .clickable(onClick = onInterruptOrResume)
                        .testTag("live_voice_pause_resume_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = if (isPaused) "Reprendre la lecture" else "Interrompre la lecture",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }

                // End Conversation
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFE11D48))
                        .clickable(onClick = onEndSession)
                        .testTag("live_voice_end_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CallEnd,
                        contentDescription = "Terminer la conversation vocale",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }
    }

    if (showVoicePicker) {
        AlertDialog(
            onDismissRequest = { showVoicePicker = false },
            title = { Text("Voix de Radja AI") },
            text = {
                if (voiceStatus.availableVoices.isEmpty()) {
                    Text("Aucune autre voix locale détectée sur cet appareil.")
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        voiceStatus.availableVoices.forEach { voice ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSelectVoice(voice.name)
                                        showVoicePicker = false
                                    }
                                    .padding(vertical = 8.dp)
                            ) {
                                RadioButton(
                                    selected = voiceStatus.selectedVoiceName == voice.name,
                                    onClick = {
                                        onSelectVoice(voice.name)
                                        showVoicePicker = false
                                    }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = voice.label,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showVoicePicker = false }) {
                    Text("Fermer")
                }
            }
        )
    }
}
