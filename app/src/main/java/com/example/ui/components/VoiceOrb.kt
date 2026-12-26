package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.ChampagneBright
import com.example.ui.theme.ChampagneDim
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ListenCyan
import com.example.ui.theme.ObsidianBase
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ReconnectAmber
import com.example.ui.theme.SpeakAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.ThinkViolet
import com.example.voiceengine.VoiceCallState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Signature central reactive Voice Orb built with Compose Canvas.
 * Distinct organic motion and palette per state, driven directly by real audio RMS levels.
 */
@Composable
fun VoiceOrb(
    callState: VoiceCallState,
    inputAmplitude: Float,
    outputAmplitude: Float,
    isMuted: Boolean,
    bargeInPulse: Long,
    onTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryAccent by animateColorAsState(
        targetValue = when (callState) {
            VoiceCallState.Idle -> ChampagneGold
            VoiceCallState.Connecting -> ChampagneBright
            VoiceCallState.Listening -> if (isMuted) ChampagneDim else ListenCyan
            VoiceCallState.Thinking -> ThinkViolet
            VoiceCallState.Speaking -> SpeakAmber
            is VoiceCallState.Reconnecting -> ReconnectAmber
            is VoiceCallState.Error -> StatusCoral
        },
        animationSpec = tween(durationMillis = 420),
        label = "orb_primary_accent"
    )

    val secondaryAccent by animateColorAsState(
        targetValue = when (callState) {
            VoiceCallState.Idle -> ChampagneDim
            VoiceCallState.Connecting -> ThinkViolet
            VoiceCallState.Listening -> if (isMuted) Color(0xFF434854) else Color(0xFF2F84A8)
            VoiceCallState.Thinking -> ChampagneGold
            VoiceCallState.Speaking -> ChampagneBright
            is VoiceCallState.Reconnecting -> ChampagneDim
            is VoiceCallState.Error -> Color(0xFF8A3931)
        },
        animationSpec = tween(durationMillis = 420),
        label = "orb_secondary_accent"
    )

    val liveLevel = when (callState) {
        VoiceCallState.Listening -> if (isMuted) 0.02f else inputAmplitude.coerceIn(0f, 1f)
        VoiceCallState.Speaking -> outputAmplitude.coerceIn(0f, 1f)
        else -> 0f
    }

    val smoothLevel by animateFloatAsState(
        targetValue = liveLevel,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "orb_smooth_level"
    )

    var bargeInRing by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(bargeInPulse) {
        if (bargeInPulse > 0L) {
            bargeInRing = 1f
            bargeInRing = 0f
        }
    }
    val animatedBargeIn by animateFloatAsState(
        targetValue = bargeInRing,
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "barge_in_ripple"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "orb_motion")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_phase"
    )
    val breath by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_breath"
    )
    val spinDeg by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_spin"
    )

    val orbDescription = stringResource(R.string.cd_voice_orb)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .sizeIn(maxWidth = 340.dp, maxHeight = 340.dp)
            .aspectRatio(1f)
            .semantics { contentDescription = orbDescription }
            .testTag("voice_orb")
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onTap
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension * 0.255f

            val stateScale = when (callState) {
                VoiceCallState.Idle -> 0.96f + 0.045f * breath
                VoiceCallState.Connecting -> 1.0f + 0.06f * breath
                VoiceCallState.Listening -> 1.0f + 0.04f * breath + smoothLevel * 0.22f
                VoiceCallState.Thinking -> 1.02f + 0.05f * breath
                VoiceCallState.Speaking -> 1.02f + 0.05f * breath + smoothLevel * 0.28f
                is VoiceCallState.Reconnecting -> 0.95f + 0.06f * breath
                is VoiceCallState.Error -> 0.93f
            }
            val orbRadius = baseRadius * stateScale

            // 1. Deep atmospheric radial nebula halo
            val haloRadius = orbRadius * (1.85f + smoothLevel * 0.55f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryAccent.copy(alpha = 0.24f + smoothLevel * 0.22f),
                        secondaryAccent.copy(alpha = 0.09f + smoothLevel * 0.08f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = haloRadius
                ),
                radius = haloRadius,
                center = center
            )

            // 2. Barge-in instant interruption ripple
            if (animatedBargeIn > 0.01f) {
                val expand = 1f + (1f - animatedBargeIn) * 0.95f
                drawCircle(
                    color = ListenCyan.copy(alpha = animatedBargeIn * 0.65f),
                    radius = orbRadius * expand,
                    center = center,
                    style = Stroke(width = 3.dp.toPx() * animatedBargeIn)
                )
            }

            // 3. Three organic concentric acoustic wave rings
            val ringCount = if (callState == VoiceCallState.Idle) 2 else 3
            for (ringIdx in 0 until ringCount) {
                val ringFactor = 1.24f + ringIdx * 0.22f
                val waveAmp = when (callState) {
                    VoiceCallState.Idle -> 2.5.dp.toPx()
                    VoiceCallState.Connecting, is VoiceCallState.Reconnecting -> 4.dp.toPx()
                    VoiceCallState.Thinking -> 6.dp.toPx()
                    VoiceCallState.Listening -> 4.dp.toPx() + smoothLevel * (12f + ringIdx * 6f).dp.toPx()
                    VoiceCallState.Speaking -> 5.dp.toPx() + smoothLevel * (16f + ringIdx * 7f).dp.toPx()
                    is VoiceCallState.Error -> 2.dp.toPx()
                }
                val freq = 3 + ringIdx
                val speedSign = if (ringIdx % 2 == 0) 1f else -1.2f
                val path = Path()
                val segments = 72
                for (i in 0..segments) {
                    val angle = (i.toFloat() / segments) * (2f * PI.toFloat())
                    val harmonic = sin(angle * freq + phase * speedSign + ringIdx * 1.4f) *
                        cos(angle * 2f - phase * 0.7f)
                    val r = orbRadius * ringFactor + harmonic * waveAmp
                    val x = center.x + r * cos(angle)
                    val y = center.y + r * sin(angle)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                val ringAlpha = (0.34f - ringIdx * 0.09f + smoothLevel * 0.25f).coerceIn(0.06f, 0.75f)
                drawPath(
                    path = path,
                    color = (if (ringIdx == 0) primaryAccent else secondaryAccent).copy(alpha = ringAlpha),
                    style = Stroke(width = (1.6f - ringIdx * 0.35f).dp.toPx())
                )
            }

            // 4. Orbital arc sweeps during Connecting / Thinking / Reconnecting / Speaking
            if (callState == VoiceCallState.Connecting ||
                callState == VoiceCallState.Thinking ||
                callState is VoiceCallState.Reconnecting ||
                callState == VoiceCallState.Speaking
            ) {
                val arcRadius = orbRadius * 1.13f
                val arcTopLeft = Offset(center.x - arcRadius, center.y - arcRadius)
                val arcSize = Size(arcRadius * 2f, arcRadius * 2f)
                drawArc(
                    brush = Brush.sweepGradient(
                        0f to Color.Transparent,
                        0.5f to primaryAccent.copy(alpha = 0.85f),
                        1f to Color.Transparent
                    ),
                    startAngle = spinDeg,
                    sweepAngle = if (callState == VoiceCallState.Thinking) 135f else 90f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                )
                drawArc(
                    color = secondaryAccent.copy(alpha = 0.45f),
                    startAngle = spinDeg + 180f,
                    sweepAngle = 58f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // 5. Sculpted obsidian core sphere with metallic rim
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryAccent.copy(alpha = 0.92f),
                        secondaryAccent.copy(alpha = 0.65f),
                        ObsidianCard,
                        ObsidianBase
                    ),
                    center = Offset(
                        center.x - orbRadius * 0.24f,
                        center.y - orbRadius * 0.26f
                    ),
                    radius = orbRadius * 1.25f
                ),
                radius = orbRadius,
                center = center
            )

            // Subtle inner specular highlight
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.22f + smoothLevel * 0.16f),
                        Color.Transparent
                    ),
                    center = Offset(
                        center.x - orbRadius * 0.28f,
                        center.y - orbRadius * 0.30f
                    ),
                    radius = orbRadius * 0.62f
                ),
                radius = orbRadius * 0.62f,
                center = Offset(
                    center.x - orbRadius * 0.28f,
                    center.y - orbRadius * 0.30f
                )
            )

            // Precision hairline bezel around core
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(
                        primaryAccent.copy(alpha = 0.8f),
                        Color.White.copy(alpha = 0.12f),
                        secondaryAccent.copy(alpha = 0.5f)
                    ),
                    start = Offset(center.x - orbRadius, center.y - orbRadius),
                    end = Offset(center.x + orbRadius, center.y + orbRadius)
                ),
                radius = orbRadius,
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )

            // Center minimal acoustic bar glyph reflecting real-time voice amplitude
            val barCount = 5
            val barWidth = 3.dp.toPx()
            val barSpacing = 8.5.dp.toPx()
            val totalWidth = (barCount - 1) * barSpacing
            val startX = center.x - totalWidth / 2f
            for (b in 0 until barCount) {
                val centerWeight = 1f - kotlin.math.abs(b - 2) * 0.24f
                val animFactor = when (callState) {
                    VoiceCallState.Idle -> 0.24f + 0.12f * sin(phase + b * 0.8f)
                    VoiceCallState.Listening ->
                        (0.26f + smoothLevel * 0.95f * centerWeight + 0.10f * sin(phase * 2.2f + b))
                            .coerceIn(0.18f, 1.1f)
                    VoiceCallState.Speaking ->
                        (0.32f + smoothLevel * 1.1f * centerWeight + 0.16f * sin(phase * 2.8f + b * 1.1f))
                            .coerceIn(0.22f, 1.2f)
                    VoiceCallState.Thinking, VoiceCallState.Connecting ->
                        0.32f + 0.25f * sin(phase * 2.0f + b * 0.9f)
                    is VoiceCallState.Reconnecting -> 0.22f + 0.16f * breath
                    is VoiceCallState.Error -> 0.18f
                }
                val barHalfHeight = (orbRadius * 0.27f * centerWeight * animFactor).coerceAtLeast(3.dp.toPx())
                val x = startX + b * barSpacing
                drawLine(
                    color = Color.White.copy(alpha = if (isMuted && callState == VoiceCallState.Listening) 0.35f else 0.9f),
                    start = Offset(x, center.y - barHalfHeight),
                    end = Offset(x, center.y + barHalfHeight),
                    strokeWidth = barWidth,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}
