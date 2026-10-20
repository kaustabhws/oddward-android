package com.oddward.app.lists

import android.content.Context
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.oddward.app.BuildConfig
import com.oddward.app.account.FirebaseGateway
import com.oddward.app.discovery.*
import com.oddward.app.saves.*
import kotlinx.coroutines.*
import java.util.UUID

@kotlinx.serialization.Serializable data class ListDraft(val action: ListAction, val listId: String?, val version: Int, val text: String = "", val placeId: String? = null, val order: List<String> = emptyList())
data class ListsState(val owner: String? = null, val confirmed: Boolean = false, val lists: List<PrivateList> = emptyList(),
    val loaded: Boolean = false, val loading: Boolean = false, val cursor: String? = null,
    val selectedId: String? = null, val detail: ListDetail? = null, val detailLoading: Boolean = false,
    val draft: ListDraft? = null, val conflict: Boolean = false, val busy: Boolean = false, val uncertain: Boolean = false,
    val failure: SaveFailure? = null, val retrySeconds: Int = 0, val picker: Place? = null, val adding: Boolean = false,
    val query: String = "", val places: List<Place> = emptyList(), val placeCursor: String? = null, val searching: Boolean = false,
    val notice: Boolean = false, val retryPending: Boolean = false, val workingId: String? = null, val inputTooLong: Boolean = false)

