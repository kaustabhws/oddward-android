package com.oddward.app.discovery

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oddward.app.R
import com.oddward.app.ui.*
import com.oddward.app.saves.SaveAction
import com.oddward.core.designsystem.Editorial
import com.oddward.core.designsystem.Interface
import com.oddward.core.designsystem.OddwardColors as C
import com.oddward.core.designsystem.glass.GlassScene
import com.oddward.core.designsystem.glass.GlassSurface

/* Glass expansion adapted from Convx FoldingTabBar/FoldGeometry (C) 2026, GPL-3.0.
 * One persistent surface changes width; Oddward owns its header, query and navigation. */
@Composable internal fun DiscoverySearchHeader(model: SearchViewModel, expanded: Boolean, autofocus: Boolean,
    onFocused: () -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val motion = remember { Animatable(if (expanded) 1f else 0f) }
    val progress = motion.value.coerceIn(0f, 1f)
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val manager = LocalFocusManager.current
    val requestFocus by rememberUpdatedState(autofocus)
    val consumedFocus by rememberUpdatedState(onFocused)
    fun close() { onFocused(); manager.clearFocus(); keyboard?.hide(); model.close() }
    LaunchedEffect(expanded) {
        if (!expanded) { manager.clearFocus(); keyboard?.hide() }
        motion.animateTo(if (expanded) 1f else 0f, spring(dampingRatio = 0.86f, stiffness = 450f))
        if (expanded && requestFocus && model.state.active) { focus.requestFocus(); consumedFocus() }
    }
    val label = stringResource(R.string.search_query_label)
    val openTouch = if (!expanded) Modifier.testTag("open-search").semantics { contentDescription = label }
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onOpen) else Modifier
    // Keep capture and sampling as siblings: a source must never record its own glass.
    GlassScene(modifier.fillMaxWidth().height(discoveryHeaderHeight()), background = {}, controls = {
        BoxWithConstraints(Modifier.fillMaxSize().testTag(if (expanded) "search-header" else "discovery-header")
            .padding(horizontal = 22.dp, vertical = 6.dp)) {
            if (progress < 1f) Brand(Modifier.align(Alignment.CenterStart).testTag("discovery-brand")
                .graphicsLayer { alpha = 1f - progress }.then(if (expanded) Modifier.clearAndSetSemantics {} else Modifier))
            if (progress > 0f) Box(Modifier.align(Alignment.CenterStart).graphicsLayer { alpha = progress }
                .then(if (!expanded) Modifier.clearAndSetSemantics {} else Modifier)) { GlassBack(::close) }
            val width = 36.dp + ((maxWidth - 56.dp).coerceAtLeast(36.dp) - 36.dp) * progress
            val fieldHeight = with(LocalDensity.current) { 18.sp.toDp() + 24.dp }.coerceAtLeast(48.dp)
            val height = 36.dp + (fieldHeight - 36.dp) * progress
            Box(Modifier.align(Alignment.CenterEnd).width(width.coerceAtLeast(48.dp)).height(height.coerceAtLeast(48.dp)).then(openTouch),
                contentAlignment = Alignment.CenterEnd) {
                GlassSurface(Modifier.width(width).height(height).testTag("search-glass")) {
                    Row(Modifier.fillMaxSize().padding(start = 9.dp + 7.dp * progress, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Glyph(GlyphKind.Search, Modifier.size(18.dp + 2.dp * progress), C.Moss)
                        if (expanded || progress > 0f) {
                            Spacer(Modifier.width(10.dp * progress))
                            BasicTextField(model.state.query, model::query, Modifier.weight(1f).focusRequester(focus).graphicsLayer { alpha = progress }
                                .testTag("catalogue-search").then(if (!expanded) Modifier.clearAndSetSemantics {} else Modifier.semantics { contentDescription = label }),
                                singleLine = true, enabled = expanded && model.state.active,
                                textStyle = TextStyle(fontFamily = Interface, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, color = C.Ink),
                                cursorBrush = SolidColor(C.Moss), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { onFocused(); manager.clearFocus(); keyboard?.hide(); model.submit() }),
                                decorationBox = { field -> Box {
                                    if (model.state.query.isEmpty()) Text(stringResource(R.string.search_short_hint), fontFamily = Interface, color = C.Muted, fontSize = 14.sp, lineHeight = 18.sp)
                                    field()
                                } })
                            if (model.state.query.isNotEmpty() && expanded && progress > 0.9f)
                                SearchIcon(GlyphKind.Close, stringResource(R.string.search_clear), { model.query("") })
                        }
                    }
                }
            }
        }
    })
}

