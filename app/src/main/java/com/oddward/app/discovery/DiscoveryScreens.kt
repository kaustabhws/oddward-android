package com.oddward.app.discovery

import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.oddward.app.R
import com.oddward.app.onboarding.MapIllustration
import com.oddward.app.ui.*
import com.oddward.app.saves.*
import com.oddward.core.designsystem.Editorial
import com.oddward.core.designsystem.Interface
import com.oddward.core.designsystem.OddwardColors as C
import com.oddward.core.designsystem.glass.GlassScene
import com.oddward.core.designsystem.glass.GlassSurface

@Composable private fun PlaceBadge(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.background(C.Paper, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 5.dp),
        fontFamily = Interface, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = C.Moss)
}
@Composable internal fun PlaceArtwork(place: Place, modifier: Modifier, showBadge: Boolean = true, onImageLoaded: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    var loaded by remember(place.id, place.images.firstOrNull()?.url) { mutableStateOf(false) }
    Box(modifier) {
        MapIllustration(Modifier.fillMaxSize())
        place.images.firstOrNull()?.let { image ->
            val assetKey = remember(image.url) { com.oddward.app.offline.storageKey(image.url) }
            val offlineFile = com.oddward.app.offline.LocalOffline.current?.state?.images?.get(assetKey)
            AsyncImage(ImageRequest.Builder(context).data(offlineFile?.let { java.io.File(it) } ?: image.url).crossfade(if (ValueAnimator.areAnimatorsEnabled()) 180 else 0).build(),
                contentDescription = place.title, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                onSuccess = { loaded = true; onImageLoaded(true) }, onError = { loaded = false; onImageLoaded(false) })
        }
        if (showBadge && !loaded) PlaceBadge(stringResource(R.string.illustration), Modifier.align(Alignment.TopEnd).padding(16.dp))
    }
}
@Composable internal fun HomeHeading(modifier: Modifier = Modifier) {
    Text(buildAnnotatedString {
        append(stringResource(R.string.home_title_prefix))
        withStyle(SpanStyle(color = C.Moss, fontStyle = FontStyle.Italic)) { append(stringResource(R.string.home_title_accent)) }
        append(stringResource(R.string.home_title_suffix))
    }, modifier.semantics { heading() }, fontFamily = Editorial, fontWeight = FontWeight.Medium,
        fontSize = 30.sp, lineHeight = 34.sp, color = C.Ink)
}

