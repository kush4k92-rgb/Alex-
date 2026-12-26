package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.ChampagneBright
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneWash
import com.example.ui.theme.FemaleRoseGold
import com.example.ui.theme.IvoryPrimary
import com.example.ui.theme.MaleSlateBlue
import com.example.ui.theme.ObsidianBase
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianHairline
import com.example.ui.theme.ObsidianHairlineGold
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.SlateSecondary
import com.example.ui.theme.StatusCoral
import com.example.voiceengine.PreviewState
import com.example.voiceprofiles.VoiceGender
import com.example.voiceprofiles.VoiceProfile
import com.example.voiceprofiles.VoiceProvider
import com.example.voiceprofiles.VoiceRegistry

private enum class VoiceFilter(val label: String) {
    ALL("All (10)"),
    MALE("Male (5)"),
    FEMALE("Female (5)")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceStudioSheet(
    activeVoiceId: String,
    provider: VoiceProvider,
    hasActiveApiKey: Boolean,
    previewState: PreviewState,
    onSelectVoice: (VoiceProfile) -> Unit,
    onPreviewVoice: (VoiceProfile) -> Unit,
    onStopPreview: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedFilter by remember { mutableStateOf(VoiceFilter.ALL) }

    DisposableEffect(Unit) {
        onDispose { onStopPreview() }
    }

    val filteredVoices = remember(selectedFilter) {
        when (selectedFilter) {
            VoiceFilter.ALL -> VoiceRegistry.voices
            VoiceFilter.MALE -> VoiceRegistry.maleVoices
            VoiceFilter.FEMALE -> VoiceRegistry.femaleVoices
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            onStopPreview()
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = ObsidianBase,
        contentColor = IvoryPrimary,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 6.dp)
                    .size(width = 40.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(ObsidianHairline)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .navigationBarsPadding()
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.studio_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = IvoryPrimary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${provider.shortName} · ${stringResource(R.string.studio_subtitle)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = ChampagneGold
                    )
                }
                IconButton(
                    onClick = {
                        onStopPreview()
                        onDismiss()
                    },
                    modifier = Modifier.testTag("close_voice_studio_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close_sheet),
                        tint = SlateSecondary
                    )
                }
            }

            // Missing API Key inline prompt for real API previews
            if (!hasActiveApiKey) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ObsidianCard,
                    border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            tint = ChampagneGold,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Add your ${provider.shortName} key to audition live neural previews.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SlateSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                onStopPreview()
                                onDismiss()
                                onOpenSettings()
                            }
                        ) {
                            Text("Add Key", color = ChampagneBright)
                        }
                    }
                }
            }

            // Filter Pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VoiceFilter.entries.forEach { filter ->
                    val isSelected = selectedFilter == filter
                    Surface(
                        onClick = { selectedFilter = filter },
                        shape = RoundedCornerShape(50),
                        color = if (isSelected) ChampagneWash else ObsidianCard,
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) ObsidianHairlineGold else ObsidianHairline
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("voice_filter_${filter.name.lowercase()}")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = filter.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isSelected) ChampagneBright else SlateSecondary
                            )
                        }
                    }
                }
            }

            // Voice Cards
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filteredVoices, key = { it.id }) { voice ->
                    val isSelected = voice.id == activeVoiceId
                    val isLoading = previewState is PreviewState.Loading && previewState.voiceId == voice.id
                    val isPlaying = previewState is PreviewState.Playing && previewState.voiceId == voice.id
                    val playingAmp = if (isPlaying) (previewState as PreviewState.Playing).amplitude else 0f
                    val errorMsg = (previewState as? PreviewState.Error)
                        ?.takeIf { it.voiceId == voice.id }
                        ?.message

                    VoiceProfileCard(
                        voice = voice,
                        provider = provider,
                        isSelected = isSelected,
                        isLoadingPreview = isLoading,
                        isPlayingPreview = isPlaying,
                        playingAmplitude = playingAmp,
                        previewError = errorMsg,
                        onSelect = { onSelectVoice(voice) },
                        onPreviewToggle = { onPreviewVoice(voice) }
                    )
                }
                item {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun VoiceProfileCard(
    voice: VoiceProfile,
    provider: VoiceProvider,
    isSelected: Boolean,
    isLoadingPreview: Boolean,
    isPlayingPreview: Boolean,
    playingAmplitude: Float,
    previewError: String?,
    onSelect: () -> Unit,
    onPreviewToggle: () -> Unit
) {
    val genderColor = if (voice.gender == VoiceGender.MALE) MaleSlateBlue else FemaleRoseGold
    val apiVoiceId = voice.providerVoiceId(provider)

    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(20.dp),
        color = if (isSelected) ObsidianElevated else ObsidianCard,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) ChampagneGold.copy(alpha = 0.72f) else ObsidianHairline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("voice_card_${voice.id}")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = voice.name,
                            style = MaterialTheme.typography.headlineSmall,
                            color = IvoryPrimary
                        )
                        // Gender pill
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(genderColor.copy(alpha = 0.14f))
                                .border(1.dp, genderColor.copy(alpha = 0.3f), RoundedCornerShape(50))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = voice.gender.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = genderColor
                            )
                        }
                        // Real API Voice ID badge
                        Text(
                            text = "ID: $apiVoiceId",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = "${voice.archetype}  ·  ${voice.toneTag}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                        color = ChampagneGold
                    )
                }

                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Selected voice",
                        tint = ChampagneGold,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = voice.description,
                style = MaterialTheme.typography.bodyMedium,
                color = SlateSecondary
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onPreviewToggle,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(
                        1.dp,
                        if (isPlayingPreview) ChampagneGold else ObsidianHairline
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (isPlayingPreview) ChampagneWash else Color.Transparent,
                        contentColor = if (isPlayingPreview) ChampagneBright else IvoryPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("preview_voice_${voice.id}")
                ) {
                    when {
                        isLoadingPreview -> {
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                strokeWidth = 2.dp,
                                color = ChampagneGold
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Fetching…",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        isPlayingPreview -> {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = ChampagneBright
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            MiniEqualizerBars(amplitude = playingAmplitude)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.action_stop_preview),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        else -> {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                                tint = ChampagneGold
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_preview_voice),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }

                Text(
                    text = voice.pitchStyle,
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }

            AnimatedVisibility(visible = previewError != null) {
                previewError?.let { msg ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(StatusCoral.copy(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = StatusCoral,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = StatusCoral
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniEqualizerBars(amplitude: Float) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(14.dp)
    ) {
        val heights = listOf(0.55f, 1.0f, 0.7f, 0.85f)
        heights.forEachIndexed { idx, mult ->
            val h = (4f + (amplitude.coerceIn(0.15f, 1f) * 10f * mult)).dp
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(if (idx % 2 == 0) h else (h * 0.85f).coerceAtLeast(4.dp))
                    .clip(RoundedCornerShape(2.dp))
                    .background(ChampagneBright)
            )
        }
    }
}