@Composable private fun SearchIcon(kind: GlyphKind, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, dark: Boolean = false) {
    Box(modifier.size(48.dp).clip(RoundedCornerShape(50)).background(if (dark) C.Ink else Color.Transparent)
        .semantics { contentDescription = label }.clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Glyph(kind, color = if (dark) Color.White else C.Ink)
    }
}

@Composable internal fun SearchScreen(model: SearchViewModel, list: LazyListState, autofocus: Boolean, onFocused: () -> Unit,
    onPlace: (String) -> Unit, onCollection: (EditorialCollection) -> Unit, showHeader: Boolean = true) {
    val s = model.state
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    fun hideKeyboard() { onFocused(); focusManager.clearFocus(); keyboard?.hide() }
    BackHandler(s.active) { hideKeyboard(); model.close() }
    GlassScene(Modifier.fillMaxSize().background(C.Porcelain), background = {}, controls = {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
            if (showHeader) DiscoverySearchHeader(model, true, autofocus, onFocused, {})
            else Spacer(Modifier.height(discoveryHeaderHeight()))
            if (s.inputError) Text(stringResource(R.string.search_input_error), Modifier.padding(horizontal = 22.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = C.Moss, fontFamily = Interface, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                LazyRow(Modifier.weight(1f).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(SearchKind.entries) { kind ->
                        ChoiceChip(stringResource(when (kind) { SearchKind.All -> R.string.search_all; SearchKind.Places -> R.string.search_places; SearchKind.Collections -> R.string.search_collections }),
                            s.kind == kind, { hideKeyboard(); model.select(kind) }, radio = true)
                    }
                }
                Spacer(Modifier.width(8.dp))
                Box {
                    SearchIcon(GlyphKind.Filter, stringResource(R.string.search_filter_count, s.filters.count), { hideKeyboard(); model.editFilters() }, dark = true)
                    if (s.filters.count > 0) Text(s.filters.count.toString(), Modifier.align(Alignment.TopEnd).background(C.Citron, RoundedCornerShape(50)).padding(horizontal = 5.dp),
                        fontFamily = Interface, fontWeight = FontWeight.Bold, fontSize = 11.sp, color = C.Ink)
                }
            }
            LazyColumn(Modifier.weight(1f).testTag("search-results"), state = list,
                contentPadding = PaddingValues(start = 22.dp, end = 22.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Eyebrow(stringResource(if (s.filters.locality == "all") R.string.search_everywhere else R.string.search_selected_area)) }
                if (s.retrySeconds > 0 && (s.placesLoading || s.collectionsLoading)) item { Copy(stringResource(R.string.search_waiting_seconds, s.retrySeconds)) }
                if (!s.searched) {
                    item { Heading(stringResource(R.string.search_title), size = 26); Copy(stringResource(R.string.search_body), Modifier.padding(top = 10.dp)) }
                    if (s.recent.isNotEmpty()) {
                        item { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Eyebrow(stringResource(R.string.search_recent), Modifier.weight(1f)); TextAction(stringResource(R.string.search_clear_history), model::clearHistory)
                        } }
                        items(s.recent, key = { "recent-$it" }) { query -> TextAction(query, { hideKeyboard(); model.useRecent(query) }, Modifier.fillMaxWidth(), color = C.Ink) }
                    }
                    item { SolidButton(stringResource(R.string.search_browse), { hideKeyboard(); model.submit() }, background = C.Moss) }
                } else {
                    if (s.kind != SearchKind.Collections) {
                        item { Heading(stringResource(R.string.search_places), size = 22) }
                        if (s.placesLoading && s.places.isEmpty()) item { LoadingMessage() }
                        items(s.places, key = { "search-place-${it.id}" }) { place ->
                            SearchPlaceRow(place, s.query) { hideKeyboard(); model.rememberQuery(); onPlace(place.id) }
                        }
                        s.placesFailure?.let { failure -> item { SearchFailure(failure, s.retrySeconds) { model.retry(SearchKind.Places) } } }
                        if (!s.placesLoading && s.placesFailure == null && s.places.isEmpty()) item { SearchEmpty(s.filters.count > 0, model::editFilters) }
                        if (s.placeCursor != null && s.placesFailure == null) item {
                            SolidButton(stringResource(if (s.placesLoading) R.string.catalogue_more_loading else R.string.catalogue_more), { model.more(SearchKind.Places) }, enabled = !s.placesLoading && s.retrySeconds == 0)
                        }
                    }
                    if (s.kind != SearchKind.Places) {
                        item { Heading(stringResource(R.string.search_collections), size = 22) }
                        if (s.collectionsLoading && s.collections.isEmpty()) item { LoadingMessage() }
                        items(s.collections, key = { "search-collection-${it.id}" }) { collection ->
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(C.Ink)
                                .clickable(role = Role.Button) { hideKeyboard(); model.rememberQuery(); onCollection(collection) }.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Eyebrow(pluralStringResource(R.plurals.search_collection_places, collection.place_count, collection.place_count), color = C.Citron)
                                Text(collection.title, fontFamily = Editorial, fontSize = 21.sp, color = Color.White)
                                Text(collection.summary, fontFamily = Interface, fontSize = 14.sp, lineHeight = 21.sp, color = Color.White.copy(alpha = .85f))
                            }
                        }
                        s.collectionsFailure?.let { failure -> item { SearchFailure(failure, s.retrySeconds) { model.retry(SearchKind.Collections) } } }
                        if (!s.collectionsLoading && s.collectionsFailure == null && s.collections.isEmpty()) item { Copy(stringResource(R.string.search_no_collections)) }
                        if (s.collectionCursor != null && s.collectionsFailure == null) item {
                            SolidButton(stringResource(if (s.collectionsLoading) R.string.catalogue_more_loading else R.string.catalogue_more), { model.more(SearchKind.Collections) }, enabled = !s.collectionsLoading && s.retrySeconds == 0)
                        }
                    }
                }
            }
        }
    })
}

