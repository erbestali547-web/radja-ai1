package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.core.configureAppCheck
import com.example.data.auth.signOutUser
import com.example.data.model.SupportedLanguage
import com.example.ui.components.RadjaDrawerContent
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.HomeChatScreen
import com.example.ui.screens.LiveVoiceScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.ProfileSettingsScreen
import com.example.ui.theme.RadjaAiTheme
import com.example.ui.viewmodel.RadjaViewModel
import com.example.ui.viewmodel.UiState
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

private const val ROUTE_CHAT = "chat"
private const val ROUTE_LIVE_VOICE = "live_voice"
private const val ROUTE_MEMORY = "memory"
private const val ROUTE_SETTINGS = "settings"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            RadjaAiRoot()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureAppCheck(this, intent)
    }
}

@Composable
fun RadjaAiRoot() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        RadjaAiTheme(darkTheme = true) {
            AuthScreen(
                onAuthSuccess = {
                    currentUser = Firebase.auth.currentUser
                }
            )
        }
    } else {
        val uid = user.uid
        key(uid) {
            AuthenticatedRadjaApp(currentUserId = uid)
        }
    }
}

@Composable
private fun AuthenticatedRadjaApp(currentUserId: String) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val viewModel: RadjaViewModel = viewModel(
        key = currentUserId,
        factory = RadjaViewModel.provideFactory(appContext, currentUserId)
    )

    val userProfileState by viewModel.userProfileState.collectAsStateWithLifecycle()
    val conversationsState by viewModel.conversationsState.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val memoriesState by viewModel.memoriesState.collectAsStateWithLifecycle()
    val extras by viewModel.extras.collectAsStateWithLifecycle()
    val voiceStatus by viewModel.voiceStatus.collectAsStateWithLifecycle()

    val userProfile = (userProfileState as? UiState.Success)?.data
    val conversations = (conversationsState as? UiState.Success)?.data.orEmpty()
    val activeConversation = conversations.firstOrNull { it.id == extras.activeConversationId }
    val darkTheme = userProfile?.darkThemeEnabled ?: true

    RadjaAiTheme(darkTheme = darkTheme) {
        val navController = rememberNavController()
        val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

        val drawerContent: @Composable () -> Unit = {
            RadjaDrawerContent(
                userProfile = userProfile,
                conversations = conversations,
                activeConversationId = extras.activeConversationId,
                onNewChat = {
                    viewModel.startNewConversation()
                    scope.launch { drawerState.close() }
                    navController.navigate(ROUTE_CHAT) {
                        popUpTo(ROUTE_CHAT) { inclusive = true }
                    }
                },
                onSelectConversation = { convId ->
                    viewModel.selectConversation(convId)
                    scope.launch { drawerState.close() }
                    navController.navigate(ROUTE_CHAT) {
                        popUpTo(ROUTE_CHAT) { inclusive = true }
                    }
                },
                onRenameConversation = viewModel::renameConversation,
                onDeleteConversation = viewModel::deleteConversation,
                onOpenLiveVoice = {
                    scope.launch { drawerState.close() }
                    navController.navigate(ROUTE_LIVE_VOICE)
                },
                onOpenMemory = {
                    scope.launch { drawerState.close() }
                    navController.navigate(ROUTE_MEMORY)
                },
                onOpenSettings = {
                    scope.launch { drawerState.close() }
                    navController.navigate(ROUTE_SETTINGS)
                }
            )
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpandedScreen = maxWidth >= 840.dp

            val appNavHost: @Composable () -> Unit = {
                NavHost(
                    navController = navController,
                    startDestination = ROUTE_CHAT
                ) {
                    composable(ROUTE_CHAT) {
                        HomeChatScreen(
                            conversationTitle = activeConversation?.title,
                            messagesState = messagesState,
                            extras = extras,
                            voiceStatus = voiceStatus,
                            showDrawerMenuButton = !isExpandedScreen,
                            onOpenDrawer = { scope.launch { drawerState.open() } },
                            onNewChat = { viewModel.startNewConversation() },
                            onOpenLiveVoice = {
                                navController.navigate(ROUTE_LIVE_VOICE)
                            },
                            onSendMessage = { text -> viewModel.sendMessage(text) },
                            onStopGeneration = viewModel::stopGeneration,
                            onRegenerate = viewModel::regenerateLastResponse,
                            onToggleWebSearch = viewModel::toggleWebSearch,
                            onToggleImageGenMode = viewModel::toggleImageGenMode,
                            onAddImageAttachment = { uri -> viewModel.addImageAttachment(context, uri) },
                            onAddDocumentAttachment = { uri -> viewModel.addDocumentAttachment(context, uri) },
                            onRemoveAttachment = viewModel::removePendingAttachment,
                            onStartDictation = viewModel::startDictation,
                            onStopDictation = viewModel::stopDictation,
                            onToggleSpeakMessage = viewModel::toggleMessageSpeech,
                            onClearBanners = viewModel::clearBannerMessages,
                            userProfile = userProfile,
                            conversations = conversations,
                            onSelectConversation = viewModel::selectConversation,
                            onOpenMemory = { navController.navigate(ROUTE_MEMORY) }
                        )
                    }

                    composable(ROUTE_LIVE_VOICE) {
                        LiveVoiceScreen(
                            extras = extras,
                            voiceStatus = voiceStatus,
                            currentLanguage = extras.liveVoiceLanguage,
                            onSelectLanguage = viewModel::setLiveLanguage,
                            onSelectVoice = viewModel::selectVoice,
                            onStartOrRetryListening = viewModel::retryLiveListen,
                            onToggleMute = viewModel::toggleLiveVoiceMute,
                            onInterruptOrResume = viewModel::interruptOrResumeLiveSpeech,
                            onEndSession = {
                                viewModel.endLiveVoiceSession()
                                navController.popBackStack()
                            }
                        )
                    }

                    composable(ROUTE_MEMORY) {
                        MemoryScreen(
                            memoriesState = memoriesState,
                            memoryEnabled = userProfile?.memoryEnabled ?: true,
                            onToggleGlobalMemory = viewModel::toggleGlobalMemory,
                            onAddMemory = viewModel::addMemory,
                            onUpdateMemory = viewModel::updateMemory,
                            onDeleteMemory = viewModel::deleteMemory,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable(ROUTE_SETTINGS) {
                        ProfileSettingsScreen(
                            userProfile = userProfile,
                            voiceStatus = voiceStatus,
                            onSaveProfile = { name, uri ->
                                viewModel.updateProfileInfo(name, uri, context)
                            },
                            onUpdateSettings = viewModel::updateSettings,
                            onSignOut = {
                                viewModel.endLiveVoiceSession()
                                viewModel.stopSpeech()
                                signOutUser(credentialManager, scope)
                            },
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }

            if (isExpandedScreen) {
                PermanentNavigationDrawer(
                    drawerContent = {
                        RadjaDrawerContent(
                            userProfile = userProfile,
                            conversations = conversations,
                            activeConversationId = extras.activeConversationId,
                            onNewChat = {
                                viewModel.startNewConversation()
                                navController.navigate(ROUTE_CHAT) {
                                    popUpTo(ROUTE_CHAT) { inclusive = true }
                                }
                            },
                            onSelectConversation = { convId ->
                                viewModel.selectConversation(convId)
                                navController.navigate(ROUTE_CHAT) {
                                    popUpTo(ROUTE_CHAT) { inclusive = true }
                                }
                            },
                            onRenameConversation = viewModel::renameConversation,
                            onDeleteConversation = viewModel::deleteConversation,
                            onOpenLiveVoice = {
                                navController.navigate(ROUTE_LIVE_VOICE)
                            },
                            onOpenMemory = { navController.navigate(ROUTE_MEMORY) },
                            onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                            modifier = Modifier.width(300.dp)
                        )
                    },
                    content = appNavHost
                )
            } else {
                ModalNavigationDrawer(
                    drawerState = drawerState,
                    drawerContent = drawerContent,
                    content = appNavHost
                )
            }
        }
    }
}
