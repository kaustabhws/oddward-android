package com.oddward.app.saves

import com.oddward.app.discovery.Place
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SaveViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val place = Place("11111111-1111-4111-8111-111111111111", "River courtyard", "An unusual story", "histories", "guwahati", "Guwahati")
    private class Guests : GuestSaves {
        var rows = emptyList<SavedEntry>(); var broken = false
        override suspend fun read() = rows
        override suspend fun write(entries: List<SavedEntry>) { if (broken) throw SaveException(SaveFailure.Storage); rows = entries.filter { it.visited || it.want_to_go } }
    }
    private open inner class Api : SaveApi {
        var rows = emptyMap<String, PlaceState>(); val calls = mutableListOf<Pair<String, String>>()
        val replay = mutableMapOf<String, PlaceState>(); var fail: SaveFailure? = null; var lost = false
        override suspend fun get(owner: String, id: String) = rows[id] ?: PlaceState(id)
        override suspend fun update(owner: String, id: String, version: Int, key: String, patch: SavePatch): PlaceState {
            calls += owner to key
            replay[key]?.let { return it }
            fail?.let { throw SaveException(it, 2) }
            val before = rows[id] ?: PlaceState(id)
            if (before.version != version) throw SaveException(SaveFailure.Conflict)
            val v = patch.visited ?: before.visited
            val result = before.copy(want_to_go = patch.want_to_go ?: before.want_to_go, visited = v,
                visited_on = if (!v) null else if (patch.visited != null) patch.visited_on else before.visited_on, version = version + 1)
            rows = rows + (id to result); replay[key] = result
            if (lost) { lost = false; throw SaveException(SaveFailure.Network) }
            return result
        }
        override suspend fun list(owner: String, kind: SavedKind, cursor: String?) = SavedPage(rows.values.map { it.entry(place) }.filter { it.matches(kind) }, null,
            SaveCounts(rows.values.count { it.want_to_go }, rows.values.count { it.visited }))
    }
    @Before fun before() { Dispatchers.setMain(dispatcher) }
    @After fun after() { Dispatchers.resetMain() }
    @Test fun guestSavesPersistButNeverUploadUntilExplicitImport() = runTest(dispatcher) {
        val api = Api(); val guests = Guests(); val model = SaveViewModel(api, guests)
        model.bind(null, true); runCurrent(); model.toggle(place, SavedKind.WantToGo); runCurrent()
        assertTrue(guests.rows.single().want_to_go); assertTrue(api.calls.isEmpty())
        model.bind("owner", true); runCurrent(); assertTrue(model.state.entries.isEmpty()); assertEquals(1, model.state.guestCount)
        assertTrue(api.calls.isEmpty()); model.importGuests(); runCurrent()
        assertTrue(api.rows[place.id]!!.want_to_go); assertTrue(guests.rows.isEmpty()); assertEquals(0, model.state.guestCount)
    }
    @Test fun wantAndVisitAreIndependentAndDateOnlyRemainsUnshifted() = runTest(dispatcher) {
        val api = Api(); val model = SaveViewModel(api, Guests()); model.bind("owner", true); runCurrent()
        model.toggle(place, SavedKind.WantToGo); runCurrent(); model.toggle(place, SavedKind.Visited); runCurrent()
        model.date(place.id, "2026-10-10"); runCurrent()
        assertEquals("2026-10-10", api.rows[place.id]?.visited_on); assertTrue(api.rows[place.id]!!.want_to_go)
        model.toggle(place, SavedKind.Visited); runCurrent(); assertNull(api.rows[place.id]?.visited_on); assertTrue(api.rows[place.id]!!.want_to_go)
        assertEquals(SaveCounts(1, 0), model.state.counts)
    }
    @Test fun lostResponseRollsBackAndRetriesSameOperationWithoutDoubleCounting() = runTest(dispatcher) {
        val api = Api().apply { lost = true }; val model = SaveViewModel(api, Guests()); model.bind("owner", true); runCurrent()
        model.toggle(place, SavedKind.WantToGo); runCurrent()
        assertFalse(model.state.entries[place.id]!!.want_to_go); assertEquals(SaveFailure.Network, model.state.failure)
        assertTrue(model.state.completions.isEmpty()); model.retry(); runCurrent()
        assertTrue(model.state.entries[place.id]!!.want_to_go); assertEquals(1, model.state.entries[place.id]?.version)
        assertEquals(api.calls[0], api.calls[1]); assertEquals(SaveCounts(1, 0), model.state.counts)
    }
    @Test fun lateAccountResponseCannotRestorePrivateDataAfterSwitchOrLogout() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val api = object : Api() { override suspend fun update(owner: String, id: String, version: Int, key: String, patch: SavePatch): PlaceState {
            withContext(NonCancellable) { gate.await() }; return super.update(owner, id, version, key, patch)
        } }
        val model = SaveViewModel(api, Guests()); model.bind("a", true); runCurrent(); model.toggle(place, SavedKind.WantToGo); runCurrent()
        assertTrue(model.state.pending.isNotEmpty()); model.bind("b", true); gate.complete(Unit); runCurrent()
        assertEquals("b", model.state.owner); assertTrue(model.state.entries.isEmpty()); assertTrue(model.state.completions.isEmpty())
        model.clear(); assertNull(model.state.owner); assertTrue(model.state.entries.isEmpty())
    }
    @Test fun cachedSessionCannotReadOrWriteAndServerRevocationClearsHistory() = runTest(dispatcher) {
        val api = Api(); val model = SaveViewModel(api, Guests()); model.bind("owner", false); runCurrent()
        model.toggle(place, SavedKind.WantToGo); model.refresh(); runCurrent(); assertTrue(api.calls.isEmpty()); assertTrue(model.state.entries.isEmpty())
        model.bind("owner", true); runCurrent(); model.toggle(place, SavedKind.WantToGo); runCurrent()
        api.fail = SaveFailure.Session; model.toggle(place, SavedKind.Visited); runCurrent()
        assertFalse(model.state.confirmed); assertTrue(model.state.entries.isEmpty()); assertEquals(SaveFailure.Session, model.state.failure)
    }
    @Test fun conflictsReloadLatestInsteadOfOverwritingOtherDeviceChoice() = runTest(dispatcher) {
        val api = Api(); val model = SaveViewModel(api, Guests()); model.bind("owner", true); runCurrent(); model.load(place); runCurrent()
        api.rows = mapOf(place.id to PlaceState(place.id, visited = true, version = 2))
        model.toggle(place, SavedKind.WantToGo); runCurrent()
        assertEquals(SaveFailure.Conflict, model.state.failure); assertTrue(model.state.entries[place.id]!!.visited); assertFalse(model.state.entries[place.id]!!.want_to_go)
        assertTrue(model.state.completions.isEmpty())
    }
    @Test fun storageFailureRestoresGuestChoiceAndExistingData() = runTest(dispatcher) {
        val guests = Guests().apply { broken = true }; val model = SaveViewModel(Api(), guests)
        model.bind(null, true); runCurrent(); model.toggle(place, SavedKind.WantToGo); runCurrent()
        assertEquals(SaveFailure.Storage, model.state.failure); assertFalse(model.state.entries[place.id]!!.want_to_go); assertTrue(guests.rows.isEmpty())
    }
    @Test fun rateLimitCountdownPreventsRetryStormAndDuplicateTaps() = runTest(dispatcher) {
        val api = Api().apply { fail = SaveFailure.Limited }; val model = SaveViewModel(api, Guests()); model.bind("owner", true); runCurrent()
        model.toggle(place, SavedKind.WantToGo); model.toggle(place, SavedKind.WantToGo); runCurrent(); assertEquals(1, api.calls.size)
        model.retry(); runCurrent(); assertEquals(1, api.calls.size); assertEquals(2, model.state.retrySeconds)
        advanceTimeBy(2000); runCurrent(); api.fail = null; model.retry(); runCurrent(); assertEquals(2, api.calls.size)
    }
    @Test fun importKeepsRemoteChoicesAndRetainsUnconfirmedGuestRowsOnFailure() = runTest(dispatcher) {
        val api = Api().apply { rows = mapOf(place.id to PlaceState(place.id, visited = true, visited_on = "2026-10-10", version = 1)); fail = SaveFailure.Network }
        val guests = Guests().apply { rows = listOf(SavedEntry(place.id, want_to_go = true, place = place)) }
        val model = SaveViewModel(api, guests); model.bind("owner", true); runCurrent(); model.importGuests(); runCurrent()
        assertEquals(1, guests.rows.size); api.fail = null; model.importGuests(); runCurrent()
        assertTrue(api.rows[place.id]!!.visited); assertTrue(api.rows[place.id]!!.want_to_go); assertEquals("2026-10-10", api.rows[place.id]?.visited_on)
        assertTrue(guests.rows.isEmpty())
    }
    @Test fun rapidBucketChangesDoNotLeaveDrawerLoadingOrMixResultPages() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val api = object : Api() { override suspend fun list(owner: String, kind: SavedKind, cursor: String?): SavedPage {
            if (kind == SavedKind.WantToGo) withContext(NonCancellable) { gate.await() }
            return super.list(owner, kind, cursor)
        } }
        val model = SaveViewModel(api, Guests()); model.bind("owner", true); runCurrent(); model.open(SavedKind.WantToGo); runCurrent()
        model.open(SavedKind.Visited); runCurrent(); gate.complete(Unit); runCurrent()
        assertEquals(SavedKind.Visited, model.state.kind); assertFalse(model.state.loading); assertTrue(model.state.loaded)
    }
    @Test fun aRevocationWhileResolvingAConflictStillClearsThePrivateState() = runTest(dispatcher) {
        var revoked = false
        val api = object : Api() {
            override suspend fun get(owner: String, id: String): PlaceState { if (revoked) throw SaveException(SaveFailure.Session); return super.get(owner, id) }
            override suspend fun update(owner: String, id: String, version: Int, key: String, patch: SavePatch): PlaceState { revoked = true; throw SaveException(SaveFailure.Conflict) }
        }
        val model = SaveViewModel(api, Guests()); model.bind("owner", true); runCurrent(); model.load(place); runCurrent()
        model.toggle(place, SavedKind.WantToGo); runCurrent(); assertEquals(SaveFailure.Session, model.state.failure); assertTrue(model.state.entries.isEmpty())
    }
    @Test fun retryingOneFailureDoesNotHideAnotherFailedPlace() = runTest(dispatcher) {
        val api = Api().apply { fail = SaveFailure.Network }; val model = SaveViewModel(api, Guests()); model.bind("owner", true); runCurrent()
        model.toggle(place, SavedKind.WantToGo); runCurrent(); model.toggle(place.copy(id = "second"), SavedKind.WantToGo); runCurrent()
        api.fail = null; model.retry(); runCurrent(); assertEquals(SaveFailure.Network, model.state.failure)
        model.retry(); runCurrent(); assertNull(model.state.failure); assertEquals(2, api.rows.values.count { it.want_to_go })
    }
    @Test fun visibleCardsAreBatchedAndOldOwnerBatchCannotRestoreData() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>(); var calls = 0
        val api = object : Api() { override suspend fun batch(owner: String, ids: List<String>): List<PlaceState> {
            calls++; withContext(NonCancellable) { gate.await() }; return ids.map { PlaceState(it, want_to_go = true, version = 1) }
        } }
        val model = SaveViewModel(api, Guests()); model.bind("a", true); runCurrent()
        model.visible(place); model.visible(place); model.visible(place.copy(id = "second")); advanceTimeBy(120); runCurrent()
        assertEquals(1, calls); model.bind("b", true); gate.complete(Unit); runCurrent(); assertTrue(model.state.entries.isEmpty())
    }
    @Test fun futureOrInvalidDateDoesNotTouchTheServer() = runTest(dispatcher) {
        val api = Api(); val model = SaveViewModel(api, Guests()); model.bind("owner", true); runCurrent()
        model.date(place.id, "invalid"); model.date(place.id, java.time.LocalDate.now().plusDays(1).toString()); runCurrent()
        assertEquals(SaveFailure.InvalidDate, model.state.failure); assertTrue(api.calls.isEmpty())
    }
}
