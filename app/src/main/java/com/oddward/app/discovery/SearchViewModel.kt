package com.oddward.app.discovery

import android.content.Context
import androidx.core.content.edit
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.oddward.app.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

enum class SearchKind { All, Places, Collections }
interface SearchHistory {
    fun read(owner: String): List<String>
    fun write(owner: String, queries: List<String>)
    fun clear(owner: String)
}
class LocalSearchHistory(context: Context) : SearchHistory {
    private val prefs = context.applicationContext.getSharedPreferences("search_history", Context.MODE_PRIVATE)
    override fun read(owner: String) = runCatching {
        Json.decodeFromString<List<String>>(prefs.getString(owner, null) ?: "[]")
            .filter { it.isNotBlank() && validSearch(it) }.distinct().take(8)
    }.getOrDefault(emptyList())
    override fun write(owner: String, queries: List<String>) { prefs.edit { putString(owner, Json.encodeToString(queries.take(8))) } }
    override fun clear(owner: String) { prefs.edit { remove(owner) } }
}
data class SearchState(val owner: String? = null, val active: Boolean = false, val query: String = "", val filters: SearchFilters = SearchFilters(),
    val draft: SearchFilters? = null, val kind: SearchKind = SearchKind.All, val recent: List<String> = emptyList(), val searched: Boolean = false,
    val places: List<Place> = emptyList(), val collections: List<EditorialCollection> = emptyList(),
    val placeCursor: String? = null, val collectionCursor: String? = null, val placesLoading: Boolean = false, val collectionsLoading: Boolean = false,
    val placesFailure: DiscoveryFailure? = null, val collectionsFailure: DiscoveryFailure? = null, val inputError: Boolean = false, val retrySeconds: Int = 0)

