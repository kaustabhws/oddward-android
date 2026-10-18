package com.oddward.app.onboarding

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

@Stable
internal class ArtworkMotion(
    private val phase: State<Float>,
    private val scope: CoroutineScope,
    private val enabled: Boolean,
) {
    val entrance = Animatable(if (enabled) 0f else 1f)
    private val touch = Animatable(0f)
    private val drag = Animatable(0f)
    private val interactions = MutableInteractionSource()

    fun layer(depth: Float, tilt: Float = 0f): Modifier = Modifier.graphicsLayer {
        translationX = drag.value * 22.dp.toPx() * depth
        translationY = (phase.value * 7.dp.toPx() - touch.value * 9.dp.toPx()) * depth +
            (1f - entrance.value) * 26.dp.toPx()
        rotationZ = tilt + (phase.value * 0.9f + drag.value * 3f) * depth
        val scale = 1f + touch.value * 0.03f * abs(depth) - (1f - entrance.value) * 0.04f
        scaleX = scale
        scaleY = scale
        alpha = entrance.value
    }

    fun interaction(description: String): Modifier {
        if (!enabled) return Modifier
        return Modifier
            .semantics { contentDescription = description }
            .clickable(interactionSource = interactions, indication = null, role = Role.Button) {
                scope.launch {
                    touch.animateTo(1f, tween(110))
                    touch.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = 180f))
                }
            }
            .pointerInput(this) {
                // Horizontal tugs animate the art; vertical gestures still scroll the screen.
                detectHorizontalDragGestures(
                    onDragEnd = { release() },
                    onDragCancel = { release() },
                ) { change, amount ->
                    change.consume()
                    val next = (drag.value + amount / (size.width * 0.35f).coerceAtLeast(1f)).coerceIn(-1f, 1f)
                    scope.launch { drag.snapTo(next) }
                }
            }
    }

    private fun release() {
        scope.launch { drag.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 170f)) }
    }
}

@Composable
internal fun rememberArtworkMotion(): ArtworkMotion {
    val inspection = LocalInspectionMode.current
    val enabled = !inspection && ValueAnimator.areAnimatorsEnabled()
    val phase: State<Float> = if (enabled) {
        rememberInfiniteTransition(label = "onboarding-float").animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "artwork-drift",
        )
    } else remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val motion = remember(phase, scope, enabled) { ArtworkMotion(phase, scope, enabled) }
    LaunchedEffect(motion) {
        motion.entrance.animateTo(1f, spring(dampingRatio = 0.75f, stiffness = 130f))
    }
    return motion
}
