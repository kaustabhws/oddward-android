package com.oddward.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oddward.core.designsystem.Interface
import com.oddward.core.designsystem.OddwardColors as C
import com.oddward.core.designsystem.glass.GlassSurface
import com.oddward.core.designsystem.glass.OddwardGlassMaterial

data class GlassSelectOption(val id: String, val label: String, val enabled: Boolean = true)

/** The shell grows from its fixed top-right corner; callers reserve only the closed height. */
@Composable fun GlassSelect(label: String, title: String, options: List<GlassSelectOption>, selectedId: String,
    expanded: Boolean, toggle: () -> Unit, select: (String) -> Unit, modifier: Modifier = Modifier,
    subtitle: String? = null, icon: GlyphKind = GlyphKind.Locate, enabled: Boolean = true, tag: String = "glass-select",
    refractSelection: Boolean = true) {
    val motion = remember { Animatable(0f) }
    LaunchedEffect(expanded) { motion.animateTo(if (expanded) 1f else 0f, spring(dampingRatio = .86f, stiffness = 450f)) }
    val p = motion.value.coerceIn(0f, 1f)
    val density = LocalDensity.current
    BoxWithConstraints(modifier.widthIn(max = 224.dp)) {
        val rowHeight = with(density) { 18.sp.toDp() + 24.dp }.coerceAtLeast(48.dp)
        val titleHeight = with(density) { (if (subtitle == null) 18.sp else 28.sp).toDp() + 20.dp }.coerceAtLeast(52.dp)
        val fullWidth = 224.dp.coerceAtMost(maxWidth)
        val fullHeight = (titleHeight + rowHeight * options.size + 16.dp).coerceAtMost(maxHeight)
        val closedWidth = 120.dp.coerceAtMost(fullWidth)
        GlassSurface(Modifier.width(closedWidth + (fullWidth - closedWidth) * p)
            .height(36.dp + (fullHeight - 36.dp) * p).testTag(tag)
            .semantics { if (!enabled) disabled() }, onClick = if (!expanded && enabled) toggle else null,
            wash = OddwardGlassMaterial.DockWashAlpha, cornerRadius = 18.dp + 10.dp * p) {
            if (p < 1f) Row(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - p * 4).coerceAtLeast(0f) }
                .then(if (expanded) Modifier.clearAndSetSemantics {} else Modifier.semantics { contentDescription = "$title: $label" }),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Glyph(icon, Modifier.size(15.dp), C.Moss)
                Spacer(Modifier.width(5.dp))
                Text(label, fontFamily = Interface, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = C.Ink)
            }
            if (p > 0f) Column(Modifier.align(Alignment.TopEnd).requiredSize(fullWidth, fullHeight)
                .graphicsLayer { alpha = ((p - .15f) / .85f).coerceIn(0f, 1f); scaleX = .92f + .08f * p; scaleY = .92f + .08f * p; transformOrigin = TransformOrigin(1f, 0f) }
                .then(if (!expanded) Modifier.clearAndSetSemantics {} else Modifier.semantics { paneTitle = title })
                .verticalScroll(rememberScrollState()).padding(8.dp).selectableGroup()) {
                Column(Modifier.fillMaxWidth().heightIn(min = titleHeight), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(title, fontFamily = Interface, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.Muted)
                    subtitle?.let { Text(it, fontFamily = Interface, fontSize = 10.sp, color = C.Muted) }
                }
                options.forEach { option ->
                    Box(Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(50))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                            enabled = enabled && expanded && option.enabled, role = Role.RadioButton) { select(option.id) }
                        .heightIn(min = rowHeight - 4.dp).semantics { selected = selectedId == option.id }) {
                        if (selectedId == option.id) {
                            if (refractSelection) GlassSurface(Modifier.matchParentSize()) {
                                Box(Modifier.matchParentSize().background(C.Ink.copy(alpha = .10f)))
                            } else Box(Modifier.matchParentSize().background(C.Ink.copy(alpha = .10f)))
                        }
                        Row(Modifier.fillMaxWidth().heightIn(min = rowHeight - 4.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(option.label, Modifier.weight(1f), fontFamily = Interface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                color = if (option.enabled) C.Ink else C.Muted)
                            if (selectedId == option.id) Glyph(GlyphKind.Check, Modifier.size(16.dp), C.Moss)
                        }
                    }
                }
            }
        }
    }
}
