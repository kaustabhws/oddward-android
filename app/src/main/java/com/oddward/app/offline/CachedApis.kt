package com.oddward.app.offline

import com.oddward.app.discovery.*
import com.oddward.app.lists.*
import com.oddward.app.saves.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class CachedSaves(private val r: OfflineRepository) : SaveApi {
    private suspend fun <T> confirmed(owner: String, call: suspend () -> T): T = try { call() } catch (e: SaveException) { if (e.failure == SaveFailure.Session) r.reject(owner); throw e }
    val confirmedApi = object : SaveApi by r.remoteSaves {
        override suspend fun get(owner: String, id: String) = confirmed(owner) { r.remoteSaves.get(owner, id) }
        override suspend fun update(owner: String, id: String, version: Int, key: String, patch: SavePatch) = confirmed(owner) { r.remoteSaves.update(owner, id, version, key, patch) }
    }
    suspend fun snapshot(owner: String) = withContext(Dispatchers.IO) { r.records<SavedEntry>(owner, "state") }
    suspend fun pending(owner: String) = r.rows(owner, "state").isNotEmpty() && r.state.value.edits.isNotEmpty()
    suspend fun imported(owner: String, row: SavedEntry) { r.cache(owner, "state", row.place_id, r.json.encodeToString(row)); r.requestSync() }
    suspend fun remember(owner: String, place: Place?) { if (place != null) { val row = r.read<SavedEntry>(owner, "state", place.id) ?: SavedEntry(place.id); r.cache(owner, "state", place.id, r.json.encodeToString(row.copy(place = place))) } }
    override suspend fun get(owner: String, id: String) = withContext(Dispatchers.IO) { (r.read<SavedEntry>(owner, "state", id) ?: SavedEntry(id)).state() }
    override suspend fun batch(owner: String, ids: List<String>) = ids.map { get(owner, it) }
    override suspend fun update(owner: String, id: String, version: Int, key: String, patch: SavePatch) = withContext(Dispatchers.IO) { r.save(owner, id, version, key, patch) }
    override suspend fun list(owner: String, kind: SavedKind, cursor: String?): SavedPage = withContext(Dispatchers.IO) {
        val rows = r.records<SavedEntry>(owner, "state")
        val selected = rows.filter { it.matches(kind) }.sortedWith(compareByDescending<SavedEntry> { if (kind == SavedKind.Visited) it.visited_on ?: it.updated_at.orEmpty() else it.updated_at.orEmpty() }.thenBy { it.place_id })
        val offset = cursor?.toIntOrNull()?.coerceIn(0, selected.size) ?: 0
        SavedPage(selected.drop(offset).take(24), (offset + 24).takeIf { it < selected.size }?.toString(), SaveCounts(rows.count { it.want_to_go }, rows.count { it.visited }))
    }
}
class CachedLists(private val r: OfflineRepository) : ListApi {
    override suspend fun index(owner: String, cursor: String?): ListPage = withContext(Dispatchers.IO) {
        val rows = r.records<PrivateList>(owner, "list").sortedWith(compareByDescending<PrivateList> { it.created_at }.thenBy { it.id })
        val offset = cursor?.toIntOrNull()?.coerceIn(0, rows.size) ?: 0
        ListPage(rows.drop(offset).take(24), (offset + 24).takeIf { it < rows.size }?.toString())
    }
    override suspend fun detail(owner: String, id: String) = withContext(Dispatchers.IO) { try { r.listDetail(owner, id) } catch (e: SaveException) { if (e.failure == SaveFailure.Session) r.reject(owner); throw e } }
    override suspend fun mutate(owner: String, command: ListCommand) = withContext(Dispatchers.IO) { r.mutate(owner, command) }
}
class CachedDiscovery(private val remote: DiscoveryApi, private val r: OfflineRepository, private val connected: () -> Boolean = { true }) : DiscoveryApi {
    private suspend inline fun <reified T> cached(key: String, crossinline call: suspend () -> T): T {
        try {
            if (!connected()) throw DiscoveryException(DiscoveryFailure.Network)
            val fresh = call()
            try { withContext(Dispatchers.IO) {
                r.dao.put(PrivateRecord("public", "browse", key, r.json.encodeToString(fresh), System.currentTimeMillis()))
                val all = r.dao.records("public", "browse").sortedBy { it.checkedAt }
                var bytes = all.sumOf { it.body.toByteArray().size.toLong() }
                var count = all.size
                for (old in all) { if (count <= 100 && bytes <= 50L * 1048576) break; r.dao.remove("public", "browse", old.id); bytes -= old.body.toByteArray().size; count-- }
            } } catch (e: CancellationException) { throw e } catch (e: Exception) { r.reportFailure(e) }
            return fresh
        } catch (e: CancellationException) { throw e }
        catch (e: DiscoveryException) {
            if (e.failure !in listOf(DiscoveryFailure.Network, DiscoveryFailure.Unavailable)) throw e
            val saved = r.dao.record("public", "browse", key)?.takeIf { System.currentTimeMillis() - it.checkedAt in 0..86400000 } ?: throw e
            return r.json.decodeFromString<T>(saved.body)
        }
    }
    override suspend fun localities() = cached("localities") { remote.localities() }
    override suspend fun collections(locality: String) = cached("collections:$locality") { remote.collections(locality) }
    override suspend fun places(locality: String, interests: Set<String>, cursor: String?, collection: String?) =
        cached(storageKey("places:$locality:${interests.sorted()}:$cursor:$collection")) { remote.places(locality, interests, cursor, collection) }
    override suspend fun place(id: String): Place {
        val uid = r.state.value.uid
        if (uid != null && !connected()) withContext(Dispatchers.IO) { r.cachedPlace(uid, id) }?.let { return it }
        try { return remote.place(id) }
        catch (e: DiscoveryException) {
            if (uid != null && e.failure in listOf(DiscoveryFailure.Network, DiscoveryFailure.Unavailable)) r.cachedPlace(uid, id)?.let { return it }
            throw e
        }
    }
}
