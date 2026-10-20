package com.oddward.app.offline

import androidx.room.withTransaction
import com.oddward.app.discovery.Place
import com.oddward.app.lists.*
import com.oddward.app.saves.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.util.UUID

const val PackLifetime = 30L * 24 * 60 * 60 * 1000
const val ReplayReviewAge = 6L * 24 * 60 * 60 * 1000
fun storageKey(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
data class OfflineState(val uid: String? = null, val ready: Boolean = false, val busy: Boolean = false,
    val edits: List<PendingEdit> = emptyList(), val packs: List<DownloadPack> = emptyList(), val revision: Long = 0,
    val issue: SaveFailure? = null, val hasDraft: Boolean = false, val syncedAt: Long = 0, val quotaMb: Int = 200, val images: Map<String, String> = emptyMap(),
    val syncComplete: Boolean = false)

class OfflineRepository(val db: OfflineDatabase, val remoteSaves: SaveApi, val remoteLists: ListApi, val api: SyncApi,
    private val identity: () -> String?, private val scope: String, val mediaRoot: File,
    private val revoke: suspend () -> Unit = {}, private val now: () -> Long = System::currentTimeMillis,
    private val schedule: (Boolean) -> Unit = {}, private val connected: () -> Boolean = { true }) {
    val json = Json { ignoreUnknownKeys = true }
    val dao = db.data()
    private val gate = Mutex()
    private val runner = Mutex()
    private val mutable = MutableStateFlow(OfflineState())
    val state = mutable.asStateFlow()
    fun key(uid: String) = storageKey("$scope:$uid")
    fun invalidate() { mutable.value = OfflineState() }
    fun reportFailure(e: Exception) { mutable.value = mutable.value.copy(issue = (e as? SaveException)?.failure ?: SaveFailure.Storage) }
    private fun check(uid: String) { if (identity() != uid || mutable.value.uid != uid || !mutable.value.ready) throw SaveException(SaveFailure.Session) }
    private suspend fun owner(uid: String): SyncOwner {
        check(uid); return dao.owner()?.takeIf { it.owner == key(uid) } ?: throw SaveException(SaveFailure.Session)
    }
    suspend fun activate(uid: String?, confirmed: Boolean, verified: Boolean = true) = gate.withLock {
        if (uid != identity()) return@withLock
        val stored = dao.owner()
        if (uid == null || !verified || stored?.owner?.let { it != key(uid) } == true) {
            mutable.value = OfflineState(); db.withTransaction { dao.clearPrivate() }; clearFiles()
        }
        if (uid == null || !verified) return@withLock
        val current = dao.owner() ?: SyncOwner(owner = key(uid))
        val next = if (confirmed) current.copy(confirmedAt = now()) else current
        dao.owner(next)
        mutable.value = mutable.value.copy(uid = uid, ready = next.confirmedAt > 0 && now() >= next.confirmedAt && now() - next.confirmedAt < PackLifetime)
        publish(uid)
    }
    private fun clearFiles() {
        val root = mediaRoot.canonicalFile
        if (root.exists()) root.listFiles()?.forEach { file -> if (file.canonicalPath.startsWith(root.path + File.separator)) file.deleteRecursively() }
    }
    suspend fun purge(expectedUid: String? = null) = gate.withLock {
        if (expectedUid != null && dao.owner()?.owner != key(expectedUid)) return@withLock
        mutable.value = OfflineState(); db.withTransaction { dao.clearPrivate() }; clearFiles()
    }
    suspend fun publish(uid: String, contentChanged: Boolean = true) {
        if (identity() != uid || mutable.value.uid != uid) return
        val o = dao.owner()?.takeIf { it.owner == key(uid) } ?: return
        val packs = dao.packs(o.owner)
        val assets = mutableMapOf<String, String>()
        for (p in packs.filter { usable(it) }) for (a in dao.records(o.owner, "asset:${p.id}")) {
            val file = File(a.body)
            if (file.canonicalPath.startsWith(mediaRoot.canonicalPath + File.separator) && file.exists()) assets[a.id] = file.path
        }
        val edits = dao.edits(o.owner)
        val hasDraft = dao.record(o.owner, "draft", "editor") != null
        if (identity() == uid && mutable.value.uid == uid) mutable.value = mutable.value.copy(edits = edits, packs = packs,
            revision = mutable.value.revision + if (contentChanged) 1 else 0, syncedAt = o.syncedAt, hasDraft = hasDraft, quotaMb = o.quotaMb, images = assets)
    }
    fun usable(p: DownloadPack) = p.status == "ready" && p.downloadedAt > 0 && now() >= p.downloadedAt && now() < p.expiresAt
    suspend inline fun <reified T> read(uid: String, kind: String, id: String): T? {
        val row = record(uid, kind, id) ?: return null
        return try { json.decodeFromString<T>(row.body) } catch (_: IllegalArgumentException) { throw SaveException(SaveFailure.Storage) }
    }
    suspend fun record(uid: String, kind: String, id: String): PrivateRecord? { owner(uid); return dao.record(key(uid), kind, id).also { check(uid) } }
    suspend inline fun <reified T> records(uid: String, kind: String): List<T> = rows(uid, kind).map { json.decodeFromString<T>(it.body) }
    suspend fun rows(uid: String, kind: String): List<PrivateRecord> { owner(uid); return dao.records(key(uid), kind).also { check(uid) } }
    suspend fun cache(uid: String, kind: String, id: String, body: String, checkedAt: Long = now()) = gate.withLock {
        owner(uid); dao.put(PrivateRecord(key(uid), kind, id, body, checkedAt)); publish(uid)
    }
    suspend fun reject(uid: String) = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
        if (identity() != uid) return@withContext
        try { purge(uid) } catch (e: Exception) { if (identity() == uid) { invalidate(); reportFailure(e) } }
        finally { if (identity() == uid) { invalidate(); try { revoke() } catch (e: Exception) { reportFailure(e) } } }
    }
    suspend fun listDetail(uid: String, id: String): ListDetail {
        val local = read<ListDetail>(uid, "detail", id)
        if (local != null && !connected()) return local
        val metadata = read<PrivateList>(uid, "list", id)
        if (local != null && (metadata == null || metadata.version == local.version) && record(uid, "detail", id)?.checkedAt?.let { now() - it in 0..15000 } == true) return local
        if (dao.edits(key(uid)).any { it.resource == "list:$id" }) return local ?: throw SaveException(SaveFailure.Pending)
        try {
            val fresh = remoteLists.detail(uid, id)
            gate.withLock { owner(uid); db.withTransaction { dao.put(PrivateRecord(key(uid), "detail", id, json.encodeToString(fresh), now())); dao.put(PrivateRecord(key(uid), "list", id, json.encodeToString(fresh.summary()), now())) }; publish(uid) }
            return fresh
        } catch (e: SaveException) {
            if (e.failure == SaveFailure.Missing) { gate.withLock { owner(uid); removeList(uid, id); publish(uid) }; throw e }
            if (e.failure !in listOf(SaveFailure.Network, SaveFailure.Unavailable) || local == null) throw e
            return local
        }
    }
    private suspend fun removeList(uid: String, id: String) {
        dao.remove(key(uid), "detail", id); dao.remove(key(uid), "list", id)
        removePackLocked(uid, id)
    }
    private suspend fun enqueue(uid: String, resource: String, kind: String, command: String, before: String?, intended: String, operation: String) = gate.withLock {
        owner(uid)
        db.withTransaction {
            val edits = dao.edits(key(uid))
            if (edits.any { it.resource == resource }) throw SaveException(SaveFailure.Pending)
            if (edits.size >= 200) throw SaveException(SaveFailure.Full)
            dao.enqueue(PendingEdit(operation, key(uid), resource, kind, command, before, intended, now()))
            if (kind == "state") dao.put(PrivateRecord(key(uid), "state", resource.removePrefix("state:"), intended))
            else {
                val detail = json.decodeFromString<ListDetail>(intended)
                dao.put(PrivateRecord(key(uid), "detail", detail.id, intended))
                if (json.decodeFromString<ListCommand>(command).action == ListAction.Delete) { dao.remove(key(uid), "list", detail.id); removePackLocked(uid, detail.id) }
                else dao.put(PrivateRecord(key(uid), "list", detail.id, json.encodeToString(detail.summary())))
            }
        }
        mutable.value = mutable.value.copy(issue = null); publish(uid); schedule(false)
    }
    suspend fun save(uid: String, id: String, version: Int, operation: String, patch: SavePatch): PlaceState {
        val before = read<SavedEntry>(uid, "state", id) ?: SavedEntry(id)
        if (before.version != version) throw SaveException(SaveFailure.Conflict)
        val visited = patch.visited ?: before.visited
        val after = before.copy(updated_at = java.time.Instant.ofEpochMilli(now()).toString(), want_to_go = patch.want_to_go ?: before.want_to_go, visited = visited,
            visited_on = if (!visited) null else if (patch.visited != null || patch.visited_on != null) patch.visited_on else before.visited_on)
        enqueue(uid, "state:$id", "state", json.encodeToString(SaveCommand(id, version, operation, patch)), json.encodeToString(before), json.encodeToString(after), operation)
        return after.state()
    }
    suspend fun mutate(uid: String, command: ListCommand): ListAck {
        val id = command.id ?: command.key
        val before = if (command.action == ListAction.Create) null else read<ListDetail>(uid, "detail", id)
            ?: throw SaveException(SaveFailure.Network)
        if (before != null && before.version != command.version) throw SaveException(SaveFailure.Conflict)
        val base = before ?: ListDetail(id, command.data.title.orEmpty(), 1, java.time.Instant.ofEpochMilli(now()).toString(), java.time.Instant.ofEpochMilli(now()).toString(), 0, items = emptyList())
        val after = applyListEdit(base, command)
        enqueue(uid, "list:$id", "list", json.encodeToString(command), before?.let { json.encodeToString(it) }, json.encodeToString(after), command.key)
        return ListAck(id, after.version, command.action == ListAction.Delete)
    }
    suspend fun refresh(uid: String): Boolean {
        check(uid)
        if (!connected()) {
            mutable.value = mutable.value.copy(issue = SaveFailure.Network, syncComplete = false)
            schedule(false)
            return false
        }
        if (run()) schedule(false)
        check(uid)
        return mutable.value.syncComplete
    }
    suspend fun run(): Boolean = runner.withLock {
        val uid = identity() ?: return@withLock false
        if (!mutable.value.ready) activate(uid, false)
        if (!mutable.value.ready || mutable.value.uid != uid) return@withLock false
        mutable.value = mutable.value.copy(busy = true, issue = null, syncComplete = false)
        try {
            var more = false
            var pages = 0
            do {
                val cursor = owner(uid).cursor
                val page = try { api.pull(uid, cursor) } catch (e: SaveException) {
                    if (e.failure != SaveFailure.Reset) throw e
                    gate.withLock { db.withTransaction {
                        val o = owner(uid); val pending = dao.edits(o.owner).map { it.resource }.toSet()
                        for (kind in listOf("state", "list", "detail")) for (row in dao.records(o.owner, kind)) {
                            val resource = (if (kind == "state") "state:" else "list:") + row.id
                            if (resource !in pending) dao.remove(o.owner, kind, row.id)
                        }
                        for (pack in dao.packs(o.owner)) if (pack.status == "ready") dao.pack(pack.copy(status = "stale", error = "reset"))
                        dao.remove(o.owner, "meta", "publication")
                        dao.owner(o.copy(cursor = null, syncedAt = 0))
                    }; publish(uid) }
                    api.pull(uid, null)
                }
                gate.withLock { db.withTransaction {
                    val o = owner(uid); val pending = dao.edits(o.owner).map { it.resource }.toSet()
                    for (change in page.changes) {
                        if (change.kind == "state") {
                            val row = change.state!!; if ("state:${row.place_id}" !in pending) dao.put(PrivateRecord(o.owner, "state", row.place_id, json.encodeToString(row.entry(change.place)), page.server_time))
                        } else {
                            val id = change.id!!
                            if ("list:$id" !in pending) {
                                if (change.deleted) removeList(uid, id)
                                else dao.put(PrivateRecord(o.owner, "list", id, json.encodeToString(change.list!!), page.server_time))
                            }
                        }
                    }
                    dao.owner(o.copy(cursor = page.cursor, syncedAt = if (page.has_more) o.syncedAt else page.server_time, confirmedAt = now()))
                }; publish(uid) }
                more = page.has_more
                pages++
            } while (more && pages < 5)
            var waiting = false
            for (candidate in dao.edits(key(uid)).filter { it.status == "pending" }.take(6)) {
                owner(uid)
                if (candidate.dueAt > now()) { waiting = true; continue }
                if (candidate.firstAttempt > 0 && now() - candidate.firstAttempt >= ReplayReviewAge) {
                    review(uid, candidate, "review"); continue
                }
                val sent = candidate.copy(firstAttempt = candidate.firstAttempt.takeIf { it > 0 } ?: now())
                gate.withLock { owner(uid); dao.edit(sent) }
                try {
                    if (sent.kind == "state") {
                        val c = json.decodeFromString<SaveCommand>(sent.command)
                        val ack = remoteSaves.update(uid, c.id, c.version, c.key, c.patch)
                        val current = remoteSaves.get(uid, c.id)
                        if (current.version > ack.version) { review(uid, sent, "conflict"); continue }
                        gate.withLock { db.withTransaction { owner(uid); val p = json.decodeFromString<SavedEntry>(sent.intended).place
                            dao.put(PrivateRecord(key(uid), "state", c.id, json.encodeToString(current.entry(p)), now())); dao.acknowledge(key(uid), sent.key) }; publish(uid) }
                    } else {
                        val c = json.decodeFromString<ListCommand>(sent.command)
                        val ack = remoteLists.mutate(uid, c)
                        val current = if (ack.deleted) null else try { remoteLists.detail(uid, ack.list_id) } catch (e: SaveException) {
                            if (e.failure != SaveFailure.Missing) throw e
                            review(uid, sent, "conflict"); continue
                        }
                        if (current != null && current.version > ack.version) { review(uid, sent, "conflict"); continue }
                        gate.withLock { db.withTransaction {
                            owner(uid); if (ack.list_id != sent.resource.removePrefix("list:")) throw SaveException(SaveFailure.Unavailable)
                            if (ack.deleted) removeList(uid, ack.list_id)
                            else { val d = current!!
                                dao.put(PrivateRecord(key(uid), "detail", d.id, json.encodeToString(d), now())); dao.put(PrivateRecord(key(uid), "list", d.id, json.encodeToString(d.summary()), now())) }
                            dao.acknowledge(key(uid), sent.key)
                        }; publish(uid) }
                    }
                } catch (e: SaveException) {
                    if (e.failure == SaveFailure.Session) throw e
                    if (e.failure in listOf(SaveFailure.Conflict, SaveFailure.Missing, SaveFailure.InvalidDate, SaveFailure.Full)) review(uid, sent, "conflict")
                    else { gate.withLock { owner(uid); dao.edit(sent.copy(dueAt = now() + (if (e.failure == SaveFailure.Limited) e.retrySeconds else 30).coerceAtLeast(10) * 1000L + kotlin.random.Random.nextLong(5000), error = e.failure.name)); publish(uid) }; waiting = true; break }
                }
            }
            val checking = validateDownloads(uid)
            val remaining = dao.edits(key(uid)).any { it.status == "pending" }
            if (!waiting && (more || checking || remaining)) schedule(false)
            if (mutable.value.uid == uid) mutable.value = mutable.value.copy(syncComplete = !waiting && !more && !checking && !remaining)
            waiting
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            if ((e as? SaveException)?.failure == SaveFailure.Session) { reject(uid); false }
            else { if (mutable.value.uid == uid) mutable.value = mutable.value.copy(issue = (e as? SaveException)?.failure ?: SaveFailure.Unavailable); true }
        } finally { if (mutable.value.uid == uid) { mutable.value = mutable.value.copy(busy = false); publish(uid) } }
    }
    private suspend fun latest(uid: String, edit: PendingEdit): String? = try {
        if (edit.kind == "state") { val c = json.decodeFromString<SaveCommand>(edit.command); json.encodeToString(remoteSaves.get(uid, c.id).entry(json.decodeFromString<SavedEntry>(edit.intended).place)) }
        else json.encodeToString(remoteLists.detail(uid, edit.resource.removePrefix("list:")))
    } catch (e: SaveException) { if (e.failure == SaveFailure.Missing) null else throw e }
    private suspend fun review(uid: String, edit: PendingEdit, reason: String) {
        val latest = latest(uid, edit)
        gate.withLock { owner(uid); dao.edit(edit.copy(status = reason, latest = latest, error = reason)); publish(uid) }
    }
    suspend fun resolve(uid: String, operation: String, useMine: Boolean) {
        val edit = dao.edits(owner(uid).owner).find { it.key == operation } ?: return
        // Re-read before a user-directed resolution; a previous retry may have committed.
        val latest = if (!useMine && edit.firstAttempt == 0L) edit.before else latest(uid, edit)
        gate.withLock { db.withTransaction {
            owner(uid)
            if (!useMine) {
                if (edit.kind == "state") {
                    val id = edit.resource.removePrefix("state:"); if (latest == null) dao.remove(key(uid), "state", id) else dao.put(PrivateRecord(key(uid), "state", id, latest, now()))
                } else { val id = edit.resource.removePrefix("list:"); if (latest == null) removeList(uid, id) else {
                    val d = json.decodeFromString<ListDetail>(latest); dao.put(PrivateRecord(key(uid), "detail", id, latest, now())); dao.put(PrivateRecord(key(uid), "list", id, json.encodeToString(d.summary()), now())) }
                }
                dao.acknowledge(key(uid), edit.key)
            } else {
                val key = UUID.randomUUID().toString()
                val body = if (edit.kind == "state") json.encodeToString(json.decodeFromString<SaveCommand>(edit.command).copy(key = key, version = latest?.let { json.decodeFromString<SavedEntry>(it).version } ?: 0))
                else {
                    val c = json.decodeFromString<ListCommand>(edit.command)
                    if (c.action == ListAction.Create || latest == null) throw SaveException(SaveFailure.Missing)
                    val d = json.decodeFromString<ListDetail>(latest)
                    if (c.action == ListAction.Note && d.items.none { it.place_id == c.placeId }) throw SaveException(SaveFailure.Missing)
                    val order = c.data.place_ids?.let { old -> old.filter { id -> d.items.any { it.place_id == id } } + d.items.map { it.place_id }.filter { it !in old } }
                    json.encodeToString(c.copy(version = d.version, key = key, data = if (order == null) c.data else c.data.copy(place_ids = order)))
                }
                dao.acknowledge(key(uid), edit.key)
                val intended = if (edit.kind == "state") {
                    val c = json.decodeFromString<SaveCommand>(body)
                    val base = latest?.let { json.decodeFromString<SavedEntry>(it) } ?: SavedEntry(c.id)
                    val visited = c.patch.visited ?: base.visited
                    json.encodeToString(base.copy(want_to_go = c.patch.want_to_go ?: base.want_to_go, visited = visited,
                        visited_on = if (!visited) null else if (c.patch.visited != null || c.patch.visited_on != null) c.patch.visited_on else base.visited_on))
                } else json.encodeToString(applyListEdit(json.decodeFromString<ListDetail>(latest!!), json.decodeFromString<ListCommand>(body)))
                dao.enqueue(edit.copy(key = key, command = body, before = latest, intended = intended, createdAt = now(), firstAttempt = 0, dueAt = 0, status = "pending", latest = null, error = null))
            }
        }; publish(uid) }; schedule(false)
    }
    suspend fun requestSync() { schedule(false) }
    suspend fun draft(uid: String, draft: ListDraft?) = gate.withLock {
        owner(uid); if (draft == null) dao.remove(key(uid), "draft", "editor") else dao.put(PrivateRecord(key(uid), "draft", "editor", json.encodeToString(draft)))
        if (identity() == uid && mutable.value.uid == uid) mutable.value = mutable.value.copy(hasDraft = draft != null)
    }
    suspend fun quota(uid: String, mb: Int) = gate.withLock { val o = owner(uid); require(mb in listOf(100, 200, 500)); if (dao.packs(o.owner).sumOf { it.bytes } > mb * 1048576L) throw SaveException(SaveFailure.Full); dao.owner(o.copy(quotaMb = mb)); publish(uid) }
    suspend fun requestPack(uid: String, id: String, wifi: Boolean) = gate.withLock {
        val o = owner(uid); if (dao.edits(o.owner).any { it.resource == "list:$id" }) throw SaveException(SaveFailure.Pending)
        val d = read<ListDetail>(uid, "detail", id) ?: throw SaveException(SaveFailure.Network)
        val packs = dao.packs(o.owner); if (packs.none { it.id == id } && packs.size >= 20) throw SaveException(SaveFailure.Full)
        if (packs.filter { it.id != id }.sumOf { it.bytes } >= o.quotaMb * 1024L * 1024L) throw SaveException(SaveFailure.Full)
        if (packs.any { it.id == id && it.status in listOf("queued", "downloading") }) return@withLock
        removePackLocked(uid, id)
        dao.pack(DownloadPack(o.owner, id, d.title, d.version, wifi, total = d.items.size)); publish(uid); schedule(wifi)
    }
    suspend fun removePack(uid: String, id: String) = gate.withLock { owner(uid); removePackLocked(uid, id); publish(uid) }
    private suspend fun removePackLocked(uid: String, id: String) {
        val folder = File(mediaRoot, storageKey(key(uid) + id))
        if (folder.canonicalPath.startsWith(mediaRoot.canonicalPath + File.separator)) folder.deleteRecursively()
        for (kind in listOf("pack:$id", "asset:$id")) for (r in dao.records(key(uid), kind)) dao.remove(key(uid), kind, r.id)
        dao.removePack(key(uid), id)
    }
    suspend fun cachedPlace(uid: String, id: String): Place? {
        val packs = dao.packs(owner(uid).owner).filter(::usable)
        for (pack in packs) read<Place>(uid, "pack:${pack.id}", id)?.let { return it }
        return null
    }
    suspend fun downloadPacks(unmetered: Boolean, unmeteredWork: Boolean = unmetered): Boolean = runner.withLock {
        val uid = identity() ?: return@withLock false
        if (!mutable.value.ready) activate(uid, false)
        if (!mutable.value.ready || mutable.value.uid != uid) return@withLock false
        var retry = false
        for (candidate in dao.packs(owner(uid).owner).filter { it.status in listOf("queued", "downloading") && (!it.wifiOnly || (unmetered && unmeteredWork)) }) {
            val folder = File(mediaRoot, storageKey(key(uid) + candidate.id))
            try {
                val detail = remoteLists.detail(uid, candidate.id)
                if (detail.version != candidate.version) throw SaveException(SaveFailure.Conflict)
                val partial = records<Place>(uid, "pack:${candidate.id}")
                val done = partial.map { it.id }.toSet()
                var size = partial.sumOf { json.encodeToString(it).toByteArray().size.toLong() } + dao.records(key(uid), "asset:${candidate.id}").sumOf { File(it.body).length() }
                var count = done.size
                gate.withLock { owner(uid); val current = dao.packs(key(uid)).find { it.id == candidate.id } ?: throw SaveException(SaveFailure.Missing)
                    dao.pack(current.copy(status = "downloading", completed = count, bytes = size)); publish(uid, false) }
                var cursor: String? = null; var serverTime = 0L
                val seen = mutableSetOf<String>()
                folder.mkdirs()
                for (pageNumber in 0..17) {
                    val page = api.download(uid, candidate.id, detail.version, cursor)
                    serverTime = page.server_time
                    if (page.places.any { it.id !in detail.items.map { row -> row.place_id } || !seen.add(it.id) }) throw SaveException(SaveFailure.Unavailable)
                    for (place in page.places) {
                        if (place.id in done) continue
                        val text = json.encodeToString(place); size += text.toByteArray().size
                        val image = place.images.firstOrNull()
                        var imageFile: File? = null
                        if (image != null) {
                            imageFile = File(folder, storageKey(image.url))
                            val allowed = owner(uid).quotaMb * 1024L * 1024L - dao.packs(key(uid)).filter { it.id != candidate.id }.sumOf { it.bytes } - size
                            downloadImage(image.url, imageFile, allowed.coerceAtMost(8388608))
                            size += imageFile.length()
                        }
                        gate.withLock { db.withTransaction {
                            val o = owner(uid); val current = dao.packs(o.owner).find { it.id == candidate.id } ?: throw SaveException(SaveFailure.Missing)
                            if (current.version != candidate.version || current.status !in listOf("queued", "downloading")) throw SaveException(SaveFailure.Conflict)
                            if (size + dao.packs(o.owner).filter { it.id != candidate.id }.sumOf { it.bytes } > o.quotaMb * 1024L * 1024L) throw SaveException(SaveFailure.Full)
                            dao.put(PrivateRecord(o.owner, "pack:${candidate.id}", place.id, text, serverTime))
                            if (imageFile != null && image != null) dao.put(PrivateRecord(o.owner, "asset:${candidate.id}", storageKey(image.url), imageFile.path))
                            count++; dao.pack(current.copy(status = "downloading", bytes = size, completed = count))
                        }; publish(uid, false) }
                    }
                    if (page.next_cursor == null) break
                    if (page.next_cursor == cursor || pageNumber == 17) throw SaveException(SaveFailure.Unavailable)
                    cursor = page.next_cursor
                }
                if (done.any { it !in seen }) throw SaveException(SaveFailure.Conflict)
                val public = if (seen.isEmpty()) emptyMap() else api.published(uid, seen.toList()).published.associateBy { it.id }
                if (public.keys != seen) throw SaveException(SaveFailure.Conflict)
                for (id in seen) if (read<Place>(uid, "pack:${candidate.id}", id)?.updated_at != public[id]?.updated_at) throw SaveException(SaveFailure.Conflict)
                val final = remoteLists.detail(uid, candidate.id)
                if (final.version != detail.version) throw SaveException(SaveFailure.Conflict)
                gate.withLock { db.withTransaction {
                    owner(uid); val current = dao.packs(key(uid)).find { it.id == candidate.id } ?: throw SaveException(SaveFailure.Missing)
                    dao.put(PrivateRecord(key(uid), "detail", final.id, json.encodeToString(final), serverTime))
                    dao.pack(current.copy(status = "ready", downloadedAt = now(), checkedAt = serverTime, expiresAt = now() + PackLifetime, bytes = size, completed = count, error = null))
                }; publish(uid) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val reason = (e as? SaveException)?.failure ?: SaveFailure.Storage
                if (reason == SaveFailure.Session) { reject(uid); return@withLock false }
                gate.withLock {
                    owner(uid); val current = dao.packs(key(uid)).find { it.id == candidate.id }
                    if (current != null) { val transient = reason in listOf(SaveFailure.Network, SaveFailure.Unavailable, SaveFailure.Limited)
                        dao.pack(current.copy(status = if (transient) "queued" else "error", error = reason.name)); retry = retry || transient }
                    if (current == null && folder.canonicalPath.startsWith(mediaRoot.canonicalPath + File.separator)) folder.deleteRecursively()
                    publish(uid)
                }
            }
        }
        retry
    }
    private suspend fun downloadImage(url: String, destination: File, limit: Long) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (!url.startsWith("https://") || limit <= 0 || destination.parentFile!!.usableSpace < limit + 8388608) throw SaveException(SaveFailure.Full)
        try {
            val response = com.oddward.app.account.RemoteAccountApi.httpClient.newCall(okhttp3.Request.Builder().url(url).build()).execute()
            response.use { result ->
                val body = result.body
                if (!result.isSuccessful || result.header("Content-Type")?.substringBefore(';') !in listOf("image/jpeg", "image/png", "image/webp")) throw SaveException(SaveFailure.Unavailable)
                if (body.contentLength() > limit) throw SaveException(SaveFailure.Full)
                var count = 0L
                body.byteStream().use { input -> destination.outputStream().use { output ->
                    val buffer = ByteArray(16384)
                    while (true) { kotlinx.coroutines.currentCoroutineContext().ensureActive(); val n = input.read(buffer); if (n < 0) break
                        count += n; if (count > limit) throw SaveException(SaveFailure.Full); output.write(buffer, 0, n) }
                    output.fd.sync()
                } }
            }
        } catch (e: Exception) { destination.delete(); if (e is java.io.IOException) throw SaveException(SaveFailure.Network) else throw e }
    }
    private suspend fun validateDownloads(uid: String): Boolean {
        val o = owner(uid)
        val packs = dao.packs(o.owner)
        val saved = records<SavedEntry>(uid, "state")
        val details = records<ListDetail>(uid, "detail")
        val summaries = records<PrivateList>(uid, "list")
        val all = (packs.flatMap { dao.records(o.owner, "pack:${it.id}").map { r -> r.id } } +
            saved.filter { it.place != null }.map { it.place_id } + details.flatMap { it.items.filter { row -> row.place != null }.map { row -> row.place_id } } + summaries.flatMap { it.covers.map { p -> p.id } }).distinct()
        val checkpoint = dao.record(o.owner, "meta", "publication")
        var remaining = checkpoint?.let { json.decodeFromString<List<String>>(it.body) } ?: all
        for (batch in remaining.chunked(200).take(6)) {
            val valid = api.published(uid, batch).published.associateBy { it.id }
            val hidden = batch.filter { it !in valid }.toSet()
            gate.withLock { db.withTransaction {
                owner(uid)
                for (pack in dao.packs(o.owner)) for (r in dao.records(o.owner, "pack:${pack.id}").filter { it.id in batch }) {
                    val p = json.decodeFromString<Place>(r.body)
                    if (valid[r.id]?.updated_at != p.updated_at) { dao.remove(o.owner, r.kind, r.id); dao.pack(pack.copy(status = "stale", error = "refresh")) }
                }
                if (hidden.isNotEmpty()) {
                    for (r in dao.records(o.owner, "state")) { val row = json.decodeFromString<SavedEntry>(r.body)
                        if (row.place_id in hidden) dao.put(r.copy(body = json.encodeToString(row.copy(place = null)))) }
                    for (r in dao.records(o.owner, "detail")) { val d = json.decodeFromString<ListDetail>(r.body)
                        if (d.items.any { it.place_id in hidden }) dao.put(r.copy(body = json.encodeToString(d.copy(items = d.items.map { if (it.place_id in hidden) it.copy(place = null) else it }, covers = d.covers.filterNot { it.id in hidden })))) }
                    for (r in dao.records(o.owner, "list")) { val d = json.decodeFromString<PrivateList>(r.body)
                        if (d.covers.any { it.id in hidden }) dao.put(r.copy(body = json.encodeToString(d.copy(covers = d.covers.filterNot { it.id in hidden })))) }
                    for (r in dao.records("public", "browse")) dao.remove("public", "browse", r.id)
                }
                remaining = remaining.drop(batch.size)
                if (remaining.isEmpty()) dao.remove(o.owner, "meta", "publication") else dao.put(PrivateRecord(o.owner, "meta", "publication", json.encodeToString(remaining)))
            } }
        }
        gate.withLock { owner(uid); for (p in dao.packs(o.owner)) if (p.status == "ready" && !usable(p)) dao.pack(p.copy(status = "expired")); publish(uid) }
        return remaining.isNotEmpty()
    }
}
fun ListDetail.summary() = PrivateList(id, title, version, created_at, updated_at, item_count, covers)