@Composable fun HomeContent(state: DiscoveryState, model: DiscoveryViewModel, list: LazyListState, scroll: DockScrollConnection) {
    LazyColumn(Modifier.fillMaxSize().nestedScroll(scroll).testTag("home-feed"), state = list,
        contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 124.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Eyebrow(stringResource(R.string.discovery_eyebrow))
            if (state.collection != null) Heading(state.collection.title, Modifier.padding(top = 6.dp), 30)
            else HomeHeading(Modifier.padding(top = 6.dp))
            Copy(state.collection?.summary ?: stringResource(R.string.home_body, state.localities.find { it.slug == state.locality }?.name ?: "Guwahati"), Modifier.padding(top = 8.dp))
            if (state.collection != null) TextAction(stringResource(R.string.back_home), model::closeCollection)
        }
        if (state.collection == null) item {
            val chipHeight = with(LocalDensity.current) { 16.sp.toDp() + 16.dp }
            GlassScene(Modifier.fillMaxWidth().height(chipHeight.coerceAtLeast(48.dp)), background = {}, controls = {
                LazyRow(Modifier.fillMaxSize().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf<String?>(null) + InterestIds) { interest ->
                        val selected = interest == state.feedInterest
                        Box(Modifier.height(chipHeight.coerceAtLeast(48.dp)).widthIn(min = 48.dp).testTag("filter-" + (interest ?: "all"))
                            .selectable(selected, interactionSource = remember { MutableInteractionSource() }, indication = null,
                                role = Role.RadioButton, onClick = { model.filterInterest(interest) }), contentAlignment = Alignment.Center) {
                          GlassSurface(Modifier.height(chipHeight)) {
                            Text(stringResource(if (interest == null) R.string.discover_all else InterestLabels[InterestIds.indexOf(interest)]),
                                Modifier.background(if (selected) C.Moss else Color.Transparent).fillMaxHeight().wrapContentHeight()
                                    .padding(horizontal = 12.dp),
                                fontFamily = Interface, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = if (selected) Color.White else C.Ink)
                          }
                        }
                    }
                }
            })
        }
        if (state.loading && state.places.isEmpty()) item { LoadingMessage() }
        state.failure?.let { error -> item { FailureMessage(error) { if (state.nextCursor != null && state.places.isNotEmpty()) model.loadMore() else model.refresh() } } }
        if (!state.loading && state.failure == null && state.places.isEmpty()) item {
            Heading(stringResource(R.string.catalogue_empty_title), size = 22)
            Copy(stringResource(R.string.catalogue_empty_body), Modifier.padding(vertical = 12.dp))
            SolidButton(stringResource(R.string.catalogue_all), { model.filterInterest(null) })
        }
        state.places.firstOrNull()?.let { featured -> item {
            PlaceCard(featured, featured = true, onClick = { model.showPlace(featured.id) })
        } }
        if (state.collections.isNotEmpty() && state.collection == null) item {
            Eyebrow(stringResource(R.string.collection_label))
            state.collections.forEach { collection ->
                Column(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(24.dp)).background(C.Paper)
                    .clickable(onClickLabel = stringResource(R.string.collection_open)) { model.openCollection(collection) }.padding(20.dp)) {
                    Heading(collection.title, size = 22)
                    Copy(collection.summary, Modifier.padding(top = 8.dp))
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(collection.place_count.toString(), fontFamily = Editorial, fontSize = 21.sp, color = C.Moss)
                        Spacer(Modifier.weight(1f)); Glyph(GlyphKind.Arrow, color = C.Moss)
                    }
                }
            }
        }
        if (state.places.size > 1) item { Heading(stringResource(R.string.more_places), size = 22) }
        items(state.places.drop(1), key = { it.id }) { place -> PlaceCard(place, onClick = { model.showPlace(place.id) }) }
        if (state.nextCursor != null) item {
            SolidButton(stringResource(if (state.loading) R.string.catalogue_more_loading else R.string.catalogue_more), model::loadMore, enabled = !state.loading)
        }
    }
}
@Composable private fun PlaceCard(place: Place, featured: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(if (featured) 280.dp else 220.dp).clip(RoundedCornerShape(28.dp)).testTag("place-" + place.id)
        .clickable(onClickLabel = stringResource(R.string.read_story), onClick = onClick)) {
        PlaceArtwork(place, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(C.Ink.copy(alpha = 0.02f), C.Ink.copy(alpha = 0.95f)))))
        PlaceBadge(stringResource(InterestLabels[InterestIds.indexOf(place.category).coerceAtLeast(0)]),
            Modifier.align(Alignment.TopStart).padding(16.dp).testTag("category-" + place.id))
        SaveAction(place, compact = true, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp))
        Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
            if (featured) Text(stringResource(R.string.featured_label).uppercase(), color = C.Citron,
                fontFamily = Interface, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.5.sp)
            Text(place.title, Modifier.padding(top = 6.dp), fontFamily = Editorial, fontWeight = FontWeight.Medium,
                fontSize = if (featured) 24.sp else 22.sp, lineHeight = 28.sp, color = Color.White)
            Text(place.summary, Modifier.padding(top = 10.dp), fontFamily = Interface, fontSize = 14.sp,
                fontWeight = FontWeight.Medium, lineHeight = 21.sp, color = Color.White.copy(alpha = 0.9f))
        }
    }
}
@Composable internal fun LoadingMessage() {
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(Modifier.size(24.dp), color = C.Moss, strokeWidth = 2.dp)
        Copy(stringResource(R.string.catalogue_loading), Modifier.padding(top = 14.dp))
    }
}
@Composable internal fun FailureMessage(failure: DiscoveryFailure, retry: () -> Unit) {
    Copy(stringResource(when (failure) {
        DiscoveryFailure.Network -> R.string.catalogue_offline
        DiscoveryFailure.RateLimited -> R.string.catalogue_limited
        DiscoveryFailure.Missing -> R.string.detail_unavailable
        else -> R.string.catalogue_error
    }), Modifier.padding(vertical = 12.dp))
    SolidButton(stringResource(R.string.retry), retry)
}
@Composable fun PlaceDetailScreen(state: DiscoveryState, model: DiscoveryViewModel, onVerify: () -> Unit = {}, onSignIn: () -> Unit = {}) {
    val place = state.detail
    val context = LocalContext.current; val uri = LocalUriHandler.current
    var gallery by remember(place?.id) { mutableStateOf(false) }
    var visitDate by remember(place?.id) { mutableStateOf(false) }
    val saves = LocalSaves.current
    var noDirections by remember(place?.id) { mutableStateOf(false) }
    var imageLoaded by remember(place?.id, place?.images?.firstOrNull()?.url) { mutableStateOf(false) }
    val density = LocalDensity.current
    val scroll = remember(state.detailId, density) { DockScrollConnection(with(density) { 28.dp.toPx() }, with(density) { 12.dp.toPx() }) }
    val directions = stringResource(R.string.detail_directions)
    val entrance = remember(state.detailId) { Animatable(0f) }
    LaunchedEffect(state.detailId) { entrance.animateTo(1f, tween(220)) }
    GlassScene(Modifier.fillMaxSize().background(C.Porcelain).graphicsLayer {
        alpha = entrance.value; translationY = (1f - entrance.value) * 14.dp.toPx()
    }, background = {
        Column(Modifier.fillMaxSize().nestedScroll(scroll).verticalScroll(rememberScrollState())
            .testTag("place-detail-scroll").padding(bottom = 130.dp)) {
            if (place != null) {
                PlaceArtwork(place, Modifier.fillMaxWidth().height(370.dp), showBadge = false, onImageLoaded = { imageLoaded = it })
                Column(Modifier.fillMaxWidth().offset(y = (-26).dp).background(C.Porcelain, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Eyebrow(stringResource(InterestLabels[InterestIds.indexOf(place.category).coerceAtLeast(0)]) + " · " + place.locality_name)
                    Heading(place.title, size = 28)
                    Copy(place.summary, color = C.Ink)
                    if (saves != null) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SaveAction(place, modifier = Modifier.weight(1f))
                            SaveAction(place, kind = SavedKind.Visited, modifier = Modifier.weight(1f))
                        }
                        if (!saves.state.confirmed) { Copy(stringResource(R.string.save_check_session)); TextAction(stringResource(R.string.retry), onVerify) }
                        if (saves.state.entries[place.id]?.visited == true) TextAction(stringResource(R.string.save_visit_date), { visitDate = true }, enabled = saves.editable && place.id !in saves.state.pending)
                        SaveFeedback(onVerify)
                        val lists = com.oddward.app.lists.LocalPrivateLists.current
                        if (lists != null) TextAction(stringResource(if (lists.owner == null) R.string.lists_guest_action else R.string.lists_add_to),
                            { if (lists.owner == null) onSignIn() else lists.model.picker(place) }, enabled = lists.owner == null || lists.editable)
                    }
                    if (state.detailLoading) LoadingMessage() else {
                    if (place.images.isNotEmpty()) TextAction(stringResource(R.string.view_photos), { gallery = true })
                    Heading(stringResource(R.string.detail_visiting), size = 22)
                    Column(Modifier.fillMaxWidth().background(C.Paper, RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (place.facts_checked_at != null) {
                            Eyebrow(stringResource(R.string.search_facts_checked, place.facts_checked_at))
                            place.duration_minutes?.let { Copy(stringResource(R.string.search_visit_minutes, it), color = C.Ink) }
                            place.fee_category?.let { Copy(stringResource(if (it == "free") R.string.search_free else R.string.search_paid), color = C.Ink) }
                            listOf(R.string.search_appointment_free to place.appointment_free, R.string.search_step_free to place.step_free, R.string.search_seating to place.seating).forEach { (label, observed) ->
                                if (observed == true) Copy(stringResource(label), color = C.Ink)
                            }
                        }
                        listOf(R.string.detail_access to place.access_note, R.string.detail_fees to place.fee_note, R.string.detail_hours to place.opening_note).forEach { (label, value) ->
                            Eyebrow(stringResource(label)); Copy(value, color = C.Ink)
                        }
                    }
                    Copy(stringResource(R.string.detail_source_date, place.source_checked_at))
                    Heading(stringResource(R.string.detail_story), size = 22)
                    Copy(place.story, color = C.Ink)
                    Heading(stringResource(R.string.detail_sources), size = 22)
                    Copy(place.source_title)
                    TextAction(stringResource(R.string.detail_source_open), { runCatching { uri.openUri(place.source_url) } })
                    place.location?.let { point ->
                        Copy(stringResource(if (point.precision == "public_approximate") R.string.map_approximate else R.string.map_public_position))
                        TextAction(stringResource(R.string.map_position_source), { runCatching { uri.openUri(point.source_url) } })
                    }
                    place.images.forEach { Copy(stringResource(R.string.photo_attribution, it.attribution)) }
                    }
                    if (noDirections) Copy(stringResource(R.string.detail_directions_failed))
                }
            } else Column(Modifier.statusBarsPadding().padding(top = 100.dp, start = 24.dp, end = 24.dp)) {
                if (state.detailLoading) LoadingMessage()
                state.detailFailure?.let { FailureMessage(it) { state.detailId?.let(model::showPlace) } }
            }
        }
    }, controls = {
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(20.dp).testTag("detail-top-row"), verticalAlignment = Alignment.CenterVertically) {
            GlassBack(model::closePlace, Modifier.testTag("detail-back"))
            Spacer(Modifier.weight(1f))
            if (place != null && !imageLoaded) PlaceBadge(stringResource(R.string.illustration), Modifier.testTag("detail-illustration").padding(end = 8.dp))
            if (place != null) com.oddward.app.lists.ListHeart(place, onSignIn)
        }
        if (place != null && !state.detailLoading) ExtendedFloatingActionButton(
            onClick = {
                val query = Uri.encode(place.title + ", " + place.locality_name)
                try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + query))) }
                catch (_: ActivityNotFoundException) { noDirections = true }
            },
            modifier = Modifier.align(Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(end = 20.dp, bottom = 12.dp).testTag("directions-action")
                .semantics { if (scroll.compact) contentDescription = directions },
            expanded = !scroll.compact,
            shape = RoundedCornerShape(50), containerColor = C.Moss, contentColor = Color.White,
            icon = { Glyph(GlyphKind.Navigation, Modifier.size(22.dp), Color.White) },
            text = { Text(directions, fontFamily = Interface, fontWeight = FontWeight.Bold, fontSize = 14.sp) },
        )
    })
    if (visitDate && place != null) VisitDateDialog(saves?.state?.entries?.get(place.id)?.visited_on, { visitDate = false }, {
        saves?.model?.date(place.id, it); visitDate = false
    })
    if (gallery && place != null) Dialog(onDismissRequest = { gallery = false }) {
        Column(Modifier.clip(RoundedCornerShape(24.dp)).background(C.Porcelain).padding(16.dp)) {
            var index by remember { mutableIntStateOf(0) }
            AsyncImage(place.images[index].url, place.title, Modifier.fillMaxWidth().height(300.dp), contentScale = ContentScale.Fit)
            Copy(place.images[index].attribution, Modifier.padding(vertical = 12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextAction("←", { index = (index - 1 + place.images.size) % place.images.size })
                Copy("${index + 1} / ${place.images.size}")
                TextAction("→", { index = (index + 1) % place.images.size })
            }
            TextAction(stringResource(R.string.close_gallery), { gallery = false })
        }
    }
}
@Composable fun BoundaryContent(tab: MainTab?, onHome: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(top = 24.dp, bottom = 130.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Glyph(if (tab == MainTab.Map) GlyphKind.Map else if (tab == MainTab.Saved) GlyphKind.Bookmark else GlyphKind.Plus, Modifier.size(44.dp), C.Moss)
        Heading(stringResource(if (tab == MainTab.Map) R.string.map_boundary_title else if (tab == MainTab.Saved) R.string.saved_boundary_title else R.string.add_boundary_title))
        Copy(stringResource(if (tab == MainTab.Map) R.string.map_boundary_body else if (tab == MainTab.Saved) R.string.saved_boundary_body else R.string.add_boundary_body))
        SolidButton(stringResource(R.string.back_home), onHome)
    }
}
