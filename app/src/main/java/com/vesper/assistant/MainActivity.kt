package com.vesper.assistant

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vesper.assistant.ui.VesperScreen
import com.vesper.assistant.ui.VesperViewModel
import com.vesper.assistant.ui.components.MenuDrawer
import com.vesper.assistant.ui.screens.ActiveVoiceScreen
import com.vesper.assistant.ui.screens.AiHubScreen
import com.vesper.assistant.ui.screens.AiProviderScreen
import com.vesper.assistant.ui.screens.ChatView
import com.vesper.assistant.ui.screens.CustomAppScreen
import com.vesper.assistant.ui.screens.HomeScreen
import com.vesper.assistant.ui.screens.PermissionsScreen
import com.vesper.assistant.ui.screens.SettingsScreen
import com.vesper.assistant.ui.screens.VoiceStudioScreen
import com.vesper.assistant.ui.theme.CoolGrey
import com.vesper.assistant.ui.theme.CrispWhite
import com.vesper.assistant.ui.theme.NavyBackground
import com.vesper.assistant.ui.theme.NeonCyan
import com.vesper.assistant.ui.theme.SlateSurface
import com.vesper.assistant.ui.theme.VesperTheme

class MainActivity : ComponentActivity() {

    private val viewModel: VesperViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val navyArgb = NavyBackground.toArgb()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(navyArgb),
            navigationBarStyle = SystemBarStyle.dark(navyArgb)
        )
        @Suppress("DEPRECATION")
        window.statusBarColor = navyArgb
        @Suppress("DEPRECATION")
        window.navigationBarColor = navyArgb
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContent {
            VesperTheme {
                VesperApp(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun VesperApp(viewModel: VesperViewModel) {
    val context = LocalContext.current

    val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
    val isMenuOpen by viewModel.isMenuOpen.collectAsStateWithLifecycle()
    val config by viewModel.config.collectAsStateWithLifecycle()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val activeSessionId by viewModel.activeSessionId.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val inputText by viewModel.inputText.collectAsStateWithLifecycle()
    val pendingAttachment by viewModel.pendingAttachment.collectAsStateWithLifecycle()
    val isChatStreaming by viewModel.isChatStreaming.collectAsStateWithLifecycle()

    val callState by viewModel.callState.collectAsStateWithLifecycle()
    val inputAmplitude by viewModel.inputAmplitude.collectAsStateWithLifecycle()
    val outputAmplitude by viewModel.outputAmplitude.collectAsStateWithLifecycle()
    val isMuted by viewModel.isMuted.collectAsStateWithLifecycle()
    val bargeInPulse by viewModel.bargeInPulse.collectAsStateWithLifecycle()
    val previewState by viewModel.previewState.collectAsStateWithLifecycle()

    val isDetectingModels by viewModel.isDetectingModels.collectAsStateWithLifecycle()
    val isTestingConnection by viewModel.isTestingConnection.collectAsStateWithLifecycle()
    val providerStatusMessage by viewModel.providerStatusMessage.collectAsStateWithLifecycle()
    val providerStatusIsError by viewModel.providerStatusIsError.collectAsStateWithLifecycle()
    val editingProfile by viewModel.editingProfile.collectAsStateWithLifecycle()
    val editingApiKey by viewModel.editingApiKey.collectAsStateWithLifecycle()
    val formResetToken by viewModel.formResetToken.collectAsStateWithLifecycle()
    val cooldownSeconds by viewModel.cooldownSecondsByProvider.collectAsStateWithLifecycle()
    val chatFailoverNotice by viewModel.chatFailoverNotice.collectAsStateWithLifecycle()
    val voiceFailoverNotice by viewModel.voiceFailoverNotice.collectAsStateWithLifecycle()
    val permissionsSummary by viewModel.permissionsSummary.collectAsStateWithLifecycle()
    val showPermissionsShortcut by viewModel.showPermissionsShortcut.collectAsStateWithLifecycle()
    val pendingConfirmation by viewModel.pendingConfirmation.collectAsStateWithLifecycle()
    val pendingHandover by viewModel.pendingHandover.collectAsStateWithLifecycle()
    val diagnosticsSnapshot by viewModel.diagnosticsSnapshot.collectAsStateWithLifecycle()

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startActiveVoiceSession()
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.attachDocument(uri)
        }
    }

    val requestVoiceStart: () -> Unit = {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            viewModel.startActiveVoiceSession()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val openAttachmentPicker: () -> Unit = {
        documentPickerLauncher.launch(arrayOf("image/*", "text/*", "application/pdf"))
    }

    BackHandler(enabled = isMenuOpen || currentScreen != VesperScreen.Home) {
        if (isMenuOpen) {
            viewModel.setMenuOpen(false)
        } else if (currentScreen == VesperScreen.Chat) {
            viewModel.newChat()
        } else {
            viewModel.navigateBack()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = currentScreen,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(150)) },
            label = "vesper_screen"
        ) { screen ->
            when (screen) {
                VesperScreen.Home -> HomeScreen(
                    inputText = inputText,
                    onInputChange = viewModel::updateInputText,
                    attachment = pendingAttachment,
                    onAttachClick = openAttachmentPicker,
                    onRemoveAttachment = viewModel::clearAttachment,
                    onOpenMenu = { viewModel.setMenuOpen(true) },
                    onOpenAiHub = viewModel::openSettings,
                    onStartVoice = requestVoiceStart,
                    onSendMessage = viewModel::sendMessage
                )

                VesperScreen.Chat -> ChatView(
                    messages = messages,
                    inputText = inputText,
                    isStreaming = isChatStreaming,
                    onInputChange = viewModel::updateInputText,
                    attachment = pendingAttachment,
                    onAttachClick = openAttachmentPicker,
                    onRemoveAttachment = viewModel::clearAttachment,
                    onOpenMenu = { viewModel.setMenuOpen(true) },
                    onOpenAiHub = viewModel::openSettings,
                    onStartVoice = requestVoiceStart,
                    onSendMessage = viewModel::sendMessage,
                    onRetryMessage = viewModel::retryLastMessage,
                    failoverNotice = chatFailoverNotice,
                    showPermissionsShortcut = showPermissionsShortcut,
                    onOpenPermissions = viewModel::openPermissions
                )

                VesperScreen.ActiveVoice -> ActiveVoiceScreen(
                    callState = callState,
                    inputAmplitude = inputAmplitude,
                    outputAmplitude = outputAmplitude,
                    isMuted = isMuted,
                    bargeInPulse = bargeInPulse,
                    outputVolume = config.outputVolume,
                    speechSpeed = config.speechSpeed,
                    onToggleMute = viewModel::toggleMute,
                    onVoiceOff = viewModel::endActiveVoiceSession,
                    onRetry = requestVoiceStart,
                    onVolumeChange = viewModel::setOutputVolume,
                    onSpeedChange = viewModel::setSpeechSpeed,
                    failoverNotice = voiceFailoverNotice
                )

                VesperScreen.Settings -> SettingsScreen(
                    onOpenAiHub = viewModel::openAiHub,
                    onOpenCustomApp = viewModel::openCustomApp,
                    onBack = viewModel::navigateBack
                )

                VesperScreen.CustomApp -> CustomAppScreen(
                    permissionsSummary = permissionsSummary,
                    diagnostics = diagnosticsSnapshot,
                    onRefreshDiagnostics = viewModel::refreshDiagnostics,
                    onOpenPermissions = viewModel::openPermissions,
                    onBack = viewModel::navigateBack
                )

                VesperScreen.Permissions -> PermissionsScreen(
                    summary = permissionsSummary,
                    onRefresh = viewModel::refreshPermissions,
                    onBack = viewModel::navigateBack
                )

                VesperScreen.AiHub -> AiHubScreen(
                    onOpenAiProvider = viewModel::openAiProvider,
                    onOpenVoiceStudio = viewModel::openVoiceStudio,
                    onBack = viewModel::navigateBack
                )

                VesperScreen.AiProvider -> AiProviderScreen(
                    config = config,
                    editingProfile = editingProfile,
                    editingApiKey = editingApiKey,
                    formResetToken = formResetToken,
                    cooldownSecondsByProvider = cooldownSeconds,
                    isDetectingModels = isDetectingModels,
                    isTestingConnection = isTestingConnection,
                    statusMessage = providerStatusMessage,
                    statusIsError = providerStatusIsError,
                    onDetectModels = viewModel::detectModels,
                    onSaveDirectProvider = viewModel::saveDirectProvider,
                    onDiscoverCustomModels = viewModel::discoverCustomModels,
                    onTestCustomConnection = viewModel::testCustomConnection,
                    onSaveCustomProvider = viewModel::saveCustomProvider,
                    onStartEditProvider = viewModel::startEditProvider,
                    onCancelEdit = viewModel::cancelEditProvider,
                    onToggleProviderEnabled = viewModel::toggleProviderEnabled,
                    onToggleProviderPin = viewModel::toggleProviderPin,
                    onDeleteProvider = viewModel::deleteProvider,
                    onUndoDeleteProvider = viewModel::undoDeleteProvider,
                    onBack = viewModel::navigateBack
                )

                VesperScreen.VoiceStudio -> VoiceStudioScreen(
                    activeVoiceId = config.selectedVoiceId,
                    previewState = previewState,
                    onSelectVoice = viewModel::selectVoice,
                    onPreviewVoice = viewModel::previewVoice,
                    onStopPreview = viewModel::stopPreview,
                    onBack = viewModel::navigateBack
                )
            }
        }

        // Slide-Out Menu Drawer overlay
        MenuDrawer(
            visible = isMenuOpen,
            sessions = sessions,
            activeSessionId = activeSessionId,
            onDismiss = { viewModel.setMenuOpen(false) },
            onNewChat = viewModel::newChat,
            onOpenSession = viewModel::openSession,
            onToggleSaveSession = viewModel::toggleSaveSession,
            onRenameSession = viewModel::renameSession,
            onDeleteSession = viewModel::deleteSession,
            onDeleteSessions = viewModel::deleteSessions,
            onUndoDeleteSessions = viewModel::undoDeleteSessions
        )

        pendingConfirmation?.let { confirm ->
            AlertDialog(
                onDismissRequest = { viewModel.resolveConfirmation(false) },
                containerColor = SlateSurface,
                title = {
                    Text(
                        text = confirm.title,
                        color = CrispWhite,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                text = {
                    Text(
                        text = confirm.detail,
                        color = CoolGrey
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = { viewModel.resolveConfirmation(true) },
                        modifier = Modifier.testTag("safety_confirm_allow_button")
                    ) {
                        Text(
                            text = stringResource(R.string.overlay_action_allow),
                            color = NeonCyan,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { viewModel.resolveConfirmation(false) },
                        modifier = Modifier.testTag("safety_confirm_cancel_button")
                    ) {
                        Text(
                            text = stringResource(R.string.overlay_action_cancel),
                            color = CoolGrey
                        )
                    }
                }
            )
        }

        pendingHandover?.let { handover ->
            AlertDialog(
                onDismissRequest = { viewModel.resolveHandover(false) },
                containerColor = SlateSurface,
                title = {
                    Text(
                        text = handover.title,
                        color = CrispWhite,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                text = {
                    Text(
                        text = handover.detail,
                        color = CoolGrey
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = { viewModel.resolveHandover(true) },
                        modifier = Modifier.testTag("handover_resume_button")
                    ) {
                        Text(
                            text = stringResource(R.string.overlay_action_resume),
                            color = NeonCyan,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { viewModel.resolveHandover(false) },
                        modifier = Modifier.testTag("handover_cancel_button")
                    ) {
                        Text(
                            text = stringResource(R.string.overlay_action_cancel),
                            color = CoolGrey
                        )
                    }
                }
            )
        }
    }
}
