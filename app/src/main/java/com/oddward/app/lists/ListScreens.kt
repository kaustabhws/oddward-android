package com.oddward.app.lists

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import com.oddward.core.designsystem.glass.GlassSurface
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.oddward.app.R
import com.oddward.app.discovery.*
import com.oddward.app.saves.SaveFailure
import com.oddward.app.ui.*
import com.oddward.core.designsystem.Editorial
import com.oddward.core.designsystem.Interface
import com.oddward.core.designsystem.OddwardColors as C
import com.oddward.core.designsystem.glass.GlassScene
import kotlinx.coroutines.delay

@Composable fun ListHeart(place: Place, signIn: () -> Unit) {
    val session = LocalPrivateLists.current ?: return
    GlassIcon(stringResource(R.string.lists_heart), GlyphKind.Heart,
        { if (session.owner == null) signIn() else session.model.picker(place) },
        Modifier.testTag("list-heart"), dark = true, enabled = session.owner == null || session.editable)
}

@Composable fun PrivateListsSection(onSignIn: () -> Unit, verify: () -> Unit) {
    val session = LocalPrivateLists.current ?: return
    val s = session.state; val model = session.model
    LaunchedEffect(session.owner, session.confirmed) { if (session.owner != null && session.confirmed) model.index() }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (com.oddward.app.offline.LocalOffline.current?.state?.edits?.isNotEmpty() == true) com.oddward.app.offline.OfflineSummary()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Heading(stringResource(R.string.lists_yours), Modifier.weight(1f), size = 23)
            Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                Row(Modifier.clip(RoundedCornerShape(50)).background(C.Ink).clickable(enabled = session.editable, role = Role.Button, onClick = model::newList)
                    .padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Glyph(GlyphKind.Plus, Modifier.size(16.dp), Color.White)
                    Text(stringResource(R.string.lists_create), fontFamily = Interface, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
        when {
            session.owner == null -> { Copy(stringResource(R.string.lists_guest)); TextAction(stringResource(R.string.you_signin), onSignIn) }
            !session.confirmed || !s.confirmed -> { Copy(stringResource(R.string.save_check_session)); TextAction(stringResource(R.string.retry), verify) }
            else -> {
                ListError(verify)
                if (s.loading && !s.loaded) ListLoading()
                if (s.loaded && s.lists.isEmpty() && s.failure == null) Copy(stringResource(R.string.lists_empty))
                s.lists.firstOrNull()?.let { ListTile(it, { model.open(it.id) }) }
                s.lists.drop(1).chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        pair.forEach { list -> ListCoverTile(list, Modifier.weight(1f)) { model.open(list.id) } }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                if (s.cursor != null) TextAction(stringResource(R.string.catalogue_more), { model.index(true) }, enabled = !s.loading && session.editable)
            }
        }
    }
}
@Composable private fun ListTile(list: PrivateList, onClick: () -> Unit, trailing: @Composable (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(C.Paper).border(1.dp, C.Line, RoundedCornerShape(22.dp))
        .clickable(role = Role.Button, onClick = onClick).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(if (trailing == null) 104.dp else 72.dp).clip(RoundedCornerShape(16.dp)).background(C.Moss.copy(alpha = .10f)), contentAlignment = Alignment.Center) {
            if (list.covers.isEmpty()) Glyph(GlyphKind.List, Modifier.size(24.dp), C.Moss)
            else {
                val tiles = list.covers.take(4)
                if (tiles.size == 1) PlaceArtwork(tiles[0], Modifier.fillMaxSize(), showBadge = false)
                else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    tiles.chunked(2).forEach { pair -> Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        pair.forEach { PlaceArtwork(it, Modifier.weight(1f).fillMaxHeight(), showBadge = false) }
                    } }
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(list.title, fontFamily = Editorial, fontSize = 19.sp, lineHeight = 23.sp, color = C.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(pluralStringResource(R.plurals.save_count, list.item_count, list.item_count), fontFamily = Interface, fontSize = 12.sp, color = C.Muted)
            val pack = com.oddward.app.offline.LocalOffline.current?.state?.packs?.find { it.id == list.id }
            if (pack?.status == "ready") Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Glyph(GlyphKind.Check, Modifier.size(13.dp), C.Moss)
                Text(stringResource(R.string.offline_ready), fontFamily = Interface, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = C.Moss)
            }
        }
        if (trailing != null) trailing() else Glyph(GlyphKind.Arrow, Modifier.size(18.dp), C.Moss)
    }
}

