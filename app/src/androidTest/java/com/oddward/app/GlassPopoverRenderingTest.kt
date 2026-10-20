package com.oddward.app

import android.app.ActivityManager
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.oddward.app.ui.GlassSelect
import com.oddward.app.ui.GlassSelectOption
import com.oddward.core.designsystem.OddwardTheme
import com.oddward.core.designsystem.glass.GlassScene
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Runs the real Android shader path; inspection/opaque fallback cannot validate this regression. */
class GlassPopoverRenderingTest {
    @get:Rule val compose = createComposeRule()

    @Test fun neutralBackdropDoesNotAcquireRainbowRingsInExpandedMenus() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(Build.VERSION.SDK_INT >= 33 && !context.getSystemService(ActivityManager::class.java).isLowRamDevice)
        compose.setContent { OddwardTheme {
            GlassScene(Modifier.fillMaxSize(), background = {
                Canvas(Modifier.fillMaxSize()) {
                    drawRect(Color.White)
                    val stripe = 12.dp.toPx()
                    var x = 0f
                    while (x < size.width) {
                        drawRect(Color.Black, Offset(x, 0f), Size(stripe, size.height)); x += stripe * 2
                    }
                }
            }, controls = {
                GlassSelect("5 km", "Distance", listOf("Map area", "2 km", "5 km", "10 km", "25 km", "50 km").map { GlassSelectOption(it, it) },
                    "5 km", true, {}, {}, Modifier.align(Alignment.TopEnd).padding(16.dp))
            })
        } }
        compose.waitForIdle()
        val pixels = compose.onNodeWithTag("glass-select").captureToImage().toPixelMap()
        var samples = 0
        var light = 0
        var dark = 0
        for (y in 4 until pixels.height - 4 step 2) for (x in 4 until pixels.width - 4 step 2) {
            val color = pixels[x, y]
            assertTrue("Artificial RGB fringe at $x,$y", maxOf(color.red, color.green, color.blue) - minOf(color.red, color.green, color.blue) < .24f)
            if (color.red > .8f) light++
            if (color.red < .5f) dark++
            samples++
        }
        assertTrue("The captured menu must contain real rendered content", samples > 1000 && light > 100 && dark > 10)
    }
}
