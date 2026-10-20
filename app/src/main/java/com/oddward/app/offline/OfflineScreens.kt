package com.oddward.app.offline

import androidx.activity.compose.BackHandler
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.semantics.Role
import com.oddward.app.ui.*
import com.oddward.core.designsystem.Editorial
import com.oddward.core.designsystem.glass.GlassScene
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oddward.app.R
import com.oddward.app.discovery.Copy
import com.oddward.app.discovery.Heading
import com.oddward.app.lists.ListAction
import com.oddward.app.lists.ListCommand
import com.oddward.app.lists.ListDetail
import com.oddward.app.saves.SavedEntry
import com.oddward.app.ui.SolidButton
import com.oddward.app.ui.TextAction
import com.oddward.core.designsystem.Interface
import com.oddward.core.designsystem.OddwardColors as C
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

data class OfflineSession(val runtime: OfflineRuntime, val state: OfflineState, val manage: () -> Unit)
val LocalOffline = staticCompositionLocalOf<OfflineSession?> { null }
@Composable fun OfflineHost(runtime: OfflineRuntime, uid: String?, content: @Composable () -> Unit) {
    val actual by runtime.repository.state.collectAsStateWithLifecycle()
    val state = actual.takeIf { it.uid == uid && runtime.currentUid() == uid } ?: OfflineState()
    var managing by remember(uid) { mutableStateOf(false) }
    CompositionLocalProvider(LocalOffline provides OfflineSession(runtime, state) { managing = true }) {
        content()
        if (managing && state.ready) Dialog(onDismissRequest = { managing = false }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            OfflineManager { managing = false }
        }
    }
}
@Composable fun OfflineSummary() {
    val session = LocalOffline.current ?: return
    val s = session.state
    if (!s.ready) return
    Column(Modifier.fillMaxWidth().background(C.Moss.copy(alpha = .07f), RoundedCornerShape(20.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(if (s.edits.any { it.status != "pending" }) R.string.offline_review else if (s.edits.isNotEmpty()) R.string.offline_pending else R.string.offline_your_device), fontFamily = Interface, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = C.Moss)
        Copy(stringResource(if (s.edits.isNotEmpty()) R.string.offline_pending_body else R.string.offline_download_hint))
        TextAction(stringResource(R.string.offline_manage), session.manage)
    }
}
@Composable fun DownloadListButton(detail: ListDetail, iconOnly: Boolean = false, dark: Boolean = false) {
    val id = detail.id
    val session = LocalOffline.current ?: return
    val uid = session.state.uid ?: return
    val p = session.state.packs.find { it.id == id }
    var choosing by remember(id) { mutableStateOf(false) }
    var wifi by remember { mutableStateOf(true) }
    val actionLabel = stringResource(when (p?.status) { "ready" -> R.string.offline_ready; "queued" -> if (p.wifiOnly) R.string.offline_wait_wifi else R.string.offline_wait_download; "downloading" -> R.string.offline_progress; else -> R.string.offline_download })
    if (iconOnly) com.oddward.app.ui.GlassIcon(actionLabel, com.oddward.app.ui.GlyphKind.Download, { choosing = true }, dark = dark)
    else TextAction(actionLabel, { choosing = true })
    if (choosing) AlertDialog(onDismissRequest = { choosing = false }, containerColor = C.Porcelain,
        title = { Heading(stringResource(R.string.offline_download_title), size = 23) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Copy(stringResource(R.string.offline_download_body))
            Copy(stringResource(R.string.offline_estimate_size, detail.items.sumOf { 50000L + it.private_note.toByteArray().size + if (it.place?.images?.isNotEmpty() == true) 524288 else 0 } / 1024))
            Copy(stringResource(R.string.offline_estimate))
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(wifi, { wifi = it }, colors = CheckboxDefaults.colors(checkedColor = C.Moss)); Copy(stringResource(R.string.offline_wifi)) }
            p?.let { Copy(stringResource(R.string.offline_pack_status, it.completed, it.total, it.bytes / 1024)) }
        } },
        confirmButton = { TextAction(stringResource(if (p == null) R.string.offline_download else R.string.offline_refresh), { choosing = false; session.runtime.launch(uid) { requestPack(uid, id, wifi) } }, enabled = p?.status !in listOf("queued", "downloading") && session.state.edits.none { it.resource == "list:$id" }) },
        dismissButton = { TextAction(stringResource(R.string.save_cancel), { choosing = false }) })
}
private fun date(value: Long): String = if (value <= 0) "—" else DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(value))
@Composable private fun OfflineManager(close: () -> Unit) {
    val session = LocalOffline.current ?: return
    val s = session.state; val uid = s.uid ?: return
    var confirm by remember { mutableStateOf<DownloadPack?>(null) }
    var limitOpen by remember { mutableStateOf(false) }
    val used = s.packs.sumOf { it.bytes }
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var refreshing by remember(uid) { mutableStateOf(false) }
    val syncing = refreshing || s.busy
    val refresh: () -> Unit = {
        if (!refreshing && !session.runtime.repository.state.value.busy) {
            refreshing = true
            scope.launch {
                val completed = try { session.runtime.refresh(uid) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if (session.runtime.currentUid() == uid && session.runtime.repository.state.value.uid == uid) session.runtime.repository.reportFailure(e)
                    false
                } finally { refreshing = false }
                val latest = session.runtime.repository.state.value
                if (session.runtime.currentUid() == uid && latest.uid == uid) {
                    val message = when {
                        latest.issue == com.oddward.app.saves.SaveFailure.Network && !session.runtime.connected() -> R.string.offline_sync_offline
                        latest.issue == com.oddward.app.saves.SaveFailure.Storage -> R.string.offline_storage_error
                        latest.issue != null -> R.string.offline_connection_error
                        latest.edits.any { it.status != "pending" } -> R.string.offline_sync_review_done
                        completed -> R.string.offline_sync_done
                        else -> R.string.offline_sync_continuing
                    }
                    Toast.makeText(context, resources.getString(message), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    BackHandler { if (limitOpen) limitOpen = false else close() }
    GlassScene(Modifier.fillMaxSize().background(C.Porcelain).windowInsetsPadding(WindowInsets.safeDrawing), background = {
      Column(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
        Spacer(Modifier.height(80.dp))
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(end = 132.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Eyebrow(stringResource(R.string.offline_downloads))
                Text(stringResource(R.string.offline_space, used / 1048576, s.quotaMb), fontFamily = Interface, fontSize = 12.sp, color = C.Muted)
            }
        }
        LinearProgressIndicator(progress = { (used.toFloat() / (s.quotaMb * 1048576L)).coerceIn(0f, 1f) },
            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 22.dp).height(5.dp).clip(RoundedCornerShape(50)), color = C.Moss, trackColor = C.MossSoft)
        LazyColumn(Modifier.weight(1f).testTag("offline-manager"), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            item {
                Column(Modifier.fillMaxWidth().background(C.MossSoft, RoundedCornerShape(24.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(38.dp).background(C.Moss, RoundedCornerShape(50)), contentAlignment = Alignment.Center) { Glyph(GlyphKind.Refresh, Modifier.size(18.dp), C.Citron) }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(stringResource(if (s.edits.isEmpty()) R.string.offline_caught_up else R.string.offline_waiting), fontFamily = Interface, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.Ink)
                            Text(stringResource(R.string.offline_last_sync, date(s.syncedAt)), fontFamily = Interface, fontSize = 12.sp, lineHeight = 18.sp, color = C.Muted)
                        }
                    }
                    Copy(stringResource(if (s.edits.isEmpty()) R.string.offline_sync_explanation else R.string.offline_pending_body))
                    s.issue?.let { Text(stringResource(if (it == com.oddward.app.saves.SaveFailure.Storage) R.string.offline_storage_error else R.string.offline_connection_error), color = C.Moss, fontFamily = Interface, fontSize = 13.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                    TextAction(stringResource(if (syncing) R.string.offline_syncing else R.string.offline_sync_now), refresh, enabled = !syncing)
                }
            }
            if (s.edits.isNotEmpty()) item { Heading(stringResource(R.string.offline_edits), size = 21) }
            items(s.edits, key = { it.key }) { edit ->
                Column(Modifier.fillMaxWidth().background(C.Paper, RoundedCornerShape(20.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val mine = if (edit.kind == "state") session.runtime.repository.json.decodeFromString<SavedEntry>(edit.intended).let { row ->
                        stringResource(R.string.offline_saved_choices, row.place?.title ?: stringResource(R.string.offline_place), stringResource(if (row.want_to_go) R.string.offline_yes else R.string.offline_no), stringResource(if (row.visited) R.string.offline_yes else R.string.offline_no), row.visited_on ?: "—")
                    } else session.runtime.repository.json.decodeFromString<ListDetail>(edit.intended).let { detail ->
                        val c = session.runtime.repository.json.decodeFromString<ListCommand>(edit.command)
                        when (c.action) {
                            ListAction.Note -> detail.title + "\n" + detail.items.find { it.place_id == c.placeId }?.private_note.orEmpty()
                            ListAction.Order -> detail.title + "\n" + detail.items.joinToString(" → ") { it.place?.title ?: "—" }
                            else -> detail.title + "\n" + stringResource(when (c.action) { ListAction.Create -> R.string.lists_create; ListAction.Rename -> R.string.lists_rename; ListAction.Delete -> R.string.lists_delete; ListAction.Add -> R.string.lists_add_places; ListAction.Remove -> R.string.lists_remove; else -> R.string.offline_list_edit })
                        }
                    }
                    Text(stringResource(if (edit.status == "pending") R.string.offline_waiting else R.string.offline_review), color = C.Moss, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = Interface)
                    SelectionContainer { Copy(mine) }
                    if (edit.status != "pending") {
                        val latest = if (edit.latest == null) stringResource(R.string.offline_removed) else if (edit.kind == "state") session.runtime.repository.json.decodeFromString<SavedEntry>(edit.latest).let { stringResource(R.string.offline_saved_choices, it.place?.title ?: stringResource(R.string.offline_place), stringResource(if (it.want_to_go) R.string.offline_yes else R.string.offline_no), stringResource(if (it.visited) R.string.offline_yes else R.string.offline_no), it.visited_on ?: "—") }
                        else session.runtime.repository.json.decodeFromString<ListDetail>(edit.latest).let { d ->
                            val c = session.runtime.repository.json.decodeFromString<ListCommand>(edit.command)
                            if (c.action == ListAction.Note) d.items.find { it.place_id == c.placeId }?.private_note ?: stringResource(R.string.offline_removed)
                            else if (c.action == ListAction.Order) d.items.joinToString(" → ") { it.place?.title ?: "—" } else d.title + "\n" + stringResource(R.string.offline_place_count, d.item_count)
                        }
                        Copy(stringResource(R.string.offline_server_version))
                        SelectionContainer { Copy(latest) }
                        TextAction(stringResource(R.string.offline_use_mine), { session.runtime.launch(uid) { resolve(uid, edit.key, true) } }, enabled = edit.latest != null && !(edit.kind == "list" && session.runtime.repository.json.decodeFromString<ListCommand>(edit.command).action == ListAction.Create))
                    }
                    TextAction(stringResource(if (edit.firstAttempt == 0L) R.string.offline_discard else R.string.offline_use_server), { session.runtime.launch(uid) { resolve(uid, edit.key, false) } })
                }
            }
            item {
                Heading(stringResource(R.string.offline_saved_for_later), size = 24)
                if (s.packs.isEmpty()) Column(Modifier.padding(top = 14.dp).fillMaxWidth().background(C.Paper, RoundedCornerShape(24.dp))
                    .border(1.dp, C.Line, RoundedCornerShape(24.dp)).padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(48.dp).background(C.ClaySoft, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) { Glyph(GlyphKind.Download, color = C.Clay) }
                    Text(buildAnnotatedString {
                        append(stringResource(R.string.offline_empty_prefix))
                        withStyle(SpanStyle(color = C.Clay, fontStyle = FontStyle.Italic)) { append(stringResource(R.string.offline_empty_accent)) }
                    }, fontFamily = Editorial, fontSize = 26.sp, lineHeight = 30.sp, color = C.Ink)
                    Copy(stringResource(R.string.offline_no_packs))
                    Text(stringResource(R.string.offline_no_maps), fontFamily = Interface, fontSize = 12.sp, lineHeight = 18.sp, color = C.Muted)
                }
            }
            items(s.packs, key = { it.id }) { pack ->
                Column(Modifier.fillMaxWidth().background(C.Paper, RoundedCornerShape(20.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        val cover = com.oddward.app.lists.LocalPrivateLists.current?.state?.lists?.find { it.id == pack.id }?.covers?.firstOrNull()
                        if (cover != null) com.oddward.app.discovery.PlaceArtwork(cover, Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)), showBadge = false)
                        else Box(Modifier.size(52.dp).background(C.MossSoft, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) { Glyph(GlyphKind.Download, color = C.Moss) }
                        Text(pack.title, Modifier.weight(1f), fontFamily = Editorial, fontSize = 21.sp, lineHeight = 25.sp, color = C.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text(stringResource(when (pack.status) { "ready" -> R.string.offline_ready; "queued" -> if (pack.wifiOnly) R.string.offline_wait_wifi else R.string.offline_wait_download; "downloading" -> R.string.offline_progress; "stale", "expired" -> R.string.offline_expired; else -> R.string.offline_pack_error }), Modifier.padding(top = 6.dp), fontFamily = Interface, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (pack.status == "ready") C.Moss else C.Clay)
                    if (pack.status == "downloading") LinearProgressIndicator(progress = { if (pack.total == 0) 0f else (pack.completed.toFloat() / pack.total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = C.Moss)
                    Copy(stringResource(R.string.offline_pack_status, pack.completed, pack.total, pack.bytes / 1024))
                    if (pack.downloadedAt > 0) Copy(stringResource(R.string.offline_pack_dates, date(pack.downloadedAt), date(pack.expiresAt)))
                    TextAction(stringResource(R.string.offline_refresh), { session.runtime.launch(uid) { listDetail(uid, pack.id); requestPack(uid, pack.id, pack.wifiOnly) } }, enabled = pack.status !in listOf("queued", "downloading"))
                    TextAction(stringResource(R.string.offline_remove), { confirm = pack })
                }
            }
        }
      }
    }, controls = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassBack(close)
            Text(stringResource(R.string.offline_manager), Modifier.weight(1f).padding(horizontal = 10.dp), fontFamily = Editorial, fontWeight = FontWeight.Medium, fontSize = 21.sp, color = C.Ink)
            GlassIcon(stringResource(if (syncing) R.string.offline_syncing else R.string.offline_sync_now), GlyphKind.Refresh, refresh,
                Modifier.testTag("sync-refresh"), enabled = !syncing, rotating = syncing)
        }
        if (limitOpen) Box(Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { limitOpen = false })
        GlassSelect("${s.quotaMb} MB", stringResource(R.string.offline_device_limit), listOf(100, 200, 500).map { mb -> GlassSelectOption(mb.toString(), "$mb MB", used <= mb * 1048576L) },
            s.quotaMb.toString(), limitOpen, { limitOpen = !limitOpen }, { value -> limitOpen = false; session.runtime.launch(uid) { quota(uid, value.toInt()) } },
            Modifier.align(Alignment.TopEnd).padding(top = 88.dp, end = 22.dp, bottom = 24.dp), subtitle = stringResource(R.string.offline_limit_hint), icon = GlyphKind.Download,
            tag = "offline-limit", refractSelection = false)
    })
    confirm?.let { pack -> AlertDialog(onDismissRequest = { confirm = null }, containerColor = C.Porcelain,
        title = { Heading(stringResource(R.string.offline_remove), size = 23) }, text = { Copy(stringResource(R.string.offline_remove_body)) },
        confirmButton = { TextAction(stringResource(R.string.lists_confirm), { confirm = null; session.runtime.launch(uid) { removePack(uid, pack.id) } }) },
        dismissButton = { TextAction(stringResource(R.string.save_cancel), { confirm = null }) }) }
}

@Composable fun PendingSignOutDialog(dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, containerColor = C.Porcelain,
        title = { Heading(stringResource(R.string.offline_signout_title), size = 23) },
        text = { Copy(stringResource(R.string.offline_signout_body)) },
        confirmButton = { TextAction(stringResource(R.string.offline_signout_discard), confirm) },
        dismissButton = { TextAction(stringResource(R.string.offline_signout_stay), dismiss) })
}
