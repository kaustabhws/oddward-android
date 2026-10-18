package com.oddward.app.discovery

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.oddward.core.designsystem.OddwardColors as C
import com.oddward.core.designsystem.glass.OddwardGlassMaterial as Material
import org.junit.Assert.*
import org.junit.Test

class DiscoveryPolishTest {
    @Test fun releaseTargetsAllFourTabsInBothDirectionsAndRejectsOutsideThePill() {
        for (rtl in listOf(false, true)) {
            repeat(4) { index ->
                val x = 4f + 60f * (index + 0.5f)
                assertEquals(index, dockTabAt(Offset(if (rtl) 248f - x else x, 30f), 248f, 68f, 60f, 4f, rtl))
            }
            for (point in listOf(Offset(-1f, 30f), Offset(249f, 30f), Offset(80f, -1f), Offset(80f, 69f), Offset(Float.NaN, 30f))) {
                assertNull(dockTabAt(point, 248f, 68f, 60f, 4f, rtl))
            }
        }
    }
    @Test fun labelAndIconContrastSurvivesDarkAndBrightContentBehindTheDock() {
        for (behind in listOf(Color.Black, Color.White)) {
            val tint = Color.White.copy(alpha = 0.06f).compositeOver(behind)
            for (wash in listOf(Material.DockWashAlpha, Material.SelectionWashAlpha)) {
                val surface = C.Porcelain.copy(alpha = wash).compositeOver(tint)
                fun contrast(ink: Color) = (surface.luminance() + 0.05f) / (ink.luminance() + 0.05f)
                assertTrue("Label contrast", contrast(C.Ink) >= 4.5f)
                assertTrue("Icon contrast", contrast(C.Moss) >= 3f)
            }
        }
    }
    @Test fun ripplePhasesExpandContinuouslyAndRemainStaggeredWithinTheCycle() {
        repeat(3) { ring ->
            for (tick in 0..100) assertTrue(locationRippleProgress(tick / 100f, ring) in 0f..1f)
            assertTrue(locationRippleProgress(0.2f, ring) > locationRippleProgress(0.1f, ring))
        }
        assertEquals(0f, locationRippleProgress(1f, 0), 0.0001f)
        assertEquals(1f / 3f, locationRippleProgress(0f, 1), 0.0001f)
    }
}
