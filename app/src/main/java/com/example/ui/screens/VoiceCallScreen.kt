package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.ClosedCaptionDisabled
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.personamanager.PersonaProfile
import com.example.settingsstore.AppSettings
import com.example.ui.components.StatusPill
import com.example.ui.components.VoiceOrb
import com.example.ui.theme.CallEndCrimson
import com.example.ui.theme.ChampagneBright
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneWash
import com.example.ui.theme.IvoryPrimary
import com.example.ui.theme.ListenCyan
import com.example.ui.theme.ObsidianBase
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianGlass
import com.example.ui.theme.ObsidianHairline
import com.example.ui.theme.ObsidianHairlineGold
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.SlateSecondary
import com.example.ui.theme.StatusCoral
import com.example.voiceengine.TranscriptEntry
import com.example.voiceengine.TranscriptRole
import com.example.voiceengine.VoiceCallState
import com.example.voiceprofiles.VoiceProfile
import java.util.Locale

@Composable
fun VoiceCallScreen(
    settings: AppSettings,
    activeVoice: VoiceProfile,
    activePersona: PersonaProfile,
    callState: VoiceCallState,
    inputAmplitude: Float,
    outputAmplitude: Float,
    isMuted: Boolean,
    sessionSeconds: Long,
    transcript: List<TranscriptEntry>,
    bargeInPulse: Long,
    hasMicPermission: Boolean,
    onPrimaryCallAction: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleTranscript: () -> Unit,
    onClearTranscript: () -> Unit,
    onOpenVoiceStudio: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissError: () -> Unit,
    onRequestMicPermission: () -> Unit
) {
    val formattedDuration = if (callState.isActive) {
        val m = sessionSeconds / 60L
        val s = sessionSeconds % 60L
        String.format(Locale.US, "%02d:%02d", m, s)
    } else null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
            .drawBehind {
                // Luxury atmospheric radial vignette
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF171B26),
                            ObsidianBase,
                            ObsidianVoid
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.36f),
                        radius = size.maxDimension * 0.72f
                    )
                )
            }
            .statusBarsPadding()
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpanded = maxWidth >= 700.dp

            if (isExpanded) {
                // Canonical Adaptive Expanded Layout: Voice Stage Left + Live Transcript Panel Right
                Column(modifier = Modifier.fillMaxSize()) {
                    VesperTopBar(
                        activePersona = activePersona,
                        providerName = settings.provider.shortName,
                        onOpenSettings = onOpenSettings
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            StatusPill(
                                callState = callState,
                                hasActiveApiKey = settings.hasActiveApiKey,
                                isMuted = isMuted,
                                durationFormatted = formattedDuration
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            VoiceOrb(
                                callState = callState,
                                inputAmplitude = inputAmplitude,
                                outputAmplitude = outputAmplitude,
                                isMuted = isMuted,
                                bargeInPulse = bargeInPulse,
                                onTap = onPrimaryCallAction
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            ActiveVoiceIdentity(
                                voice = activeVoice,
                                callState = callState,
                                onOpenVoiceStudio = onOpenVoiceStudio
                            )
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(vertical = 16.dp),
                            verticalArrangement = Arrangement.Center
                        ) {
                            CallNoticeBanners(
                                settings = settings,
                                callState = callState,
                                hasMicPermission = hasMicPermission,
                                onOpenSettings = onOpenSettings,
                                onDismissError = onDismissError,
                                onRequestMicPermission = onRequestMicPermission
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            if (settings.showLiveTranscript) {
                                LiveTranscriptCard(
                                    transcript = transcript,
                                    assistantName = activeVoice.name,
                                    onClear = onClearTranscript,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                )
                            }
                        }
                    }
                    BottomControlDock(
                        callState = callState,
                        isMuted = isMuted,
                        showTranscript = settings.showLiveTranscript,
                        onPrimaryCallAction = onPrimaryCallAction,
                        onToggleMute = onToggleMute,
                        onOpenVoiceStudio = onOpenVoiceStudio,
                        onToggleTranscript = onToggleTranscript,
                        onOpenSettings = onOpenSettings
                    )
                }
            } else {
                // Compact Handheld Layout
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    VesperTopBar(
                        activePersona = activePersona,
                        providerName = settings.provider.shortName,
                        onOpenSettings = onOpenSettings
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    StatusPill(
                        callState = callState,
                        hasActiveApiKey = settings.hasActiveApiKey,
                        isMuted = isMuted,
                        durationFormatted = formattedDuration
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            VoiceOrb(
                                callState = callState,
                                inputAmplitude = inputAmplitude,
                                outputAmplitude = outputAmplitude,
                                isMuted = isMuted,
                                bargeInPulse = bargeInPulse,
                                onTap = onPrimaryCallAction,
                                modifier = Modifier.widthIn(max = 290.dp)
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            ActiveVoiceIdentity(
                                voice = activeVoice,
                                callState = callState,
                                onOpenVoiceStudio = onOpenVoiceStudio
                            )
                        }
                    }

                    CallNoticeBanners(
                        settings = settings,
                        callState = callState,
                        hasMicPermission = hasMicPermission,
                        onOpenSettings = onOpenSettings,
                        onDismissError = onDismissError,
                        onRequestMicPermission = onRequestMicPermission
                    )

                    AnimatedVisibility(
                        visible = settings.showLiveTranscript,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        LiveTranscriptCard(
                            transcript = transcript,
                            assistantName = activeVoice.name,
                            onClear = onClearTranscript,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(132.dp)
                                .padding(top = 10.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    BottomControlDock(
                        callState = callState,
                        isMuted = isMuted,
                        showTranscript = settings.showLiveTranscript,
                        onPrimaryCallAction = onPrimaryCallAction,
                        onToggleMute = onToggleMute,
                        onOpenVoiceStudio = onOpenVoiceStudio,
                        onToggleTranscript = onToggleTranscript,
                        onOpenSettings = onOpenSettings
                    )

                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun VesperTopBar(
    activePersona: PersonaProfile,
    providerName: String,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(ChampagneGold)
                )
                Text(
                    text = "VESPER",
                    style = MaterialTheme.typography.titleMedium.copy(
                        letterSpacing = 3.2.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = IvoryPrimary
                )
            }
            Text(
                text = providerName,
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted,
                modifier = Modifier.padding(start = 16.dp, top = 2.dp)
            )
        }

        // Active Expert Persona Chip (opens Settings -> Persona section)
        Surface(
            onClick = onOpenSettings,
            shape = RoundedCornerShape(50),
            color = ObsidianCard,
            border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianHairlineGold),
            modifier = Modifier.testTag("persona_chip")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = ChampagneGold,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = activePersona.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = ChampagneBright,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ActiveVoiceIdentity(
    voice: VoiceProfile,
    callState: VoiceCallState,
    onOpenVoiceStudio: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onOpenVoiceStudio)
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("active_voice_identity")
    ) {
        Text(
            text = voice.name,
            style = MaterialTheme.typography.headlineMedium,
            color = IvoryPrimary
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = "${voice.archetype}  ·  ${voice.toneTag}",
            style = MaterialTheme.typography.bodyMedium,
            color = ChampagneGold,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = when {
                callState is VoiceCallState.Speaking -> stringResource(R.string.hint_barge_in)
                callState is VoiceCallState.Listening -> "Hands-free · English, Hindi & Hinglish"
                callState.isActive -> "Establishing encrypted voice stream…"
                else -> "Tap orb to speak  ·  Tap name to switch voice"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun CallNoticeBanners(
    settings: AppSettings,
    callState: VoiceCallState,
    hasMicPermission: Boolean,
    onOpenSettings: () -> Unit,
    onDismissError: () -> Unit,
    onRequestMicPermission: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!hasMicPermission && callState !is VoiceCallState.Error) {
            NoticeBanner(
                icon = Icons.Rounded.MicOff,
                accentColor = ChampagneGold,
                title = stringResource(R.string.permission_mic_title),
                message = stringResource(R.string.permission_mic_rationale),
                actionLabel = stringResource(R.string.permission_mic_grant),
                onAction = onRequestMicPermission,
                testTag = "mic_permission_banner"
            )
        } else if (!settings.hasActiveApiKey && callState is VoiceCallState.Idle) {
            NoticeBanner(
                icon = Icons.Rounded.Key,
                accentColor = ChampagneGold,
                title = "Connect ${settings.provider.shortName}",
                message = stringResource(R.string.error_no_api_key, settings.provider.shortName),
                actionLabel = "Configure Key",
                onAction = onOpenSettings,
                testTag = "missing_key_banner"
            )
        }

        if (callState is VoiceCallState.Error) {
            NoticeBanner(
                icon = Icons.Rounded.WarningAmber,
                accentColor = StatusCoral,
                title = if (callState.isAuthError) "API Configuration Needed" else "Session Interrupted",
                message = callState.message,
                actionLabel = if (callState.isAuthError) "Open Settings" else "Dismiss",
                onAction = if (callState.isAuthError) onOpenSettings else onDismissError,
                testTag = "call_error_banner"
            )
        }
    }
}

@Composable
private fun NoticeBanner(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accentColor: Color,
    title: String,
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = ObsidianCard.copy(alpha = 0.94f),
        border = androidx.compose.foundation.BorderStroke(1.dp, accentColor.copy(alpha = 0.42f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = IvoryPrimary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(
                onClick = onAction,
                colors = ButtonDefaults.textButtonColors(contentColor = accentColor),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun LiveTranscriptCard(
    transcript: List<TranscriptEntry>,
    assistantName: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    LaunchedEffect(transcript.size, transcript.lastOrNull()?.text) {
        if (transcript.isNotEmpty()) {
            listState.animateScrollToItem(transcript.lastIndex)
        }
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = ObsidianGlass,
        border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianHairline),
        modifier = modifier.testTag("live_transcript_card")
    ) {
        if (transcript.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.transcript_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "LIVE CAPTIONS",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted
                    )
                    TextButton(
                        onClick = onClear,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChampagneGold
                        )
                    }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(transcript, key = { it.id }) { entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = if (entry.role == TranscriptRole.USER) "YOU" else assistantName.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (entry.role == TranscriptRole.USER) ListenCyan else ChampagneGold,
                                modifier = Modifier
                                    .width(54.dp)
                                    .padding(top = 2.dp),
                                maxLines = 1
                            )
                            Text(
                                text = entry.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (entry.role == TranscriptRole.USER) SlateSecondary else IvoryPrimary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomControlDock(
    callState: VoiceCallState,
    isMuted: Boolean,
    showTranscript: Boolean,
    onPrimaryCallAction: () -> Unit,
    onToggleMute: () -> Unit,
    onOpenVoiceStudio: () -> Unit,
    onToggleTranscript: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val isActive = callState.isActive

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(36.dp))
                .background(ObsidianGlass)
                .border(1.dp, ObsidianHairline, RoundedCornerShape(36.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 1. Mute / Unmute Mic
            IconButton(
                onClick = onToggleMute,
                enabled = isActive,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (isMuted && isActive) StatusCoral.copy(alpha = 0.2f) else Color.Transparent)
                    .testTag("mute_button")
            ) {
                Icon(
                    imageVector = if (isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                    contentDescription = stringResource(if (isMuted) R.string.action_unmute else R.string.action_mute),
                    tint = when {
                        !isActive -> SlateMuted.copy(alpha = 0.45f)
                        isMuted -> StatusCoral
                        else -> IvoryPrimary
                    },
                    modifier = Modifier.size(22.dp)
                )
            }

            // 2. Voice Studio Selector
            IconButton(
                onClick = onOpenVoiceStudio,
                modifier = Modifier.testTag("voice_studio_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.GraphicEq,
                    contentDescription = stringResource(R.string.action_voices),
                    tint = ChampagneGold,
                    modifier = Modifier.size(23.dp)
                )
            }

            // 3. Hero Start / End Call Medallion
            Button(
                onClick = onPrimaryCallAction,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isActive) CallEndCrimson else ChampagneGold,
                    contentColor = if (isActive) Color.White else ObsidianVoid
                ),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier
                    .size(64.dp)
                    .testTag("primary_call_button")
            ) {
                Icon(
                    imageVector = if (isActive) Icons.Rounded.CallEnd else Icons.Rounded.Mic,
                    contentDescription = stringResource(
                        if (isActive) R.string.action_end_call else R.string.action_start_call
                    ),
                    modifier = Modifier.size(28.dp)
                )
            }

            // 4. Live Transcript Toggle
            IconButton(
                onClick = onToggleTranscript,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (showTranscript) ChampagneWash else Color.Transparent)
                    .testTag("transcript_toggle_button")
            ) {
                Icon(
                    imageVector = if (showTranscript) Icons.Outlined.ClosedCaption else Icons.Outlined.ClosedCaptionDisabled,
                    contentDescription = stringResource(R.string.action_transcript),
                    tint = if (showTranscript) ChampagneBright else SlateSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }

            // 5. Settings
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag("settings_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.action_settings),
                    tint = IvoryPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}
