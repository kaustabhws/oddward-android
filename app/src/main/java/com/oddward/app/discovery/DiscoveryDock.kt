/* Glass-specific collapse mechanics adapted from Convx FloatingTabBar (C) 2026, GPL-3.0.
 * Oddward keeps all four destinations visible, with a separate Add glass pill. */
package com.oddward.app.discovery

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import com.oddward.app.R
import com.oddward.app.ui.Glyph
import com.oddward.app.ui.GlyphKind
import com.oddward.core.designsystem.Interface
import com.oddward.core.designsystem.OddwardColors as C
import com.oddward.core.designsystem.glass.GlassSurface
import com.oddward.core.designsystem.glass.OddwardGlassMaterial
import kotlin.math.floor
import kotlin.math.sign

class DockScrollConnection(private val collapsePx: Float, private val expandPx: Float) : NestedScrollConnection {
    var compact by mutableStateOf(false); private set
    private var accumulated = 0f
    fun expand() { compact = false; accumulated = 0f }
    fun scrolled(delta: Float, atTop: Boolean = false) {
        if (atTop) { expand(); return }
        if (delta == 0f) return
        if (accumulated.sign != delta.sign) accumulated = 0f
        accumulated += delta
        if (!compact && accumulated <= -collapsePx) { compact = true; accumulated = 0f }
        else if (compact && accumulated >= expandPx) expand()
    }
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        scrolled(consumed.y, available.y > 0.5f && consumed.y == 0f)
        return Offset.Zero
    }
}
internal fun dockTabAt(point: Offset, width: Float, height: Float, itemWidth: Float, padding: Float, rtl: Boolean): Int? {
    if (!point.x.isFinite() || !point.y.isFinite() || itemWidth <= 0f || point.y !in 0f..height) return null
    val x = if (rtl) width - point.x else point.x
    if (x < padding || x >= padding + itemWidth * MainTab.entries.size) return null
    return floor((x - padding) / itemWidth).toInt()
}
@Composable fun DiscoveryDock(tab: MainTab, compact: Boolean, onTab: (MainTab) -> Unit, onAdd: () -> Unit, modifier: Modifier = Modifier) {
    val progress by animateFloatAsState(if (compact) 0f else 1f, spring(dampingRatio = 0.85f, stiffness = 450f), label = "dock size")
    var dragSelection by remember { mutableStateOf<Float?>(null) }
    val settledSelection by animateFloatAsState(dragSelection ?: tab.ordinal.toFloat(), spring(dampingRatio = 1f, stiffness = 1000f), label = "glass selection")
    val selection = dragSelection ?: settledSelection
    val currentTab by rememberUpdatedState(tab)
    val selectTab by rememberUpdatedState(onTab)
    val labels = listOf(R.string.nav_home, R.string.nav_map, R.string.nav_saved, R.string.nav_you)
    val icons = listOf(GlyphKind.Home, GlyphKind.Map, GlyphKind.Bookmark, GlyphKind.User)
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val expanded = ((maxWidth - 74.dp) / 4).coerceIn(48.dp, 68.dp)
        val itemWidth = 48.dp + (expanded - 48.dp) * progress
        val density = LocalDensity.current
        val labelHeight = with(density) { 14.sp.toDp() }.coerceAtLeast(18.dp)
        val height = 52.dp + (labelHeight - 2.dp) * progress
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val itemPx = with(density) { itemWidth.toPx() }
        val paddingPx = with(density) { 4.dp.toPx() }
        val heightPx = with(density) { height.toPx() }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassSurface(Modifier.width(itemWidth * 4 + 8.dp).height(height).testTag("main-nav-pill")
                .pointerInput(itemPx, heightPx, rtl) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val width = size.width.toFloat()
                        if (dockTabAt(down.position, width, heightPx, itemPx, paddingPx, rtl) != currentTab.ordinal) return@awaitEachGesture
                        // Convx FloatingTabBarTabs / DampedDragAnimation: normalize travel by tab width; commit on release.
                        val origin = currentTab.ordinal
                        val startX = down.position.x
                        fun preview(x: Float) = (origin + (x - startX) / itemPx * if (rtl) -1f else 1f).coerceIn(0f, 3f)
                        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                            change.consume(); dragSelection = preview(change.position.x)
                        } ?: return@awaitEachGesture
                        try {
                            while (true) {
                                val change = awaitPointerEvent().changes.find { it.id == drag.id } ?: break
                                if (change.isConsumed) break
                                if (!change.pressed) {
                                    dockTabAt(change.position, width, heightPx, itemPx, paddingPx, rtl)?.let { selectTab(MainTab.entries[it]) }
                                    change.consume(); break
                                }
                                dragSelection = preview(change.position.x); change.consume()
                            }
                        } finally { dragSelection = null }
                    }
                }) {
                Box(Modifier.matchParentSize().background(C.Porcelain.copy(alpha = OddwardGlassMaterial.DockWashAlpha)))
                GlassSurface(Modifier.align(Alignment.CenterStart).offset { IntOffset((4.dp + itemWidth * selection).roundToPx(), 0) }
                    .width(itemWidth).height(height - 8.dp)) {
                    Box(Modifier.matchParentSize().background(C.Porcelain.copy(alpha = OddwardGlassMaterial.SelectionWashAlpha)))
                }
                Row(Modifier.padding(horizontal = 4.dp).selectableGroup()) {
                    MainTab.entries.forEachIndexed { index, destination ->
                        val label = stringResource(labels[index])
                        Column(Modifier.width(itemWidth).height(height).testTag("nav-" + destination.name.lowercase())
                            .semantics { contentDescription = label }
                            .selectable(tab == destination, interactionSource = remember { MutableInteractionSource() }, indication = null,
                                role = Role.Tab, onClick = { onTab(destination) }),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Glyph(icons[index], Modifier.size(23.dp), if (tab == destination) C.Moss else C.Ink)
                            Box(Modifier.height(labelHeight * progress).clip(RoundedCornerShape(0.dp)).graphicsLayer { alpha = progress }, contentAlignment = Alignment.Center) {
                                if (progress > 0.01f) Text(label, color = C.Ink,
                                    fontFamily = Interface, fontWeight = FontWeight.Bold, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            val add = stringResource(R.string.nav_add)
            GlassSurface(Modifier.size(48.dp + 8.dp * progress).testTag("add-nav-pill").semantics { contentDescription = add }, onClick = onAdd) {
                Box(Modifier.matchParentSize().background(C.Porcelain.copy(alpha = OddwardGlassMaterial.DockWashAlpha)))
                Glyph(GlyphKind.Plus, Modifier.size(25.dp), C.Moss)
            }
        }
    }
}
