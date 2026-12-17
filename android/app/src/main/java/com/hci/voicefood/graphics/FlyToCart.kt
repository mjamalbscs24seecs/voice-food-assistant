package com.hci.voicefood.graphics

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** One item flying from where it was added to the cart button. */
class Flight(val label: String, val start: Offset, val end: Offset) {
    val progress = Animatable(0f)
}

/**
 * State for the "add to cart" animation. Positions are in root (window) coordinates,
 * recorded with onGloballyPositioned { it.boundsInRoot().center }.
 */
@Stable
class FlyToCartState(private val scope: CoroutineScope) {
    val flights = mutableStateListOf<Flight>()
    val itemAnchors = HashMap<String, Offset>()
    var micAnchor: Offset = Offset.Zero
    var cartAnchor: Offset = Offset.Zero
    val cartScale = Animatable(1f)

    // Ease out with a slight overshoot-free deceleration, like material "emphasized decelerate".
    private val easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

    fun launch(itemId: String, label: String, fromVoice: Boolean, reduceMotion: Boolean) {
        scope.launch {
            if (!reduceMotion) {
                val start = if (fromVoice) micAnchor else itemAnchors[itemId] ?: micAnchor
                val flight = Flight(label, start, cartAnchor)
                flights.add(flight)
                flight.progress.animateTo(1f, tween(durationMillis = 750, easing = easing))
                flights.remove(flight)
            }
            // Cart "bounce" so the user sees where the item went (also shown in text and speech).
            cartScale.snapTo(if (reduceMotion) 1f else 1.3f)
            cartScale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
        }
    }
}

@Composable
fun rememberFlyToCartState(scope: CoroutineScope): FlyToCartState = remember(scope) { FlyToCartState(scope) }

/** Quadratic Bezier curve: B(t) = (1-t)^2 P0 + 2(1-t)t P1 + t^2 P2. */
private fun bezier(p0: Offset, p1: Offset, p2: Offset, t: Float): Offset {
    val u = 1 - t
    return p0 * (u * u) + p1 * (2 * u * t) + p2 * (t * t)
}

/**
 * Full-screen overlay that draws the flights. [origin] is this overlay's own position in root
 * coordinates, so root positions can be converted into local canvas positions.
 */
@Composable
fun FlyToCartOverlay(state: FlyToCartState, origin: Offset, color: Color, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val style = TextStyle(color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Canvas(modifier.clearAndSetSemantics { }) {
        val baseRadius = 26.dp.toPx()
        for (f in state.flights) {
            val t = f.progress.value
            val start = f.start - origin
            val end = f.end - origin
            // Control point above the straight line gives an arc-shaped path.
            val control = Offset((start.x + end.x) / 2f, minOf(start.y, end.y) - 160.dp.toPx())
            val pos = bezier(start, control, end, t)
            val s = lerp(1f, 0.35f, t) // shrink as it approaches the cart
            val alpha = 1f - t * t // fade out near the end
            translate(pos.x, pos.y) {
                scale(s, s, pivot = Offset.Zero) {
                    drawCircle(color.copy(alpha = alpha), radius = baseRadius, center = Offset.Zero)
                    val layout = measurer.measure(f.label, style)
                    drawText(
                        layout,
                        topLeft = Offset(-layout.size.width / 2f, -layout.size.height / 2f),
                        alpha = alpha,
                    )
                }
            }
        }
    }
}
