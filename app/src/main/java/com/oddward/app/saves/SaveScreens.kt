package com.oddward.app.saves

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.graphics.PathEffect
import com.oddward.core.designsystem.glass.GlassSurface
import com.oddward.app.discovery.InterestIds
import com.oddward.app.discovery.InterestLabels
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oddward.app.R
import com.oddward.app.discovery.Place
import com.oddward.app.discovery.PlaceArtwork
import com.oddward.app.ui.*
import com.oddward.app.discovery.Heading
import com.oddward.app.discovery.Copy
import com.oddward.core.designsystem.Editorial
import com.oddward.core.designsystem.Interface
import com.oddward.core.designsystem.OddwardColors as C
import com.oddward.core.designsystem.glass.GlassScene
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.*

private val VisitInk = lerp(C.Clay, C.Ink, .25f)

@Composable fun SaveAction(place: Place, modifier: Modifier = Modifier, kind: SavedKind = SavedKind.WantToGo, compact: Boolean = false, bare: Boolean = false) {
    val session = LocalSaves.current ?: return
    val state = session.state
    val entry = state.entries[place.id]
    LaunchedEffect(place.id, session.owner, session.confirmed) { session.model.visible(place) }
    val queued = com.oddward.app.offline.LocalOffline.current?.state?.edits?.any { it.resource == "state:${place.id}" } == true
    val selected = entry?.matches(kind) == true
    val pending = place.id in state.pending && state.working[place.id] == kind
    val isWant = kind == SavedKind.WantToGo
    val label = stringResource(if (isWant) R.string.save_want else R.string.save_visited)
    val description = stringResource(if (selected) R.string.save_remove_action else R.string.save_add_action, label)
    val color = if (isWant) C.Moss else VisitInk
    val background = if (bare) Color.Transparent else if (compact) C.Paper.copy(alpha = .96f) else if (selected) color else C.Paper
    val foreground = if (selected && !compact) Color.White else color
    val touch = remember { MutableInteractionSource() }
    val status = stringResource(if (queued) R.string.offline_pending else if (pending) R.string.save_state_pending else if (selected) R.string.save_state_selected else R.string.save_state_unselected)
    val completion = state.completions["${place.id}:${kind.wire}"] ?: 0
    val ribbon = remember { Animatable(1f) }
    var seen by remember { mutableIntStateOf(completion) }
    LaunchedEffect(completion) {
        if (completion != seen && selected) { seen = completion; ribbon.snapTo(0f); ribbon.animateTo(1f, tween(850, easing = FastOutSlowInEasing)) }
    }
    Row(modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(RoundedCornerShape(50))
        .background(background).drawBehind {
            val p = ribbon.value
            if (p < 1f) {
                drawCircle(foreground.copy(alpha = .16f * (1f - p)), size.width * p, Offset(24.dp.toPx(), size.height / 2))
                val trail = Path().apply {
                    moveTo(size.width * (p - .24f), size.height * .68f)
                    cubicTo(size.width * (p - .16f), size.height * .1f, size.width * (p - .08f), size.height * .88f, size.width * p, size.height * .32f)
                }
                drawPath(trail, foreground.copy(alpha = (1f - p) * .6f), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
            }
        }.then(if (bare) Modifier else Modifier.border(1.dp, if (selected) color.copy(alpha = .3f) else C.Line, RoundedCornerShape(50)))
        .semantics(mergeDescendants = true) { contentDescription = description; stateDescription = status; toggleableState = if (selected) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off }
        .clickable(enabled = session.editable && !queued && place.id !in state.pending, role = Role.Checkbox, interactionSource = touch, indication = null) { session.model.toggle(place, kind) }
        .testTag(if (isWant) "save-${place.id}" else "visit-${place.id}")
        .padding(horizontal = if (compact) 7.dp else 11.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        SaveEmblem(selected, pending, completion, !isWant, foreground, Modifier.size(32.dp))
        if (!compact) {
            Spacer(Modifier.width(3.dp))
            Text(if (queued) stringResource(R.string.offline_waiting) else if (pending) stringResource(R.string.save_saving) else if (ribbon.value < 1f) stringResource(if (isWant) R.string.save_confirmed else R.string.save_visit_confirmed) else label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontFamily = Interface, fontSize = 12.sp,
                fontWeight = FontWeight.Bold, color = foreground)
        }
    }
}

// Local vectors keep the fold, stamp and orbit on one small draw layer; Compose honours system animator duration scale.
@Composable private fun SaveEmblem(selected: Boolean, pending: Boolean, completion: Int, stamp: Boolean, color: Color, modifier: Modifier) {
    val motion = remember { Animatable(1f) }
    var waiting by remember { mutableStateOf(false) }
    var previousCompletion by remember { mutableIntStateOf(completion) }
    var celebrating by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(pending, completion) {
        if (pending) { waiting = true; celebrating = false; motion.snapTo(0f); motion.animateTo(.58f, tween(260, easing = FastOutSlowInEasing)) }
        else if (waiting || completion != previousCompletion) {
            waiting = false
            if (completion != previousCompletion && selected) {
                celebrating = true
                motion.snapTo(.58f)
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                motion.animateTo(1f, tween(650, easing = FastOutSlowInEasing))
            } else motion.animateTo(1f, tween(160))
        }
        previousCompletion = completion
    }
    Canvas(modifier.clearAndSetSemantics {}) {
        val p = motion.value
        val burst = ((p - .58f) / .42f).coerceIn(0f, 1f)
        val center = Offset(size.width / 2, size.height / 2)
        val unit = size.minDimension / 32f
        if (p in .59f.. .99f && selected && celebrating) {
            drawCircle(color.copy(alpha = (1f - burst) * .5f), (9 + 6 * burst) * unit, center, style = Stroke(1.2f * unit))
            repeat(6) { n ->
                val angle = (n * PI / 3 - PI / 2).toFloat(); val radius = (10 + burst * 5) * unit
                drawLine(color.copy(alpha = 1f - burst), center + Offset(cos(angle), sin(angle)) * radius,
                    center + Offset(cos(angle + .12f), sin(angle + .12f)) * (radius + 2 * unit), 1.5f * unit, StrokeCap.Round)
            }
        }
        val squash = 1f - .10f * sin(p * PI).toFloat() + if (pending) 0f else .12f * sin(burst * PI).toFloat()
        scale(squash, squash, center) {
            rotate(-10f * sin(p * PI).toFloat(), center) {
                val path = Path()
                if (stamp) {
                    val r = 8 * unit
                    drawCircle(color, r, center, style = Stroke(1.6f * unit))
                    if (selected) {
                        path.moveTo(center.x - 4 * unit, center.y); path.lineTo(center.x - unit, center.y + 3 * unit); path.lineTo(center.x + 5 * unit, center.y - 4 * unit)
                        drawPath(path, color, style = Stroke(1.8f * unit, cap = StrokeCap.Round))
                    } else {
                        drawLine(color, center - Offset(3 * unit, 0f), center + Offset(3 * unit, 0f), 1.5f * unit)
                        drawLine(color, center - Offset(0f, 3 * unit), center + Offset(0f, 3 * unit), 1.5f * unit)
                    }
                } else {
                    val left = center.x - 5 * unit; val top = center.y - 8 * unit; val right = center.x + 5 * unit; val bottom = center.y + 8 * unit
                    val fold = 3 * sin(p * PI).toFloat() * unit
                    path.moveTo(left, top + fold); path.lineTo(right - fold, top); path.lineTo(right, bottom)
                    path.lineTo(center.x, bottom - 4 * unit); path.lineTo(left, bottom); path.close()
                    drawPath(path, color, style = if (selected) androidx.compose.ui.graphics.drawscope.Fill else Stroke(1.7f * unit))
                    if (selected) drawLine(if (color == Color.White) C.Moss else C.Paper, Offset(left + 2 * unit, top + 3 * unit), Offset(right - 2 * unit, top + 3 * unit), unit, StrokeCap.Round)
                }
            }
        }
    }
}

@Composable fun SavedContent(onPlace: (String) -> Unit, onHome: () -> Unit, onSignIn: () -> Unit, onVerify: () -> Unit, onMap: () -> Unit) {
    val session = LocalSaves.current ?: return
    val s = session.state; val model = session.model
    val kind = s.kind
    var importing by remember { mutableStateOf(false) }
    var dating by remember { mutableStateOf<SavedEntry?>(null) }
    var filtering by remember { mutableStateOf(false) }
    LaunchedEffect(session.owner, session.confirmed, s.pending.isEmpty(), s.importing) { if (session.confirmed && s.pending.isEmpty() && !s.importing && s.failure == null) model.refresh() }
    BackHandler(kind != null) { model.open(null) }
    val entries = if (session.owner == "guest") s.entries.values.sortedByDescending { if (kind == SavedKind.Visited) it.visited_on ?: it.updated_at else it.updated_at }
        else s.ids.mapNotNull(s.entries::get)
    val rows = entries.filter { it.matches(kind ?: SavedKind.WantToGo) }
    GlassScene(Modifier.fillMaxSize().background(C.Porcelain), background = {
        LazyColumn(Modifier.fillMaxSize().testTag("saved-content"), contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = if (kind == null) 66.dp else 78.dp, bottom = if (kind == null) 130.dp else 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                if (kind == null) Text(buildAnnotatedString {
                    append(stringResource(R.string.saved_heading_prefix))
                    withStyle(SpanStyle(color = C.Clay, fontStyle = FontStyle.Italic)) { append(stringResource(R.string.saved_heading_day)) }
                }, fontFamily = Editorial, fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.Medium, color = C.Ink)
                else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(44.dp).background(if (kind == SavedKind.Visited) C.ClaySoft else C.Moss, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                            Glyph(if (kind == SavedKind.Visited) GlyphKind.Check else GlyphKind.Bookmark, Modifier.size(21.dp), if (kind == SavedKind.Visited) C.Clay else C.Citron)
                        }
                        Heading(stringResource(if (kind == SavedKind.Visited) R.string.save_visited else R.string.save_want), size = 36)
                    }
                    if (kind == SavedKind.Visited) Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Glyph(GlyphKind.Lock, Modifier.padding(top = 3.dp).size(13.dp), C.Muted)
                        Copy(stringResource(R.string.save_visit_private))
                    } else Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Glyph(GlyphKind.Lock, Modifier.size(13.dp), C.Muted)
                        Text(pluralStringResource(R.plurals.save_count, s.counts.want_to_go, s.counts.want_to_go) + " · " + stringResource(R.string.saved_private_short),
                            Modifier.weight(1f).padding(start = 5.dp), fontFamily = Interface, fontSize = 12.sp, color = C.Muted)
                        Glyph(GlyphKind.Sort, Modifier.size(14.dp), C.Ink)
                        Text(stringResource(R.string.save_recent), Modifier.padding(start = 4.dp), fontFamily = Interface, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = C.Ink)
                    }
                }
            }
            if (session.owner == "guest") item {
                Copy(stringResource(R.string.save_guest_body))
                TextAction(stringResource(R.string.save_signin), onSignIn)
            }
            else if (!session.confirmed || !s.confirmed) item {
                Copy(stringResource(R.string.save_check_session)); TextAction(stringResource(R.string.retry), onVerify)
            }
            if (s.guestCount > 0 && session.owner != "guest") item {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Paper).padding(16.dp)) {
                    Copy(pluralStringResource(R.plurals.save_import_body, s.guestCount, s.guestCount))
                    TextAction(stringResource(if (s.importing) R.string.save_importing else R.string.save_import), { importing = true }, enabled = session.editable)
                }
            }
            if (kind == null) item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SavedFolder(SavedKind.WantToGo, s.counts.want_to_go, s.entries.values.filter { it.want_to_go }.take(3), Modifier.weight(1.25f)) { model.open(SavedKind.WantToGo) }
                    SavedFolder(SavedKind.Visited, s.counts.visited, s.entries.values.filter { it.visited }.take(1), Modifier.weight(1f)) { model.open(SavedKind.Visited) }
                }
            }
            if (s.failure != null) item { SaveFeedback(onVerify) }
            if (kind == null) {
                item { com.oddward.app.lists.PrivateListsSection(onSignIn, onVerify) }
            }
            if (kind != null && (s.loading || (!s.loaded && session.confirmed && s.failure == null)) && rows.isEmpty()) item { Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator(Modifier.size(24.dp), color = C.Moss, strokeWidth = 2.dp) } }
            if (kind != null && rows.isEmpty() && s.loaded && !s.loading && s.failure == null) item { SavedEmpty(kind, onHome) }
            items(if (kind == null) emptyList() else rows, key = { it.place_id }) { row ->
                val previous = rows.getOrNull(rows.indexOf(row) - 1)
                if (kind == SavedKind.Visited && (previous == null || month(previous.visited_on) != month(row.visited_on)))
                    Eyebrow(month(row.visited_on) ?: stringResource(R.string.save_date_missing), Modifier.padding(bottom = 12.dp), color = VisitInk)
                SavedRow(row, kind ?: SavedKind.WantToGo, row.place_id in s.pending, session.editable,
                    { if (row.place != null) onPlace(row.place_id) }, { model.remove(row, kind ?: SavedKind.WantToGo) }, { dating = row })
            }
            if (s.cursor != null && kind != null) item { SolidButton(stringResource(if (s.loading) R.string.catalogue_more_loading else R.string.catalogue_more), { model.refresh(true) }, enabled = !s.loading && session.editable && s.pending.isEmpty()) }
            if (kind == null && session.owner != "guest" && s.loaded) item { TextAction(stringResource(R.string.save_refresh), { model.refresh() }, enabled = !s.loading && session.editable && s.pending.isEmpty()) }
        }
    }, controls = {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 18.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (kind == null) PrivateLabel(stringResource(if (session.owner == "guest") R.string.save_local_private else R.string.save_private))
            else GlassBack({ model.open(null) })
            Spacer(Modifier.weight(1f))
            if (kind == null) {
                com.oddward.app.offline.LocalOffline.current?.let { offline -> if (offline.state.ready)
                    GlassIcon(stringResource(R.string.offline_manage), GlyphKind.Download, offline.manage) }
                GlassIcon(stringResource(R.string.saved_show), GlyphKind.Filter, { filtering = !filtering })
            } else if (kind == SavedKind.WantToGo) GlassSurface {
                Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.background(C.Paper.copy(alpha = .8f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Glyph(GlyphKind.List, Modifier.size(15.dp), C.Moss)
                        Text(stringResource(R.string.saved_list), Modifier.padding(start = 4.dp), fontFamily = Interface, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = C.Ink)
                    }
                    Row(Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onMap).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Glyph(GlyphKind.Map, Modifier.size(15.dp), C.Muted)
                        Text(stringResource(R.string.nav_map), Modifier.padding(start = 4.dp), fontFamily = Interface, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = C.Muted)
                    }
                }
            } else {
                Glyph(GlyphKind.Sort, Modifier.size(14.dp), C.Ink)
                Text(stringResource(R.string.save_newest), Modifier.padding(start = 5.dp), fontFamily = Interface, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = C.Ink)
            }
        }
        if (filtering && kind == null) {
            Box(Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { filtering = false })
            GlassSelect(stringResource(R.string.saved_show), stringResource(R.string.saved_show), listOf(
                GlassSelectOption("all", stringResource(R.string.saved_everything)), GlassSelectOption("want", stringResource(R.string.save_want)), GlassSelectOption("visited", stringResource(R.string.save_visited))),
                "all", true, { filtering = false }, { filtering = false; model.open(if (it == "want") SavedKind.WantToGo else if (it == "visited") SavedKind.Visited else null) },
                Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 20.dp), icon = GlyphKind.Filter)
        }
    })
    if (importing) AlertDialog(onDismissRequest = { importing = false }, containerColor = C.Porcelain,
        title = { Heading(stringResource(R.string.save_import_title), size = 24) }, text = { Copy(stringResource(R.string.save_import_confirm)) },
        confirmButton = { TextAction(stringResource(R.string.save_import), { importing = false; model.importGuests() }) },
        dismissButton = { TextAction(stringResource(R.string.save_keep_local), { importing = false }) })
    dating?.let { row -> VisitDateDialog(row.visited_on, { dating = null }, { model.date(row.place_id, it); dating = null }) }
}

