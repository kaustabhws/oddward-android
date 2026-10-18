package com.oddward.app.onboarding

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.oddward.core.designsystem.OddwardColors as C
import com.oddward.core.designsystem.R as DesignR

/** Decorative map from the approved concept; never a real map or location result. */
@Composable
fun MapIllustration(modifier: Modifier = Modifier) {
    val paths = remember {
        listOf(
            "M-10 300C80 290 150 330 230 300s120-60 190-50",
            "M120 -10C130 120 110 230 150 330s40 200 20 300",
            "M-10 560C90 540 170 560 260 520s110-30 160-26",
            "M300 -10c-10 120 20 210 0 320s-40 180-30 300",
            "M40 -10c20 90 0 170 30 240s10 180 40 260",
            "M-10 150c90 10 170-20 250 0s110 20 170 10",
            "M-10 430c80-6 140 20 220 4s130-30 200-20",
            "M210 -10c0 80 30 150 20 230",
            "M200 330c20 60 70 100 70 180",
            "M60 220c40 20 80 10 120 30",
            "M240 380c40-10 90 0 170-10",
            "M-10 360c50 0 80 20 130 10",
            "M340 560c10-60-10-120 20-200",
        ).map { PathParser().parsePathString(it).toPath() }
    }
    val river = remember { PathParser().parsePathString("M-20 640C60 610 120 650 200 632s150-58 240-40V900H-20Z").toPath() }
    Canvas(modifier.clip(RoundedCornerShape(30.dp))) {
        drawRect(Color(0xFFECE8DE))
        val zoom = maxOf(size.width / 400f, size.height / 860f)
        clipRect {
            translate((size.width - 400f * zoom) / 2, (size.height - 860f * zoom) / 2) {
                scale(zoom, pivot = Offset.Zero) {
                    repeat(11) { r -> repeat(6) { c ->
                        val x = c * 72f - 20 + (r % 2) * 18
                        val y = r * 62f + 10
                        rotate((r % 3 - 9).toFloat(), Offset(x, y)) {
                            drawRoundRect(Color(0xFFE3DED2), Offset(x, y),
                                Size(56f - ((r + c) % 3) * 6, 46f - ((r * c) % 2) * 8), CornerRadius(5f))
                        }
                    } }
                    drawOval(Color(0xFFD7E0CC), Offset(250f, 120f), Size(110f, 90f))
                    drawOval(Color(0xFFD7E0CC), Offset(14f, 420f), Size(94f, 62f))
                    drawOval(Color(0xFFD7E0CC), Offset(286f, 470f), Size(70f, 54f))
                    drawPath(river, Color(0xFFC9D9D4))
                    paths.forEachIndexed { index, path ->
                        drawPath(path, Color(0xFFFBFAF6), style = Stroke(
                            width = if (index < 5) (11 - index).toFloat() else 4f, cap = StrokeCap.Round))
                    }
                }
            }
        }
    }
}

@Composable
fun MapPin(modifier: Modifier = Modifier, selected: Boolean = false) {
    Box(modifier.size(if (selected) 40.dp else 25.dp, if (selected) 48.dp else 30.dp)
        .background(if (selected) C.Citron else C.Ink, RoundedCornerShape(topStartPercent = 50, topEndPercent = 50,
            bottomStartPercent = 20, bottomEndPercent = 20)), contentAlignment = Alignment.Center) {
        if (selected) Image(painterResource(DesignR.drawable.oddward_mark), null, Modifier.size(29.dp))
        else Box(Modifier.size(6.dp).background(C.Citron, RoundedCornerShape(50)))
    }
}