@Composable internal fun SearchPlaceRow(place: Place, query: String, onClick: () -> Unit) {
    var imageLoaded by remember(place.id, place.images.firstOrNull()?.url) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.width(78.dp)) {
            PlaceArtwork(place, Modifier.size(78.dp).clip(RoundedCornerShape(16.dp)), showBadge = false, onImageLoaded = { imageLoaded = it })
            Box(Modifier.height(20.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (!imageLoaded) Text(stringResource(R.string.illustration), fontFamily = Interface, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = C.Muted)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Eyebrow(stringResource(InterestLabels[InterestIds.indexOf(place.category).coerceAtLeast(0)]))
            Text(highlightSearch(place.title, query), fontFamily = Editorial, fontSize = 18.sp, lineHeight = 23.sp, color = C.Ink)
            Text(place.summary, maxLines = 2, overflow = TextOverflow.Ellipsis, fontFamily = Interface, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 20.sp, color = C.Muted)
            Text(place.locality_name, fontFamily = Interface, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = C.Moss)
        }
        SaveAction(place, compact = true)
    }
}
internal fun highlightSearch(title: String, query: String) = buildAnnotatedString {
    append(title)
    Regex("[\\p{L}\\p{N}]+").findAll(query).take(20).forEach { word ->
        var start = title.indexOf(word.value, ignoreCase = true)
        while (start >= 0) {
            addStyle(SpanStyle(background = C.Citron.copy(alpha = .65f)), start, start + word.value.length)
            start = title.indexOf(word.value, start + word.value.length, ignoreCase = true)
        }
    }
}
@Composable private fun SearchFailure(failure: DiscoveryFailure, seconds: Int, retry: () -> Unit) {
    Column {
        Copy(stringResource(when (failure) { DiscoveryFailure.Network -> R.string.catalogue_offline; DiscoveryFailure.RateLimited -> R.string.catalogue_limited;
            DiscoveryFailure.InvalidQuery -> R.string.search_expired; else -> R.string.catalogue_error }), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        SolidButton(stringResource(if (seconds > 0) R.string.search_retry_seconds else R.string.retry, seconds), retry,
            Modifier.padding(top = 12.dp), enabled = seconds == 0)
    }
}
@Composable private fun SearchEmpty(filtered: Boolean, filters: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Heading(stringResource(R.string.search_empty_title), size = 23)
        Copy(stringResource(if (filtered) R.string.search_empty_filtered else R.string.search_empty_body))
        if (filtered) TextAction(stringResource(R.string.search_adjust_filters), filters)
    }
}