private fun month(date: String?): String? = date?.let { runCatching { LocalDate.parse(it).format(DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale.getDefault())) }.getOrNull() }
@Composable private fun SavedFolder(kind: SavedKind, count: Int, rows: List<SavedEntry>, modifier: Modifier, onClick: () -> Unit) {
    val want = kind == SavedKind.WantToGo
    val fg = if (want) Color.White else C.Ink
    Box(modifier.height(200.dp).clip(RoundedCornerShape(26.dp)).background(if (want) C.Moss else C.ClaySoft)
        .clickable(role = Role.Button, onClick = onClick)) {
        Column(Modifier.padding(16.dp)) {
            Glyph(if (want) GlyphKind.Bookmark else GlyphKind.Check, Modifier.size(22.dp), if (want) C.Citron else C.Clay)
            Text(stringResource(if (want) R.string.save_want else R.string.save_visited), Modifier.padding(top = 10.dp), fontFamily = Editorial, fontSize = 24.sp, lineHeight = 26.sp, color = fg)
            Text(pluralStringResource(R.plurals.save_count, count, count), Modifier.padding(top = 5.dp), fontFamily = Interface, fontSize = 12.sp, color = if (want) Color.White.copy(alpha = .8f) else C.Muted)
        }
        if (want) Row(Modifier.align(Alignment.BottomEnd).offset(x = 18.dp, y = 14.dp).rotate(-8f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            rows.forEach { row -> row.place?.let { PlaceArtwork(it, Modifier.size(64.dp, 92.dp).clip(RoundedCornerShape(14.dp)).border(2.dp, C.Moss, RoundedCornerShape(14.dp)), showBadge = false) } }
        } else rows.firstOrNull()?.place?.let { PlaceArtwork(it, Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth().height(84.dp).clip(RoundedCornerShape(16.dp)), showBadge = false) }
        if (rows.isEmpty()) Canvas(Modifier.align(Alignment.BottomEnd).padding(16.dp).size(70.dp)) {
            drawCircle(fg.copy(alpha = .06f), size.width * .45f); drawCircle(fg.copy(alpha = .12f), size.width * .3f, style = Stroke(1.5.dp.toPx()))
        }
    }
}
@Composable private fun SavedRow(row: SavedEntry, kind: SavedKind, pending: Boolean, editable: Boolean, open: () -> Unit, remove: () -> Unit, date: () -> Unit) {
    val visited = kind == SavedKind.Visited
    Row(Modifier.fillMaxWidth().then(if (visited) Modifier.drawBehind {
        val x = 4.dp.toPx()
        drawLine(C.Clay.copy(alpha = .5f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
        drawCircle(C.Porcelain, 6.dp.toPx(), Offset(x, 28.dp.toPx())); drawCircle(C.Clay, 4.dp.toPx(), Offset(x, 28.dp.toPx()))
    }.padding(start = 20.dp) else Modifier)) {
      Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(if (visited) 22.dp else 24.dp)).background(C.Paper)
        .border(1.dp, C.Line, RoundedCornerShape(24.dp)).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        row.place?.let { place -> PlaceArtwork(place, Modifier.size(if (visited) 80.dp else 100.dp, if (visited) 90.dp else 112.dp)
            .clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = open), showBadge = false) }
            ?: Box(Modifier.size(64.dp).background(C.Porcelain, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) { Glyph(GlyphKind.Lock, color = C.Muted) }
        Column(Modifier.weight(1f).padding(vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (visited) Text(row.visited_on?.let { runCatching { LocalDate.parse(it).format(DateTimeFormatter.ofPattern("EEE d", java.util.Locale.getDefault())) }.getOrNull() } ?: stringResource(R.string.save_add_date),
                Modifier.clip(RoundedCornerShape(50)).background(C.ClaySoft).clickable(enabled = editable && !pending, onClick = date).padding(horizontal = 8.dp, vertical = 4.dp), fontFamily = Interface, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = C.Clay)
            else row.place?.let { Eyebrow(stringResource(InterestLabels[InterestIds.indexOf(it.category).coerceAtLeast(0)])) }
            Text(row.place?.title ?: stringResource(R.string.save_unavailable), Modifier.clickable(enabled = row.place != null, role = Role.Button, onClick = open).padding(vertical = 2.dp),
                fontFamily = if (visited) Interface else Editorial, fontWeight = if (visited) FontWeight.Bold else FontWeight.Medium,
                fontSize = if (visited) 15.sp else 18.sp, lineHeight = 21.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, color = C.Ink)
            row.place?.let {
                Text(it.locality_name, fontFamily = Interface, fontSize = 12.sp, color = C.Muted)
                if (!visited && it.access_note.isNotBlank()) Text(it.access_note, fontFamily = Interface, fontSize = 12.sp, lineHeight = 16.sp, color = C.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            } ?: Copy(stringResource(R.string.save_unavailable_body))
        }
        val removeLabel = stringResource(R.string.save_remove_record, row.place?.title ?: stringResource(R.string.save_unavailable))
        Box(Modifier.size(32.dp, 48.dp).clip(RoundedCornerShape(50)).clickable(enabled = editable && !pending, role = Role.Button, onClick = remove)
            .semantics { contentDescription = removeLabel }, contentAlignment = Alignment.TopCenter) {
            if (pending) Text("…", color = C.Moss) else Glyph(if (visited) GlyphKind.Check else GlyphKind.Bookmark, Modifier.padding(top = 5.dp).size(19.dp), if (visited) C.Clay else C.Moss)
        }
      }
    }
}
@Composable private fun SavedEmpty(kind: SavedKind?, onHome: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(C.Paper).padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Glyph(if (kind == SavedKind.Visited) GlyphKind.Check else GlyphKind.Bookmark, Modifier.size(30.dp), C.Clay)
        Heading(stringResource(if (kind == SavedKind.Visited) R.string.save_empty_visited else R.string.save_empty_want), size = 23)
        Copy(stringResource(if (kind == SavedKind.Visited) R.string.save_empty_visited_body else R.string.save_empty_want_body))
        TextAction(stringResource(R.string.save_explore), onHome)
    }
}
@Composable fun SaveFeedback(verify: () -> Unit = {}) {
    val session = LocalSaves.current ?: return
    val failure = session.state.failure ?: return
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.Paper).border(1.dp, C.Line, RoundedCornerShape(18.dp)).padding(14.dp)
        .semantics { liveRegion = LiveRegionMode.Polite }) {
        Copy(stringResource(when (failure) {
            SaveFailure.Session -> R.string.save_check_session; SaveFailure.Network -> R.string.save_offline
            SaveFailure.Conflict -> R.string.save_conflict; SaveFailure.Missing -> R.string.save_missing
            SaveFailure.InvalidDate -> R.string.save_date_invalid; SaveFailure.Limited -> R.string.save_limited
            SaveFailure.Pending -> R.string.offline_pending_error; SaveFailure.Full -> R.string.save_full; SaveFailure.Storage -> R.string.save_storage; else -> R.string.save_failed
        }), color = C.Ink)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TextAction(if (session.state.retrySeconds > 0) stringResource(R.string.search_retry_seconds, session.state.retrySeconds) else stringResource(R.string.retry),
                if (failure == SaveFailure.Session) verify else session.model::retry, enabled = session.state.retrySeconds == 0)
            TextAction(stringResource(R.string.save_dismiss), session.model::dismiss, color = C.Muted)
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun VisitDateDialog(initial: String?, dismiss: () -> Unit, save: (String?) -> Unit) {
    val today = LocalDate.now()
    val initialDate = initial?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val state = rememberDatePickerState(initialSelectedDateMillis = initialDate?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        yearRange = 1..maxOf(today.year, initialDate?.year ?: today.year),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate() <= today
            override fun isSelectableYear(year: Int) = year <= today.year
        })
    DatePickerDialog(onDismissRequest = dismiss, colors = DatePickerDefaults.colors(containerColor = C.Porcelain),
        confirmButton = { TextAction(stringResource(R.string.save_date_confirm), { save(state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString() }) }) },
        dismissButton = { Row { TextAction(stringResource(R.string.save_no_date), { save(null) }); TextAction(stringResource(R.string.save_cancel), dismiss) } }) {
        DatePicker(state, title = { Text(stringResource(R.string.save_visit_date), Modifier.padding(start = 24.dp, top = 20.dp), fontFamily = Interface, fontWeight = FontWeight.Bold, color = C.Moss) },
            colors = DatePickerDefaults.colors(containerColor = C.Porcelain, selectedDayContainerColor = C.Moss, todayDateBorderColor = C.Moss))
    }
}
