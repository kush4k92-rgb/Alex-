package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.VesperViewModel
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VoiceCallScreen
import com.example.ui.screens.VoiceStudioSheet
import com.example.ui.theme.VesperTheme

private enum class AppDestination {
    VOICE_CALL,
    SETTINGS
}

class MainActivity : ComponentActivity() {

    private val viewModel: VesperViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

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

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val activeVoice by viewModel.activeVoice.collectAsStateWithLifecycle()
    val activePersona by viewModel.activePersona.collectAsStateWithLifecycle()
    val callState by viewModel.callState.collectAsStateWithLifecycle()
    val inputAmplitude by viewModel.inputAmplitude.collectAsStateWithLifecycle()
    val outputAmplitude by viewModel.outputAmplitude.collectAsStateWithLifecycle()
    val isMuted by viewModel.isMuted.collectAsStateWithLifecycle()
    val sessionSeconds by viewModel.sessionSeconds.collectAsStateWithLifecycle()
    val transcript by viewModel.transcript.collectAsStateWithLifecycle()
    val bargeInPulse by viewModel.bargeInPulse.collectAsStateWithLifecycle()
    val previewState by viewModel.previewState.collectAsStateWithLifecycle()
    val connectionTestResult by viewModel.connectionTestResult.collectAsStateWithLifecycle()
    val settingsFeedback by viewModel.settingsFeedback.collectAsStateWithLifecycle()

    var destination by rememberSaveable { mutableStateOf(AppDestination.VOICE_CALL) }
    var showVoiceStudio by remember { mutableStateOf(false) }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted && settings.hasActiveApiKey) {
            viewModel.startVoiceSession()
        }
    }

    val handlePrimaryCallAction = {
        if (callState.isActive) {
            viewModel.endVoiceSession()
        } else if (!hasMicPermission) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else if (!settings.hasActiveApiKey) {
            destination = AppDestination.SETTINGS
        } else {
            viewModel.startVoiceSession()
        }
    }

    when (destination) {
        AppDestination.VOICE_CALL -> {
            VoiceCallScreen(
                settings = settings,
                activeVoice = activeVoice,
                activePersona = activePersona,
                callState = callState,
                inputAmplitude = inputAmplitude,
                outputAmplitude = outputAmplitude,
                isMuted = isMuted,
                sessionSeconds = sessionSeconds,
                transcript = transcript,
                bargeInPulse = bargeInPulse,
                hasMicPermission = hasMicPermission,
                onPrimaryCallAction = handlePrimaryCallAction,
                onToggleMute = viewModel::toggleMute,
                onToggleTranscript = viewModel::toggleTranscript,
                onClearTranscript = viewModel::clearTranscript,
                onOpenVoiceStudio = { showVoiceStudio = true },
                onOpenSettings = {
                    viewModel.clearConnectionTestResult()
                    destination = AppDestination.SETTINGS
                },
                onDismissError = viewModel::dismissCallError,
                onRequestMicPermission = {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            )
        }

        AppDestination.SETTINGS -> {
            SettingsScreen(
                settings = settings,
                connectionTestResult = connectionTestResult,
                feedbackMessage = settingsFeedback,
                getMaskedKey = viewModel::getMaskedApiKey,
                onSelectProvider = viewModel::setProvider,
                onSelectModel = viewModel::setModel,
                onSaveApiKey = viewModel::saveApiKey,
                onClearApiKey = viewModel::clearApiKey,
                onTestConnection = viewModel::testConnection,
                onSelectPersona = viewModel::selectPersona,
                onSaveCustomContext = viewModel::setCustomContext,
                onToggleBargeIn = viewModel::setBargeInEnabled,
                onToggleAutoReconnect = viewModel::setAutoReconnect,
                onToggleTranscript = viewModel::setShowLiveTranscript,
                onSelectVadSensitivity = viewModel::setVadSensitivity,
                onClearFeedback = viewModel::clearSettingsFeedback,
                onBack = { destination = AppDestination.VOICE_CALL }
            )
        }
    }

    if (showVoiceStudio) {
        VoiceStudioSheet(
            activeVoiceId = activeVoice.id,
            provider = settings.provider,
            hasActiveApiKey = settings.hasActiveApiKey,
            previewState = previewState,
            onSelectVoice = { voice ->
                viewModel.selectVoice(voice)
            },
            onPreviewVoice = viewModel::previewVoice,
            onStopPreview = viewModel::stopPreview,
            onOpenSettings = {
                viewModel.clearConnectionTestResult()
                destination = AppDestination.SETTINGS
            },
            onDismiss = { showVoiceStudio = false }
        )
    }
}
