package com.oddward.app.discovery

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.oddward.app.BuildConfig
import com.oddward.app.account.AccountPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.Json
import kotlin.math.*

enum class SetupStep { Interests, Location, Done }
enum class MainTab { Home, Map, Saved, You }
data class DiscoveryState(val preferences: AccountPreferences = AccountPreferences(), val step: SetupStep = SetupStep.Interests,
    val interests: Set<String> = emptySet(), val locality: String = "guwahati", val localities: List<Locality> = emptyList(),
    val places: List<Place> = emptyList(), val collections: List<EditorialCollection> = emptyList(), val nextCursor: String? = null,
    val loading: Boolean = false, val failure: DiscoveryFailure? = null, val tab: MainTab = MainTab.Home,
    val detail: Place? = null, val detailId: String? = null, val detailLoading: Boolean = false, val detailFailure: DiscoveryFailure? = null,
    val collection: EditorialCollection? = null, val feedInterest: String? = null,
    val locationBusy: Boolean = false, val locationStatus: LocationStatus? = null,
    val locationGranted: Boolean = false, val locationEnabled: Boolean = false)
enum class LocationStatus { Matched, OutsideRegion, Unavailable, Denied, CatalogueUnavailable }
interface DiscoverySettings { fun guest(): AccountPreferences; fun saveGuest(preferences: AccountPreferences) }
class LocalDiscoverySettings(context: Context) : DiscoverySettings {
    private val prefs = context.applicationContext.getSharedPreferences("discovery", Context.MODE_PRIVATE)
    override fun guest() = runCatching { Json.decodeFromString<AccountPreferences>(prefs.getString("guest", null) ?: "{}") }
        .getOrDefault(AccountPreferences()).takeIf(::validPreferences) ?: AccountPreferences()
    override fun saveGuest(preferences: AccountPreferences) { prefs.edit().putString("guest", Json.encodeToString(preferences)).apply() }
    fun introSeen() = prefs.getBoolean("intro_seen", false)
    fun markIntroSeen() { prefs.edit().putBoolean("intro_seen", true).apply() }
}
fun nearestLocality(latitude: Double, longitude: Double, localities: List<Locality>): Locality? {
    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
    fun distance(l: Locality): Double {
        val dy = Math.toRadians(l.latitude - latitude); val dx = Math.toRadians(l.longitude - longitude)
        val a = sin(dy / 2).pow(2) + cos(Math.toRadians(latitude)) * cos(Math.toRadians(l.latitude)) * sin(dx / 2).pow(2)
        return 6371 * 2 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }
    return localities.minByOrNull(::distance)?.takeIf { distance(it) <= it.radius_km }
}
class DiscoveryViewModel(private val api: DiscoveryApi, private val settings: DiscoverySettings) : ViewModel() {
    var state by mutableStateOf(DiscoveryState()); private set
    private var owner: String? = null
    private var opened = false
    private var loadJob: Job? = null; private var detailJob: Job? = null; private var metadataJob: Job? = null; private var locationJob: Job? = null
    fun clear() {
        loadJob?.cancel(); detailJob?.cancel(); metadataJob?.cancel(); locationJob?.cancel()
        owner = null; opened = false; state = DiscoveryState()
    }
    fun open(user: String?, preferences: AccountPreferences?) {
        val p = preferences ?: settings.guest()
        if (opened && user == owner && p == state.preferences) return
        val sameOwner = opened && user == owner
        // A version conflict refreshes server preferences without discarding the choices being reviewed.
        if (sameOwner && state.step != SetupStep.Done) { state = state.copy(preferences = p); return }
        opened = true; owner = user
        loadJob?.cancel(); detailJob?.cancel(); metadataJob?.cancel(); locationJob?.cancel()
        state = DiscoveryState(preferences = p, interests = p.interests.toSet(), locality = p.locality_slug ?: "guwahati",
            step = if (p.setup_complete) SetupStep.Done else SetupStep.Interests,
            tab = if (sameOwner) state.tab else MainTab.Home)
        metadataJob = viewModelScope.launch {
            try { val list = api.localities(); currentCoroutineContext().ensureActive(); state = state.copy(localities = list) }
            catch (e: CancellationException) { throw e } catch (_: Exception) { }
        }
        if (p.setup_complete) refresh()
    }
    fun toggleInterest(id: String) { if (id in InterestIds) state = state.copy(interests = if (id in state.interests) state.interests - id else state.interests + id) }
    fun chooseLocation() { state = state.copy(step = SetupStep.Location,
        interests = if (state.preferences.setup_complete) state.preferences.interests.toSet() else state.interests) }
    fun backToInterests() { state = state.copy(step = SetupStep.Interests) }
    fun editInterests() { state = state.copy(step = SetupStep.Interests, interests = state.preferences.interests.toSet()) }
    fun cancelInterests() { state = state.copy(step = SetupStep.Done, interests = state.preferences.interests.toSet(),
        locality = state.preferences.locality_slug ?: "guwahati", places = emptyList(), nextCursor = null); refresh() }
    fun guestComplete() {
        val p = AccountPreferences(state.interests.sorted(), state.locality, true)
        settings.saveGuest(p); setupSaved(p)
    }
    fun setupSaved(preferences: AccountPreferences) {
        state = state.copy(preferences = preferences, step = SetupStep.Done, interests = preferences.interests.toSet(),
            locality = preferences.locality_slug ?: "guwahati", places = emptyList(), nextCursor = null, collection = null)
        refresh()
    }
    fun locationDenied() { state = state.copy(locationStatus = LocationStatus.Denied) }
    fun locationAccess(granted: Boolean, enabled: Boolean) {
        state = state.copy(locationGranted = granted, locationEnabled = enabled,
            locationStatus = if (!granted || !enabled) null else state.locationStatus)
        if (!granted || !enabled) cancelLocation()
    }
    fun cancelLocation() { locationJob?.cancel(); locationJob = null; state = state.copy(locationBusy = false) }
    fun locate(gateway: LocationGateway) {
        if (state.locationBusy) return
        state = state.copy(locationBusy = true, locationStatus = null)
        locationJob = viewModelScope.launch {
            try {
                val point = gateway.current(); currentCoroutineContext().ensureActive()
                if (point != null) {
                    metadataJob?.join()
                    if (state.localities.isEmpty()) {
                        try { val list = api.localities(); currentCoroutineContext().ensureActive(); state = state.copy(localities = list) }
                        catch (e: CancellationException) { throw e } catch (_: Exception) { }
                    }
                }
                val match = point?.let { nearestLocality(it.latitude, it.longitude, state.localities) }
                state = state.copy(locality = match?.slug ?: state.locality, locationStatus = when {
                    point == null -> LocationStatus.Unavailable
                    state.localities.isEmpty() -> LocationStatus.CatalogueUnavailable
                    match == null -> LocationStatus.OutsideRegion; else -> LocationStatus.Matched
                })
            } catch (e: CancellationException) { throw e } catch (_: Exception) { currentCoroutineContext().ensureActive(); state = state.copy(locationStatus = LocationStatus.Unavailable) }
            finally { if (currentCoroutineContext().isActive) state = state.copy(locationBusy = false) }
        }
    }
    fun select(tab: MainTab) { state = state.copy(tab = tab, detailId = null, detail = null); if (tab == MainTab.Home && state.places.isEmpty() && !state.loading) refresh() }
    fun filterInterest(id: String?) {
        if (id != null && id !in InterestIds) return
        state = state.copy(feedInterest = id, places = emptyList(), nextCursor = null); refresh()
    }
    fun refresh() { load(reset = true) }
    fun loadMore() { if (state.nextCursor != null) load(reset = false) }
    fun openCollection(collection: EditorialCollection) { state = state.copy(collection = collection, places = emptyList(), nextCursor = null); refresh() }
    fun closeCollection() { state = state.copy(collection = null, places = emptyList(), nextCursor = null); refresh() }
    private fun load(reset: Boolean) {
        if (!reset && state.loading) return
        loadJob?.cancel()
        val before = state; val cursor = if (reset) null else before.nextCursor
        state = state.copy(loading = true, failure = null)
        loadJob = viewModelScope.launch {
            try {
                val (page, collections) = coroutineScope {
                    val page = async { api.places(before.locality, if (before.collection == null) setOfNotNull(before.feedInterest) else emptySet(), cursor, before.collection?.id) }
                    val collections = async { if (reset) api.collections(before.locality) else before.collections }
                    page.await() to collections.await()
                }
                currentCoroutineContext().ensureActive()
                state = state.copy(places = (if (reset) page.items else before.places + page.items).distinctBy { it.id },
                    nextCursor = page.next_cursor, collections = collections, loading = false)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { currentCoroutineContext().ensureActive(); state = state.copy(loading = false, failure = (e as? DiscoveryException)?.failure ?: DiscoveryFailure.Network) }
        }
    }
    fun showPlace(id: String) {
        detailJob?.cancel(); state = state.copy(detailId = id, detail = state.places.find { it.id == id }, detailLoading = true, detailFailure = null)
        detailJob = viewModelScope.launch {
            try { val place = api.place(id); currentCoroutineContext().ensureActive(); state = state.copy(detail = place, detailLoading = false) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { currentCoroutineContext().ensureActive(); state = state.copy(detail = null, detailLoading = false, detailFailure = (e as? DiscoveryException)?.failure ?: DiscoveryFailure.Network) }
        }
    }
    fun closePlace() { detailJob?.cancel(); state = state.copy(detailId = null, detail = null, detailLoading = false) }
    companion object {
        fun factory(context: Context): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T =
                DiscoveryViewModel(RemoteDiscoveryApi.create(BuildConfig.API_BASE_URL), LocalDiscoverySettings(context)) as T
        }
    }
}