fun applyListEdit(base: ListDetail, command: ListCommand): ListDetail {
    if (command.action == ListAction.Add && base.items.none { it.place_id == command.placeId } && base.items.size >= 200) throw SaveException(SaveFailure.Full)
    val items = when (command.action) {
        ListAction.Add -> if (base.items.any { it.place_id == command.placeId }) base.items else base.items + ListItem(command.placeId!!, base.items.size, "", 1, command.place)
        ListAction.Remove -> base.items.filterNot { it.place_id == command.placeId }.mapIndexed { n, row -> row.copy(position = n) }
        ListAction.Note -> { if (base.items.none { it.place_id == command.placeId }) throw SaveException(SaveFailure.Missing); base.items.map { if (it.place_id == command.placeId) it.copy(private_note = command.data.private_note.orEmpty()) else it } }
        ListAction.Order -> {
            val ids = command.data.place_ids.orEmpty()
            if (ids.size != base.items.size || ids.toSet().size != ids.size || ids.toSet() != base.items.map { it.place_id }.toSet()) throw SaveException(SaveFailure.Conflict)
            ids.mapIndexed { n, pid -> base.items.first { it.place_id == pid }.copy(position = n) }
        }
        else -> base.items
    }
    return base.copy(title = command.data.title ?: base.title, items = items, item_count = items.size, covers = items.mapNotNull { it.place }.take(4))
}