@Composable private fun ListCoverTile(list: PrivateList, modifier: Modifier, open: () -> Unit) {
    Box(modifier.height(150.dp).clip(RoundedCornerShape(22.dp)).background(C.Moss).clickable(role = Role.Button, onClick = open)) {
        list.covers.firstOrNull()?.let { PlaceArtwork(it, Modifier.fillMaxSize(), showBadge = false) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, C.Ink.copy(alpha = .85f)))))
        Column(Modifier.align(Alignment.BottomStart).padding(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(list.title, fontFamily = Editorial, fontSize = 17.sp, lineHeight = 21.sp, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(pluralStringResource(R.plurals.save_count, list.item_count, list.item_count), fontFamily = Interface, fontSize = 11.sp, color = Color.White.copy(alpha = .85f))
        }
    }
}

@Composable fun PrivateListScreen(onPlace: (String) -> Unit, verify: () -> Unit) {
    val session = LocalPrivateLists.current ?: return
    val s = session.state; val model = session.model; val d = s.detail
    val entrance = remember(s.selectedId) { Animatable(0f) }
    LaunchedEffect(s.selectedId) { entrance.animateTo(1f, tween(200)) }
    var options by remember(s.selectedId) { mutableStateOf(false) }
    var deleting by remember(s.selectedId) { mutableStateOf(false) }
    var remove by remember(s.selectedId) { mutableStateOf<ListItem?>(null) }
    BackHandler { if (s.adding) model.closeSearch() else model.close() }
    if (s.adding) { AddListPlaces(verify); return }
    GlassScene(Modifier.fillMaxSize().background(C.Porcelain).graphicsLayer { alpha = entrance.value; translationY = (1f - entrance.value) * 8.dp.toPx() }, background = {
        LazyColumn(Modifier.fillMaxSize().testTag("private-list-detail"), contentPadding = PaddingValues(bottom = 104.dp)) {
            item {
                GlassScene(Modifier.fillMaxWidth().height(310.dp), background = {
                    d?.covers?.firstOrNull()?.let { PlaceArtwork(it, Modifier.fillMaxSize(), showBadge = false) }
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, C.Ink.copy(alpha = .88f)))))
                }, controls = {
                    Column(Modifier.align(Alignment.BottomStart).padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
                        PrivateLabel(stringResource(R.string.lists_private), dark = true)
                        Text(d?.title ?: stringResource(R.string.lists_private), Modifier.padding(top = 10.dp), fontFamily = Editorial,
                            fontWeight = FontWeight.Medium, fontSize = 36.sp, lineHeight = 40.sp, color = Color.White)
                    }
                })
            }
            item { Column(Modifier.fillMaxWidth().layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val overlap = 24.dp.roundToPx()
                layout(placeable.width, (placeable.height - overlap).coerceAtLeast(0)) { placeable.placeRelative(0, -overlap) }
            }.background(C.Porcelain, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)).padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (d != null) {
                    if (d.id in session.queued) com.oddward.app.offline.OfflineSummary()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        ListRoutePreview(d, Modifier.weight(1f))
                        Column(Modifier.width(118.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(pluralStringResource(R.plurals.save_count, d.item_count, d.item_count), fontFamily = Interface, fontSize = 12.sp, color = C.Muted)
                            val pack = com.oddward.app.offline.LocalOffline.current?.state?.packs?.find { it.id == d.id }
                            if (pack?.status == "ready") Text(stringResource(R.string.offline_ready), fontFamily = Interface, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = C.Moss)
                        }
                    }
                }
                ListError(verify)
                if (s.detailLoading && d == null) ListLoading()
                if (d != null && d.items.isEmpty()) { Heading(stringResource(R.string.lists_empty_detail), size = 23); Copy(stringResource(R.string.lists_empty_detail_body)) }
            } }
            items(d?.items.orEmpty(), key = { it.place_id }) { row ->
                Row(Modifier.animateItem().padding(horizontal = 22.dp).fillMaxWidth().combinedClickable(
                    onClick = { if (row.place != null) onPlace(row.place_id) }, onLongClick = { if (session.editable) remove = row })
                    .semantics { customActions = listOf(CustomAccessibilityAction("Remove place from list") { if (session.editable) { remove = row; true } else false }) }
                    .padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(GlyphKind.Grip, Modifier.size(18.dp), C.Muted.copy(alpha = .6f))
                    row.place?.let { PlaceArtwork(it, Modifier.size(60.dp).clip(RoundedCornerShape(16.dp)), showBadge = false) }
                        ?: Box(Modifier.size(60.dp).background(C.MossSoft, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) { Glyph(GlyphKind.Lock, color = C.Moss) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(String.format(java.util.Locale.getDefault(), "%02d", row.position + 1), fontFamily = Interface, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = C.Clay)
                        Text(row.place?.title ?: stringResource(R.string.save_unavailable), fontFamily = Interface, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 19.sp, color = C.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (row.private_note.isNotBlank()) Text("“${row.private_note}”", fontFamily = Editorial, fontStyle = FontStyle.Italic, fontSize = 13.sp, lineHeight = 18.sp, color = C.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        else row.place?.let { Text(it.locality_name, fontFamily = Interface, fontSize = 12.sp, color = C.Muted) }
                    }
                    val noteLabel = stringResource(if (row.private_note.isEmpty()) R.string.lists_add_note else R.string.lists_edit_note)
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(50)).clickable(enabled = session.editable, role = Role.Button) { model.note(row) }
                        .semantics { contentDescription = noteLabel }, contentAlignment = Alignment.Center) {
                        Glyph(GlyphKind.Note, Modifier.size(18.dp), if (row.private_note.isBlank()) C.Muted.copy(alpha = .5f) else C.Moss)
                    }
                }
                HorizontalDivider(Modifier.padding(start = 40.dp, end = 22.dp), color = C.Line, thickness = .5.dp)
            }
        }
    }, controls = {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 18.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassBack(model::close, dark = true, enabled = !s.busy)
            Spacer(Modifier.weight(1f))
            if (d != null) com.oddward.app.offline.DownloadListButton(d, iconOnly = true, dark = true)
            GlassIcon(stringResource(R.string.lists_options), GlyphKind.More, { options = !options }, dark = true, enabled = session.editable)
        }
        if (options) {
            Box(Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { options = false })
            GlassSelect(stringResource(R.string.lists_options), stringResource(R.string.lists_options), listOf(
                GlassSelectOption("rename", stringResource(R.string.lists_rename)), GlassSelectOption("refresh", stringResource(R.string.lists_refresh)), GlassSelectOption("delete", stringResource(R.string.lists_delete))),
                "", true, { options = false }, { options = false; when (it) { "rename" -> model.rename(); "refresh" -> model.detail(); "delete" -> deleting = true } },
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 12.dp, end = 20.dp), icon = GlyphKind.More)
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().background(C.Porcelain).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SolidButton(stringResource(R.string.lists_reorder), model::reorder, Modifier.weight(1f), background = C.Paper, color = C.Ink, outline = true, leading = { Glyph(GlyphKind.Sort, Modifier.size(17.dp)) }, enabled = session.editable && (d?.items?.size ?: 0) > 1)
            SolidButton(stringResource(if (s.busy) R.string.save_saving else R.string.lists_add_places), model::addPlaces, Modifier.weight(1.4f), leading = { Glyph(GlyphKind.Plus, Modifier.size(18.dp), Color.White) }, enabled = session.editable && d != null && d.item_count < 200)
        }
    })
    if (deleting) ConfirmListAction(stringResource(R.string.lists_delete_title), stringResource(R.string.lists_delete_body), { deleting = false }, { deleting = false; model.delete() })
    remove?.let { row -> ConfirmListAction(stringResource(R.string.lists_remove), stringResource(R.string.lists_remove_body), { remove = null }, { remove = null; model.remove(row) }) }
}

