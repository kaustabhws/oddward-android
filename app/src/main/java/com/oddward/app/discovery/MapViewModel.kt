package com.oddward.app.discovery

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.oddward.app.BuildConfig
import kotlinx.coroutines.*

data class MapState(val camera: MapCamera = MapCamera(), val cameraRequest: Int = 0, val pending: MapArea? = null, val loaded: MapArea? = null,
    val radiusKm: Int? = 5,
    val filters: SearchFilters = SearchFilters(), val draft: SearchFilters? = null, val cells: List<MapCell> = emptyList(),
    val places: List<Place> = emptyList(), val cursor: String? = null, val selected: Place? = null, val list: Boolean = false,
    val loading: Boolean = false, val listLoading: Boolean = false, val failure: DiscoveryFailure? = null, val listFailure: DiscoveryFailure? = null,
    val retrySeconds: Int = 0, val locating: Boolean = false, val locationFailed: Boolean = false, val position: Coordinates? = null,
    val satellite: Boolean = false) {
    val moved get() = pending != null && pending != loaded
}
class MapViewModel(private val api: MapApi, private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 }) : ViewModel() {
    var state by mutableStateOf(MapState()); private set
    private var owner: String? = null
    private var interrupted = false
    private var autoCamera: MapCamera? = null
    private var fixAt: Long? = null
    private var zoomJob: Job? = null
    private var job: Job? = null; private var moreJob: Job? = null; private var locationJob: Job? = null; private var cooldownJob: Job? = null
    fun clear() { stop(); cooldownJob?.cancel(); owner = null; interrupted = false; autoCamera = null; fixAt = null; state = MapState() }
    fun bind(value: String?, locality: Locality?) {
        val key = value ?: "guest"
        if (owner == key) return
        stop(); cooldownJob?.cancel(); owner = key; interrupted = false; autoCamera = null; fixAt = null
        state = MapState(camera = locality?.let { MapCamera(it.latitude, it.longitude) } ?: MapCamera(), satellite = state.satellite)
    }
    fun idle(area: MapArea, camera: MapCamera) {
        if (!area.valid()) return
        state = state.copy(pending = area.copy(radiusKm = state.radiusKm), camera = camera)
        val centered = autoCamera?.let { kotlin.math.abs(it.latitude-camera.latitude)<0.0001 && kotlin.math.abs(((it.longitude-camera.longitude+180)%360+360)%360-180)<0.0001 && kotlin.math.abs(it.zoom-camera.zoom)<0.05 } == true
        if (centered && !state.locating) { autoCamera = null; searchArea() }
        else if (autoCamera == null && (state.loaded == null || interrupted) && !state.loading && !state.locating) searchArea()
        else if (autoCamera == null && !state.locating && state.loaded?.zoom != area.zoom && state.retrySeconds == 0) {
            zoomJob?.cancel()
            zoomJob = viewModelScope.launch { delay(180); zoomJob = null; searchArea() }
        } else { zoomJob?.cancel(); zoomJob = null }
    }
    fun select(place: Place?) { state = state.copy(selected = place) }
    fun showList() { state = state.copy(list = !state.list) }
    fun radius(value: Int?) {
        val area = state.pending ?: return
        if (value !in listOf(null, 2, 5, 10, 25, 50) || state.radiusKm == value) return
        state = state.copy(radiusKm = value, pending = area.copy(radiusKm = value))
        searchArea()
    }
    fun satellite(value: Boolean) { state = state.copy(satellite = value) }
    fun editFilters() { state = state.copy(draft = state.filters) }
    fun draft(filters: SearchFilters) { if (state.draft != null && filters.valid()) state = state.copy(draft = filters) }
    fun dismissFilters() { state = state.copy(draft = null) }
    fun resetDraft() { draft(SearchFilters()) }
    fun applyFilters() { val filters = state.draft ?: return; state = state.copy(filters = filters, draft = null); searchArea() }
    fun zoom(cell: MapCell) {
        if (state.camera.zoom >= 22) { state = state.copy(list = true, selected = null); return }
        val target = MapCamera(cell.latitude, cell.longitude, (state.camera.zoom + 2).coerceAtMost(22.0))
        autoCamera = target
        state = state.copy(camera = target,
            cameraRequest = state.cameraRequest + 1, selected = null)
    }
    fun exploreWider() {
        if (state.retrySeconds > 0 || state.pending == null) return
        state = state.copy(list = false, radiusKm = null, pending = state.pending?.copy(radiusKm = null), selected = null)
        if (state.camera.zoom <= 0.0) { searchArea(); return }
        val target = state.camera.copy(zoom = (state.camera.zoom - 2).coerceAtLeast(0.0))
        autoCamera = target
        state = state.copy(camera = target, cameraRequest = state.cameraRequest + 1)
    }
    fun north() { state = state.copy(camera = state.camera.copy(bearing = 0.0), cameraRequest = state.cameraRequest + 1) }
    fun locate(gateway: LocationGateway) {
        if (state.locating) return
        if (fixAt?.let { nowMillis() - it in 0..120_000 } == true) state.position?.let(::center)
        else state = state.copy(position = null)
        state = state.copy(locating = true, locationFailed = false)
        locationJob = viewModelScope.launch {
            try {
                val point = gateway.current(); currentCoroutineContext().ensureActive()
                state = state.copy(locating = false, locationFailed = point == null)
                if (point != null) { fixAt = nowMillis(); center(point) }
                if (point == null && state.loaded == null) searchArea()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { state = state.copy(locating = false, locationFailed = true); if (state.loaded == null) searchArea() }
        }
    }
    private fun center(point: Coordinates) {
        val target = Coordinates(point.latitude.coerceIn(-85.0,85.0),point.longitude)
        // Start at city scale; a street-level viewport hid nearby places even without a radius limit.
        val camera = MapCamera(target.latitude, point.longitude)
        autoCamera = camera
        state = state.copy(position = point, camera = camera, cameraRequest = state.cameraRequest + 1)
    }
    fun clearLocation() { locationJob?.cancel(); autoCamera = null; fixAt = null; state = state.copy(position = null, locating = false, locationFailed = false) }
    fun stop(cancelLocation: Boolean = true) { interrupted = interrupted || state.loading || state.listLoading; zoomJob?.cancel(); zoomJob = null; job?.cancel(); moreJob?.cancel(); if (cancelLocation) locationJob?.cancel(); state = state.copy(loading = false, listLoading = false, locating = if (cancelLocation) false else state.locating) }
    fun resume() { if (interrupted) searchArea() }
    fun searchArea() {
        val area = state.pending ?: return
        if (state.retrySeconds > 0) return
        autoCamera = null
        zoomJob?.cancel(); zoomJob = null
        interrupted = false
        job?.cancel(); moreJob?.cancel()
        val filters = state.filters
        state = state.copy(loaded = area, cursor = null, selected = null,
            loading = true, listLoading = true, failure = null, listFailure = null)
        job = viewModelScope.launch {
            launch {
                try { val page = api.map(area, filters); currentCoroutineContext().ensureActive(); state = state.copy(cells = page.items, loading = false) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { currentCoroutineContext().ensureActive(); state = state.copy(loading = false, failure = failure(e)); limited(e) }
            }
            launch { loadList(area, filters, null) }
        }
    }
    fun more() {
        val area = state.loaded ?: return; val cursor = state.cursor ?: return
        if (state.listLoading || state.retrySeconds > 0) return
        state = state.copy(listLoading = true, listFailure = null)
        moreJob = viewModelScope.launch { loadList(area, state.filters, cursor) }
    }
    fun retryList() { if (state.cursor == null || state.listFailure == DiscoveryFailure.InvalidQuery) searchArea() else more() }
    private suspend fun loadList(area: MapArea, filters: SearchFilters, cursor: String?) {
        try {
            val page = api.mapPlaces(area, filters, cursor); currentCoroutineContext().ensureActive()
            state = state.copy(places = ((if (cursor == null) emptyList() else state.places) + page.items).distinctBy { it.id }, cursor = page.next_cursor, listLoading = false)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { currentCoroutineContext().ensureActive(); state = state.copy(listLoading = false, listFailure = failure(e)); limited(e) }
    }
    private fun failure(e: Exception) = (e as? DiscoveryException)?.failure ?: DiscoveryFailure.Network
    private fun limited(e: Exception) {
        if (e !is DiscoveryException || e.failure != DiscoveryFailure.RateLimited) return
        state = state.copy(retrySeconds = maxOf(state.retrySeconds, e.retryAfterSeconds.coerceIn(1, 300)))
        if (cooldownJob?.isActive == true) return
        cooldownJob = viewModelScope.launch { while (state.retrySeconds > 0) { delay(1000); state = state.copy(retrySeconds = state.retrySeconds - 1) } }
    }
    companion object { val factory = viewModelFactory { initializer { MapViewModel(RemoteDiscoveryApi.maps(BuildConfig.API_BASE_URL)) } } }
}