class ListViewModel(private val api: ListApi = UnavailableLists, private val catalogue: SearchApi = UnavailableSearch, private val drafts: com.oddward.app.offline.ListDraftStore? = null) : ViewModel() {
    var state by mutableStateOf(ListsState()); private set
    private var epoch = 0
    private var indexJob: Job? = null; private var detailJob: Job? = null; private var writeJob: Job? = null
    private var searchJob: Job? = null; private var timer: Job? = null
    private var indexRevision = 0; private var detailRevision = 0; private var searchRevision = 0
    private var failed: ListCommand? = null
    private val draftLock = kotlinx.coroutines.sync.Mutex()
    private fun persistDraft() {
        val uid = state.owner ?: return; val snapshot = state.draft; val turn = epoch
        viewModelScope.launch { draftLock.lock(); try { if (turn == epoch) drafts?.save(uid, snapshot) } catch (e: CancellationException) { throw e } catch (_: Exception) { if (turn == epoch) state = state.copy(failure = SaveFailure.Storage) } finally { draftLock.unlock() } }
    }
    fun clear() {
        epoch++; indexJob?.cancel(); detailJob?.cancel(); writeJob?.cancel(); searchJob?.cancel(); timer?.cancel(); failed = null; state = ListsState()
    }
    fun bind(uid: String?, confirmed: Boolean) {
        if (state.owner == uid && state.confirmed == confirmed) return
        clear(); state = ListsState(owner = uid, confirmed = uid != null && confirmed)
        if (uid != null && confirmed && drafts != null) {
            val turn = epoch
            viewModelScope.launch { try {
                val saved = drafts.load(uid)
                if (turn == epoch && state.draft == null && saved != null) { state = state.copy(draft = saved, selectedId = saved.listId); if (saved.listId != null) detail() }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { if (turn == epoch) state = state.copy(failure = SaveFailure.Storage) } }
        }
    }
    val editable get() = state.owner != null && state.confirmed && !state.busy && state.retrySeconds == 0 && !state.retryPending && !state.conflict
    fun index(more: Boolean = false) {
        val owner = state.owner ?: return
        if (!state.confirmed || state.loading || state.busy || state.retrySeconds > 0) return
        val cursor = if (more) state.cursor ?: return else null; val turn = epoch; val rev = ++indexRevision
        state = state.copy(loading = true)
        indexJob = viewModelScope.launch {
            try { val page = api.index(owner, cursor); if (turn == epoch && rev == indexRevision) state = state.copy(lists = ((if (more) state.lists else emptyList()) + page.items).distinctBy { it.id }, cursor = page.next_cursor, loading = false, loaded = true) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (turn == epoch && rev == indexRevision) { state = state.copy(loading = false); fail(e) } }
        }
    }
    fun open(id: String) {
        if (state.busy || state.draft != null) return
        state = state.copy(selectedId = id, detail = null, adding = false, failure = null, notice = false); detail(id)
    }
    fun close() {
        if (state.busy) return
        val reload = state.uncertain
        detailJob?.cancel(); detailRevision++; searchJob?.cancel(); searchRevision++; failed = null
        state = state.copy(selectedId = null, detail = null, draft = null, conflict = false, uncertain = false, retryPending = false, adding = false, failure = null, detailLoading = false)
        if (reload) index()
    }
    fun detail(id: String? = state.selectedId) {
        val target = id ?: return
        val owner = state.owner ?: return
        if (!state.confirmed || state.busy || state.retrySeconds > 0) return
        detailJob?.cancel(); val turn = epoch; val rev = ++detailRevision
        state = state.copy(detailLoading = true)
        detailJob = viewModelScope.launch {
            try { val d = api.detail(owner, target); if (turn == epoch && rev == detailRevision && state.selectedId == target) state = state.copy(detail = d, detailLoading = false) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (turn == epoch && rev == detailRevision) { state = state.copy(detailLoading = false, detail = if ((e as? SaveException)?.failure == SaveFailure.Missing) null else state.detail); fail(e) } }
        }
    }
    fun newList() { if (editable) state = state.copy(draft = ListDraft(ListAction.Create, null, 0), failure = null, notice = false, inputTooLong = false); persistDraft() }
    fun rename() { if (editable) state.detail?.let { state = state.copy(draft = ListDraft(ListAction.Rename, it.id, it.version, it.title), failure = null, inputTooLong = false) }; persistDraft() }
    fun note(item: ListItem) { if (editable) state.detail?.let { state = state.copy(draft = ListDraft(ListAction.Note, it.id, it.version, item.private_note, item.place_id), failure = null, inputTooLong = false) }; persistDraft() }
    fun reorder() { if (editable) state.detail?.let { state = state.copy(draft = ListDraft(ListAction.Order, it.id, it.version, order = it.items.map { row -> row.place_id }), failure = null) }; persistDraft() }
    fun text(value: String) {
        if (state.busy || state.retryPending) return
        val d = state.draft ?: return
        if (value.codePointCount(0, value.length) > if (d.action == ListAction.Note) 2000 else 40) { state = state.copy(inputTooLong = true); return }
        state = state.copy(draft = d.copy(text = value), inputTooLong = false); persistDraft()
    }
    fun move(id: String, offset: Int) {
        val draft = state.draft ?: return
        if (state.busy || state.retryPending || state.conflict || draft.action != ListAction.Order) return
        val ids = draft.order.toMutableList(); val from = ids.indexOf(id); val to = from + offset
        if (from >= 0 && to in ids.indices) { ids.removeAt(from); ids.add(to, id); state = state.copy(draft = draft.copy(order = ids)); persistDraft() }
    }
    fun discard() {
        if (state.busy) return
        val reread = state.uncertain; failed = null; state = state.copy(draft = null, conflict = false, uncertain = false, retryPending = false, inputTooLong = false, failure = null)
        persistDraft()
        if (reread) { index(); if (state.selectedId != null) detail() }
    }
    fun reapply() {
        val d = state.draft ?: return; val latest = state.detail ?: return
        if (state.detailLoading || state.busy || latest.id != d.listId || latest.version == d.version || (d.action == ListAction.Note && latest.items.none { it.place_id == d.placeId })) return
        val currentIds = latest.items.map { it.place_id }
        state = state.copy(draft = d.copy(version = latest.version, order = d.order.filter { it in currentIds } + currentIds.filter { it !in d.order }), conflict = false, failure = null); persistDraft()
    }
    fun save() {
        val d = state.draft ?: return
        if (!editable || (d.action == ListAction.Note && !validPrivateNote(d.text)) || (d.action in listOf(ListAction.Create, ListAction.Rename) && !validListTitle(d.text))) return
        val payload = when (d.action) { ListAction.Note -> ListPayload(private_note = d.text); ListAction.Order -> ListPayload(place_ids = d.order); else -> ListPayload(title = listTitle(d.text)) }
        write(ListCommand(d.action, d.listId, d.version, UUID.randomUUID().toString(), payload, d.placeId))
    }
    fun picker(place: Place) { if (editable) { state = state.copy(picker = place, failure = null, notice = false); index() } }
    fun dismissPicker() { if (!state.busy && state.draft == null) { failed = null; state = state.copy(picker = null, failure = null, uncertain = false, retryPending = false) } }
    fun choose(list: PrivateList) { if (editable) state.picker?.let { write(ListCommand(ListAction.Add, list.id, list.version, UUID.randomUUID().toString(), placeId = it.id, place = it)) } }
    fun add(place: Place) { if (editable) state.detail?.let { write(ListCommand(ListAction.Add, it.id, it.version, UUID.randomUUID().toString(), placeId = place.id, place = place)) } }
    fun remove(item: ListItem) { if (editable) state.detail?.let { write(ListCommand(ListAction.Remove, it.id, it.version, UUID.randomUUID().toString(), placeId = item.place_id)) } }
    fun delete() { if (editable) state.detail?.let { write(ListCommand(ListAction.Delete, it.id, it.version, UUID.randomUUID().toString())) } }
    private fun write(command: ListCommand) {
        val owner = state.owner ?: return
        if (!state.confirmed || state.busy || state.retrySeconds > 0) return
        indexJob?.cancel(); indexRevision++; detailJob?.cancel(); detailRevision++
        val turn = epoch; state = state.copy(busy = true, failure = null, loading = false, detailLoading = false, workingId = command.id)
        writeJob = viewModelScope.launch {
            try {
                val ack = api.mutate(owner, command)
                if (turn != epoch) return@launch
                failed = null
                val fromPicker = state.picker != null
                val updatedDetail = state.detail?.takeIf { it.id == ack.list_id }?.let { old ->
                    val items = when (command.action) {
                        ListAction.Note -> old.items.map { if (it.place_id == command.placeId) it.copy(private_note = command.data.private_note.orEmpty()) else it }
                        ListAction.Order -> command.data.place_ids.orEmpty().mapIndexedNotNull { n, id -> old.items.find { it.place_id == id }?.copy(position = n) }
                        ListAction.Remove -> old.items.filterNot { it.place_id == command.placeId }.mapIndexed { n, row -> row.copy(position = n) }
                        ListAction.Add -> if (old.items.any { it.place_id == command.placeId }) old.items else old.items + ListItem(command.placeId!!, old.items.size, "", 1, command.place)
                        else -> old.items
                    }
                    old.copy(title = command.data.title ?: old.title, version = ack.version, items = items, item_count = items.size)
                }
                state = state.copy(busy = false, uncertain = false, retryPending = false, workingId = null, conflict = false, draft = null, notice = true,
                    selectedId = if (ack.deleted) null else if (command.action == ListAction.Create && !fromPicker) ack.list_id else state.selectedId,
                    detail = if (ack.deleted) null else updatedDetail, picker = if (command.action == ListAction.Add) null else state.picker,
                    lists = if (ack.deleted) state.lists.filterNot { it.id == ack.list_id } else state.lists)
                persistDraft(); index(); if (state.selectedId != null) detail()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (turn != epoch) return@launch
                state = state.copy(busy = false, workingId = null)
                val reason = (e as? SaveException)?.failure
                if (reason == SaveFailure.Conflict) {
                    failed = null; state = state.copy(conflict = state.draft != null, uncertain = false, retryPending = false)
                    if (state.selectedId == command.id) detail() else index()
                } else if (reason != SaveFailure.Session) {
                    failed = command; state = state.copy(retryPending = true, uncertain = reason in listOf(SaveFailure.Network, SaveFailure.Unavailable))
                }
                fail(e)
            }
        }
    }
    private fun fail(e: Exception) {
        val reason = (e as? SaveException)?.failure ?: SaveFailure.Unavailable
        if (reason == SaveFailure.Session) { val owner = state.owner; clear(); state = ListsState(owner = owner, failure = reason); return }
        state = state.copy(failure = reason)
        if (reason == SaveFailure.Limited) {
            timer?.cancel(); state = state.copy(retrySeconds = (e as SaveException).retrySeconds)
            timer = viewModelScope.launch { while (state.retrySeconds > 0) { delay(1000); state = state.copy(retrySeconds = (state.retrySeconds - 1).coerceAtLeast(0)) } }
        }
    }
    fun dismissNotice() { state = state.copy(notice = false) }
    fun retry() {
        if (state.busy || state.retrySeconds > 0) return
        state = state.copy(failure = null)
        failed?.let { write(it); return }
        if (state.adding) search(state.query) else if (state.selectedId != null) detail() else index()
    }
    fun addPlaces() { if (editable) { state = state.copy(adding = true, query = "", places = emptyList(), notice = false, failure = null); search("") } }
    fun closeSearch() { if (!state.busy) { searchJob?.cancel(); searchRevision++; state = state.copy(adding = false, searching = false, query = "", places = emptyList(), failure = if (state.retryPending) state.failure else null) } }
    fun search(query: String, more: Boolean = false) {
        if (!state.adding || state.busy || state.retrySeconds > 0 || !validSearch(query)) return
        searchJob?.cancel(); val turn = epoch; val rev = ++searchRevision; val cursor = if (more) state.placeCursor ?: return else null
        state = state.copy(query = query, searching = true, places = if (more) state.places else emptyList(), placeCursor = if (more) state.placeCursor else null)
        searchJob = viewModelScope.launch {
            try { delay(250); val p = catalogue.searchPlaces(query, SearchFilters(), cursor)
                if (turn == epoch && rev == searchRevision) state = state.copy(places = ((if (more) state.places else emptyList()) + p.items).distinctBy { it.id }, placeCursor = p.next_cursor, searching = false)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (turn == epoch && rev == searchRevision) { state = state.copy(searching = false); fail(if ((e as? DiscoveryException)?.failure == DiscoveryFailure.RateLimited) SaveException(SaveFailure.Limited, e.retryAfterSeconds) else SaveException(SaveFailure.Network)) } }
        }
    }
    companion object {
        fun factory(context: Context): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T = ListViewModel(com.oddward.app.offline.OfflineRuntime.get(context).lists, RemoteDiscoveryApi.search(BuildConfig.API_BASE_URL), com.oddward.app.offline.DurableListDraft(com.oddward.app.offline.OfflineRuntime.get(context).repository)) as T
        }
    }
}
data class ListSession(val model: ListViewModel, val owner: String?, val confirmed: Boolean, val queued: Set<String> = emptySet()) {
    val state get() = if (model.state.owner == owner && confirmed) model.state else ListsState(owner = owner)
    val editable get() = confirmed && model.state.owner == owner && model.editable && model.state.selectedId !in queued
}
val LocalPrivateLists = staticCompositionLocalOf<ListSession?> { null }