@Composable private fun ListRoutePreview(detail: ListDetail, modifier: Modifier) {
    val locations = detail.items.mapNotNull { row -> row.place?.location?.let { row.position + 1 to it } }
    BoxWithConstraints(modifier.height(72.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, C.Line, RoundedCornerShape(18.dp))
        .semantics { contentDescription = "Illustrated overview of ordered public locations" }) {
        com.oddward.app.onboarding.MapIllustration(Modifier.fillMaxSize())
        val west = locations.minOfOrNull { it.second.longitude } ?: 0.0
        val east = locations.maxOfOrNull { it.second.longitude } ?: 0.0
        val south = locations.minOfOrNull { it.second.latitude } ?: 0.0
        val north = locations.maxOfOrNull { it.second.latitude } ?: 0.0
        locations.take(12).forEach { (number, point) ->
            val x = if (east == west) .5f else ((point.longitude - west) / (east - west)).toFloat()
            val y = if (north == south) .5f else (1 - (point.latitude - south) / (north - south)).toFloat()
            Box(Modifier.offset(x = 8.dp + (maxWidth - 36.dp) * x, y = 8.dp + 32.dp * y).size(22.dp).background(C.Moss, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                Text(number.toString(), fontFamily = Interface, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

@Composable private fun AddListPlaces(verify: () -> Unit) {
    val session = LocalPrivateLists.current ?: return
    val s = session.state; val model = session.model
    Column(Modifier.fillMaxSize().background(C.Porcelain).windowInsetsPadding(WindowInsets.safeDrawing).imePadding().padding(horizontal = 22.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextAction(stringResource(R.string.back), model::closeSearch, enabled = !s.busy)
            Heading(stringResource(R.string.lists_add_places), Modifier.weight(1f).padding(start = 12.dp), size = 25)
        }
        AccountField(stringResource(R.string.search_query_label), s.query, { model.search(it) }, stringResource(R.string.search_short_hint), keyboardType = KeyboardType.Text, enabled = !s.busy)
        ListError(verify)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (s.searching && s.places.isEmpty()) item { ListLoading() }
            if (!s.searching && s.places.isEmpty() && s.failure == null) item { Copy(stringResource(R.string.lists_search_empty)) }
            items(s.places, key = { it.id }) { place ->
                val member = s.detail?.items?.any { it.place_id == place.id } == true
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Paper).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PlaceArtwork(place, Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)), showBadge = false)
                    Text(place.title, Modifier.weight(1f), fontFamily = Editorial, fontSize = 18.sp, color = C.Ink)
                    TextAction(stringResource(if (member) R.string.lists_added else if (s.busy) R.string.save_saving else R.string.lists_add), { model.add(place) }, enabled = session.editable && !member)
                }
            }
            if (s.placeCursor != null) item { TextAction(stringResource(R.string.catalogue_more), { model.search(s.query, true) }, enabled = !s.searching && session.editable) }
        }
    }
}

@Composable fun ListOverlays(verify: () -> Unit) {
    val session = LocalPrivateLists.current ?: return
    val s = session.state; val model = session.model
    var discard by remember(s.draft?.listId, s.draft?.action) { mutableStateOf(false) }
    val cancel = { if (!s.busy) discard = true }
    if (s.picker != null && s.draft == null) Dialog(onDismissRequest = model::dismissPicker) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(C.Porcelain).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Heading(stringResource(R.string.lists_choose), size = 25)
            Copy(stringResource(R.string.lists_membership_body))
            ListError(verify)
            LazyColumn(Modifier.heightIn(max = 350.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (s.loading && s.lists.isEmpty()) item { ListLoading() }
                items(s.lists, key = { it.id }) { list -> ListTile(list, { model.choose(list) }, trailing = { if (s.workingId == list.id) CircularProgressIndicator(Modifier.size(22.dp), color = C.Moss, strokeWidth = 2.dp) else Glyph(GlyphKind.Plus, Modifier.size(20.dp), C.Moss) }) }
                if (s.loaded && s.lists.isEmpty()) item { Copy(stringResource(R.string.lists_empty)) }
                if (s.cursor != null) item { TextAction(stringResource(R.string.catalogue_more), { model.index(true) }, enabled = session.editable && !s.loading) }
            }
            SolidButton(stringResource(R.string.lists_create), model::newList, enabled = session.editable)
            TextAction(stringResource(R.string.save_cancel), model::dismissPicker, enabled = !s.busy)
        }
    }
    s.draft?.let { draft ->
        Dialog(onDismissRequest = cancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            ListEditor(draft, cancel, verify)
        }
    }
    if (discard) ConfirmListAction(stringResource(R.string.lists_discard_title), stringResource(if (s.uncertain) R.string.lists_uncertain_discard else R.string.lists_discard_body), { discard = false }, { discard = false; model.discard() })
    LaunchedEffect(s.notice, session.owner) { if (s.notice) { delay(2200); model.dismissNotice() } }
    AnimatedVisibility(s.notice && s.draft == null && s.picker == null, enter = fadeIn(tween(180)), exit = fadeOut(tween(140))) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Text(stringResource(if (com.oddward.app.offline.LocalOffline.current != null) R.string.offline_local_updated else R.string.lists_updated), Modifier.navigationBarsPadding().padding(bottom = 110.dp).background(C.Moss, RoundedCornerShape(50)).padding(horizontal = 18.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = Color.White, fontFamily = Interface, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
    }
}

@Composable private fun ListEditor(draft: ListDraft, cancel: () -> Unit, verify: () -> Unit) {
    val session = LocalPrivateLists.current ?: return
    val s = session.state; val model = session.model
    val ordering = draft.action == ListAction.Order; val note = draft.action == ListAction.Note
    val valid = if (ordering) true else if (note) validPrivateNote(draft.text) else validListTitle(draft.text)
    val heading = stringResource(when (draft.action) { ListAction.Note -> R.string.lists_private_note; ListAction.Order -> R.string.lists_reorder; ListAction.Rename -> R.string.lists_rename; else -> R.string.lists_new })
    GlassScene(Modifier.fillMaxSize(), background = {
      Column(Modifier.fillMaxSize().background(C.Porcelain).windowInsetsPadding(WindowInsets.safeDrawing).imePadding().padding(horizontal = 24.dp)) {
        Spacer(Modifier.height(82.dp))
        Column(Modifier.weight(1f).then(if (!ordering) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
        if (!ordering && !note) {
            Text(buildAnnotatedString {
                append(stringResource(R.string.lists_name_prefix))
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(stringResource(R.string.lists_name_accent)) }
            }, fontFamily = Editorial, fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.Medium, color = C.Ink)
            Spacer(Modifier.height(10.dp))
        }
        Copy(stringResource(if (ordering) R.string.lists_drag_help else if (note) R.string.lists_note_private else R.string.lists_new_help), Modifier.padding(bottom = 24.dp))
        ListError(verify)
        if (s.conflict) {
            val latest = if (note) s.detail?.items?.find { it.place_id == draft.placeId }?.private_note else if (ordering) s.detail?.items?.joinToString(" → ") { it.place?.title ?: "—" } else s.detail?.title
            SelectionContainer { Text(stringResource(R.string.lists_latest, latest ?: stringResource(R.string.save_unavailable)), Modifier.padding(vertical = 10.dp), color = C.Muted, fontFamily = Interface, fontSize = 13.sp) }
            TextAction(stringResource(R.string.lists_reapply), model::reapply, enabled = !s.detailLoading && s.detail != null && s.detail.version != draft.version && (!note || s.detail.items.any { it.place_id == draft.placeId }))
        }
        if (ordering) {
            val threshold = with(LocalDensity.current) { 84.dp.toPx() }
            LazyColumn(Modifier.weight(1f).testTag("list-reorder")) {
                items(draft.order, key = { it }) { id ->
                    val row = s.detail?.items?.find { it.place_id == id }
                    val upLabel = stringResource(R.string.lists_move_up); val downLabel = stringResource(R.string.lists_move_down)
                    Row(Modifier.fillMaxWidth().height(84.dp).animateItem().border(.5.dp, C.Line, RoundedCornerShape(16.dp)).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp).semantics { contentDescription = heading }.pointerInput(id) {
                            var dy = 0f
                            detectDragGesturesAfterLongPress(onDragStart = { dy = 0f }, onDrag = { change, amount ->
                                change.consume(); dy += amount.y
                                if (dy >= threshold) { model.move(id, 1); dy -= threshold }
                                else if (dy <= -threshold) { model.move(id, -1); dy += threshold }
                            })
                        }, contentAlignment = Alignment.Center) { Glyph(GlyphKind.List, Modifier.size(20.dp), C.Muted) }
                        Text(row?.place?.title ?: stringResource(R.string.save_unavailable), Modifier.weight(1f), fontFamily = Interface, fontSize = 14.sp, color = C.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        TextAction("↑", { model.move(id, -1) }, Modifier.semantics { contentDescription = upLabel }, enabled = session.editable && draft.order.firstOrNull() != id)
                        TextAction("↓", { model.move(id, 1) }, Modifier.semantics { contentDescription = downLabel }, enabled = session.editable && draft.order.lastOrNull() != id)
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (note) OutlinedTextField(draft.text, model::text, Modifier.fillMaxWidth().testTag("private-list-text"), enabled = !s.busy, readOnly = s.retryPending,
                    minLines = 5, maxLines = 12, textStyle = TextStyle(fontFamily = Interface, fontSize = 14.sp, lineHeight = 21.sp, color = C.Ink),
                    shape = RoundedCornerShape(18.dp), label = { Text(stringResource(R.string.lists_private_note)) }, isError = s.inputTooLong || (!valid && draft.text.isNotEmpty()))
                else AccountField(stringResource(R.string.lists_title), draft.text, model::text, stringResource(R.string.lists_preview),
                    Modifier.testTag("private-list-text"), keyboardType = KeyboardType.Text, enabled = !s.busy && !s.retryPending,
                    trailing = { Text("${draft.text.codePointCount(0, draft.text.length)} / 40", Modifier.padding(end = 12.dp), fontFamily = Interface, fontSize = 12.sp, color = C.Muted) })
                if (s.inputTooLong) Copy(stringResource(R.string.lists_text_limit), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                if (note) Text("${draft.text.codePointCount(0, draft.text.length)} / 2000", Modifier.align(Alignment.End), fontFamily = Interface, fontSize = 12.sp, color = C.Muted)
                if (!note) {
                    Row(Modifier.padding(top = 14.dp).fillMaxWidth().background(C.MossSoft, RoundedCornerShape(22.dp)).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(36.dp).background(C.Moss, RoundedCornerShape(50)), contentAlignment = Alignment.Center) { Glyph(GlyphKind.Lock, Modifier.size(16.dp), C.Citron) }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(stringResource(R.string.lists_privacy_title), fontFamily = Interface, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.Ink)
                            Text(stringResource(R.string.lists_privacy_body), fontFamily = Interface, fontSize = 13.sp, lineHeight = 19.sp, color = C.Muted)
                        }
                    }
                    Eyebrow(stringResource(R.string.lists_preview_label), Modifier.padding(top = 22.dp, bottom = 3.dp))
                    Row(Modifier.fillMaxWidth().background(C.Paper, RoundedCornerShape(22.dp)).border(1.dp, C.Line, RoundedCornerShape(22.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(64.dp).border(1.dp, C.Line, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) { Glyph(GlyphKind.Plus, Modifier.size(20.dp), C.Muted) }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(draft.text.ifBlank { stringResource(R.string.lists_preview) }, fontFamily = Editorial, fontSize = 19.sp, lineHeight = 23.sp, color = C.Ink)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Glyph(GlyphKind.Lock, Modifier.size(11.dp), C.Muted)
                                Text(stringResource(R.string.lists_private), fontFamily = Interface, fontSize = 12.sp, color = C.Muted)
                            }
                        }
                    }
                }
            }
        }
        }
        SolidButton(stringResource(if (s.busy) R.string.save_saving else if (draft.action == ListAction.Create) R.string.lists_create else R.string.lists_save), model::save, Modifier.padding(vertical = 14.dp), enabled = valid && session.editable)
      }
    }, controls = {
        Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(heading, Modifier.align(Alignment.Center).padding(horizontal = 52.dp), fontFamily = Editorial, fontSize = 21.sp, fontWeight = FontWeight.Medium, color = C.Ink, textAlign = TextAlign.Center)
            GlassIcon(stringResource(R.string.lists_close_editor), GlyphKind.Close, cancel, Modifier.align(Alignment.CenterStart).testTag("list-editor-close"), enabled = !s.busy)
        }
    })
}

