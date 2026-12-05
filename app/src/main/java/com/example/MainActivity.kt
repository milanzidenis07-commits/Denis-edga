package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.configureAppCheck
import com.example.auth.signOutUser
import com.example.data.DiscussionRepository
import com.example.data.PaymentConstants
import com.example.data.UiState
import com.example.ui.DenisChatbotViewModel
import com.example.ui.DiscussViewModel
import com.example.ui.screens.AdminVerifyScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.DenisAiRingAvatar
import com.example.ui.screens.DenisChatbotScreen
import com.example.ui.screens.PaymentBlueprintScreen
import com.example.ui.screens.PaymentScreen
import com.example.ui.screens.TopicChatScreen
import com.example.ui.screens.TopicsScreen
import com.example.ui.theme.DiscussTogetherTheme
import com.example.ui.theme.GoldBright
import com.example.ui.theme.VerifiedGreen
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private enum class MainTab(
    val label: String,
    val icon: ImageVector
) {
    TOPICS("Majadiliano", Icons.Rounded.Forum),
    DENIS_AI("Denis AI", Icons.Rounded.AutoAwesome),
    PAYMENT("Malipo 500", Icons.Rounded.Payments),
    ADMIN("Thibitisha", Icons.Rounded.AdminPanelSettings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        setContent {
            DiscussTogetherTheme {
                AppContent()
            }
        }
    }
}

