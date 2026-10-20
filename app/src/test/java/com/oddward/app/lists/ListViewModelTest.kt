package com.oddward.app.lists

import com.oddward.app.discovery.Place
import com.oddward.app.saves.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val place = Place("one", "River courtyard", "Story", "histories", "guwahati", "Guwahati")
    private val initial = ListDetail("list", "Saturday, slowly", 1, "2026-10-20T00:00:00Z", "2026-10-20T00:00:00Z", 2,
        items = listOf(ListItem("one", 0, "Original note", 1, place), ListItem("two", 1, "", 1, null)))
    private open inner class Api : ListApi {
        var row = initial; val calls = mutableListOf<ListCommand>(); val replays = mutableMapOf<String, ListAck>()
        var failure: SaveFailure? = null; var lost = false
        override suspend fun index(owner: String, cursor: String?) = ListPage(listOf(PrivateList(row.id, row.title, row.version, row.created_at, row.updated_at, row.item_count)), null)
        override suspend fun detail(owner: String, id: String) = row
        override suspend fun mutate(owner: String, command: ListCommand): ListAck {
            calls += command; replays[command.key]?.let { return it }; failure?.let { throw SaveException(it, 2) }
            if (command.action != ListAction.Create && row.version != command.version) throw SaveException(SaveFailure.Conflict)
            row = when (command.action) {
                ListAction.Note -> row.copy(items = row.items.map { if (it.place_id == command.placeId) it.copy(private_note = command.data.private_note!!) else it })
                ListAction.Rename -> row.copy(title = command.data.title!!)
                ListAction.Order -> row.copy(items = command.data.place_ids!!.mapIndexed { n, id -> row.items.first { it.place_id == id }.copy(position = n) })
                else -> row
            }.copy(version = row.version + 1)
            val result = ListAck(row.id, row.version, command.action == ListAction.Delete); replays[command.key] = result
            if (lost) { lost = false; throw SaveException(SaveFailure.Network) }
            return result
        }
    }
    @Before fun before() { Dispatchers.setMain(dispatcher) }
    @After fun after() { Dispatchers.resetMain() }
    @Test fun guestAndUnconfirmedSessionCannotReadOrMutatePrivateLists() = runTest(dispatcher) {
        val api = Api(); val model = ListViewModel(api)
        model.bind(null, true); model.newList(); model.index(); runCurrent(); assertNull(model.state.draft); assertTrue(model.state.lists.isEmpty())
        model.bind("a", false); model.newList(); runCurrent(); assertFalse(model.editable); assertTrue(api.calls.isEmpty())
    }
    @Test fun lostResponseKeepsDraftAndRetriesExactlyTheSameOperation() = runTest(dispatcher) {
        val api = Api().apply { lost = true }; val model = ListViewModel(api); model.bind("a", true); model.open("list"); runCurrent()
        model.note(model.state.detail!!.items[0]); model.text("My private memory"); model.save(); runCurrent()
        assertTrue(model.state.uncertain); assertTrue(model.state.retryPending); assertEquals("My private memory", model.state.draft?.text)
        model.text("This must not replace the retry payload"); assertEquals("My private memory", model.state.draft?.text)
        model.retry(); runCurrent(); assertEquals(api.calls[0], api.calls[1]); assertNull(model.state.draft)
        assertEquals("My private memory", model.state.detail?.items?.get(0)?.private_note)
    }
    @Test fun conflictingNoteKeepsTextAndRequiresExplicitReviewAndReapply() = runTest(dispatcher) {
        val api = Api(); val model = ListViewModel(api); model.bind("a", true); model.open("list"); runCurrent()
        model.note(model.state.detail!!.items[0]); model.text("My draft")
        api.row = api.row.copy(version = 2, items = api.row.items.map { it.copy(private_note = "Other device note") })
        model.save(); runCurrent(); assertTrue(model.state.conflict); assertEquals("My draft", model.state.draft?.text)
        assertEquals("Other device note", model.state.detail?.items?.get(0)?.private_note); assertFalse(model.editable)
        model.save(); runCurrent(); assertEquals(1, api.calls.size)
        model.reapply(); model.save(); runCurrent(); assertEquals(2, api.calls[1].version); assertEquals("My draft", api.row.items[0].private_note)
    }
    @Test fun orderConflictKeepsDraftAndAppendsNewMembersOnlyAfterExplicitReapply() = runTest(dispatcher) {
        val api = Api(); val model = ListViewModel(api); model.bind("a", true); model.open("list"); runCurrent()
        model.reorder(); model.move("two", -1); assertEquals(listOf("two", "one"), model.state.draft?.order)
        api.row = api.row.copy(version = 2, item_count = 3, items = api.row.items + ListItem("three", 2, "", 1, null))
        model.save(); runCurrent(); assertEquals(listOf("two", "one"), model.state.draft?.order)
        model.reapply(); assertEquals(listOf("two", "one", "three"), model.state.draft?.order)
        model.save(); runCurrent(); assertEquals(listOf("two", "one", "three"), api.row.items.map { it.place_id })
    }
    @Test fun lateAccountWriteCannotRestoreAnotherUsersDraftOrHistory() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val api = object : Api() { override suspend fun mutate(owner: String, command: ListCommand): ListAck { withContext(NonCancellable) { gate.await() }; return super.mutate(owner, command) } }
        val model = ListViewModel(api); model.bind("a", true); model.open("list"); runCurrent(); model.rename(); model.text("My title"); model.save(); runCurrent()
        model.bind("b", true); gate.complete(Unit); runCurrent(); assertNull(model.state.detail); assertNull(model.state.draft); assertTrue(model.state.lists.isEmpty()); assertFalse(model.state.notice)
    }
    @Test fun revokedSessionClearsNotesAndDraftsImmediately() = runTest(dispatcher) {
        val api = Api().apply { failure = SaveFailure.Session }; val model = ListViewModel(api); model.bind("a", true); model.open("list"); runCurrent()
        model.note(model.state.detail!!.items[0]); model.text("Private draft"); model.save(); runCurrent()
        assertFalse(model.state.confirmed); assertNull(model.state.detail); assertNull(model.state.draft); assertEquals(SaveFailure.Session, model.state.failure)
    }
    @Test fun cancellingUnconfirmedEditUnlocksAndRefreshesWithoutDestroyingServerData() = runTest(dispatcher) {
        val api = Api().apply { lost = true }; val model = ListViewModel(api); model.bind("a", true); model.open("list"); runCurrent(); model.rename(); model.text("Saved remotely"); model.save(); runCurrent()
        model.discard(); runCurrent(); assertFalse(model.state.retryPending); assertNull(model.state.draft); assertEquals("Saved remotely", model.state.detail?.title)
    }
    @Test fun rateLimitBlocksRetryStormAndEditsUntilTheSameOperationIsRetried() = runTest(dispatcher) {
        val api = Api().apply { failure = SaveFailure.Limited }; val model = ListViewModel(api); model.bind("a", true); model.newList(); model.text("Trips"); model.save(); runCurrent()
        model.retry(); runCurrent(); assertEquals(1, api.calls.size); assertEquals(2, model.state.retrySeconds)
        advanceTimeBy(2000); runCurrent(); api.failure = null; model.retry(); runCurrent(); assertEquals(api.calls[0].key, api.calls[1].key)
    }
    @Test fun lateListReadCannotReplaceNewlySelectedList() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val api = object : Api() { override suspend fun detail(owner: String, id: String): ListDetail { if (id == "slow") withContext(NonCancellable) { gate.await() }; return row.copy(id = id) } }
        val model = ListViewModel(api); model.bind("a", true); model.open("slow"); runCurrent(); model.open("fast"); runCurrent(); gate.complete(Unit); runCurrent()
        assertEquals("fast", model.state.detail?.id); assertFalse(model.state.detailLoading)
    }
    @Test fun UnicodeLimitsAndPlainTextArePreserved() {
        assertTrue(validListTitle("🌍".repeat(40))); assertFalse(validListTitle("🌍".repeat(41))); assertEquals("Café", listTitle(" Cafe\u0301 "))
        assertTrue(validPrivateNote("🌍".repeat(2000))); assertFalse(validPrivateNote("x".repeat(2001))); assertFalse(validPrivateNote("bad\u0000note")); assertTrue(validPrivateNote("<plain text>\nA second line"))
    }
    @Test fun oversizedInputDoesNotReplaceTheExistingDraft() = runTest(dispatcher) {
        val model = ListViewModel(Api()); model.bind("a", true); model.newList(); model.text("Keep me")
        model.text("x".repeat(100000)); assertEquals("Keep me", model.state.draft?.text); assertTrue(model.state.inputTooLong)
        model.text("A little walk"); assertFalse(model.state.inputTooLong)
    }
    @Test fun leavingPlaceSearchKeepsAnUnconfirmedAddRecoverable() = runTest(dispatcher) {
        val api = Api().apply { lost = true }; val model = ListViewModel(api); model.bind("a", true); model.open("list"); runCurrent()
        model.addPlaces(); model.add(place); runCurrent(); model.closeSearch()
        assertFalse(model.state.adding); assertTrue(model.state.retryPending); assertEquals(SaveFailure.Network, model.state.failure)
        model.retry(); runCurrent(); assertEquals(api.calls[0], api.calls[1]); assertFalse(model.state.retryPending)
    }
}
