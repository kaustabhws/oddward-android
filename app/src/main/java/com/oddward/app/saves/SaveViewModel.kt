package com.oddward.app.saves

import android.content.Context
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.oddward.app.BuildConfig
import com.oddward.app.account.FirebaseGateway
import com.oddward.app.discovery.Place
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

data class SavedState(val owner: String? = null, val confirmed: Boolean = false,
    val entries: Map<String, SavedEntry> = emptyMap(), val known: Set<String> = emptySet(),
    val kind: SavedKind? = null, val ids: List<String> = emptyList(), val counts: SaveCounts = SaveCounts(),
    val loading: Boolean = false, val loaded: Boolean = false, val cursor: String? = null,
    val pending: Set<String> = emptySet(), val failure: SaveFailure? = null, val retrySeconds: Int = 0,
    val guestCount: Int = 0, val importing: Boolean = false, val completions: Map<String, Int> = emptyMap(),
    val working: Map<String, SavedKind> = emptyMap())
private data class SaveAttempt(val id: String, val before: SavedEntry, val patch: SavePatch, val key: String, val failure: SaveFailure = SaveFailure.Unavailable)

class SaveViewModel(private val api: SaveApi = UnavailableSaves, private val guests: GuestSaves) : ViewModel() {
    var state by mutableStateOf(SavedState()); private set
    private var generation = 0
    private var reads: Job? = null
    private var initial: Job? = null
    private var batchJob: Job? = null
    private val requested = linkedMapOf<String, Place>()
    private val actions = mutableMapOf<String, Job>()
    private var cooldown: Job? = null
    private var importJob: Job? = null
    private val guestLock = Mutex()
    private var failures = emptyMap<String, SaveAttempt>()
    private var guestBroken = false
    private var retryImport = false
    fun clear() {
        generation++; batchJob?.cancel(); requested.clear(); initial?.cancel(); reads?.cancel(); actions.values.forEach { it.cancel() }; actions.clear(); cooldown?.cancel(); importJob?.cancel()
        failures = emptyMap(); retryImport = false; state = SavedState()
    }
    fun bind(uid: String?, confirmed: Boolean) {
        val owner = uid ?: "guest"
        if (state.owner == owner && state.confirmed == confirmed) return
        generation++; batchJob?.cancel(); requested.clear(); initial?.cancel(); reads?.cancel(); actions.values.forEach { it.cancel() }; actions.clear(); cooldown?.cancel(); importJob?.cancel(); failures = emptyMap()
        // Drop private history before rendering another account or a revoked/cached-only session.
        retryImport = false; state = SavedState(owner = owner, confirmed = confirmed || uid == null)
        val turn = generation
        initial = viewModelScope.launch {
            try {
                val local = guests.read(); guestBroken = false
                if (generation != turn) return@launch
                if (uid == null) state = state.copy(entries = local.associateBy { it.place_id }, known = local.map { it.place_id }.toSet(), counts = count(local), loaded = true)
                else state = state.copy(guestCount = local.size)
            } catch (e: SaveException) { if (generation == turn) { guestBroken = true; state = state.copy(failure = e.failure) } }
        }
    }
    private fun count(rows: Collection<SavedEntry>) = SaveCounts(rows.count { it.want_to_go }, rows.count { it.visited })
    fun visible(place: Place) {
        if (!state.confirmed || state.owner == "guest" || place.id in state.known || place.id in state.pending || state.retrySeconds > 0 || state.failure != null) return
        requested[place.id] = place
        if (batchJob?.isActive == true) return
        val turn = generation; val owner = state.owner ?: return
        batchJob = viewModelScope.launch {
            delay(120)
            try {
                while (requested.isNotEmpty()) {
                    val batch = requested.values.take(24).associateBy { it.id }; batch.keys.forEach(requested::remove)
                    val rows = api.batch(owner, batch.keys.toList())
                    if (turn != generation) return@launch
                    rows.forEach { row -> if (row.place_id !in state.pending && row.version >= (state.entries[row.place_id]?.version ?: 0)) put(row.entry(batch[row.place_id]), counts = false) }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (turn == generation) { requested.clear(); fail(e) } }
        }
    }
    fun open(kind: SavedKind?) {
        reads?.cancel()
        state = state.copy(kind = kind, ids = emptyList(), cursor = null, loading = false, loaded = state.owner == "guest", failure = null)
        if (state.owner != "guest" && state.confirmed) refresh()
    }
    fun localChanged() {
        val cached = api as? com.oddward.app.offline.CachedSaves ?: return
        val owner = state.owner ?: return
        if (owner == "guest" || !state.confirmed || state.pending.isNotEmpty() || state.importing) return
        val turn = generation
        viewModelScope.launch { try {
            val rows = cached.snapshot(owner)
            if (turn == generation && state.pending.isEmpty()) {
                state = state.copy(entries = rows.associateBy { it.place_id }, known = rows.map { it.place_id }.toSet(), counts = count(rows))
                refresh()
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { if (turn == generation) fail(e) } }
    }
    fun refresh(more: Boolean = false) {
        val owner = state.owner ?: return
        if (owner == "guest" || !state.confirmed || state.loading || state.pending.isNotEmpty() || state.importing || state.retrySeconds > 0) return
        val turn = generation; val selected = state.kind; val kind = selected ?: SavedKind.WantToGo; val cursor = if (more) state.cursor ?: return else null
        state = state.copy(loading = true, failure = null)
        reads = viewModelScope.launch {
            try {
                val page = api.list(owner, kind, cursor)
                if (turn != generation || state.kind != selected) return@launch
                state = state.copy(entries = state.entries + page.items.associateBy { it.place_id }, known = state.known + page.items.map { it.place_id },
                    ids = ((if (more) state.ids else emptyList()) + page.items.map { it.place_id }).distinct(), counts = page.counts,
                    cursor = page.next_cursor, loading = false, loaded = true)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (turn == generation) { state = state.copy(loading = false); fail(e) } }
        }
    }
    fun load(place: Place) {
        if (state.owner == "guest" || !state.confirmed || place.id in state.known || place.id in state.pending) return
        val turn = generation; val owner = state.owner ?: return
        if (actions.containsKey(place.id)) return
        actions[place.id] = viewModelScope.launch {
            try { val row = api.get(owner, place.id); if (turn == generation && place.id !in state.pending) put(row.entry(place), counts = false) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (turn == generation) fail(e) }
            finally { if (turn == generation) actions.remove(place.id) }
        }
    }
    fun toggle(place: Place, kind: SavedKind) {
        val current = state.entries[place.id]
        change(place.id, place, if (kind == SavedKind.WantToGo) SavePatch(want_to_go = current?.want_to_go != true) else SavePatch(visited = current?.visited != true))
    }
    fun date(id: String, date: String?) {
        if (date != null && runCatching { LocalDate.parse(date) <= LocalDate.now() }.getOrDefault(false).not()) {
            state = state.copy(failure = SaveFailure.InvalidDate); return
        }
        change(id, state.entries[id]?.place, SavePatch(visited = true, visited_on = date))
    }
    fun remove(entry: SavedEntry, kind: SavedKind) = change(entry.place_id, entry.place,
        if (kind == SavedKind.WantToGo) SavePatch(want_to_go = false) else SavePatch(visited = false))
    private fun merged(before: SavedEntry, patch: SavePatch): SavedEntry {
        val visited = patch.visited ?: before.visited
        return before.copy(want_to_go = patch.want_to_go ?: before.want_to_go, visited = visited,
            visited_on = if (!visited) null else if (patch.visited != null) patch.visited_on else before.visited_on)
    }
    private fun put(row: SavedEntry, counts: Boolean = true) {
        val before = state.entries[row.place_id]
        val delta = SaveCounts((state.counts.want_to_go + (if (row.want_to_go) 1 else 0) - (if (before?.want_to_go == true) 1 else 0)).coerceAtLeast(0),
            (state.counts.visited + (if (row.visited) 1 else 0) - (if (before?.visited == true) 1 else 0)).coerceAtLeast(0))
        state = state.copy(entries = state.entries + (row.place_id to row), known = state.known + row.place_id,
            counts = if (counts) delta else state.counts,
            ids = if (state.kind != null && row.matches(state.kind!!) && row.place_id !in state.ids) listOf(row.place_id) + state.ids else state.ids)
    }
    private fun change(id: String, place: Place?, patch: SavePatch, retry: SaveAttempt? = null) {
        val owner = state.owner ?: return
        if (!state.confirmed || id in state.pending || state.retrySeconds > 0 || state.importing || (owner == "guest" && guestBroken)) return
        val turn = generation
        actions.remove(id)?.cancel(); reads?.cancel(); state = state.copy(loading = false, pending = state.pending + id, failure = failures.values.firstOrNull()?.failure,
            working = state.working + (id to if (patch.want_to_go != null) SavedKind.WantToGo else SavedKind.Visited))
        actions[id] = viewModelScope.launch {
            var attempt = retry
            try {
                initial?.join()
                if (turn != generation) return@launch
                if (owner != "guest") (api as? com.oddward.app.offline.CachedSaves)?.remember(owner, place)
                val before = retry?.before ?: if (owner == "guest" || id in state.known)
                    state.entries[id] ?: SavedEntry(id, place = place) else api.get(owner, id).entry(place)
                if (turn != generation) return@launch
                attempt = retry ?: SaveAttempt(id, before, patch, UUID.randomUUID().toString())
                // A retry must carry the same operation ID/version if a previous response was lost.
                put(merged(before, patch))
                if (owner == "guest") guestLock.withLock {
                    val row = merged(before, patch).copy(version = before.version + 1, updated_at = Instant.now().toString())
                    guests.write((guests.read().associateBy { it.place_id } + (id to row)).values.toList())
                    if (turn == generation) put(row)
                } else {
                    val result = api.update(owner, id, before.version, attempt.key, patch)
                    if (turn == generation) put(result.entry(place ?: before.place))
                }
                if (turn == generation) { failures = failures - id; state = state.copy(failure = failures.values.firstOrNull()?.failure) }
                val event = "$id:${if (patch.want_to_go != null) SavedKind.WantToGo.wire else SavedKind.Visited.wire}"
                if (turn == generation) state = state.copy(completions = state.completions + (event to ((state.completions[event] ?: 0) + 1)))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (turn == generation) {
                    attempt?.let { put(it.before); failures = failures + (id to it.copy(failure = (e as? SaveException)?.failure ?: SaveFailure.Unavailable)) }
                    if (e is SaveException && e.failure == SaveFailure.Conflict) {
                        failures = failures - id
                        try { val latest = api.get(owner, id).entry(place); if (turn == generation) put(latest) }
                        catch (latest: SaveException) { if (turn == generation && latest.failure == SaveFailure.Session) { fail(latest); return@launch } }
                    }
                    if (turn == generation) fail(e)
                }
            } finally { if (turn == generation) { state = state.copy(pending = state.pending - id, working = state.working - id); actions.remove(id) } }
        }
    }
    private fun fail(error: Exception) {
        val failure = (error as? SaveException)?.failure ?: SaveFailure.Unavailable
        if (failure == SaveFailure.Session) {
            generation++; batchJob?.cancel(); requested.clear(); reads?.cancel(); initial?.cancel(); actions.values.forEach { it.cancel() }; actions.clear(); importJob?.cancel()
            state = SavedState(owner = state.owner, confirmed = false, failure = failure); failures = emptyMap(); return
        }
        state = state.copy(failure = failure)
        if (failure == SaveFailure.Limited) {
            cooldown?.cancel(); state = state.copy(retrySeconds = (error as SaveException).retrySeconds)
            cooldown = viewModelScope.launch { while (state.retrySeconds > 0) { delay(1000); state = state.copy(retrySeconds = (state.retrySeconds - 1).coerceAtLeast(0)) } }
        }
    }
    fun retry() {
        if (state.retrySeconds > 0) return
        if (retryImport) { importGuests(); return }
        val failed = failures.values.firstOrNull()
        if (failed != null) change(failed.id, failed.before.place, failed.patch, failed) else refresh()
    }
    fun dismiss() { state = state.copy(failure = null) }
    fun importGuests() {
        val owner = state.owner ?: return
        if (owner == "guest" || !state.confirmed || state.importing || state.pending.isNotEmpty() || state.retrySeconds > 0) return
        val turn = generation; reads?.cancel(); state = state.copy(importing = true, loading = false, failure = null)
        importJob = viewModelScope.launch {
            var completed = false
            try {
                val cached = api as? com.oddward.app.offline.CachedSaves
                if (cached?.pending(owner) == true) throw SaveException(SaveFailure.Pending)
                val importApi = cached?.confirmedApi ?: api
                for (local in guests.read()) {
                    val remote = importApi.get(owner, local.place_id)
                    val patch = SavePatch(want_to_go = local.want_to_go || remote.want_to_go, visited = local.visited || remote.visited,
                        visited_on = remote.visited_on ?: local.visited_on)
                    // Set operations can safely repeat after a process restart; OR preserves existing account choices.
                    val row = importApi.update(owner, local.place_id, remote.version, UUID.randomUUID().toString(), patch)
                    if (turn != generation) return@launch
                    cached?.imported(owner, row.entry(local.place))
                    guestLock.withLock { val remaining = guests.read().filterNot { it.place_id == local.place_id }; guests.write(remaining); state = state.copy(guestCount = remaining.size) }
                    put(row.entry(local.place))
                }
                completed = true; retryImport = false
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (turn == generation) { retryImport = true; fail(e) } }
            finally { if (turn == generation) { state = state.copy(importing = false); if (completed) refresh() } }
        }
    }
    companion object {
        fun factory(context: Context): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val app = context.applicationContext
                return SaveViewModel(com.oddward.app.offline.OfflineRuntime.get(app).saves, LocalGuestSaves(app)) as T
            }
        }
    }
}

data class SaveSession(val model: SaveViewModel, val owner: String, val confirmed: Boolean) {
    val state get() = if (model.state.owner == owner) model.state else SavedState(owner = owner)
    val editable get() = state.confirmed && confirmed && state.retrySeconds == 0 && !state.importing
}
val LocalSaves = staticCompositionLocalOf<SaveSession?> { null }