@Composable
fun AppContent() {
    val context = LocalContext.current
    val isFirebaseInitialized = remember(context) { FirebaseApp.getApps(context).isNotEmpty() }
    if (!isFirebaseInitialized) {
        Scaffold(contentWindowInsets = WindowInsets(0, 0, 0, 0)) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Usanidi wa Firebase bado haujaunganishwa",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.size(12.dp))
                Text(
                    text = "Kwenye GitHub Repository yako, weka Secret inayoitwa GOOGLE_SERVICES_JSON kisha jenga APK upya ili kuingia na majadiliano yafanye kazi.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        return
    }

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
        AuthScreen(
            onAuthSuccess = { currentUser = Firebase.auth.currentUser }
        )
    } else {
        val uid = user.uid
        val displayName = user.displayName?.takeIf { it.isNotBlank() } ?: "Mwanachama"
        val email = user.email.orEmpty()
        val isAdmin = user.isEmailVerified && email.equals(PaymentConstants.ADMIN_EMAIL, ignoreCase = true)

        key(uid) {
            val viewModel: DiscussViewModel = viewModel(
                key = uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY])
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        DiscussViewModel(
                            repository = DiscussionRepository(db),
                            currentUserId = uid,
                            currentUserName = displayName,
                            currentUserEmail = email,
                            isAdmin = isAdmin
                        )
                    }
                }
            )
            val aiViewModel: DenisChatbotViewModel = viewModel(
                key = "denis_ai_$uid",
                factory = viewModelFactory {
                    initializer {
                        DenisChatbotViewModel(userName = displayName)
                    }
                }
            )
            AuthenticatedShell(
                viewModel = viewModel,
                aiViewModel = aiViewModel,
                onSignOutCompleted = { currentUser = Firebase.auth.currentUser }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedShell(
    viewModel: DiscussViewModel,
    aiViewModel: DenisChatbotViewModel,
    onSignOutCompleted: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val membershipState by viewModel.membershipState.collectAsStateWithLifecycle()
    val topicsState by viewModel.topicsState.collectAsStateWithLifecycle()
    val userPaymentsState by viewModel.userPaymentsState.collectAsStateWithLifecycle()
    val adminPaymentsState by viewModel.adminPaymentsState.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val selectedTopic by viewModel.selectedTopic.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val isSubmitting by viewModel.isSubmitting.collectAsStateWithLifecycle()
    val isSendingMessage by viewModel.isSendingMessage.collectAsStateWithLifecycle()
    val aiMessages by aiViewModel.messages.collectAsStateWithLifecycle()
    val aiUiState by aiViewModel.uiState.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(MainTab.TOPICS) }
    var showBlueprint by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    var localToast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(statusBanner) {
        statusBanner?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearBanner()
        }
    }

    LaunchedEffect(localToast) {
        localToast?.let {
            snackbarHostState.showSnackbar(it)
            localToast = null
        }
    }

    val membership = (membershipState as? UiState.Success)?.data
    val controlNumber = membership?.controlNumber?.takeIf { it.isNotBlank() } ?: viewModel.fallbackControlNumber
    val hasAccess = viewModel.isAdmin || (membership?.hasActiveAccess == true)

    if (showBlueprint) {
        PaymentBlueprintScreen(
            controlNumber = controlNumber,
            onBack = { showBlueprint = false }
        )
        return
    }

    val activeTopic = selectedTopic
    if (activeTopic != null) {
        TopicChatScreen(
            topic = activeTopic,
            currentUserId = viewModel.currentUserId,
            messagesState = messagesState,
            isSendingMessage = isSendingMessage,
            onBack = { viewModel.openTopic(null) },
            onSendMessage = { text, rSender, rSnippet, mediaUri, isVideo, onSent ->
                viewModel.sendMessage(
                    context = context,
                    topicId = activeTopic.id,
                    text = text,
                    replyToSender = rSender,
                    replyToSnippet = rSnippet,
                    attachedMediaUri = mediaUri,
                    attachedIsVideo = isVideo,
                    onSent = onSent
                )
            },
            onLoadMediaFile = { mediaId, mimeType ->
                viewModel.loadMediaFile(context, mediaId, mimeType)
            },
            onLikeMessage = { msgId ->
                viewModel.likeMessage(activeTopic.id, msgId)
            },
            onAskDenisAi = {
                viewModel.openTopic(null)
                currentTab = MainTab.DENIS_AI
                aiViewModel.sendMessage(
                    context = context,
                    rawText = "Nisaidie mawazo kuhusu mada hii ya \"${activeTopic.title}\": ${activeTopic.description}"
                )
            }
        )
        return
    }

    if (currentTab != MainTab.TOPICS) {
        BackHandler { currentTab = MainTab.TOPICS }
    }

    val tabs = remember(viewModel.isAdmin) {
        if (viewModel.isAdmin) listOf(MainTab.TOPICS, MainTab.DENIS_AI, MainTab.PAYMENT, MainTab.ADMIN)
        else listOf(MainTab.TOPICS, MainTab.DENIS_AI, MainTab.PAYMENT)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "LET US DISCUSS TOGETHER",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = viewModel.currentUserName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = if (hasAccess) VerifiedGreen.copy(alpha = 0.15f)
                                    else GoldBright.copy(alpha = 0.2f)
                                ) {
                                    Text(
                                        text = if (hasAccess) "VIP 500 ✓" else "Lipia TZS 500",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (hasAccess) VerifiedGreen else MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { currentTab = MainTab.DENIS_AI },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("top_denis_ai_button")
                        ) {
                            DenisAiRingAvatar(
                                size = 26.dp,
                                animated = currentTab == MainTab.DENIS_AI,
                                contentDescription = "Fungua Denis Chatbot"
                            )
                        }
                        IconButton(
                            onClick = { showBlueprint = true },
                            modifier = Modifier.testTag("top_blueprint_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountTree,
                                contentDescription = "Mchoro wa Mfumo wa Malipo"
                            )
                        }
                        IconButton(
                            onClick = {
                                signOutUser(
                                    credentialManager = credentialManager,
                                    scope = scope,
                                    onSignOutComplete = onSignOutCompleted
                                )
                            },
                            modifier = Modifier.testTag("sign_out_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = "Toka kwenye akaunti"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        tabs.forEach { tab ->
                            NavigationBarItem(
                                selected = currentTab == tab,
                                onClick = { currentTab = tab },
                                icon = {
                                    if (tab == MainTab.DENIS_AI) {
                                        DenisAiRingAvatar(
                                            size = 24.dp,
                                            animated = currentTab == tab
                                        )
                                    } else {
                                        Icon(
                                            imageVector = tab.icon,
                                            contentDescription = tab.label
                                        )
                                    }
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        Spacer(modifier = Modifier.size(12.dp))
                        tabs.forEach { tab ->
                            NavigationRailItem(
                                selected = currentTab == tab,
                                onClick = { currentTab = tab },
                                icon = {
                                    if (tab == MainTab.DENIS_AI) {
                                        DenisAiRingAvatar(
                                            size = 24.dp,
                                            animated = currentTab == tab
                                        )
                                    } else {
                                        Icon(
                                            imageVector = tab.icon,
                                            contentDescription = tab.label
                                        )
                                    }
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (currentTab) {
                        MainTab.TOPICS -> TopicsScreen(
                            topicsState = topicsState,
                            membershipState = membershipState,
                            selectedCategory = selectedCategory,
                            isAdmin = viewModel.isAdmin,
                            isSubmitting = isSubmitting,
                            onSelectCategory = viewModel::selectCategory,
                            onTopicClick = { viewModel.openTopic(it) },
                            onRequirePayment = { currentTab = MainTab.PAYMENT },
                            onCreateTopic = viewModel::createTopic
                        )
                        MainTab.DENIS_AI -> DenisChatbotScreen(
                            messages = aiMessages,
                            uiState = aiUiState,
                            userName = viewModel.currentUserName,
                            onSendMessage = { text, imageUri ->
                                aiViewModel.sendMessage(
                                    context = context,
                                    rawText = text,
                                    imageUri = imageUri
                                )
                            },
                            onRetry = aiViewModel::retryLastMessage,
                            onClearConversation = aiViewModel::clearConversation,
                            onDismissError = aiViewModel::dismissError,
                            onCopiedToast = { localToast = it }
                        )
                        MainTab.PAYMENT -> PaymentScreen(
                            membershipState = membershipState,
                            userPaymentsState = userPaymentsState,
                            fallbackControlNumber = viewModel.fallbackControlNumber,
                            isAdmin = viewModel.isAdmin,
                            isSubmitting = isSubmitting,
                            onSubmitPayment = viewModel::submitPayment,
                            onRegenerateControlNumber = viewModel::regenerateControlNumber,
                            onCheckControlStatus = viewModel::checkControlNumberStatus,
                            onRedeemJoinCode = { code ->
                                viewModel.redeemJoinCode(code) {
                                    currentTab = MainTab.TOPICS
                                }
                            },
                            onOpenBlueprint = { showBlueprint = true },
                            onGoToTopics = { currentTab = MainTab.TOPICS },
                            onCopiedToast = { localToast = it }
                        )
                        MainTab.ADMIN -> AdminVerifyScreen(
                            adminPaymentsState = adminPaymentsState,
                            isSubmitting = isSubmitting,
                            onReview = { req, approve ->
                                viewModel.reviewPayment(req, approve)
                            }
                        )
                    }
                }
            }
        }
    }
}
