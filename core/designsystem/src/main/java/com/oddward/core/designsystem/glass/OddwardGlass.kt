/*
 * Glass material and elastic transform adapted from Convx's GlassEffect.kt and
 * GlassCircleButton.kt, Convx Project (C) 2026, licensed under GPL-3.0.
 * Adaptation: Oddward-owned palette, one shared treatment, no player/settings/tab state.
 */
package com.oddward.core.designsystem.glass

import android.app.ActivityManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.oddward.core.designsystem.OddwardColors
import com.oddward.core.designsystem.glass.backdrop.BackdropEffectScope
import com.oddward.core.designsystem.glass.backdrop.backdrops.LayerBackdrop
import com.oddward.core.designsystem.glass.backdrop.backdrops.layerBackdrop
import com.oddward.core.designsystem.glass.backdrop.backdrops.rememberLayerBackdrop
import com.oddward.core.designsystem.glass.backdrop.catalog.utils.InteractiveHighlight
import com.oddward.core.designsystem.glass.backdrop.drawBackdrop
import com.oddward.core.designsystem.glass.backdrop.effects.blur
import com.oddward.core.designsystem.glass.backdrop.effects.colorControls
import com.oddward.core.designsystem.glass.backdrop.effects.lens
import com.oddward.core.designsystem.glass.backdrop.highlight.Highlight
import com.oddward.core.designsystem.glass.backdrop.highlight.HighlightStyle
import com.oddward.core.designsystem.glass.backdrop.shadow.Shadow
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh

/** Convx's shared navbar/accessory settings, identical for every Oddward glass surface. */
object OddwardGlassMaterial {
    const val BlurDp = 3f
    const val Vibrancy = 2f
    const val LensHeightRatio = .60f
    const val LensAmountRatio = .69f
    const val LensHeightDp = LensHeightRatio * 48f
    const val LensAmountDp = LensAmountRatio * 48f
    const val HighlightAlpha = 0.55f
    const val CaptureScale = 0.30f
    const val LightBaseAlpha = 0.40f
    // Convx's light base plus a neutral wash keeps navigation readable over text.
    const val DockWashAlpha = 1f - (1f - LightBaseAlpha) * (1f - 0.55f)
    const val SelectionWashAlpha = 0.85f
}

internal val LocalBackdrop = staticCompositionLocalOf<LayerBackdrop> {
    error("Glass surfaces must be inside GlassScene")
}

/** Capture only the content layer. Glass is a sibling so it never captures itself. */
@Composable
fun GlassScene(
    modifier: Modifier = Modifier,
    background: @Composable BoxScope.() -> Unit,
    controls: @Composable BoxScope.() -> Unit = {},
) {
    val backdrop = rememberLayerBackdrop()
    CompositionLocalProvider(LocalBackdrop provides backdrop) {
        Box(modifier.background(OddwardColors.Porcelain)) {
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop), content = background)
            Box(Modifier.fillMaxSize(), content = controls)
        }
    }
}

/** Shared dock/accessory material: fixed optical dimensions, highlight and neutral surface tint. */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    dark: Boolean = false,
    onClick: (() -> Unit)? = null,
    wash: Float = 0f,
    cornerRadius: Dp? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val backdrop = LocalBackdrop.current
    val context = LocalContext.current
    val lowRam = remember(context) {
        context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    }
    val shape = remember(cornerRadius) { cornerRadius?.let { RoundedCornerShape(it) } ?: RoundedCornerShape(50) }
    val density = LocalDensity.current
    val scale = OddwardGlassMaterial.CaptureScale
    val blurPx = with(density) { OddwardGlassMaterial.BlurDp.dp.toPx() } * scale
    val heightPx = with(density) { OddwardGlassMaterial.LensHeightDp.dp.toPx() } * scale
    val amountPx = with(density) { OddwardGlassMaterial.LensAmountDp.dp.toPx() } * scale
    val tint = if (dark) OddwardColors.Ink.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f)
    val effects: BackdropEffectScope.() -> Unit = remember(blurPx, heightPx, amountPx) {
        {
            colorControls(saturation = 1f + 0.5f * OddwardGlassMaterial.Vibrancy)
            blur(blurPx)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                lens(heightPx, amountPx)
            }
        }
    }
    val inspecting = LocalInspectionMode.current
    val material = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !lowRam && !inspecting) {
        Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = remember(shape) { { shape } },
            effects = effects,
            highlight = remember {
                { Highlight(width = 0.8.dp, style = HighlightStyle.Default(
                    color = Color.White.copy(alpha = OddwardGlassMaterial.HighlightAlpha),
                    angle = 45f,
                )) }
            },
            shadow = remember { { Shadow.Default } },
            onDrawSurface = remember(tint) { { drawRect(tint) } },
            backdropScale = scale,
        ).outerDarkRim(shape)
    } else {
        Modifier.clip(shape).background(
            if (dark) OddwardColors.Ink.copy(alpha = 0.92f)
            else OddwardColors.Paper.copy(alpha = 0.96f),
        )
    }
    val scope = rememberCoroutineScope()
    val interaction = remember(scope) { InteractiveHighlight(scope) }
    val touch = if (onClick != null) {
        Modifier
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick)
            .then(interaction.modifier)
            .then(interaction.gestureModifier)
    } else Modifier
    Box(
        modifier = modifier
            .graphicsLayer {
                if (onClick != null && size.minDimension > 0f) {
                    val progress = interaction.pressProgress
                    val lift = 4.dp.toPx() / size.height
                    val offset = interaction.offset
                    val travel = size.minDimension
                    translationX = travel * tanh(0.05f * offset.x / travel)
                    translationY = travel * tanh(0.05f * offset.y / travel)
                    val angle = atan2(offset.y, offset.x)
                    scaleX = 1f + lift * progress + lift * abs(cos(angle) * offset.x / size.maxDimension) *
                        (size.width / size.height).coerceAtMost(1f)
                    scaleY = 1f + lift * progress + lift * abs(sin(angle) * offset.y / size.maxDimension) *
                        (size.height / size.width).coerceAtMost(1f)
                }
            }
            .then(material)
            .clip(shape)
            .then(touch),
        contentAlignment = Alignment.Center,
        content = {
            if (wash > 0f) Box(Modifier.matchParentSize().background(OddwardColors.Porcelain.copy(alpha = wash.coerceIn(0f, 1f))))
            content()
        },
    )
}
