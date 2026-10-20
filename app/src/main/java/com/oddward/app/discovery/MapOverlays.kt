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
    val options = listOf(null, 2, 5, 10, 25, 50).map { value ->
        GlassSelectOption(value?.toString() ?: "all", value?.let { stringResource(R.string.map_radius_short, it) } ?: stringResource(R.string.map_radius_all))
    }
    GlassSelect(range?.let { stringResource(R.string.map_radius_short, it) } ?: stringResource(R.string.map_radius_all),
        stringResource(R.string.map_radius_hint), options, range?.toString() ?: "all", expanded, toggle,
        { select(it.toIntOrNull()) }, modifier, subtitle = stringResource(R.string.map_view_scope), enabled = enabled, tag = "map-distance")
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
