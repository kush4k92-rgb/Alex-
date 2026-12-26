package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.config.ApiMode
import com.example.core.config.AppConfig
import com.example.core.config.VoiceProvider
import com.example.core.personas.PersonaManager
import com.example.ui.SettingsActionState
import com.example.ui.theme.CallRed
import com.example.ui.theme.CoolGrey
import com.example.ui.theme.CrispWhite
import com.example.ui.theme.CyanBlueBrush
import com.example.ui.theme.NavyBackground
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceAlt
import com.example.ui.theme.StatusGreen
import kotlinx.coroutines.delay

@Composable
fun SettingsScreen(
    config: AppConfig,
    actionState: SettingsActionState,
    getSavedApiKey: (VoiceProvider, ApiMode) -> String,
    onDetectModels: (ApiMode, VoiceProvider, String, String) -> Unit,
    onSaveAndConnect: (ApiMode, VoiceProvider, String, String, String, String) -> Unit,
    onClearActionState: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current

    var apiMode by remember(config.apiMode) { mutableStateOf(config.apiMode) }
    var provider by remember(config.provider) { mutableStateOf(config.provider) }
    var baseUrl by remember(config.customBaseUrl) { mutableStateOf(config.customBaseUrl) }
    var apiKey by remember(provider, apiMode) { mutableStateOf(getSavedApiKey(provider, apiMode)) }
    var showKey by remember { mutableStateOf(false) }
    var selectedModel by remember(provider, config.geminiModel, config.openAiModel) {
        mutableStateOf(
            when (provider) {
                VoiceProvider.GOOGLE_GEMINI -> config.geminiModel
                VoiceProvider.OPENAI -> config.openAiModel
            }
        )
    }
    var selectedPersonaId by remember(config.selectedPersonaId) { mutableStateOf(config.selectedPersonaId) }

    var providerMenuOpen by remember { mutableStateOf(false) }
    var modelMenuOpen by remember { mutableStateOf(false) }
    var personaMenuOpen by remember { mutableStateOf(false) }

    val availableModels = remember(provider, config.detectedModels) {
        (config.detectedModels + provider.defaultModels).distinct()
    }
    val selectedPersona = remember(selectedPersonaId) { PersonaManager.findById(selectedPersonaId) }

    LaunchedEffect(config.detectedModels) {
        if (config.detectedModels.isNotEmpty() && selectedModel !in config.detectedModels) {
            selectedModel = config.detectedModels.first()
        }
    }

    LaunchedEffect(actionState) {
        if (actionState is SettingsActionState.Success) {
            delay(2600)
            onClearActionState()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NavyBackground)
            .statusBarsPadding()
            .imePadding()
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("settings_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = CrispWhite
                )
            }
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.SemiBold
                ),
                color = CrispWhite
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Segmented Pill Toggle: Direct API / Custom API
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(SlateSurface)
                    .border(1.dp, SlateBorder, RoundedCornerShape(16.dp))
                    .padding(4.dp)
            ) {
                ApiMode.entries.forEach { mode ->
                    val selected = apiMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .clip(RoundedCornerShape(12.dp))
                            .then(
                                if (selected) Modifier.background(CyanBlueBrush)
                                else Modifier.background(Color.Transparent)
                            )
                            .clickable { apiMode = mode }
                            .testTag("api_mode_${mode.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (selected) CrispWhite else CoolGrey
                        )
                    }
                }
            }

            // Custom API Base URL (revealed cleanly when Custom API is active)
            AnimatedVisibility(visible = apiMode == ApiMode.CUSTOM) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_base_url),
                        style = MaterialTheme.typography.titleSmall,
                        color = CoolGrey
                    )
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.settings_base_url_placeholder),
                                color = CoolGrey.copy(alpha = 0.6f)
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = settingsFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_base_url_input")
                    )
                }
            }

            // 1. Provider Dropdown
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.settings_provider),
                    style = MaterialTheme.typography.titleSmall,
                    color = CoolGrey
                )
                Box(modifier = Modifier.fillMaxWidth()) {
                    DropdownTriggerRow(
                        onClick = { providerMenuOpen = true },
                        testTag = "settings_provider_dropdown",
                        leading = {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(NavyBackground)
                                    .border(1.5.dp, NeonCyan, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = provider.badgeLetter,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = NeonCyan
                                )
                            }
                        },
                        label = provider.displayName,
                        isPlaceholder = false
                    )
                    DropdownMenu(
                        expanded = providerMenuOpen,
                        onDismissRequest = { providerMenuOpen = false },
                        containerColor = SlateSurfaceAlt
                    ) {
                        VoiceProvider.entries.forEach { item ->
                            DropdownMenuItem(
                                text = {
                                    Text(item.displayName, color = CrispWhite)
                                },
                                onClick = {
                                    provider = item
                                    providerMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }

            // 2. API Key Input (Show/Hide Eye + One-Tap Paste Clipboard)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.settings_api_key),
                    style = MaterialTheme.typography.titleSmall,
                    color = CoolGrey
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    placeholder = {
                        Text(
                            text = provider.keyPlaceholder,
                            color = CoolGrey.copy(alpha = 0.65f)
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { showKey = !showKey },
                                modifier = Modifier.testTag("settings_toggle_key_visibility")
                            ) {
                                Icon(
                                    imageVector = if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = stringResource(R.string.cd_show_key),
                                    tint = CoolGrey
                                )
                            }
                            IconButton(
                                onClick = {
                                    val pasted = clipboard.getText()?.text?.trim().orEmpty()
                                    if (pasted.isNotEmpty()) apiKey = pasted
                                },
                                modifier = Modifier.testTag("settings_paste_key")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentPaste,
                                    contentDescription = stringResource(R.string.cd_paste_key),
                                    tint = CoolGrey
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    colors = settingsFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_api_key_input")
                )
            }

            // 3. Model Auto-Detect + Dropdown
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.settings_model),
                        style = MaterialTheme.typography.titleSmall,
                        color = CoolGrey
                    )
                    IconButton(
                        onClick = { onDetectModels(apiMode, provider, baseUrl, apiKey) },
                        enabled = actionState !is SettingsActionState.DetectingModels,
                        modifier = Modifier.testTag("settings_detect_models")
                    ) {
                        if (actionState is SettingsActionState.DetectingModels) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = NeonCyan
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.cd_detect_models),
                                tint = NeonCyan,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
                Box(modifier = Modifier.fillMaxWidth()) {
                    DropdownTriggerRow(
                        onClick = { modelMenuOpen = true },
                        testTag = "settings_model_dropdown",
                        label = selectedModel.ifBlank { stringResource(R.string.settings_model_placeholder) },
                        isPlaceholder = selectedModel.isBlank()
                    )
                    DropdownMenu(
                        expanded = modelMenuOpen,
                        onDismissRequest = { modelMenuOpen = false },
                        containerColor = SlateSurfaceAlt
                    ) {
                        availableModels.forEach { modelId ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = modelId,
                                        color = if (modelId == selectedModel) NeonCyan else CrispWhite
                                    )
                                },
                                onClick = {
                                    selectedModel = modelId
                                    modelMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }

            // 4. Persona Dropdown
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.settings_persona),
                    style = MaterialTheme.typography.titleSmall,
                    color = CoolGrey
                )
                Box(modifier = Modifier.fillMaxWidth()) {
                    DropdownTriggerRow(
                        onClick = { personaMenuOpen = true },
                        testTag = "settings_persona_dropdown",
                        label = selectedPersona.title,
                        isPlaceholder = false
                    )
                    DropdownMenu(
                        expanded = personaMenuOpen,
                        onDismissRequest = { personaMenuOpen = false },
                        containerColor = SlateSurfaceAlt
                    ) {
                        PersonaManager.personas.forEach { persona ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = persona.title,
                                        color = if (persona.id == selectedPersonaId) NeonCyan else CrispWhite
                                    )
                                },
                                onClick = {
                                    selectedPersonaId = persona.id
                                    personaMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }

            // Inline Save/Detect Status Feedback
            AnimatedVisibility(
                visible = actionState is SettingsActionState.Success || actionState is SettingsActionState.Error
            ) {
                when (actionState) {
                    is SettingsActionState.Success -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = StatusGreen.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, StatusGreen.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = actionState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = StatusGreen,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                    is SettingsActionState.Error -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CallRed.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, CallRed.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = actionState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = CallRed,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                    else -> Unit
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Primary Full-Width Save & Connect Button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(CyanBlueBrush)
            ) {
                Button(
                    onClick = {
                        onSaveAndConnect(
                            apiMode,
                            provider,
                            baseUrl,
                            apiKey,
                            selectedModel,
                            selectedPersonaId
                        )
                    },
                    enabled = actionState !is SettingsActionState.Saving,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.Transparent,
                        contentColor = CrispWhite,
                        disabledContainerColor = Color.Transparent,
                        disabledContentColor = CrispWhite.copy(alpha = 0.7f)
                    ),
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("settings_save_connect_button")
                ) {
                    if (actionState is SettingsActionState.Saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = CrispWhite
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Connecting...",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.settings_save_connect),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun DropdownTriggerRow(
    onClick: () -> Unit,
    testTag: String,
    label: String,
    isPlaceholder: Boolean,
    leading: (@Composable () -> Unit)? = null
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = SlateSurface,
        border = BorderStroke(1.dp, SlateBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (leading != null) leading()
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isPlaceholder) CoolGrey.copy(alpha = 0.65f) else CrispWhite
                )
            }
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = CoolGrey
            )
        }
    }
}

@Composable
private fun settingsFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = SlateSurface,
    unfocusedContainerColor = SlateSurface,
    focusedBorderColor = NeonCyan,
    unfocusedBorderColor = SlateBorder,
    cursorColor = NeonCyan,
    focusedTextColor = CrispWhite,
    unfocusedTextColor = CrispWhite
)
