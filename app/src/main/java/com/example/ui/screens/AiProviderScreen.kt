package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.config.ApiMode
import com.example.core.config.AppConfig
import com.example.core.config.VoiceProvider
import com.example.core.personas.PersonaManager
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

/**
 * Screen 5A: AI Provider Configuration.
 * Strictly zero manual VAD, barge-in, reconnect, or debug toggles.
 */
@Composable
fun AiProviderScreen(
    config: AppConfig,
    isDetectingModels: Boolean,
    statusMessage: String?,
    statusIsError: Boolean,
    onDetectModels: (ApiMode, VoiceProvider, String, String) -> Unit,
    onSaveAndConnect: (ApiMode, VoiceProvider, String, String, String, String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    var apiMode by remember(config.apiMode) { mutableStateOf(config.apiMode) }
    var provider by remember(config.provider) { mutableStateOf(config.provider) }
    var baseUrl by remember(config.customBaseUrl) { mutableStateOf(config.customBaseUrl) }
    var apiKey by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var selectedModel by remember(config.provider, config.activeModel) {
        mutableStateOf(config.activeModel)
    }
    var selectedPersonaId by remember(config.selectedPersonaId) {
        mutableStateOf(config.selectedPersonaId)
    }

    var providerMenuOpen by remember { mutableStateOf(false) }
    var modelMenuOpen by remember { mutableStateOf(false) }
    var personaMenuOpen by remember { mutableStateOf(false) }

    val availableModels = remember(provider, config.detectedModels, selectedModel) {
        buildList {
            if (config.provider == provider && config.detectedModels.isNotEmpty()) {
                addAll(config.detectedModels)
            }
            addAll(provider.defaultModels)
            if (selectedModel.isNotBlank()) add(selectedModel)
        }.distinct()
    }
    val activePersona = remember(selectedPersonaId) { PersonaManager.findById(selectedPersonaId) }
    val hasSavedKey = if (apiMode == ApiMode.CUSTOM) config.hasCustomKey || (provider.id in config.savedKeyProviders)
        else (provider.id in config.savedKeyProviders)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NavyBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("ai_provider_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = CrispWhite
                )
            }
            Text(
                text = stringResource(R.string.ai_provider_title),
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
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Segmented Pill Toggle: Direct API | Custom API
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SlateSurface,
                border = BorderStroke(1.dp, SlateBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    ApiModeSegment(
                        label = stringResource(R.string.settings_direct_api),
                        selected = apiMode == ApiMode.DIRECT,
                        onClick = { apiMode = ApiMode.DIRECT },
                        testTag = "api_mode_direct",
                        modifier = Modifier.weight(1f)
                    )
                    ApiModeSegment(
                        label = stringResource(R.string.settings_custom_api),
                        selected = apiMode == ApiMode.CUSTOM,
                        onClick = { apiMode = ApiMode.CUSTOM },
                        testTag = "api_mode_custom",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Custom Base URL field
            AnimatedVisibility(visible = apiMode == ApiMode.CUSTOM) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FieldLabel(stringResource(R.string.settings_base_url))
                    DarkTextInputBox(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        placeholder = stringResource(R.string.settings_base_url_placeholder),
                        testTag = "custom_base_url_input"
                    )
                }
            }

            // Provider Dropdown (4 Providers)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel(stringResource(R.string.settings_provider))
                Box(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        onClick = { providerMenuOpen = true },
                        shape = RoundedCornerShape(16.dp),
                        color = SlateSurface,
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp)
                            .testTag("provider_dropdown")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(NavyBackground),
                                contentAlignment = Alignment.Center
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color.Transparent,
                                    border = BorderStroke(1.5.dp, NeonCyan),
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = provider.badgeLetter,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = NeonCyan
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Text(
                                text = provider.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                color = CrispWhite,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = CoolGrey
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = providerMenuOpen,
                        onDismissRequest = { providerMenuOpen = false },
                        modifier = Modifier.background(SlateSurfaceAlt)
                    ) {
                        VoiceProvider.entries.forEach { entry ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = entry.displayName,
                                        color = if (entry == provider) NeonCyan else CrispWhite
                                    )
                                },
                                onClick = {
                                    provider = entry
                                    selectedModel = config.selectedModelsByProvider[entry.id]
                                        ?.takeIf { it.isNotBlank() }
                                        ?: entry.defaultModel
                                    providerMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }

            // API Key Input (masked + eye toggle + one-tap clipboard paste)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel(stringResource(R.string.settings_api_key))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = SlateSurface,
                    border = BorderStroke(1.dp, SlateBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (apiKey.isEmpty()) {
                                Text(
                                    text = if (hasSavedKey) "••••••••••••••••••••"
                                        else provider.keyPlaceholder,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = CoolGrey
                                )
                            }
                            BasicTextField(
                                value = apiKey,
                                onValueChange = { apiKey = it },
                                singleLine = true,
                                visualTransformation = if (showKey) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                textStyle = MaterialTheme.typography.bodyLarge.copy(color = CrispWhite),
                                cursorBrush = SolidColor(NeonCyan),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("api_key_input")
                            )
                        }

                        IconButton(
                            onClick = { showKey = !showKey },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("toggle_api_key_visibility")
                        ) {
                            Icon(
                                imageVector = if (showKey) Icons.Outlined.VisibilityOff
                                    else Icons.Outlined.Visibility,
                                contentDescription = stringResource(R.string.cd_show_key),
                                tint = CrispWhite,
                                modifier = Modifier.size(21.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                val pasted = clipboard.getText()?.text?.trim().orEmpty()
                                if (pasted.isNotEmpty()) apiKey = pasted
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("paste_api_key_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentPaste,
                                contentDescription = stringResource(R.string.cd_paste_key),
                                tint = CrispWhite,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // Model label + Auto-Detect Refresh button + Dropdown
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FieldLabel(stringResource(R.string.settings_model))
                    IconButton(
                        onClick = { onDetectModels(apiMode, provider, baseUrl, apiKey) },
                        enabled = !isDetectingModels,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("detect_models_button")
                    ) {
                        if (isDetectingModels) {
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
                    Surface(
                        onClick = { modelMenuOpen = true },
                        shape = RoundedCornerShape(16.dp),
                        color = SlateSurface,
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp)
                            .testTag("model_dropdown")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = selectedModel.ifBlank {
                                    stringResource(R.string.settings_model_placeholder)
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (selectedModel.isNotBlank()) CrispWhite else CoolGrey,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = CoolGrey
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = modelMenuOpen,
                        onDismissRequest = { modelMenuOpen = false },
                        modifier = Modifier.background(SlateSurfaceAlt)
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

            // Persona Dropdown
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel(stringResource(R.string.settings_persona))
                Box(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        onClick = { personaMenuOpen = true },
                        shape = RoundedCornerShape(16.dp),
                        color = SlateSurface,
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp)
                            .testTag("persona_dropdown")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = activePersona.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = CrispWhite,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = CoolGrey
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = personaMenuOpen,
                        onDismissRequest = { personaMenuOpen = false },
                        modifier = Modifier.background(SlateSurfaceAlt)
                    ) {
                        PersonaManager.personas.forEach { p ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = p.title,
                                        color = if (p.id == selectedPersonaId) NeonCyan else CrispWhite
                                    )
                                },
                                onClick = {
                                    selectedPersonaId = p.id
                                    personaMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = !statusMessage.isNullOrBlank()) {
                statusMessage?.let { msg ->
                    val tint = if (statusIsError) CallRed else StatusGreen
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = tint.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, tint.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = tint,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Full-width cyan-to-blue gradient Save & Connect button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .shadow(
                        elevation = 14.dp,
                        shape = RoundedCornerShape(16.dp),
                        ambientColor = NeonCyan.copy(alpha = 0.35f),
                        spotColor = NeonCyan.copy(alpha = 0.35f)
                    )
                    .clip(RoundedCornerShape(16.dp))
                    .background(CyanBlueBrush)
                    .clickable {
                        onSaveAndConnect(
                            apiMode,
                            provider,
                            baseUrl,
                            apiKey,
                            selectedModel,
                            selectedPersonaId
                        )
                        apiKey = ""
                    }
                    .testTag("save_connect_button"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.settings_save_connect),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 17.sp
                    ),
                    color = NavyBackground
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun ApiModeSegment(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(15.dp))
            .then(if (selected) Modifier.background(CyanBlueBrush) else Modifier)
            .testTag(testTag)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = if (selected) CrispWhite else CoolGrey
        )
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = CoolGrey
    )
}

@Composable
private fun DarkTextInputBox(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SlateSurface,
        border = BorderStroke(1.dp, SlateBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyLarge,
                    color = CoolGrey
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = CrispWhite),
                cursorBrush = SolidColor(NeonCyan),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(testTag)
            )
        }
    }
}
