package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.voice_engine.TranscriptEntry
import com.example.core.voice_engine.TranscriptRole
import com.example.core.voice_engine.VoiceCallState
import com.example.ui.components.VesperEmblem
import com.example.ui.components.VoiceOrb
import com.example.ui.theme.CallRed
import com.example.ui.theme.CoolGrey
import com.example.ui.theme.CrispWhite
import com.example.ui.theme.CyanBlueBrush
import com.example.ui.theme.MutedGrey
import com.example.ui.theme.NavyBackground
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.StatusGreen

@Composable
fun VoiceCallScreen(
    activeVoiceName: String,
    activePersonaTitle: String,
    callState: VoiceCallState,
    inputAmplitude: Float,
    outputAmplitude: Float,
    isMuted: Boolean,
    showCaptions: Boolean,
    transcript: List<TranscriptEntry>,
    bargeInPulse: Long,
    onPrimaryCallAction: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleCaptions: () -> Unit,
    onOpenVoices: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isActive = callState.isActive
    val statusDotColor = when (callState) {
        VoiceCallState.Idle -> MutedGrey
        VoiceCallState.Connecting, is VoiceCallState.Reconnecting -> NeonCyan
        VoiceCallState.Listening, VoiceCallState.Thinking, VoiceCallState.Speaking -> StatusGreen
        is VoiceCallState.Error -> CallRed
    }
    val topStatusLabel = when (callState) {
        VoiceCallState.Idle -> stringResource(R.string.call_ready)
        VoiceCallState.Connecting -> stringResource(R.string.call_connecting)
        is VoiceCallState.Reconnecting -> stringResource(R.string.call_reconnecting)
        is VoiceCallState.Error -> "Error"
        else -> stringResource(R.string.call_connected)
    }
    val centerStatusLabel = when {
        callState is VoiceCallState.Idle -> stringResource(R.string.call_ready)
        callState is VoiceCallState.Connecting -> stringResource(R.string.call_connecting)
        callState is VoiceCallState.Reconnecting -> stringResource(R.string.call_reconnecting)
        callState is VoiceCallState.Listening && isMuted -> stringResource(R.string.call_muted)
        callState is VoiceCallState.Listening -> stringResource(R.string.call_listening)
        callState is VoiceCallState.Thinking -> stringResource(R.string.call_thinking)
        callState is VoiceCallState.Speaking -> stringResource(R.string.call_speaking)
        callState is VoiceCallState.Error -> callState.message
        else -> stringResource(R.string.call_ready)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NavyBackground)
            .statusBarsPadding()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Minimal Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                VesperEmblem(size = 26.dp)
                Column {
                    Text(
                        text = stringResource(R.string.brand_wordmark),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp
                        ),
                        color = CrispWhite
                    )
                    Text(
                        text = activePersonaTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = CoolGrey
                    )
                }
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(SlateSurface)
                    .border(1.dp, SlateBorder, RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(statusDotColor)
                )
                Text(
                    text = topStatusLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = CrispWhite
                )
            }
        }

        // Center Stage Orb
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

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = centerStatusLabel,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Medium
                    ),
                    color = if (callState is VoiceCallState.Error) CallRed else CrispWhite,
                    textAlign = TextAlign.Center
                )
            }
        }

        // Optional Clean Captions Box
        AnimatedVisibility(
            visible = showCaptions,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            CaptionsBox(
                transcript = transcript,
                voiceName = activeVoiceName,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Floating Dark Pill Control Dock
        Row(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(SlateSurface)
                .border(1.dp, SlateBorder, RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onToggleMute,
                enabled = isActive,
                modifier = Modifier.testTag("call_mute_button")
            ) {
                Icon(
                    imageVector = if (isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                    contentDescription = stringResource(R.string.cd_mute),
                    tint = when {
                        !isActive -> MutedGrey.copy(alpha = 0.5f)
                        isMuted -> CallRed
                        else -> CrispWhite
                    },
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = onToggleCaptions,
                modifier = Modifier.testTag("call_captions_button")
            ) {
                Icon(
                    imageVector = if (showCaptions) Icons.Outlined.ClosedCaption else Icons.Outlined.ClosedCaptionDisabled,
                    contentDescription = stringResource(R.string.cd_captions),
                    tint = if (showCaptions) NeonCyan else CoolGrey,
                    modifier = Modifier.size(22.dp)
                )
            }

            // Center Primary Start / End Call Button
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .clip(CircleShape)
                    .then(
                        if (isActive) Modifier.background(CallRed)
                        else Modifier.background(CyanBlueBrush)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Button(
                    onClick = onPrimaryCallAction,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.Transparent,
                        contentColor = CrispWhite
                    ),
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("call_primary_button")
                ) {
                    Icon(
                        imageVector = if (isActive) Icons.Rounded.CallEnd else Icons.Rounded.Mic,
                        contentDescription = stringResource(
                            if (isActive) R.string.cd_end_call else R.string.cd_start_call
                        ),
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            IconButton(
                onClick = onOpenVoices,
                modifier = Modifier.testTag("call_voices_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.GraphicEq,
                    contentDescription = stringResource(R.string.cd_voices),
                    tint = CrispWhite,
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag("call_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.cd_settings),
                    tint = CrispWhite,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
    }
}

@Composable
private fun CaptionsBox(
    transcript: List<TranscriptEntry>,
    voiceName: String,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    LaunchedEffect(transcript.size, transcript.lastOrNull()?.text) {
        if (transcript.isNotEmpty()) {
            listState.animateScrollToItem(transcript.lastIndex)
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SlateSurface,
        border = BorderStroke(1.dp, SlateBorder),
        modifier = modifier.testTag("call_captions_box")
    ) {
        if (transcript.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.call_captions_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = CoolGrey,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(transcript, key = { it.id }) { entry ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = if (entry.role == TranscriptRole.USER) "You" else voiceName,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (entry.role == TranscriptRole.USER) CoolGrey else NeonCyan,
                            modifier = Modifier.width(56.dp),
                            maxLines = 1
                        )
                        Text(
                            text = entry.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = CrispWhite,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}
