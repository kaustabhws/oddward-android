package com.oddward.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import com.oddward.core.designsystem.OddwardColors

enum class GlyphKind { Back, Arrow, Eye, EyeOff, Lock, Check, Bookmark, Navigation, Shuffle, Home, Map, User, Plus, Search, Filter, Close, Locate, Layers, List, North, Heart, Download, More, Note, Grip, Sort, Refresh }

@Composable
fun Glyph(kind: GlyphKind, modifier: Modifier = Modifier.size(22.dp), color: Color = OddwardColors.Ink) {
    Canvas(modifier) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val path = Path()
            when (kind) {
                GlyphKind.Heart -> {
                    path.moveTo(12f, 21f); path.cubicTo(9f, 18f, 2f, 14f, 2f, 8f)
                    path.cubicTo(2f, 1f, 10f, 1f, 12f, 6f); path.cubicTo(14f, 1f, 22f, 1f, 22f, 8f)
                    path.cubicTo(22f, 14f, 15f, 18f, 12f, 21f); path.close()
                }
                GlyphKind.Download -> {
                    path.moveTo(12f, 3f); path.lineTo(12f, 15f); path.moveTo(7f, 10f); path.lineTo(12f, 15f); path.lineTo(17f, 10f)
                    path.moveTo(4f, 16f); path.lineTo(4f, 21f); path.lineTo(20f, 21f); path.lineTo(20f, 16f)
                }
                GlyphKind.Refresh -> {
                    path.moveTo(20f, 8f); path.cubicTo(14f, -1f, 2f, 4f, 4f, 13f)
                    path.moveTo(20f, 3f); path.lineTo(20f, 8f); path.lineTo(15f, 8f)
                    path.moveTo(4f, 16f); path.cubicTo(10f, 25f, 22f, 20f, 20f, 11f)
                    path.moveTo(4f, 21f); path.lineTo(4f, 16f); path.lineTo(9f, 16f)
                }
                GlyphKind.More -> listOf(5f, 12f, 19f).forEach { drawCircle(color, 1.5f, Offset(it, 12f)) }
                GlyphKind.Note -> {
                    path.moveTo(4f, 3f); path.lineTo(20f, 3f); path.lineTo(20f, 15f); path.lineTo(14f, 21f); path.lineTo(4f, 21f); path.close()
                    path.moveTo(14f, 21f); path.lineTo(14f, 15f); path.lineTo(20f, 15f)
                    path.moveTo(8f, 8f); path.lineTo(16f, 8f); path.moveTo(8f, 12f); path.lineTo(13f, 12f)
                }
                GlyphKind.Grip -> listOf(6f, 12f, 18f).forEach { y -> listOf(9f, 15f).forEach { x -> drawCircle(color, 1f, Offset(x, y)) } }
                GlyphKind.Sort -> {
                    path.moveTo(7f, 3f); path.lineTo(7f, 21f); path.moveTo(3f, 7f); path.lineTo(7f, 3f); path.lineTo(11f, 7f)
                    path.moveTo(17f, 3f); path.lineTo(17f, 21f); path.moveTo(13f, 17f); path.lineTo(17f, 21f); path.lineTo(21f, 17f)
                }
                GlyphKind.North -> {
                    path.moveTo(12f, 2f); path.lineTo(20f, 21f); path.lineTo(12f, 17f); path.lineTo(4f, 21f); path.close()
                }
                GlyphKind.Locate -> {
                    drawCircle(color, 7f, Offset(12f, 12f), style = stroke); drawCircle(color, 2f, Offset(12f, 12f), style = stroke)
                    path.moveTo(12f, 1f); path.lineTo(12f, 5f); path.moveTo(12f, 19f); path.lineTo(12f, 23f)
                    path.moveTo(1f, 12f); path.lineTo(5f, 12f); path.moveTo(19f, 12f); path.lineTo(23f, 12f)
                }
                GlyphKind.Layers -> {
                    path.moveTo(3f, 8f); path.lineTo(12f, 3f); path.lineTo(21f, 8f); path.lineTo(12f, 13f); path.close()
                    path.moveTo(3f, 13f); path.lineTo(12f, 18f); path.lineTo(21f, 13f)
                    path.moveTo(3f, 18f); path.lineTo(12f, 23f); path.lineTo(21f, 18f)
                }
                GlyphKind.List -> {
                    listOf(5f, 12f, 19f).forEach { y -> drawCircle(color, 1f, Offset(4f, y)); path.moveTo(9f, y); path.lineTo(21f, y) }
                }
                GlyphKind.Search -> {
                    drawCircle(color, 7f, Offset(10.5f, 10.5f), style = stroke)
                    path.moveTo(16f, 16f); path.lineTo(21f, 21f)
                }
                GlyphKind.Close -> { path.moveTo(6f, 6f); path.lineTo(18f, 18f); path.moveTo(18f, 6f); path.lineTo(6f, 18f) }
                GlyphKind.Filter -> {
                    path.moveTo(3f, 7f); path.lineTo(21f, 7f); path.moveTo(3f, 17f); path.lineTo(21f, 17f)
                    drawCircle(color, 2.5f, Offset(8f, 7f), style = stroke); drawCircle(color, 2.5f, Offset(16f, 17f), style = stroke)
                }
                GlyphKind.Home -> {
                    path.moveTo(3f, 10f); path.lineTo(12f, 3f); path.lineTo(21f, 10f); path.lineTo(21f, 21f)
                    path.lineTo(15f, 21f); path.lineTo(15f, 14f); path.lineTo(9f, 14f); path.lineTo(9f, 21f); path.lineTo(3f, 21f); path.close()
                }
                GlyphKind.Map -> {
                    path.moveTo(3f, 5f); path.lineTo(9f, 3f); path.lineTo(15f, 6f); path.lineTo(21f, 3f); path.lineTo(21f, 19f)
                    path.lineTo(15f, 22f); path.lineTo(9f, 19f); path.lineTo(3f, 21f); path.close()
                    path.moveTo(9f, 3f); path.lineTo(9f, 19f); path.moveTo(15f, 6f); path.lineTo(15f, 22f)
                }
                GlyphKind.User -> {
                    drawCircle(color, 4f, Offset(12f, 8f), style = stroke)
                    path.moveTo(4f, 21f); path.cubicTo(4f, 12f, 20f, 12f, 20f, 21f)
                }
                GlyphKind.Plus -> { path.moveTo(12f, 4f); path.lineTo(12f, 20f); path.moveTo(4f, 12f); path.lineTo(20f, 12f) }
                GlyphKind.Shuffle -> {
                    path.moveTo(3f, 6f); path.lineTo(7f, 6f); path.lineTo(17f, 18f); path.lineTo(21f, 18f)
                    path.moveTo(18f, 15f); path.lineTo(21f, 18f); path.lineTo(18f, 21f)
                    path.moveTo(3f, 18f); path.lineTo(7f, 18f); path.lineTo(10f, 14.5f)
                    path.moveTo(14f, 9.5f); path.lineTo(17f, 6f); path.lineTo(21f, 6f)
                    path.moveTo(18f, 3f); path.lineTo(21f, 6f); path.lineTo(18f, 9f)
                }
                GlyphKind.Back -> { path.moveTo(14.5f, 5f); path.lineTo(7.5f, 12f); path.lineTo(14.5f, 19f) }
                GlyphKind.Arrow -> {
                    path.moveTo(4f, 12f); path.lineTo(20f, 12f)
                    path.moveTo(13f, 5f); path.lineTo(20f, 12f); path.lineTo(13f, 19f)
                }
                GlyphKind.Eye, GlyphKind.EyeOff -> {
                    path.moveTo(2f, 12f); path.cubicTo(7f, 3f, 17f, 3f, 22f, 12f)
                    path.cubicTo(17f, 21f, 7f, 21f, 2f, 12f)
                    drawCircle(color, 3f, Offset(12f, 12f), style = stroke)
                    if (kind == GlyphKind.EyeOff) { path.moveTo(3f, 3f); path.lineTo(21f, 21f) }
                }
                GlyphKind.Lock -> {
                    path.moveTo(7f, 10f); path.lineTo(7f, 7f); path.cubicTo(7f, 0f, 17f, 0f, 17f, 7f); path.lineTo(17f, 10f)
                    path.moveTo(5f, 10f); path.lineTo(19f, 10f); path.lineTo(19f, 21f); path.lineTo(5f, 21f); path.close()
                }
                GlyphKind.Check -> { path.moveTo(5f, 12f); path.lineTo(10f, 17f); path.lineTo(20f, 7f) }
                GlyphKind.Bookmark -> {
                    path.moveTo(6f, 3f); path.lineTo(18f, 3f); path.lineTo(18f, 21f)
                    path.lineTo(12f, 17f); path.lineTo(6f, 21f); path.close()
                }
                GlyphKind.Navigation -> {
                    path.moveTo(21f, 3f); path.lineTo(15f, 21f); path.lineTo(11f, 13f)
                    path.lineTo(3f, 9f); path.close()
                }
            }
            drawPath(path, color, style = stroke)
        }
    }
}
