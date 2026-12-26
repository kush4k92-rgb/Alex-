package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.sessions.SessionRecord
import com.example.ui.VesperViewModel
import com.example.ui.components.SessionDetailSheet
import com.example.ui.components.VesperBottomNavBar
import com.example.ui.components.VesperTab
import com.example.ui.screens.HubScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VoiceCallScreen
import com.example.ui.screens.VoiceStudioScreen
import com.example.ui.theme.NavyBackground
import com.example.ui.theme.VesperTheme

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

    val config by viewModel.config.collectAsStateWithLifecycle()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val activeVoice by viewModel.activeVoice.collectAsStateWithLifecycle()
    val activePersona by viewModel.activePersona.collectAsStateWithLifecycle()
    val callState by viewModel.callState.collectAsStateWithLifecycle()
    val inputAmplitude by viewModel.inputAmplitude.collectAsStateWithLifecycle()
    val outputAmplitude by viewModel.outputAmplitude.collectAsStateWithLifecycle()
    val isMuted by viewModel.isMuted.collectAsStateWithLifecycle()
    val transcript by viewModel.transcript.collectAsStateWithLifecycle()
    val bargeInPulse by viewModel.bargeInPulse.collectAsStateWithLifecycle()
    val previewState by viewModel.previewState.collectAsStateWithLifecycle()
    val settingsAction by viewModel.settingsAction.collectAsStateWithLifecycle()

    var activeTab by rememberSaveable { mutableStateOf(VesperTab.HUB) }
    var selectedSession by remember { mutableStateOf<SessionRecord?>(null) }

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
        if (granted && config.isConfigured) {
            activeTab = VesperTab.CALL
            viewModel.startVoiceSession()
        }
    }

    val startOrToggleCall = {
        if (callState.isActive) {
            viewModel.endVoiceSession()
        } else if (!hasMicPermission) {
            activeTab = VesperTab.CALL
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else if (!config.isConfigured) {
            viewModel.clearSettingsAction()
            activeTab = VesperTab.SETTINGS
        } else {
            activeTab = VesperTab.CALL
            viewModel.startVoiceSession()
        }
    }

    if (activeTab != VesperTab.HUB) {
        BackHandler {
            viewModel.stopPreview()
            activeTab = VesperTab.HUB
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NavyBackground)
    ) {
        Box(modifier = Modifier.weight(1f)) {
            when (activeTab) {
                VesperTab.HUB -> {
                    HubScreen(
                        activeVoiceName = activeVoice.name,
                        activePersonaTitle = activePersona.title,
                        sessions = sessions,
                        onStartVoiceCall = startOrToggleCall,
                        onOpenVoiceStudio = { activeTab = VesperTab.VOICES },
                        onOpenPersonaSettings = {
                            viewModel.clearSettingsAction()
                            activeTab = VesperTab.SETTINGS
                        },
                        onOpenSettings = {
                            viewModel.clearSettingsAction()
                            activeTab = VesperTab.SETTINGS
                        },
                        onSelectSession = { selectedSession = it }
                    )
                }

                VesperTab.CALL -> {
                    VoiceCallScreen(
                        activeVoiceName = activeVoice.name,
                        activePersonaTitle = activePersona.title,
                        callState = callState,
                        inputAmplitude = inputAmplitude,
                        outputAmplitude = outputAmplitude,
                        isMuted = isMuted,
                        showCaptions = config.showLiveCaptions,
                        transcript = transcript,
                        bargeInPulse = bargeInPulse,
                        onPrimaryCallAction = startOrToggleCall,
                        onToggleMute = viewModel::toggleMute,
                        onToggleCaptions = viewModel::toggleCaptions,
                        onOpenVoices = { activeTab = VesperTab.VOICES },
                        onOpenSettings = {
                            viewModel.clearSettingsAction()
                            activeTab = VesperTab.SETTINGS
                        }
                    )
                }

                VesperTab.VOICES -> {
                    VoiceStudioScreen(
                        activeVoiceId = activeVoice.id,
                        previewState = previewState,
                        onSelectVoice = viewModel::selectVoice,
                        onPreviewVoice = viewModel::previewVoice,
                        onStopPreview = viewModel::stopPreview,
                        onBack = { activeTab = VesperTab.HUB }
                    )
                }

                VesperTab.SETTINGS -> {
                    SettingsScreen(
                        config = config,
                        actionState = settingsAction,
                        getSavedApiKey = viewModel::getSavedApiKey,
                        onDetectModels = viewModel::detectModels,
                        onSaveAndConnect = viewModel::saveAndConnect,
                        onClearActionState = viewModel::clearSettingsAction,
                        onBack = { activeTab = VesperTab.HUB }
                    )
                }
            }
        }

        VesperBottomNavBar(
            activeTab = activeTab,
            onSelectTab = { tab ->
                if (activeTab == VesperTab.VOICES && tab != VesperTab.VOICES) {
                    viewModel.stopPreview()
                }
                if (tab == VesperTab.SETTINGS) {
                    viewModel.clearSettingsAction()
                }
                activeTab = tab
            }
        )
    }

    selectedSession?.let { session ->
        SessionDetailSheet(
            session = session,
            onDelete = {
                viewModel.deleteSession(session.id)
                selectedSession = null
            },
            onDismiss = { selectedSession = null }
        )
    }
}
