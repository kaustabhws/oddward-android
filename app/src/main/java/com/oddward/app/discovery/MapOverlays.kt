package com.oddward.app.discovery

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oddward.app.R
import com.oddward.app.ui.*
import com.oddward.core.designsystem.Editorial
import com.oddward.core.designsystem.Interface
import com.oddward.core.designsystem.OddwardColors as C
import com.oddward.core.designsystem.glass.GlassSurface
import com.oddward.core.designsystem.glass.OddwardGlassMaterial

@Composable internal fun MapDistanceSelector(range: Int?, expanded: Boolean, toggle: () -> Unit, select: (Int?) -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true) {
    // One spring drives the shell and crossfade; option text is laid out once at its final width.
    val motion = remember { Animatable(0f) }
    LaunchedEffect(expanded) { motion.animateTo(if (expanded) 1f else 0f, spring(dampingRatio = .86f, stiffness = 450f)) }
    val p = motion.value.coerceIn(0f, 1f)
    val density = LocalDensity.current
    BoxWithConstraints(modifier.widthIn(max = 224.dp)) {
        val rowHeight = with(density) { 18.sp.toDp() + 24.dp }.coerceAtLeast(48.dp)
        val titleHeight = with(density) { 28.sp.toDp() + 20.dp }.coerceAtLeast(52.dp)
        val fullHeight = (titleHeight + rowHeight * 6 + 16.dp).coerceAtMost(maxHeight)
        val width = 120.dp + 104.dp * p
        val height = 36.dp + (fullHeight - 36.dp) * p
        GlassSurface(Modifier.width(width).height(height).testTag("map-distance"), onClick = if (!expanded) toggle else null,
            wash = OddwardGlassMaterial.SelectionWashAlpha, cornerRadius = 18.dp + 10.dp * p) {
            if (p < 1f) Row(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - p * 4).coerceAtLeast(0f) }
                .then(if (expanded) Modifier.clearAndSetSemantics {} else Modifier),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Glyph(GlyphKind.Locate, Modifier.size(15.dp), C.Moss)
                Spacer(Modifier.width(5.dp))
                Text(range?.let { stringResource(R.string.map_radius_short, it) } ?: stringResource(R.string.map_radius_all),
                    fontFamily = Interface, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = C.Ink)
            }
            if (p > 0f) Column(Modifier.align(Alignment.TopEnd).requiredSize(224.dp, fullHeight)
                .graphicsLayer { alpha = ((p - .15f) / .85f).coerceIn(0f, 1f); scaleX = .92f + .08f * p; scaleY = .92f + .08f * p; transformOrigin = TransformOrigin(1f, 0f) }
                .then(if (!expanded) Modifier.clearAndSetSemantics {} else Modifier.semantics { paneTitle = "Distance" })
                .verticalScroll(rememberScrollState()).padding(8.dp)) {
                Column(Modifier.fillMaxWidth().heightIn(min = titleHeight), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Text(stringResource(R.string.map_radius_hint), fontFamily = Interface, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.Muted)
                    Text(stringResource(R.string.map_view_scope), fontFamily = Interface, fontSize = 10.sp, fontWeight = FontWeight.Medium, color = C.Muted)
                }
                listOf(null, 2, 5, 10, 25, 50).forEach { value ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(20.dp))
                        .background(if (range == value) C.Moss.copy(alpha = .10f) else C.Paper.copy(alpha = .38f))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled && expanded, role = Role.RadioButton) { select(value) }
                        .heightIn(min = rowHeight - 4.dp).padding(horizontal = 14.dp).semantics { selected = range == value },
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(value?.let { stringResource(R.string.map_radius_short, it) } ?: stringResource(R.string.map_radius_all), Modifier.weight(1f),
                            fontFamily = Interface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
                        if (range == value) Glyph(GlyphKind.Check, Modifier.size(16.dp), C.Moss)
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable internal fun MapPlacesDrawer(model: MapViewModel, onPlace: (String) -> Unit) {
    val s = model.state
    val closeLabel = stringResource(R.string.map_close_list)
    val drawerHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } * .82f
    val compact = s.places.isEmpty()
    ModalBottomSheet(onDismissRequest = { if (model.state.list) model.showList() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = C.Porcelain, contentColor = C.Ink,
        contentWindowInsets = { WindowInsets(0) },
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp), tonalElevation = 0.dp,
        scrimColor = C.Ink.copy(alpha = .24f), dragHandle = {
            Box(Modifier.padding(top = 12.dp, bottom = 8.dp).size(36.dp, 4.dp).clip(RoundedCornerShape(50)).background(C.Moss.copy(alpha = .24f)))
        }) {
        // Result lists retain one stable detent; empty/loading/error content wraps within the same maximum.
        Column(Modifier.fillMaxWidth().then(if (compact) Modifier.heightIn(max = drawerHeight) else Modifier.height(drawerHeight))
            .navigationBarsPadding().testTag("map-places-drawer").padding(horizontal = 22.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(if (s.moved) R.string.map_previous_results else R.string.map_results), Modifier.weight(1f), fontFamily = Editorial, fontSize = 20.sp, color = C.Ink)
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(50)).background(C.Paper)
                    .clickable(role = Role.Button) { if (model.state.list) model.showList() }.semantics { contentDescription = closeLabel }, contentAlignment = Alignment.Center) {
                    Glyph(GlyphKind.Close, Modifier.size(18.dp), C.Moss)
                }
            }
            if (compact) Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
                when {
                    s.listLoading -> LoadingMessage()
                    s.listFailure != null -> MapRetry(s.listFailure, s.retrySeconds, model::retryList)
                    else -> MapEmptyResults(model)
                }
            } else LazyColumn(Modifier.weight(1f).testTag("map-places-list"), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(s.places, key = { it.id }) { place ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(C.Paper).padding(12.dp)) {
                        SearchPlaceRow(place, "") { onPlace(place.id) }
                        MapDistance(s.position, place.location)
                    }
                }
                if (s.listLoading) item { LoadingMessage() }
                if (s.listFailure != null) item { MapRetry(s.listFailure, s.retrySeconds, model::retryList) }
                if (s.cursor != null) item { SolidButton(stringResource(R.string.catalogue_more), model::more, enabled = !s.listLoading && s.retrySeconds == 0) }
            }
        }
    }
}

@Composable private fun MapEmptyResults(model: MapViewModel) {
    val s = model.state
    Column(Modifier.fillMaxWidth().testTag("map-list-empty"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Glyph(GlyphKind.Map, Modifier.size(28.dp), C.Moss)
        Text(stringResource(R.string.map_empty), fontFamily = Interface, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.Ink)
        Text(stringResource(R.string.map_empty_body), fontFamily = Interface, fontSize = 13.sp, lineHeight = 19.sp,
            fontWeight = FontWeight.Medium, color = C.Muted)
        SolidButton(stringResource(R.string.map_explore_wider), model::exploreWider, background = C.Moss,
            enabled = s.retrySeconds == 0 && (s.camera.zoom > 0 || s.pending?.radiusKm != null))
        TextAction(stringResource(R.string.map_change_filters), { model.showList(); model.editFilters() })
    }
}
