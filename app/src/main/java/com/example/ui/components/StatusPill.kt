package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.IvoryPrimary
import com.example.ui.theme.ListenCyan
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianHairline
import com.example.ui.theme.ReconnectAmber
import com.example.ui.theme.SlateSecondary
import com.example.ui.theme.SpeakAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.ThinkViolet
import com.example.voiceengine.VoiceCallState

@Composable
fun StatusPill(
    callState: VoiceCallState,
    hasActiveApiKey: Boolean,
    isMuted: Boolean,
    durationFormatted: String?,
    modifier: Modifier = Modifier
) {
    val label = when {
        callState is VoiceCallState.Idle && !hasActiveApiKey -> stringResource(R.string.status_needs_key)
        callState is VoiceCallState.Idle -> stringResource(R.string.status_idle)
        callState is VoiceCallState.Connecting -> stringResource(R.string.status_connecting)
        callState is VoiceCallState.Listening && isMuted -> "Mic Muted"
        callState is VoiceCallState.Listening -> stringResource(R.string.status_listening)
        callState is VoiceCallState.Thinking -> stringResource(R.string.status_thinking)
        callState is VoiceCallState.Speaking -> stringResource(R.string.status_speaking)
        callState is VoiceCallState.Reconnecting -> callState.message
        callState is VoiceCallState.Error -> stringResource(R.string.status_error)
        else -> stringResource(R.string.status_idle)
    }

    val dotColor by animateColorAsState(
        targetValue = when {
            callState is VoiceCallState.Idle && !hasActiveApiKey -> ReconnectAmber
            callState is VoiceCallState.Idle -> ChampagneGold.copy(alpha = 0.7f)
            callState is VoiceCallState.Connecting -> ChampagneGold
            callState is VoiceCallState.Listening && isMuted -> SlateSecondary
            callState is VoiceCallState.Listening -> ListenCyan
            callState is VoiceCallState.Thinking -> ThinkViolet
            callState is VoiceCallState.Speaking -> SpeakAmber
            callState is VoiceCallState.Reconnecting -> ReconnectAmber
            callState is VoiceCallState.Error -> StatusCoral
            else -> ChampagneGold
        },
        animationSpec = tween(300),
        label = "status_dot_color"
    )

    val pulseTransition = rememberInfiniteTransition(label = "status_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (callState.isActive) 0.35f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "status_dot_alpha"
    )

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(ObsidianElevated.copy(alpha = 0.85f))
            .border(1.dp, ObsidianHairline, RoundedCornerShape(50))
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .alpha(pulseAlpha)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = IvoryPrimary
        )
        if (durationFormatted != null && callState.isActive) {
            Text(
                text = "·  $durationFormatted",
                style = MaterialTheme.typography.labelMedium,
                color = SlateSecondary
            )
        }
    }
}