@Composable private fun ChoiceChip(label: String, checked: Boolean, onClick: () -> Unit, radio: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    val background by animateColorAsState(if (checked) C.Moss else Color.Transparent, tween(180), label = "filter selection")
    Box(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).then(if (radio) Modifier.selectable(checked, interactionSource = interaction, indication = null, role = Role.RadioButton, onClick = onClick)
        else Modifier.toggleable(checked, interactionSource = interaction, indication = null, role = Role.Checkbox, onValueChange = { onClick() })), contentAlignment = Alignment.Center) {
      GlassSurface {
        Text(label, Modifier.heightIn(min = 32.dp).background(background).padding(horizontal = 12.dp, vertical = 7.dp),
            fontFamily = Interface, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = if (checked) Color.White else C.Ink)
      }
    }
}

@Composable internal fun SearchFiltersScreen(model: SearchViewModel, localities: List<Locality>) {
    val draft = model.state.draft ?: return
    CatalogueFilters(draft, localities, model::draft, model::dismissFilters, model::resetDraft, model::applyFilters)
}
@Composable internal fun CatalogueFilters(draft: SearchFilters, localities: List<Locality>, onDraft: (SearchFilters) -> Unit,
    onDismiss: () -> Unit, onReset: () -> Unit, onApply: () -> Unit) {
    BackHandler { onDismiss() }
    GlassScene(Modifier.fillMaxSize().background(C.Porcelain), background = {}, controls = {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                SearchIcon(GlyphKind.Close, stringResource(R.string.search_cancel_filters), onDismiss)
                Text(stringResource(R.string.search_filters), Modifier.weight(1f).wrapContentWidth(), fontFamily = Editorial, fontSize = 21.sp, color = C.Ink)
                TextAction(stringResource(R.string.search_reset), onReset)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Eyebrow(stringResource(R.string.search_interests))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        InterestIds.forEachIndexed { index, id -> ChoiceChip(stringResource(InterestLabels[index]), id in draft.interests,
                            { onDraft(draft.copy(interests = if (id in draft.interests) draft.interests - id else draft.interests + id)) }) }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Eyebrow(stringResource(R.string.search_area))
                    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        ChoiceChip(stringResource(R.string.search_everywhere), draft.locality == "all", { onDraft(draft.copy(locality = "all")) }, true)
                        localities.forEach { locality -> ChoiceChip(locality.name, draft.locality == locality.slug, { onDraft(draft.copy(locality = locality.slug)) }, true) }
                    }
                    Copy(stringResource(R.string.search_area_body))
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Eyebrow(stringResource(R.string.search_duration))
                    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        listOf("any", "short", "medium", "long").zip(listOf(R.string.search_any, R.string.search_short, R.string.search_medium, R.string.search_long)).forEach { (id, label) ->
                            ChoiceChip(stringResource(label), draft.duration == id, { onDraft(draft.copy(duration = id)) }, true)
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Eyebrow(stringResource(R.string.search_fee))
                    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        listOf("any", "free", "paid").zip(listOf(R.string.search_any, R.string.search_free, R.string.search_paid)).forEach { (id, label) ->
                            ChoiceChip(stringResource(label), draft.fee == id, { onDraft(draft.copy(fee = id)) }, true)
                        }
                    }
                    FactCheck(stringResource(R.string.search_include_unknown), draft.includeUnknown) { onDraft(draft.copy(includeUnknown = !draft.includeUnknown)) }
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Eyebrow(stringResource(R.string.search_access))
                    listOf("appointment_free", "step_free", "seating").zip(listOf(R.string.search_appointment_free, R.string.search_step_free, R.string.search_seating)).forEach { (id, label) ->
                        FactCheck(stringResource(label), id in draft.access) { onDraft(draft.copy(access = if (id in draft.access) draft.access - id else draft.access + id)) }
                    }
                    Copy(stringResource(R.string.search_facts_body))
                }
            }
            Column(Modifier.fillMaxWidth().background(C.Porcelain).padding(horizontal = 22.dp, vertical = 8.dp)) {
                SolidButton(stringResource(R.string.search_apply), onApply, background = C.Moss)
            }
        }
    })
}
@Composable private fun FactCheck(label: String, checked: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
        .toggleable(checked, role = Role.Checkbox, onValueChange = { onClick() }).padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(24.dp).background(if (checked) C.Moss else C.Paper, RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) {
            if (checked) Glyph(GlyphKind.Check, Modifier.size(18.dp), Color.White)
        }
        Text(label, fontFamily = Interface, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = C.Ink)
    }
}