@Composable private fun ListLoading() { Box(Modifier.fillMaxWidth().padding(22.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), color = C.Moss, strokeWidth = 2.dp) } }
@Composable private fun ListError(verify: () -> Unit) {
    val session = LocalPrivateLists.current ?: return
    val s = session.state; val failure = s.failure ?: return
    Column(Modifier.fillMaxWidth().background(C.Paper, RoundedCornerShape(18.dp)).padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Copy(stringResource(when (failure) { SaveFailure.Session -> R.string.save_check_session; SaveFailure.Conflict -> R.string.lists_conflict;
            SaveFailure.Pending -> R.string.offline_pending_error; SaveFailure.Missing -> R.string.lists_missing; SaveFailure.Full -> R.string.lists_full; SaveFailure.Limited -> R.string.save_limited;
            else -> if (s.uncertain) R.string.lists_unconfirmed else R.string.lists_error }))
        TextAction(if (s.retrySeconds > 0) stringResource(R.string.search_retry_seconds, s.retrySeconds) else stringResource(R.string.retry),
            if (failure == SaveFailure.Session) verify else session.model::retry, enabled = !s.busy && s.retrySeconds == 0)
    }
}
@Composable private fun ConfirmListAction(title: String, body: String, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, containerColor = C.Porcelain, title = { Heading(title, size = 23) }, text = { Copy(body) },
        confirmButton = { TextAction(stringResource(R.string.lists_confirm), confirm) }, dismissButton = { TextAction(stringResource(R.string.save_cancel), dismiss) })
}
