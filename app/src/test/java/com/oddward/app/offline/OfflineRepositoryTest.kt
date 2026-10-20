package com.oddward.app.offline

import android.content.Context
import androidx.room.Room
import com.oddward.app.discovery.Place
import com.oddward.app.lists.*
import com.oddward.app.saves.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OfflineRepositoryTest {
    private lateinit var context: Context
    private lateinit var db: OfflineDatabase
    private lateinit var repository: OfflineRepository
    private val name = "offline-${UUID.randomUUID()}.db"
    private var uid: String? = "owner-a"
    private var clock = 1792454400000L
    private val place = Place("11111111-1111-4111-8111-111111111111", "River courtyard", "Quiet", "histories", "guwahati", "Guwahati", story = "An offline story", updated_at = "2026-10-20T00:00:00Z")
    private val list = ListDetail("22222222-2222-4222-8222-222222222222", "Saturday, slowly", 1, "2026-10-20T00:00:00Z", "2026-10-20T00:00:00Z", 1, items = listOf(ListItem(place.id, 0, "First note", 1, place)))
    private var network = true
    private var lost = false
    private var published = true
    private var revoked = false
    private var pulls = 0
    private val saveRows = mutableMapOf<String, PlaceState>()
    private val listRows = mutableMapOf<String, ListDetail>()
    private val calls = mutableListOf<SaveCommand>()
    private val replays = mutableMapOf<String, PlaceState>()
    private val saveApi = object : SaveApi {
        override suspend fun get(owner: String, id: String): PlaceState { connection(); return saveRows[id] ?: PlaceState(id) }
        override suspend fun list(owner: String, kind: SavedKind, cursor: String?) = SavedPage(emptyList(), null, SaveCounts())
        override suspend fun update(owner: String, id: String, version: Int, key: String, patch: SavePatch): PlaceState {
            connection(); calls += SaveCommand(id, version, key, patch); replays[key]?.let { return it }
            val old = saveRows[id] ?: PlaceState(id)
            if (old.version != version) throw SaveException(SaveFailure.Conflict)
            val visited = patch.visited ?: old.visited
            val next = old.copy(version = old.version + 1, want_to_go = patch.want_to_go ?: old.want_to_go, visited = visited, visited_on = if (!visited) null else patch.visited_on ?: old.visited_on)
            saveRows[id] = next; replays[key] = next
            if (lost) { lost = false; throw SaveException(SaveFailure.Network) }
            return next
        }
    }
    private val listApi = object : ListApi {
        override suspend fun index(owner: String, cursor: String?) = ListPage(listRows.values.map { it.summary() }, null)
        override suspend fun detail(owner: String, id: String): ListDetail { connection(); return listRows[id] ?: throw SaveException(SaveFailure.Missing) }
        override suspend fun mutate(owner: String, command: ListCommand): ListAck {
            connection(); val id = command.id ?: command.key
            val old = listRows[id]
            if (command.action != ListAction.Create && old?.version != command.version) throw SaveException(SaveFailure.Conflict)
            val next = when (command.action) {
                ListAction.Create -> list.copy(id = id, title = command.data.title!!, item_count = 0, items = emptyList())
                ListAction.Note -> old!!.copy(version = old.version + 1, items = old.items.map { it.copy(private_note = command.data.private_note!!) })
                ListAction.Rename -> old!!.copy(version = old.version + 1, title = command.data.title!!)
                else -> old!!
            }
            listRows[id] = next
            return ListAck(id, next.version, command.action == ListAction.Delete)
        }
    }
    private val api = object : SyncApi {
        override suspend fun pull(owner: String, cursor: String?): SyncPage { connection(); pulls++; return SyncPage(emptyList(), "cursor", false, clock) }
        override suspend fun published(owner: String, ids: List<String>): PublicationResult { connection(); return PublicationResult(if (published) ids.map { Published(it, place.updated_at) } else emptyList(), clock) }
        override suspend fun download(owner: String, id: String, version: Int, cursor: String?): DownloadPage { connection(); return DownloadPage(id, version, listOf(place), null, clock) }
    }
    private fun connection() { if (revoked) throw SaveException(SaveFailure.Session); if (!network) throw SaveException(SaveFailure.Network) }
    private fun open() {
        db = Room.databaseBuilder(context, OfflineDatabase::class.java, name).allowMainThreadQueries().build()
        repository = OfflineRepository(db, saveApi, listApi, api, { uid }, "test-scope", File(context.filesDir, "media-$name"), now = { clock })
    }
    @Before fun before() { context = RuntimeEnvironment.getApplication(); open(); listRows[list.id] = list }
    @After fun after() { db.close(); context.deleteDatabase(name); File(context.filesDir, "media-$name").deleteRecursively() }
    private suspend fun seed() { repository.activate(uid, true); repository.cache(uid!!, "detail", list.id, repository.json.encodeToString(list)) }
    @Test fun saveAndOutboxAreAtomicAndSurviveReopeningTheDatabase() = runBlocking {
        seed(); network = false
        repository.save(uid!!, place.id, 0, UUID.randomUUID().toString(), SavePatch(want_to_go = true))
        assertTrue(repository.read<SavedEntry>(uid!!, "state", place.id)!!.want_to_go)
        val original = repository.state.value.edits.single().key
        db.close(); open(); repository.activate(uid, false)
        assertTrue(repository.state.value.ready); assertEquals(original, repository.state.value.edits.single().key)
        network = true; assertFalse(repository.run()); assertTrue(repository.state.value.edits.isEmpty()); assertEquals(original, calls.single().key)
    }
    @Test fun lostResponseReusesExactlyTheSameOperationAndWaitsBeforeRetry() = runBlocking {
        seed(); lost = true
        repository.save(uid!!, place.id, 0, UUID.randomUUID().toString(), SavePatch(want_to_go = true))
        assertTrue(repository.run()); assertEquals(1, calls.size)
        repository.run(); assertEquals(1, calls.size)
        clock += 60000; assertFalse(repository.run()); assertEquals(calls[0], calls[1]); assertTrue(repository.state.value.edits.isEmpty())
    }
    @Test fun conflictingNotePreservesDraftAndRequiresExplicitReapply() = runBlocking {
        seed(); repository.mutate(uid!!, ListCommand(ListAction.Note, list.id, 1, UUID.randomUUID().toString(), ListPayload(private_note = "My draft"), place.id))
        listRows[list.id] = list.copy(version = 2, items = list.items.map { it.copy(private_note = "Other device") })
        repository.run(); val edit = repository.state.value.edits.single(); assertEquals("conflict", edit.status)
        assertTrue(edit.intended.contains("My draft")); assertTrue(edit.latest!!.contains("Other device"))
        repository.resolve(uid!!, edit.key, true); repository.run(); assertTrue(repository.state.value.edits.isEmpty())
        assertEquals("My draft", listRows[list.id]!!.items.single().private_note)
    }
    @Test fun twoPendingWritesToOneResourceCannotOverwriteEachOther() = runBlocking {
        seed(); repository.save(uid!!, place.id, 0, UUID.randomUUID().toString(), SavePatch(visited = true))
        try { repository.save(uid!!, place.id, 0, UUID.randomUUID().toString(), SavePatch(visited = false)); fail() } catch (e: SaveException) { assertEquals(SaveFailure.Pending, e.failure) }
        assertTrue(repository.read<SavedEntry>(uid!!, "state", place.id)!!.visited); assertEquals(1, repository.state.value.edits.size)
    }
    @Test fun accountSwitchPurgesPrivateRecordsDraftsDownloadsAndPendingWrites() = runBlocking {
        seed(); repository.draft(uid!!, ListDraft(ListAction.Note, list.id, 1, "Secret", place.id)); repository.requestPack(uid!!, list.id, true)
        repository.save(uid!!, place.id, 0, UUID.randomUUID().toString(), SavePatch(visited = true))
        uid = "owner-b"; repository.activate(uid, true)
        assertTrue(repository.rows(uid!!, "detail").isEmpty()); assertTrue(repository.rows(uid!!, "draft").isEmpty())
        assertTrue(repository.state.value.edits.isEmpty()); assertTrue(repository.state.value.packs.isEmpty())
    }
    @Test fun rejectedSessionPurgesInsteadOfRecreatingAnAccount() = runBlocking {
        seed(); revoked = true; repository.run()
        assertFalse(repository.state.value.ready); assertNull(repository.dao.owner()); assertTrue(repository.dao.edits(repository.key("owner-a")).isEmpty())
    }
    @Test fun queuedCreatesHaveStableIdsBeforeAndAfterSync() = runBlocking {
        seed(); val key = UUID.randomUUID().toString()
        val local = repository.mutate(uid!!, ListCommand(ListAction.Create, null, 0, key, ListPayload(title = "My weekend")))
        assertEquals(key, local.list_id); repository.run(); assertTrue(repository.state.value.edits.isEmpty()); assertEquals(key, listRows[key]!!.id)
    }
    @Test fun draftsSurviveRestartAndDiscardBeforeSendingWorksOffline() = runBlocking {
        seed(); val draft = ListDraft(ListAction.Note, list.id, 1, "Keep this thought", place.id)
        DurableListDraft(repository).save(uid!!, draft); db.close(); open(); repository.activate(uid, false)
        assertEquals(draft, DurableListDraft(repository).load(uid!!))
        repository.save(uid!!, place.id, 0, UUID.randomUUID().toString(), SavePatch(want_to_go = true)); network = false
        repository.resolve(uid!!, repository.state.value.edits.single().key, false)
        assertFalse(repository.read<SavedEntry>(uid!!, "state", place.id)!!.want_to_go); assertTrue(repository.state.value.edits.isEmpty())
    }
    @Test fun explicitUnmeteredDownloadReadsOfflineAndExpiresWithoutDeletingCloudList() = runBlocking {
        seed(); repository.requestPack(uid!!, list.id, true)
        repository.downloadPacks(false); assertEquals("queued", repository.state.value.packs.single().status)
        repository.downloadPacks(true, false); assertEquals("queued", repository.state.value.packs.single().status)
        repository.downloadPacks(true); assertEquals("ready", repository.state.value.packs.single().status)
        network = false; assertEquals(place.story, repository.cachedPlace(uid!!, place.id)!!.story)
        clock += PackLifetime + 1; assertNull(repository.cachedPlace(uid!!, place.id))
        repository.removePack(uid!!, list.id); assertNotNull(listRows[list.id]); assertNotNull(repository.read<ListDetail>(uid!!, "detail", list.id))
    }
    @Test fun publicationWithdrawalStopsDownloadedStoryAccessOnReconnect() = runBlocking {
        seed(); repository.requestPack(uid!!, list.id, false); repository.downloadPacks(true); assertNotNull(repository.cachedPlace(uid!!, place.id))
        published = false; repository.run(); assertNull(repository.cachedPlace(uid!!, place.id)); assertEquals("stale", repository.state.value.packs.single().status)
        assertNull(repository.read<ListDetail>(uid!!, "detail", list.id)!!.items[0].place)
        assertEquals("First note", repository.read<ListDetail>(uid!!, "detail", list.id)!!.items[0].private_note)
    }
    @Test fun oldUnconfirmedOperationsStopForReviewInsteadOfBlindlyReplaying() = runBlocking {
        seed(); lost = true; repository.save(uid!!, place.id, 0, UUID.randomUUID().toString(), SavePatch(visited = true)); repository.run()
        clock += ReplayReviewAge + 1; repository.run(); assertEquals(1, calls.size); assertEquals("review", repository.state.value.edits.single().status)
    }
    @Test fun lateRejectionForTheOldOwnerCannotPurgeTheNewOwner() = runBlocking {
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val slow = object : SyncApi by api { override suspend fun pull(owner: String, cursor: String?): SyncPage {
            started.complete(Unit); release.await(); throw SaveException(SaveFailure.Session)
        } }
        repository = OfflineRepository(db, saveApi, listApi, slow, { uid }, "test-scope", File(context.filesDir, "media-$name"), now = { clock })
        seed(); val job = async { repository.run() }; started.await()
        uid = "owner-b"; repository.activate(uid, true); release.complete(Unit); job.await()
        assertEquals(repository.key(uid!!), repository.dao.owner()!!.owner); assertTrue(repository.state.value.ready)
    }
    @Test fun backendOrProjectChangeDoesNotReuseTheOldOwnersQueue() = runBlocking {
        seed(); repository.save(uid!!, place.id, 0, UUID.randomUUID().toString(), SavePatch(visited = true))
        repository = OfflineRepository(db, saveApi, listApi, api, { uid }, "different-project", File(context.filesDir, "media-$name"), now = { clock })
        repository.activate(uid, true); assertTrue(repository.state.value.edits.isEmpty()); assertTrue(repository.rows(uid!!, "detail").isEmpty())
    }
    @Test fun verificationLossDropsPrivateDataAndPendingDraftState() = runBlocking {
        seed(); repository.draft(uid!!, ListDraft(ListAction.Note, list.id, 1, "Private unfinished thought", place.id))
        assertTrue(repository.state.value.hasDraft)
        repository.activate(uid, false, verified = false)
        assertFalse(repository.state.value.ready); assertFalse(repository.state.value.hasDraft)
        assertTrue(repository.dao.records(repository.key(uid!!), "draft").isEmpty())
    }
    @Test fun lowerQuotaCannotSilentlyDeleteAnExistingDownload() = runBlocking {
        seed(); repository.dao.pack(DownloadPack(repository.key(uid!!), list.id, list.title, 1, bytes = 150L * 1048576))
        try { repository.quota(uid!!, 100); fail() } catch (e: SaveException) { assertEquals(SaveFailure.Full, e.failure) }
        assertEquals(150L * 1048576, repository.dao.packs(repository.key(uid!!)).single().bytes)
    }
    @Test fun replayAcknowledgementCannotReplaceANewerEditFromAnotherDevice() = runBlocking {
        seed(); lost = true
        repository.save(uid!!, place.id, 0, UUID.randomUUID().toString(), SavePatch(want_to_go = true)); repository.run()
        saveRows[place.id] = saveRows[place.id]!!.copy(version = 2, want_to_go = false)
        clock += 60000; repository.run()
        val edit = repository.state.value.edits.single()
        assertEquals("conflict", edit.status); assertTrue(repository.json.decodeFromString<SavedEntry>(edit.intended).want_to_go)
        assertFalse(repository.json.decodeFromString<SavedEntry>(edit.latest!!).want_to_go)
        repository.resolve(uid!!, edit.key, false)
        assertFalse(repository.read<SavedEntry>(uid!!, "state", place.id)!!.want_to_go)
    }
    @Test fun fullResetClearsOrphanedCacheButPreservesPendingEditsAndDrafts() = runBlocking {
        var reset = true
        val resetApi = object : SyncApi by api { override suspend fun pull(owner: String, cursor: String?): SyncPage {
            if (reset) { reset = false; throw SaveException(SaveFailure.Reset) }; return api.pull(owner, cursor)
        } }
        repository = OfflineRepository(db, saveApi, listApi, resetApi, { uid }, "test-scope", File(context.filesDir, "media-$name"), now = { clock })
        seed(); val draft = ListDraft(ListAction.Note, list.id, 1, "Keep my draft", place.id); repository.draft(uid!!, draft)
        repository.cache(uid!!, "state", "orphan", repository.json.encodeToString(SavedEntry("orphan", visited = true)))
        repository.save(uid!!, place.id, 0, UUID.randomUUID().toString(), SavePatch(want_to_go = true))
        repository.run()
        assertNull(repository.read<SavedEntry>(uid!!, "state", "orphan")); assertEquals(draft, DurableListDraft(repository).load(uid!!))
        assertTrue(repository.read<SavedEntry>(uid!!, "state", place.id)!!.want_to_go)
    }
    @Test fun completedDownloadChunksResumeWithoutBeingThrownAway() = runBlocking {
        seed(); repository.requestPack(uid!!, list.id, false)
        repository.cache(uid!!, "pack:${list.id}", place.id, repository.json.encodeToString(place))
        val pack = repository.dao.packs(repository.key(uid!!)).single()
        repository.dao.pack(pack.copy(status = "downloading", completed = 1))
        repository.downloadPacks(true)
        assertEquals("ready", repository.state.value.packs.single().status); assertEquals(1, repository.state.value.packs.single().completed)
        assertEquals(place.story, repository.cachedPlace(uid!!, place.id)!!.story)
    }
    @Test fun sessionRejectionStillSignsOutWhenLocalCleanupFails() = runBlocking {
        repository = OfflineRepository(db, saveApi, listApi, api, { uid }, "test-scope", File(context.filesDir, "media-$name"), revoke = { uid = null }, now = { clock })
        seed(); db.close(); repository.reject(uid!!)
        assertNull(uid); assertFalse(repository.state.value.ready)
    }

    @Test fun manualRefreshRunsImmediatelyTracksBusyAndNeverClaimsOfflineSuccess() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val blocking = object : SyncApi by api {
            override suspend fun pull(owner: String, cursor: String?): SyncPage {
                started.complete(Unit); release.await(); return api.pull(owner, cursor)
            }
        }
        repository = OfflineRepository(db, saveApi, listApi, blocking, { uid }, "test-scope", File(context.filesDir, "media-$name"),
            now = { clock }, connected = { network })
        seed()
        repository.save(uid!!, place.id, 0, UUID.randomUUID().toString(), SavePatch(want_to_go = true))
        val refreshing = async { repository.refresh(uid!!) }
        started.await()
        assertTrue(repository.state.value.busy)
        assertFalse(repository.state.value.syncComplete)
        release.complete(Unit)
        assertTrue(refreshing.await())
        assertFalse(repository.state.value.busy)
        assertTrue(repository.state.value.edits.isEmpty())
        assertTrue(saveRows[place.id]!!.want_to_go)
        val before = pulls
        network = false
        assertFalse(repository.refresh(uid!!))
        assertEquals(before, pulls)
        assertFalse(repository.state.value.busy)
        assertFalse(repository.state.value.syncComplete)
        assertEquals(SaveFailure.Network, repository.state.value.issue)
    }

    @Test fun manualRefreshDoesNotClaimCompleteWhileMoreServerPagesRemain() = runBlocking {
        val paged = object : SyncApi by api {
            override suspend fun pull(owner: String, cursor: String?) = SyncPage(emptyList(), "next", true, clock)
        }
        repository = OfflineRepository(db, saveApi, listApi, paged, { uid }, "test-scope", File(context.filesDir, "media-$name"), now = { clock })
        seed()
        assertFalse(repository.refresh(uid!!))
        assertFalse(repository.state.value.busy)
        assertFalse(repository.state.value.syncComplete)
    }

}
