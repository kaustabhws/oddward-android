/* Selection lens adapted from Convx FloatingTabBarTabs (C) 2026, GPL-3.0. */
package com.oddward.core.designsystem.glass

import android.os.Build
import android.app.ActivityManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.oddward.core.designsystem.OddwardColors
import com.oddward.core.designsystem.glass.backdrop.backdrops.LayerBackdrop
import com.oddward.core.designsystem.glass.backdrop.backdrops.rememberCombinedBackdrop
import com.oddward.core.designsystem.glass.backdrop.backdrops.layerBackdrop
import com.oddward.core.designsystem.glass.backdrop.catalog.utils.DampedDragAnimation
import com.oddward.core.designsystem.glass.backdrop.drawBackdrop
import com.oddward.core.designsystem.glass.backdrop.effects.lens
import com.oddward.core.designsystem.glass.backdrop.effects.blur
import com.oddward.core.designsystem.glass.backdrop.effects.vibrancy
import com.oddward.core.designsystem.glass.backdrop.highlight.Highlight
import com.oddward.core.designsystem.glass.backdrop.shadow.InnerShadow

/** Convx's invisible tinted tab copy: record before alpha, sample the page only. */
@Composable
fun GlassSelectionSource(modifier: Modifier, icons: LayerBackdrop, content: @Composable BoxScope.() -> Unit) {
    val page = LocalBackdrop.current
    val shape = remember { RoundedCornerShape(50) }
    val context = LocalContext.current
    val lowRam = remember(context) { context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true }
    val supported = Build.VERSION.SDK_INT >= 33 && !lowRam && !LocalInspectionMode.current
    val material = if (supported) Modifier.drawBackdrop(
        backdrop = page, shape = { shape },
        effects = { vibrancy(); blur(4.dp.toPx()); lens(24.dp.toPx(), 24.dp.toPx()) },
        highlight = null, shadow = null,
        onDrawSurface = { drawRect(OddwardColors.Porcelain.copy(alpha = OddwardGlassMaterial.DockWashAlpha)) },
    ) else Modifier.background(OddwardColors.Porcelain, shape)
    Box(modifier.clearAndSetSemantics {}.alpha(0f).layerBackdrop(icons).then(material), content = content)
}

/** Samples the page and a plain icon row; neither source may contain this lens. */
@Composable
fun GlassSelection(modifier: Modifier, icons: LayerBackdrop, motion: DampedDragAnimation) {
    val backdrop = rememberCombinedBackdrop(LocalBackdrop.current, icons)
    val context = LocalContext.current
    val lowRam = remember(context) { context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true }
    val supported = Build.VERSION.SDK_INT >= 33 && !lowRam && !LocalInspectionMode.current
    val shape = remember { RoundedCornerShape(50) }
    val stretch: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = {
        val velocity = motion.velocity / 10f
        scaleX = motion.scaleX / (1f - (velocity * .75f).coerceIn(-.2f, .2f))
        scaleY = motion.scaleY * (1f - (velocity * .25f).coerceIn(-.2f, .2f))
    }
    val pressed = motion.pressProgress > 0f
    Box(modifier.then(if (supported && pressed) Modifier.drawBackdrop(
        backdrop = backdrop, shape = { shape },
        effects = {
            val p = motion.pressProgress
            lens(10.dp.toPx() * p, 14.dp.toPx() * p, depthEffect = true,
                chromaticAberration = true, chromaticAberrationAmount = .5f)
        },
        highlight = { Highlight(width = 1.dp, alpha = motion.pressProgress) }, shadow = null,
        innerShadow = { InnerShadow(radius = 8.dp * motion.pressProgress,
            color = Color.Black.copy(alpha = .15f), alpha = motion.pressProgress) },
        layerBlock = stretch,
        onDrawSurface = {
            drawRect(Color.Black.copy(alpha = .1f * (1f - motion.pressProgress)))
            drawRect(Color.Black.copy(alpha = .03f * motion.pressProgress))
        },
    ) else Modifier.graphicsLayer(stretch).drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        onDrawBehind {
            drawOutline(outline, Color.Black.copy(alpha = .1f * (1f - motion.pressProgress)))
            drawOutline(outline, OddwardColors.Moss.copy(alpha = .03f * motion.pressProgress))
        }
    }))
}
