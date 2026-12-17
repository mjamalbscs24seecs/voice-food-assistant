package com.hci.voicefood.graphics

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.hci.voicefood.ui.AssistantState
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * 2D voice visualisation drawn on a Canvas.
 *  - Listening: vertical bars whose height follows the microphone level, with a travelling sine
 *    wave so the user sees the app is hearing them.
 *  - Processing: a rotating arc with three pulsing dots (a different motion from listening).
 *  - Ready: a calm, flat line.
 * With reduceMotion the bars still reflect the voice level but do not oscillate, and processing
 * is shown as a static arc. The status text next to it always carries the same information, so
 * the animation is never the only cue. It is hidden from TalkBack for that reason.
 */
@Composable
fun VoiceWaveform(
    state: AssistantState,
    level: Float,
    reduceMotion: Boolean,
    listeningColor: Color,
    processingColor: Color,
    idleColor: Color,
    modifier: Modifier = Modifier,
) {
    // Smooth the raw level so bars ease instead of jumping (interpolation between frames).
    val smoothLevel by animateFloatAsState(
        targetValue = if (state == AssistantState.Listening) level else 0f,
        animationSpec = tween(durationMillis = 120, easing = LinearEasing),
        label = "level",
    )
    val transition = rememberInfiniteTransition(label = "wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
        label = "phase",
    )
    val t = if (reduceMotion) 0f else phase

    Canvas(modifier.clearAndSetSemantics { }) {
        when (state) {
            AssistantState.Listening -> drawBars(t, 0.15f + 0.85f * smoothLevel, listeningColor, reduceMotion)
            AssistantState.Processing -> drawProcessing(t, processingColor, reduceMotion)
            AssistantState.Ready -> drawBars(0f, 0.06f, idleColor, true)
        }
    }
}

private const val BAR_COUNT = 31

private fun DrawScope.drawBars(phase: Float, amplitude: Float, color: Color, still: Boolean) {
    val gap = size.width / (BAR_COUNT * 2f)
    val barWidth = gap
    val mid = size.height / 2f
    for (i in 0 until BAR_COUNT) {
        // Gaussian envelope: tallest in the middle, tapering at the edges.
        val x = (i - BAR_COUNT / 2f) / (BAR_COUNT / 2f)
        val envelope = exp(-3.0 * x * x).toFloat()
        val wobble = if (still) 1f else 0.55f + 0.45f * sin(phase * 2 + i * 0.55f)
        val h = (size.height * 0.9f * amplitude * envelope * wobble).coerceAtLeast(barWidth)
        val left = gap / 2 + i * (barWidth + gap)
        drawRoundRect(
            color = color,
            topLeft = Offset(left, mid - h / 2),
            size = Size(barWidth, h),
            cornerRadius = CornerRadius(barWidth / 2, barWidth / 2),
        )
    }
}

private fun DrawScope.drawProcessing(phase: Float, color: Color, still: Boolean) {
    val r = size.height * 0.36f
    val c = center
    // Rotating arc (rotation transform about the centre).
    rotate(degrees = Math.toDegrees(phase.toDouble()).toFloat(), pivot = c) {
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 270f,
            useCenter = false,
            topLeft = Offset(c.x - r, c.y - r),
            size = Size(r * 2, r * 2),
            style = Stroke(width = r * 0.18f, cap = StrokeCap.Round),
        )
    }
    // Three dots to the right that pulse one after another.
    val dotR = size.height * 0.07f
    for (k in 0 until 3) {
        val pulse = if (still) 1f else 0.6f + 0.4f * sin(phase * 2 - k * 0.9f)
        drawCircle(
            color = color.copy(alpha = 0.4f + 0.6f * pulse.coerceIn(0f, 1f)),
            radius = dotR * pulse,
            center = Offset(c.x + r * 1.8f + k * dotR * 3.2f, c.y),
        )
        drawCircle(
            color = color.copy(alpha = 0.4f + 0.6f * pulse.coerceIn(0f, 1f)),
            radius = dotR * pulse,
            center = Offset(c.x - r * 1.8f - k * dotR * 3.2f, c.y),
        )
    }
}
