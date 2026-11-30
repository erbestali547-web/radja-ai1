package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import android.widget.Toast
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Security
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import com.example.core.activeAppCheckModeLabel
import com.example.core.diagnoseAppCheckToken
import com.example.core.getOrCreatePhoneDebugSecret
import com.example.core.isPhoneDebugModeEnabled
import com.example.core.setPhoneDebugModeEnabled
import com.example.data.model.SupportedLanguage
import com.example.data.model.UserProfile
import com.example.ui.components.UserAvatarThumb
import com.example.ui.theme.VioletPrimary
import com.example.ui.theme.VioletPrimaryBright
import com.example.voice.VoiceUiStatus
import kotlinx.coroutines.launch

@Composable
fun ProfileSettingsScreen(
    userProfile: UserProfile?,
    voiceStatus: VoiceUiStatus,
    onSaveProfile: (String, Uri?) -> Unit,
    onUpdateSettings: (
        preferredLanguage: String?,
        darkThemeEnabled: Boolean?,
        memoryEnabled: Boolean?,
        voiceAutoSpeak: Boolean?,
        voiceName: String?,
        webSearchDefault: Boolean?
    ) -> Unit,
    onSignOut: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val profile = userProfile ?: UserProfile()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var displayName by remember(profile.displayName) { mutableStateOf(profile.displayName) }
    var selectedPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var showVoicePicker by remember { mutableStateOf(false) }
    var phoneDebugMode by remember { mutableStateOf(isPhoneDebugModeEnabled(context)) }
    var debugSecret by remember { mutableStateOf(if (phoneDebugMode) getOrCreatePhoneDebugSecret(context) else "") }
    var appCheckDiagResult by remember { mutableStateOf<String?>(null) }
    var isTestingAppCheck by remember { mutableStateOf(false) }

    LaunchedEffect(profile.displayName) {
        displayName = profile.displayName
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedPhotoUri = uri
            onSaveProfile(displayName, uri)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Retour"
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Profil & Paramètres",
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Profile Card
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(contentAlignment = Alignment.BottomEnd) {
                            UserAvatarThumb(
                                photoUrl = selectedPhotoUri?.toString() ?: profile.photoUrl,
                                displayName = displayName,
                                sizeDp = 84
                            )
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = VioletPrimary,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .clickable {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                    .testTag("change_avatar_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.CameraAlt,
                                        contentDescription = "Modifier la photo de profil",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        if (!profile.email.isNullOrBlank()) {
                            Text(
                                text = profile.email,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        OutlinedTextField(
                            value = displayName,
                            onValueChange = { if (it.length <= 60) displayName = it },
                            label = { Text("Nom d'affichage") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("profile_name_input")
                        )

                        Button(
                            onClick = { onSaveProfile(displayName, selectedPhotoUri) },
                            enabled = displayName.isNotBlank(),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = VioletPrimary,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("save_profile_button")
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Enregistrer le profil")
                        }
                    }
                }

                // Language Selection
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Langue principale & vocale",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                        ) {
                            val currentLang = SupportedLanguage.fromCode(profile.preferredLanguage)
                            SupportedLanguage.entries.forEach { lang ->
                                val selected = lang == currentLang
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (selected) VioletPrimary else MaterialTheme.colorScheme.surface,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .border(
                                            1.dp,
                                            if (selected) VioletPrimaryBright else MaterialTheme.colorScheme.outline,
                                            RoundedCornerShape(14.dp)
                                        )
                                        .clickable {
                                            onUpdateSettings(lang.code, null, null, null, null, null)
                                        }
                                ) {
                                    Text(
                                        text = lang.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Toggles Section
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        SettingsSwitchRow(
                            title = "Mode sombre Violet & Noir",
                            subtitle = "Apparence sombre signature par défaut",
                            checked = profile.darkThemeEnabled,
                            onCheckedChange = {
                                onUpdateSettings(null, it, null, null, null, null)
                            }
                        )
                        SettingsSwitchRow(
                            title = "Mémoire intelligente",
                            subtitle = "Retenir vos préférences et projets entre les discussions",
                            checked = profile.memoryEnabled,
                            onCheckedChange = {
                                onUpdateSettings(null, null, it, null, null, null)
                            }
                        )
                        SettingsSwitchRow(
                            title = "Lecture vocale automatique",
                            subtitle = "Lire automatiquement les réponses à haute voix",
                            checked = profile.voiceAutoSpeak,
                            onCheckedChange = {
                                onUpdateSettings(null, null, null, it, null, null)
                            }
                        )
                        SettingsSwitchRow(
                            title = "Recherche Internet par défaut",
                            subtitle = "Activer la recherche gratuite (Wikipedia & DuckDuckGo) sur vos questions",
                            checked = profile.webSearchDefault,
                            onCheckedChange = {
                                onUpdateSettings(null, null, null, null, null, it)
                            }
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        OutlinedButton(
                            onClick = { showVoicePicker = true },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (profile.voiceName.isBlank()) {
                                    "Choisir la voix de synthèse"
                                } else {
                                    "Voix : ${profile.voiceName.substringAfterLast("-")}"
                                }
                            )
                        }
                    }
                }

                // App Check (Téléphone) Diagnostic & Debug Token
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = null,
                                tint = VioletPrimaryBright
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Sécurité Firebase App Check",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Text(
                            text = "Mode actif : $activeAppCheckModeLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        SettingsSwitchRow(
                            title = "Mode Debug App Check (téléphone)",
                            subtitle = "Active un jeton local à autoriser dans Firebase Console -> App Check si reCAPTCHA est refusé sur un APK installé manuellement",
                            checked = phoneDebugMode,
                            onCheckedChange = { enabled ->
                                phoneDebugMode = enabled
                                debugSecret = setPhoneDebugModeEnabled(context, enabled)
                                appCheckDiagResult = null
                            }
                        )

                        if (phoneDebugMode && debugSecret.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = debugSecret,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = VioletPrimaryBright,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(debugSecret))
                                            Toast.makeText(context, "Jeton Debug copié", Toast.LENGTH_SHORT).show()
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = "Copier le jeton Debug"
                                        )
                                    }
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                if (!isTestingAppCheck) {
                                    isTestingAppCheck = true
                                    scope.launch {
                                        appCheckDiagResult = diagnoseAppCheckToken()
                                        isTestingAppCheck = false
                                    }
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .testTag("test_appcheck_button")
                        ) {
                            Text(
                                if (isTestingAppCheck) "Test App Check en cours..." else "Tester le jeton App Check"
                            )
                        }

                        appCheckDiagResult?.let { diag ->
                            Text(
                                text = diag,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Sign Out
                OutlinedButton(
                    onClick = onSignOut,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Se déconnecter", style = MaterialTheme.typography.labelLarge)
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
                            .height(260.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        voiceStatus.availableVoices.forEach { voice ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onUpdateSettings(null, null, null, null, voice.name, null)
                                        showVoicePicker = false
                                    }
                                    .padding(vertical = 8.dp)
                            ) {
                                RadioButton(
                                    selected = profile.voiceName == voice.name,
                                    onClick = {
                                        onUpdateSettings(null, null, null, null, voice.name, null)
                                        showVoicePicker = false
                                    }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = voice.label, style = MaterialTheme.typography.bodyMedium)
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

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
