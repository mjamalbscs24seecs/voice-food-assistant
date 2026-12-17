package com.hci.voicefood.graphics

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hci.voicefood.ui.AssistantState

/** Large (88 dp) microphone button with expanding rings while listening. */
@Composable
fun MicButton(
    state: AssistantState,
    reduceMotion: Boolean,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "rings")
    val ring by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "ring",
    )
    val description = when (state) {
        AssistantState.Ready -> "Start voice order"
        AssistantState.Listening -> "Stop listening"
        AssistantState.Processing -> "Processing your request"
    }
    Box(modifier.size(120.dp), contentAlignment = Alignment.Center) {
        if (state == AssistantState.Listening && !reduceMotion) {
            Canvas(Modifier.size(120.dp)) {
                // Two rings expanding outwards and fading (scale + alpha interpolation).
                for (k in 0..1) {
                    val p = (ring + k * 0.5f) % 1f
                    drawCircle(
                        color = color.copy(alpha = (1f - p) * 0.5f),
                        radius = size.minDimension / 2f * (0.7f + 0.3f * p),
                        style = Stroke(width = 4.dp.toPx()),
                    )
                }
            }
        }
        FilledIconButton(
            onClick = onClick,
            enabled = state != AssistantState.Processing,
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = color),
            modifier = Modifier
                .size(88.dp)
                .semantics { contentDescription = description },
        ) {
            when (state) {
                AssistantState.Processing -> CircularProgressIndicator(color = Color.White, modifier = Modifier.size(36.dp))
                AssistantState.Listening -> Icon(Icons.Filled.Stop, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
                AssistantState.Ready -> Icon(Icons.Filled.Mic, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
            }
        }
    }
}