class SearchViewModel(private val api: SearchApi, private val history: SearchHistory, private val saved: SavedStateHandle) : ViewModel() {
    var state by mutableStateOf(SearchState()); private set
    private var placesJob: Job? = null; private var collectionsJob: Job? = null; private var cooldownJob: Job? = null
    fun clear() {
        placesJob?.cancel(); collectionsJob?.cancel(); cooldownJob?.cancel()
        state.owner?.let(history::clear); saved.keys().forEach { saved.remove<Any>(it) }; state = SearchState()
    }
    fun bind(owner: String?) {
        val key = owner ?: "guest"
        if (state.owner == key) return
        placesJob?.cancel(); collectionsJob?.cancel(); cooldownJob?.cancel()
        val previous: String? = state.owner ?: saved["owner"]
        if (previous != null && previous != key) { history.clear(previous); saved.keys().forEach { saved.remove<Any>(it) } }
        val query = saved.get<String>("query")?.takeIf(::validSearch) ?: ""
        val filters = runCatching { Json.decodeFromString<SearchFilters>(saved["filters"] ?: "{}") }.getOrDefault(SearchFilters()).takeIf { it.valid() } ?: SearchFilters()
        state = SearchState(owner = key, active = saved["active"] ?: false, query = query, filters = filters, recent = history.read(key),
            kind = SearchKind.entries.find { it.name == saved.get<String>("kind") } ?: SearchKind.All, searched = saved["searched"] ?: false)
        saved["owner"] = key
        if (state.active && (query.isNotBlank() || filters.count > 0 || saved.get<Boolean>("searched") == true)) search(0)
    }
    fun open(filters: Boolean = false) {
        val placesPending = state.placesLoading; val collectionsPending = state.collectionsLoading
        state = state.copy(active = true, placesLoading = false, collectionsLoading = false); saved["active"] = true
        if (placesPending) load(SearchKind.Places, state.places.isEmpty())
        if (collectionsPending) load(SearchKind.Collections, state.collections.isEmpty())
        if (filters) editFilters()
        else if (state.searched && !placesPending && !collectionsPending && state.places.isEmpty() && state.collections.isEmpty() && state.placesFailure == null && state.collectionsFailure == null) search(0)
    }
    fun close() {
        placesJob?.cancel(); collectionsJob?.cancel()
        state = state.copy(active = false, draft = null)
        saved["active"] = false
    }
    fun query(value: String) {
        if (!validSearch(value)) { state = state.copy(inputError = true); return }
        state = state.copy(query = value, inputError = false); saved["query"] = value
        search(400, value.isNotBlank() || state.filters.count > 0)
    }
    fun submit() { rememberQuery(); search(0) }
    fun useRecent(value: String) { query(value); submit() }
    fun clearHistory() { state.owner?.let(history::clear); state = state.copy(recent = emptyList()) }
    fun rememberQuery() {
        val q = normalizedSearch(state.query); val owner = state.owner ?: return
        if (q.isEmpty() || !validSearch(q)) return
        val recent = (listOf(q) + state.recent.filterNot { it.equals(q, ignoreCase = true) }).take(8)
        history.write(owner, recent); state = state.copy(recent = recent)
    }
    fun select(kind: SearchKind) { state = state.copy(kind = kind); saved["kind"] = kind.name }
    fun editFilters() { state = state.copy(draft = state.filters) }
    fun draft(value: SearchFilters) { if (value.valid() && state.draft != null) state = state.copy(draft = value) }
    fun dismissFilters() { state = state.copy(draft = null) }
    fun resetDraft() { draft(SearchFilters()) }
    fun applyFilters() {
        val filters = state.draft ?: return
        val changed = filters != state.filters
        state = state.copy(filters = filters, draft = null); saved["filters"] = Json.encodeToString(filters)
        if (changed || !state.searched) search(0)
    }
    fun retry(kind: SearchKind) {
        if (state.retrySeconds > 0) return
        load(kind, reset = if (kind == SearchKind.Places) state.placesFailure == DiscoveryFailure.InvalidQuery || state.places.isEmpty()
            else state.collectionsFailure == DiscoveryFailure.InvalidQuery || state.collections.isEmpty())
    }
    fun more(kind: SearchKind) {
        if (state.retrySeconds > 0) return
        if (kind == SearchKind.Places && state.placeCursor != null || kind == SearchKind.Collections && state.collectionCursor != null) load(kind, false)
    }
    private fun search(debounce: Long, run: Boolean = true) {
        placesJob?.cancel(); collectionsJob?.cancel()
        state = state.copy(searched = run, places = emptyList(), collections = emptyList(), placeCursor = null, collectionCursor = null,
            placesFailure = null, collectionsFailure = null, placesLoading = run, collectionsLoading = run)
        saved["searched"] = run
        if (run) { load(SearchKind.Places, true, debounce); load(SearchKind.Collections, true, debounce) }
    }
    private fun load(kind: SearchKind, reset: Boolean, debounce: Long = 0) {
        if (!reset && (if (kind == SearchKind.Places) state.placesLoading else state.collectionsLoading)) return
        val snapshot = state
        if (kind == SearchKind.Places) { placesJob?.cancel(); state = state.copy(placesLoading = true, placesFailure = null) }
        else { collectionsJob?.cancel(); state = state.copy(collectionsLoading = true, collectionsFailure = null) }
        val job = viewModelScope.launch {
            try {
                delay(debounce)
                if (state.retrySeconds > 0) delay(state.retrySeconds * 1000L)
                currentCoroutineContext().ensureActive()
                if (kind == SearchKind.Places) {
                    val page = api.searchPlaces(snapshot.query, snapshot.filters, if (reset) null else snapshot.placeCursor)
                    currentCoroutineContext().ensureActive()
                    state = state.copy(places = ((if (reset) emptyList() else snapshot.places) + page.items).distinctBy { it.id }, placeCursor = page.next_cursor, placesLoading = false)
                } else {
                    val page = api.searchCollections(snapshot.query, snapshot.filters, if (reset) null else snapshot.collectionCursor)
                    currentCoroutineContext().ensureActive()
                    state = state.copy(collections = ((if (reset) emptyList() else snapshot.collections) + page.items).distinctBy { it.id }, collectionCursor = page.next_cursor, collectionsLoading = false)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                val failure = (e as? DiscoveryException)?.failure ?: DiscoveryFailure.Network
                state = if (kind == SearchKind.Places) state.copy(placesLoading = false, placesFailure = failure)
                    else state.copy(collectionsLoading = false, collectionsFailure = failure)
                if (failure == DiscoveryFailure.RateLimited) cooldown((e as DiscoveryException).retryAfterSeconds)
            }
        }
        if (kind == SearchKind.Places) placesJob = job else collectionsJob = job
    }
    private fun cooldown(seconds: Int) {
        state = state.copy(retrySeconds = maxOf(state.retrySeconds, seconds.coerceIn(1, 300)))
        if (cooldownJob?.isActive == true) return
        cooldownJob = viewModelScope.launch { while (state.retrySeconds > 0) { delay(1000); state = state.copy(retrySeconds = state.retrySeconds - 1) } }
    }
    companion object {
        fun factory(context: Context) = viewModelFactory { initializer {
            SearchViewModel(RemoteDiscoveryApi.search(BuildConfig.API_BASE_URL), LocalSearchHistory(context), createSavedStateHandle())
        } }
    }
}
