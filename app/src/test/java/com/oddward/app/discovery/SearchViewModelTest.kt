package com.oddward.app.discovery

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.*
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val histories = mutableMapOf<String, List<String>>()
    private val history = object : SearchHistory {
        override fun read(owner: String) = histories[owner].orEmpty()
        override fun write(owner: String, queries: List<String>) { histories[owner] = queries }
        override fun clear(owner: String) { histories.remove(owner) }
    }
    private fun place(id: String) = Place(id, "River courtyard", "A story", "histories", "guwahati", "Guwahati")
    private open inner class Api : SearchApi {
        val requests = mutableListOf<Pair<String, SearchFilters>>()
        var failPlaces: DiscoveryFailure? = null
        override suspend fun searchPlaces(query: String, filters: SearchFilters, cursor: String?): PlacePage {
            requests.add(query to filters); failPlaces?.let { throw DiscoveryException(it, 2) }
            return if (cursor == null) PlacePage(listOf(place("first")), "next") else PlacePage(listOf(place("first"), place("second")), null)
        }
        override suspend fun searchCollections(query: String, filters: SearchFilters, cursor: String?) = SearchCollectionPage(emptyList())
    }
    @Before fun before() { Dispatchers.setMain(dispatcher) }
    @After fun after() { Dispatchers.resetMain() }
    @Test fun typingDebouncesWithoutUploadingOrRecordingEveryKeystrokeAndDefaultsToWorldwide() = runTest(dispatcher) {
        val api = Api(); val model = SearchViewModel(api, history, SavedStateHandle()); model.bind(null); model.open()
        assertTrue(api.requests.isEmpty()); model.query("c"); advanceTimeBy(200); model.query("court"); advanceTimeBy(399); runCurrent()
        assertTrue(api.requests.isEmpty()); advanceTimeBy(1); runCurrent()
        assertEquals(listOf("court"), api.requests.map { it.first }); assertEquals("all", api.requests.single().second.locality)
        assertTrue(histories.isEmpty()); model.rememberQuery(); assertEquals(listOf("court"), histories["guest"])
        model.query(""); runCurrent(); assertTrue(model.state.places.isEmpty()); assertFalse(model.state.searched)
    }
    @Test fun lateResultsFromCancelledQueriesAndAccountsNeverReplaceTheCurrentSearch() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val api = object : Api() {
            override suspend fun searchPlaces(query: String, filters: SearchFilters, cursor: String?): PlacePage {
                if (query == "old") { withContext(NonCancellable) { gate.await() }; return PlacePage(listOf(place("stale")), null) }
                return PlacePage(listOf(place(query)), null)
            }
        }
        val model = SearchViewModel(api, history, SavedStateHandle()); model.bind("owner-a"); model.open(); model.query("old"); advanceTimeBy(400); runCurrent()
        model.query("new"); advanceTimeBy(400); runCurrent(); gate.complete(Unit); runCurrent()
        assertEquals("new", model.state.places.single().id)
        model.rememberQuery(); model.bind("owner-b"); assertFalse(model.state.active); assertTrue(model.state.query.isEmpty()); assertNull(histories["owner-a"])
    }
    @Test fun draftFiltersAreAppliedOnceAndCancelNeverChangesResults() = runTest(dispatcher) {
        val api = Api(); val model = SearchViewModel(api, history, SavedStateHandle()); model.bind(null); model.open(); model.submit(); runCurrent()
        model.editFilters(); model.draft(SearchFilters(fee = "paid", includeUnknown = false)); model.dismissFilters()
        assertEquals(SearchFilters(), model.state.filters); assertEquals(1, api.requests.size)
        model.editFilters(); model.draft(SearchFilters(interests = setOf("nature"), access = setOf("step_free")))
        model.applyFilters(); runCurrent(); assertEquals(2, api.requests.size); assertNull(model.state.draft)
        assertEquals(setOf("nature"), api.requests.last().second.interests)
        model.editFilters(); model.resetDraft(); assertNotEquals(SearchFilters(), model.state.filters); model.dismissFilters()
    }
    @Test fun paginationFailuresRetainResultsAndRetryDeduplicatesOrRefreshesExpiredCursors() = runTest(dispatcher) {
        val api = Api(); val model = SearchViewModel(api, history, SavedStateHandle()); model.bind(null); model.open(); model.submit(); runCurrent()
        api.failPlaces = DiscoveryFailure.Network; model.more(SearchKind.Places); runCurrent()
        assertEquals(listOf("first"), model.state.places.map { it.id }); assertEquals(DiscoveryFailure.Network, model.state.placesFailure)
        api.failPlaces = null; model.retry(SearchKind.Places); runCurrent()
        assertEquals(listOf("first", "second"), model.state.places.map { it.id }); assertNull(model.state.placeCursor)
        model.submit(); runCurrent(); api.failPlaces = DiscoveryFailure.InvalidQuery; model.more(SearchKind.Places); runCurrent()
        api.failPlaces = null; model.retry(SearchKind.Places); runCurrent(); assertEquals(listOf("first"), model.state.places.map { it.id })
    }
    @Test fun rateLimitsHaveABoundedCooldownAndACollectionFailureDoesNotDiscardPlaces() = runTest(dispatcher) {
        val api = object : Api() {
            override suspend fun searchCollections(query: String, filters: SearchFilters, cursor: String?): SearchCollectionPage = throw DiscoveryException(DiscoveryFailure.RateLimited, 2)
        }
        val model = SearchViewModel(api, history, SavedStateHandle()); model.bind(null); model.open(); model.submit(); runCurrent()
        assertEquals(1, model.state.places.size); assertEquals(2, model.state.retrySeconds)
        model.retry(SearchKind.Places); runCurrent(); assertEquals(1, api.requests.size)
        advanceTimeBy(2000); runCurrent(); assertEquals(0, model.state.retrySeconds)
    }
    @Test fun processRestorationKeepsOnlyQueryAndFiltersAndNeverCrossesOwners() = runTest(dispatcher) {
        val saved = SavedStateHandle(); val api = Api(); val first = SearchViewModel(api, history, saved)
        first.bind("owner"); first.open(); first.query("নদী"); first.editFilters(); first.draft(SearchFilters(duration = "short")); first.applyFilters(); runCurrent()
        val restored = SearchViewModel(Api(), history, saved); restored.bind("owner"); runCurrent()
        assertEquals("নদী", restored.state.query); assertEquals("short", restored.state.filters.duration); assertTrue(restored.state.active)
        restored.clear(); assertTrue(saved.keys().isEmpty()); assertFalse(restored.state.active)
    }
    @Test fun reopeningAPartlyLoadedSearchResumesCancelledWorkWithoutInventingAnEmptyResult() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>(); var calls = 0
        val api = object : Api() {
            override suspend fun searchCollections(query: String, filters: SearchFilters, cursor: String?): SearchCollectionPage {
                calls++; if (calls == 1) gate.await()
                return SearchCollectionPage(listOf(EditorialCollection("one", "River guide", "A guide", "guwahati", 1)))
            }
        }
        val model = SearchViewModel(api, history, SavedStateHandle()); model.bind(null); model.open(); model.submit(); runCurrent()
        assertEquals(1, model.state.places.size); assertTrue(model.state.collectionsLoading)
        model.close(); runCurrent(); model.open(); runCurrent()
        assertEquals(1, api.requests.size); assertEquals(2, calls); assertEquals(1, model.state.collections.size)
    }
    @Test fun validatesUnicodeFiltersAndBoundsWithoutAcceptingHiddenControlText() {
        assertTrue(validSearch("Cafe\u0301 नदी")); assertTrue(validSearch("🌍".repeat(120))); assertFalse(validSearch("🌍".repeat(121)))
        assertFalse(validSearch("ab\u202Ec")); assertFalse(validSearch("<script>")); assertFalse(SearchFilters(access = setOf("safe")).valid())
        assertEquals("Café", normalizedSearch(" Cafe\u0301 "))
        val title = highlightSearch("Courtyard court", "court"); assertEquals("Courtyard court", title.text); assertEquals(2, title.spanStyles.size)
    }
}
