package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.personamanager.PersonaManager
import com.example.personamanager.PersonaProfile
import com.example.settingsstore.AppSettings
import com.example.settingsstore.VadSensitivity
import com.example.ui.theme.ChampagneBright
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneWash
import com.example.ui.theme.IvoryPrimary
import com.example.ui.theme.ObsidianBase
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianHairline
import com.example.ui.theme.ObsidianHairlineGold
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.SlateSecondary
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusGreen
import com.example.voiceengine.ConnectionTestResult
import com.example.voiceprofiles.VoiceProvider

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    connectionTestResult: ConnectionTestResult,
    feedbackMessage: String?,
    getMaskedKey: (VoiceProvider) -> String,
    onSelectProvider: (VoiceProvider) -> Unit,
    onSelectModel: (VoiceProvider, String) -> Unit,
    onSaveApiKey: (VoiceProvider, String) -> Unit,
    onClearApiKey: (VoiceProvider) -> Unit,
    onTestConnection: (VoiceProvider, String, String?) -> Unit,
    onSelectPersona: (PersonaProfile) -> Unit,
    onSaveCustomContext: (String) -> Unit,
    onToggleBargeIn: (Boolean) -> Unit,
    onToggleAutoReconnect: (Boolean) -> Unit,
    onToggleTranscript: (Boolean) -> Unit,
    onSelectVadSensitivity: (VadSensitivity) -> Unit,
    onClearFeedback: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    var apiKeyDraft by remember(settings.provider) { mutableStateOf("") }
    var showKeyText by remember { mutableStateOf(false) }
    var customModelDraft by remember(settings.provider, settings.activeModel) {
        mutableStateOf(settings.activeModel)
    }
    var contextDraft by remember(settings.customContext) { mutableStateOf(settings.customContext) }

    val maskedStoredKey = remember(
        settings.provider,
        settings.hasGeminiKey,
        settings.hasOpenAiKey
    ) {
        getMaskedKey(settings.provider)
    }

    LaunchedEffect(feedbackMessage) {
        if (feedbackMessage != null) {
            kotlinx.coroutines.delay(2600)
            onClearFeedback()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Top Navigation Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("settings_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_navigate_back),
                    tint = IvoryPrimary
                )
            }
            Column(modifier = Modifier.padding(start = 4.dp)) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = IvoryPrimary
                )
                Text(
                    text = stringResource(R.string.settings_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted
                )
            }
        }

        AnimatedVisibility(visible = feedbackMessage != null) {
            feedbackMessage?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = StatusGreen.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, StatusGreen.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = StatusGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = IvoryPrimary
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 620.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // 1. Voice Provider Section
                SettingsSectionCard(
                    title = "AI Voice Provider",
                    subtitle = "Switch seamlessly between native real-time WebSocket engines",
                    icon = Icons.Rounded.GraphicEq
                ) {
                    VoiceProvider.entries.forEach { provider ->
                        val selected = settings.provider == provider
                        val hasKey = if (provider == VoiceProvider.GEMINI_LIVE) {
                            settings.hasGeminiKey
                        } else {
                            settings.hasOpenAiKey
                        }
                        Surface(
                            onClick = { onSelectProvider(provider) },
                            shape = RoundedCornerShape(16.dp),
                            color = if (selected) ChampagneWash else ObsidianBase,
                            border = BorderStroke(
                                1.dp,
                                if (selected) ObsidianHairlineGold else ObsidianHairline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("provider_${provider.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = provider.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (selected) ChampagneBright else IvoryPrimary
                                        )
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(
                                                    if (hasKey) StatusGreen.copy(alpha = 0.14f)
                                                    else ObsidianElevated
                                                )
                                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = if (hasKey) "Key Saved" else "No Key",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (hasKey) StatusGreen else SlateMuted
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = provider.subtitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SlateSecondary
                                    )
                                }
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Active provider",
                                        tint = ChampagneGold,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "REALTIME MODEL",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        settings.provider.availableModels.forEach { modelId ->
                            val isSelected = settings.activeModel == modelId
                            Surface(
                                onClick = {
                                    customModelDraft = modelId
                                    onSelectModel(settings.provider, modelId)
                                },
                                shape = RoundedCornerShape(50),
                                color = if (isSelected) ChampagneWash else ObsidianBase,
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) ObsidianHairlineGold else ObsidianHairline
                                ),
                                modifier = Modifier.height(48.dp)
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = modelId,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isSelected) ChampagneBright else SlateSecondary
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Encrypted API Key Vault + One-Tap Live Test
                SettingsSectionCard(
                    title = "Secure API Key Vault",
                    subtitle = settings.provider.apiKeyHint,
                    icon = Icons.Rounded.Key
                ) {
                    if (maskedStoredKey.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(ObsidianBase)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "STORED SECURELY",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StatusGreen
                                )
                                Text(
                                    text = maskedStoredKey,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = IvoryPrimary
                                )
                            }
                            IconButton(
                                onClick = { onClearApiKey(settings.provider) },
                                modifier = Modifier.testTag("clear_api_key_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.action_clear_key),
                                    tint = StatusCoral
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = apiKeyDraft,
                        onValueChange = { apiKeyDraft = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("api_key_input"),
                        label = {
                            Text(
                                if (maskedStoredKey.isEmpty()) "Enter ${settings.provider.shortName} API Key"
                                else "Replace API Key"
                            )
                        },
                        placeholder = { Text(settings.provider.apiKeyPlaceholder) },
                        singleLine = true,
                        visualTransformation = if (showKeyText) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { showKeyText = !showKeyText }) {
                                Icon(
                                    imageVector = if (showKeyText) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = stringResource(R.string.cd_toggle_key_visibility),
                                    tint = SlateSecondary
                                )
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ChampagneGold,
                            unfocusedBorderColor = ObsidianHairline,
                            focusedLabelColor = ChampagneGold,
                            unfocusedLabelColor = SlateSecondary,
                            cursorColor = ChampagneGold,
                            focusedTextColor = IvoryPrimary,
                            unfocusedTextColor = IvoryPrimary
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                if (apiKeyDraft.isNotBlank()) {
                                    onSaveApiKey(settings.provider, apiKeyDraft)
                                    apiKeyDraft = ""
                                    showKeyText = false
                                }
                            },
                            enabled = apiKeyDraft.isNotBlank(),
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ChampagneGold,
                                contentColor = ObsidianVoid,
                                disabledContainerColor = ObsidianElevated,
                                disabledContentColor = SlateMuted
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("save_api_key_button")
                        ) {
                            Text(
                                text = stringResource(R.string.action_save_key),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                onTestConnection(
                                    settings.provider,
                                    customModelDraft.ifBlank { settings.activeModel },
                                    apiKeyDraft.takeIf { it.isNotBlank() }
                                )
                            },
                            enabled = connectionTestResult !is ConnectionTestResult.Testing,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, ObsidianHairlineGold),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ChampagneBright),
                            modifier = Modifier
                                .weight(1.3f)
                                .height(48.dp)
                                .testTag("test_connection_button")
                        ) {
                            if (connectionTestResult is ConnectionTestResult.Testing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = ChampagneGold
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Testing…")
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.NetworkCheck,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Test Connection",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }

                    // Connection Test Result Banner
                    AnimatedVisibility(
                        visible = connectionTestResult is ConnectionTestResult.Success ||
                            connectionTestResult is ConnectionTestResult.Failure
                    ) {
                        when (connectionTestResult) {
                            is ConnectionTestResult.Success -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(StatusGreen.copy(alpha = 0.14f))
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = StatusGreen,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = connectionTestResult.detail,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = StatusGreen
                                    )
                                }
                            }
                            is ConnectionTestResult.Failure -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(StatusCoral.copy(alpha = 0.14f))
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = StatusCoral,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = connectionTestResult.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = StatusCoral
                                    )
                                }
                            }
                            else -> Unit
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = SlateMuted,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.settings_security_note),
                            style = MaterialTheme.typography.bodyMedium,
                            color = SlateMuted
                        )
                    }
                }

                // 3. Expert Persona Engine (20–25 Years Experience)
                SettingsSectionCard(
                    title = "Expert Persona Engine",
                    subtitle = "20–25 years real-world maturity · English, Hindi & Hinglish",
                    icon = Icons.Rounded.AutoAwesome
                ) {
                    PersonaManager.personas.forEach { persona ->
                        val isSelected = settings.selectedPersonaId == persona.id
                        Surface(
                            onClick = { onSelectPersona(persona) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) ChampagneWash else ObsidianBase,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) ObsidianHairlineGold else ObsidianHairline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("persona_${persona.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = persona.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (isSelected) ChampagneBright else IvoryPrimary
                                        )
                                        Text(
                                            text = persona.yearsBadge,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ChampagneGold
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = persona.subtitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SlateSecondary
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Active persona",
                                        tint = ChampagneGold,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedTextField(
                        value = contextDraft,
                        onValueChange = {
                            contextDraft = it
                            onSaveCustomContext(it)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Custom Brief / Knowledge Hook (Optional)") },
                        placeholder = {
                            Text("e.g., My business sells B2B SaaS in India; prefer direct concise coaching.")
                        },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ChampagneGold,
                            unfocusedBorderColor = ObsidianHairline,
                            focusedLabelColor = ChampagneGold,
                            unfocusedLabelColor = SlateSecondary,
                            cursorColor = ChampagneGold,
                            focusedTextColor = IvoryPrimary,
                            unfocusedTextColor = IvoryPrimary
                        )
                    )
                }

                // 4. Live Audio & VAD Controls
                SettingsSectionCard(
                    title = "Conversation & VAD",
                    subtitle = "Hands-free interruption & connection resilience",
                    icon = Icons.Rounded.GraphicEq
                ) {
                    SettingsToggleRow(
                        title = "Instant Barge-In",
                        subtitle = "Stop AI playback the moment you begin speaking",
                        checked = settings.bargeInEnabled,
                        onCheckedChange = onToggleBargeIn,
                        testTag = "toggle_barge_in"
                    )
                    SettingsToggleRow(
                        title = "Auto-Reconnect",
                        subtitle = "Automatically recover dropped WebSocket sessions",
                        checked = settings.autoReconnect,
                        onCheckedChange = onToggleAutoReconnect,
                        testTag = "toggle_auto_reconnect"
                    )
                    SettingsToggleRow(
                        title = "Live Captions",
                        subtitle = "Show real-time transcript overlay on the voice screen",
                        checked = settings.showLiveTranscript,
                        onCheckedChange = onToggleTranscript,
                        testTag = "toggle_live_transcript"
                    )

                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "VAD SENSITIVITY",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VadSensitivity.entries.forEach { level ->
                            val selected = settings.vadSensitivity == level
                            Surface(
                                onClick = { onSelectVadSensitivity(level) },
                                shape = RoundedCornerShape(50),
                                color = if (selected) ChampagneWash else ObsidianBase,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) ObsidianHairlineGold else ObsidianHairline
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = level.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) ChampagneBright else SlateSecondary
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = ObsidianCard,
        border = BorderStroke(1.dp, ObsidianHairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(ChampagneWash),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = ChampagneGold,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = IvoryPrimary
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateMuted
                    )
                }
            }
            content()
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = IvoryPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = SlateMuted
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianVoid,
                checkedTrackColor = ChampagneGold,
                uncheckedThumbColor = SlateSecondary,
                uncheckedTrackColor = ObsidianBase,
                uncheckedBorderColor = ObsidianHairline
            )
        )
    }
}
