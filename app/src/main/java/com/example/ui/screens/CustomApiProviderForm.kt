package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.config.AppConfig
import com.example.core.config.CustomApiProtocol
import com.example.core.config.CustomHeader
import com.example.ui.theme.CallRed
import com.example.ui.theme.CoolGrey
import com.example.ui.theme.CrispWhite
import com.example.ui.theme.CyanGlowBorder
import com.example.ui.theme.CyanGlowWash
import com.example.ui.theme.MutedGrey
import com.example.ui.theme.NavyNavBar
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.StatusGreen
import kotlin.math.roundToInt

/**
 * Minimalist dark-navy + neon-cyan Custom API / Third-Party "Add Provider" form.
 * Supports optional empty API Key (local Ollama/LM Studio/vLLM), manual or discovered Model ID,
 * API Protocol auto-detection, collapsible Advanced API Configuration, and live Test / Save buttons.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomApiProviderForm(
    config: AppConfig,
    isDiscoveringModels: Boolean,
    isTestingConnection: Boolean,
    statusMessage: String?,
    statusIsError: Boolean,
    onDiscoverModels: (baseUrl: String, apiKey: String, protocol: CustomApiProtocol, headers: List<CustomHeader>, timeoutSec: Int) -> Unit,
    onTestConnection: (baseUrl: String, apiKey: String, protocol: CustomApiProtocol, modelId: String, headers: List<CustomHeader>, timeoutSec: Int) -> Unit,
    onSaveCustomConfig: (
        baseUrl: String,
        apiKey: String,
        clearKeyIfBlank: Boolean,
        modelId: String,
        protocol: CustomApiProtocol,
        headers: List<CustomHeader>,
        timeoutSec: Int,
        voiceEndpointOverride: String
    ) -> Unit
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    var apiKey by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var userClearedSavedKey by remember { mutableStateOf(false) }
    var baseUrl by remember(config.customBaseUrl) { mutableStateOf(config.customBaseUrl) }
    var modelId by remember(config.customModelId) { mutableStateOf(config.customModelId) }
    var protocol by remember(config.customProtocol) { mutableStateOf(config.customProtocol) }
    var advancedExpanded by remember { mutableStateOf(false) }
    var timeoutSeconds by remember(config.customTimeoutSeconds) {
        mutableIntStateOf(
            config.customTimeoutSeconds.coerceIn(
                AppConfig.MIN_CUSTOM_TIMEOUT_SEC,
                AppConfig.MAX_CUSTOM_TIMEOUT_SEC
            )
        )
    }
    var voiceEndpointOverride by remember(config.customVoiceEndpointOverride) {
        mutableStateOf(config.customVoiceEndpointOverride)
    }
    val headers = remember(config.customHeaders) {
        mutableStateListOf<CustomHeader>().apply { addAll(config.customHeaders) }
    }

    var modelSheetOpen by remember { mutableStateOf(false) }
    var protocolSheetOpen by remember { mutableStateOf(false) }

    val discoveredModels = config.customDetectedModels
    LaunchedEffect(discoveredModels) {
        if (discoveredModels.isNotEmpty() && modelId.isBlank()) {
            modelId = discoveredModels.first()
        }
    }

    val hasSavedCustomKey = config.hasCustomKey && !userClearedSavedKey
    val canTest = baseUrl.isNotBlank() && !isTestingConnection
    val canSave = baseUrl.isNotBlank() && modelId.isNotBlank()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // 1. API Key (Optional)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_api_key),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = CrispWhite
                )
                Text(
                    text = stringResource(R.string.custom_optional),
                    style = MaterialTheme.typography.bodyLarge,
                    color = CoolGrey
                )
            }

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
                    Icon(
                        imageVector = Icons.Outlined.VpnKey,
                        contentDescription = null,
                        tint = CoolGrey,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (apiKey.isEmpty()) {
                            Text(
                                text = if (hasSavedCustomKey) "••••••••••••••••"
                                    else stringResource(R.string.custom_api_key_placeholder),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MutedGrey,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = apiKey,
                            onValueChange = {
                                val cleaned = it.replace("\n", "").replace("\r", "")
                                apiKey = cleaned
                                if (cleaned.isNotEmpty()) userClearedSavedKey = false
                            },
                            singleLine = true,
                            maxLines = 1,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                autoCorrectEnabled = false
                            ),
                            visualTransformation = if (showKey) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = CrispWhite),
                            cursorBrush = SolidColor(NeonCyan),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_api_key_input")
                        )
                    }

                    IconButton(
                        onClick = { showKey = !showKey },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("custom_toggle_key_visibility")
                    ) {
                        Icon(
                            imageVector = if (showKey) Icons.Outlined.VisibilityOff
                                else Icons.Outlined.Visibility,
                            contentDescription = stringResource(R.string.cd_show_key),
                            tint = CrispWhite,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            val pasted = clipboard.getText()?.text?.trim()
                                ?.replace("\n", "")?.replace("\r", "").orEmpty()
                            if (pasted.isNotEmpty()) {
                                apiKey = pasted
                                userClearedSavedKey = false
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("custom_paste_key_button")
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

        // 2. Base URL
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.settings_base_url),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                color = CrispWhite
            )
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
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = null,
                        tint = CoolGrey,
                        modifier = Modifier.size(21.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (baseUrl.isEmpty()) {
                            Text(
                                text = stringResource(R.string.custom_base_url_placeholder),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MutedGrey,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = baseUrl,
                            onValueChange = { baseUrl = it.replace("\n", "").replace("\r", "") },
                            singleLine = true,
                            maxLines = 1,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                autoCorrectEnabled = false
                            ),
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = CrispWhite),
                            cursorBrush = SolidColor(NeonCyan),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_base_url_input")
                        )
                    }
                }
            }
        }

        // 3. Model ID (dropdown chevron + cyan refresh right, editable input field below)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.custom_model_id),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = CrispWhite
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { modelSheetOpen = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("custom_model_picker_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.cd_open_model_list),
                            tint = CoolGrey,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            onDiscoverModels(
                                baseUrl,
                                apiKey,
                                protocol,
                                headers.toList(),
                                timeoutSeconds
                            )
                        },
                        enabled = !isDiscoveringModels,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("custom_discover_models_button")
                    ) {
                        if (isDiscoveringModels) {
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
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SlateSurface,
                border = BorderStroke(1.dp, SlateBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (modelId.isEmpty()) {
                        Text(
                            text = stringResource(R.string.custom_model_id_placeholder),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MutedGrey,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = modelId,
                        onValueChange = { modelId = it.replace("\n", "").replace("\r", "") },
                        singleLine = true,
                        maxLines = 1,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = CrispWhite),
                        cursorBrush = SolidColor(NeonCyan),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_model_id_input")
                    )
                }
            }
        }

        // 4. API Protocol selector
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.custom_api_protocol),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                color = CrispWhite
            )
            Surface(
                onClick = { protocolSheetOpen = true },
                shape = RoundedCornerShape(16.dp),
                color = SlateSurface,
                border = BorderStroke(1.dp, SlateBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .testTag("custom_protocol_selector")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Layers,
                        contentDescription = null,
                        tint = CoolGrey,
                        modifier = Modifier.size(21.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = protocol.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = CrispWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = CoolGrey
                    )
                }
            }
        }

        // 5. Collapsible Advanced API Configuration card (collapsed by default)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SlateSurface,
            border = BorderStroke(1.dp, if (advancedExpanded) CyanGlowBorder.copy(alpha = 0.55f) else SlateBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .clickable { advancedExpanded = !advancedExpanded }
                        .padding(horizontal = 16.dp)
                        .testTag("custom_advanced_toggle"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = null,
                        tint = if (advancedExpanded) NeonCyan else CoolGrey,
                        modifier = Modifier.size(21.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.custom_advanced_config),
                        style = MaterialTheme.typography.titleMedium,
                        color = CrispWhite,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = if (advancedExpanded) Icons.Rounded.KeyboardArrowUp
                            else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = CoolGrey
                    )
                }

                AnimatedVisibility(visible = advancedExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Request Timeout (15s–60s)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.custom_timeout_label),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = CoolGrey
                                )
                                Text(
                                    text = "${timeoutSeconds}s",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = NeonCyan
                                )
                            }
                            Slider(
                                value = timeoutSeconds.toFloat(),
                                onValueChange = { timeoutSeconds = it.roundToInt().coerceIn(15, 60) },
                                valueRange = 15f..60f,
                                colors = SliderDefaults.colors(
                                    thumbColor = NeonCyan,
                                    activeTrackColor = NeonCyan,
                                    inactiveTrackColor = SlateBorder
                                ),
                                modifier = Modifier.testTag("custom_timeout_slider")
                            )
                        }

                        // Optional Voice/TTS Endpoint Override
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = stringResource(R.string.custom_voice_override_label),
                                style = MaterialTheme.typography.bodyMedium,
                                color = CoolGrey
                            )
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = NavyNavBar,
                                border = BorderStroke(1.dp, SlateBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (voiceEndpointOverride.isEmpty()) {
                                        Text(
                                            text = "https://api.openai.com/v1",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MutedGrey,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    BasicTextField(
                                        value = voiceEndpointOverride,
                                        onValueChange = { voiceEndpointOverride = it.replace("\n", "").replace("\r", "") },
                                        singleLine = true,
                                        maxLines = 1,
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = CrispWhite),
                                        cursorBrush = SolidColor(NeonCyan),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("custom_voice_override_input")
                                    )
                                }
                            }
                        }

                        // Custom Headers
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.custom_headers_label),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = CoolGrey
                                )
                                TextButton(
                                    onClick = { headers.add(CustomHeader()) },
                                    modifier = Modifier.testTag("custom_add_header_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        tint = NeonCyan,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.custom_add_header),
                                        color = NeonCyan,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }

                            headers.forEachIndexed { index, header ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    HeaderTextField(
                                        value = header.key,
                                        placeholder = "Header",
                                        onValueChange = { headers[index] = header.copy(key = it) },
                                        modifier = Modifier.weight(0.9f)
                                    )
                                    HeaderTextField(
                                        value = header.value,
                                        placeholder = "Value",
                                        onValueChange = { headers[index] = header.copy(value = it) },
                                        modifier = Modifier.weight(1.1f)
                                    )
                                    IconButton(
                                        onClick = { headers.removeAt(index) },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = stringResource(R.string.cd_remove_header),
                                            tint = CoolGrey,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Status / Latency / HTTP Error Banner
        AnimatedVisibility(visible = !statusMessage.isNullOrBlank()) {
            statusMessage?.let { msg ->
                val tint = if (statusIsError) CallRed else StatusGreen
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = tint.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, tint.copy(alpha = 0.42f)),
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

        // Bottom Action Row: 2 Equal-Width Rounded Buttons Side by Side (Test | Save)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                onClick = {
                    if (canTest) {
                        onTestConnection(
                            baseUrl,
                            apiKey,
                            protocol,
                            modelId,
                            headers.toList(),
                            timeoutSeconds
                        )
                    }
                },
                enabled = canTest,
                shape = RoundedCornerShape(16.dp),
                color = SlateSurface,
                border = BorderStroke(1.dp, if (canTest) CyanGlowBorder.copy(alpha = 0.55f) else SlateBorder),
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp)
                    .testTag("custom_test_button")
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    if (isTestingConnection) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = NeonCyan
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Science,
                            contentDescription = null,
                            tint = if (canTest) CrispWhite else MutedGrey,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.custom_test_button),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Medium,
                            fontSize = 16.sp
                        ),
                        color = if (canTest) CrispWhite else MutedGrey
                    )
                }
            }

            Surface(
                onClick = {
                    if (canSave) {
                        onSaveCustomConfig(
                            baseUrl,
                            apiKey,
                            apiKey.isBlank() && CustomApiProtocol.isLocalEndpoint(baseUrl),
                            modelId,
                            protocol,
                            headers.toList(),
                            timeoutSeconds,
                            voiceEndpointOverride
                        )
                        apiKey = ""
                    }
                },
                enabled = canSave,
                shape = RoundedCornerShape(16.dp),
                color = SlateSurface,
                border = BorderStroke(1.dp, if (canSave) CyanGlowBorder else SlateBorder),
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp)
                    .testTag("custom_save_button")
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Save,
                        contentDescription = null,
                        tint = if (canSave) CrispWhite else MutedGrey,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.custom_save_button),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Medium,
                            fontSize = 16.sp
                        ),
                        color = if (canSave) CrispWhite else MutedGrey
                    )
                }
            }
        }
    }

    // Bottom Sheet: Discovered Model IDs
    if (modelSheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { modelSheetOpen = false },
            sheetState = sheetState,
            containerColor = NavyNavBar,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.custom_model_id),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = CrispWhite
                    )
                    Text(
                        text = "${discoveredModels.size} found",
                        style = MaterialTheme.typography.labelLarge,
                        color = CoolGrey
                    )
                }

                if (discoveredModels.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = SlateSurface,
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.custom_no_models_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = CoolGrey,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp)
                            .testTag("custom_model_sheet_list"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(discoveredModels, key = { it }) { id ->
                            val isSelected = id == modelId
                            Surface(
                                onClick = {
                                    modelId = id
                                    modelSheetOpen = false
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) CyanGlowWash else SlateSurface,
                                border = BorderStroke(1.dp, if (isSelected) CyanGlowBorder else SlateBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = id,
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                        ),
                                        color = if (isSelected) NeonCyan else CrispWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isSelected) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = NeonCyan,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }

    // Bottom Sheet: API Protocol Picker
    if (protocolSheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { protocolSheetOpen = false },
            sheetState = sheetState,
            containerColor = NavyNavBar,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.custom_api_protocol),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = CrispWhite
                )
                CustomApiProtocol.entries.forEach { option ->
                    val isSelected = option == protocol
                    Surface(
                        onClick = {
                            protocol = option
                            protocolSheetOpen = false
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) CyanGlowWash else SlateSurface,
                        border = BorderStroke(1.dp, if (isSelected) CyanGlowBorder else SlateBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("protocol_option_${option.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (isSelected) NeonCyan else CrispWhite
                                )
                                Text(
                                    text = option.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CoolGrey
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = NeonCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun HeaderTextField(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = NavyNavBar,
        border = BorderStroke(1.dp, SlateBorder),
        modifier = modifier.height(44.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedGrey,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = value,
                onValueChange = { onValueChange(it.replace("\n", "").replace("\r", "")) },
                singleLine = true,
                maxLines = 1,
                textStyle = MaterialTheme.typography.bodySmall.copy(color = CrispWhite),
                cursorBrush = SolidColor(NeonCyan),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
