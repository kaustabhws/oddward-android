package com.oddward.app.saves

import android.content.Context
import android.annotation.SuppressLint
import com.oddward.app.account.*
import com.oddward.app.discovery.Place
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.*
import java.io.IOException
import java.time.LocalDate

enum class SavedKind(val wire: String) { WantToGo("want_to_go"), Visited("visited") }
@Serializable data class PlaceState(val place_id: String, val want_to_go: Boolean = false, val visited: Boolean = false,
    val visited_on: String? = null, val version: Int = 0, val updated_at: String? = null)
@Serializable data class SavedEntry(val place_id: String, val want_to_go: Boolean = false, val visited: Boolean = false,
    val visited_on: String? = null, val version: Int = 0, val updated_at: String? = null, val place: Place? = null) {
    fun state() = PlaceState(place_id, want_to_go, visited, visited_on, version, updated_at)
    fun matches(kind: SavedKind) = if (kind == SavedKind.WantToGo) want_to_go else visited
}
fun PlaceState.entry(place: Place?) = SavedEntry(place_id, want_to_go, visited, visited_on, version, updated_at, place)
@Serializable data class SavePatch(val want_to_go: Boolean? = null, val visited: Boolean? = null, val visited_on: String? = null)
@Serializable data class SaveCounts(val want_to_go: Int = 0, val visited: Int = 0)
@Serializable data class SavedPage(val items: List<SavedEntry>, val next_cursor: String?, val counts: SaveCounts)
@Serializable data class PlaceStates(val items: List<PlaceState>)
@Serializable private data class StateIds(val ids: List<String>)
enum class SaveFailure { Network, Unavailable, Session, Conflict, Missing, InvalidDate, Limited, Full, Storage, Pending, Reset }
class SaveException(val failure: SaveFailure, val retrySeconds: Int = 60) : Exception(failure.name)
interface SaveApi {
    suspend fun batch(owner: String, ids: List<String>): List<PlaceState> = ids.map { get(owner, it) }
    suspend fun get(owner: String, id: String): PlaceState
    suspend fun update(owner: String, id: String, version: Int, key: String, patch: SavePatch): PlaceState
    suspend fun list(owner: String, kind: SavedKind, cursor: String?): SavedPage
}
interface SaveService {
    @POST("v1/me/place-states") suspend fun batch(@Header("Authorization") token: String, @Body body: RequestBody): Response<ResponseBody>
    @GET("v1/me/place-state/{id}") suspend fun get(@Header("Authorization") token: String, @Path("id") id: String): Response<ResponseBody>
    @PATCH("v1/me/place-state/{id}") suspend fun update(@Header("Authorization") token: String, @Path("id") id: String,
        @Header("If-Match") version: String, @Header("Idempotency-Key") key: String, @Body body: RequestBody): Response<ResponseBody>
    @GET("v1/me/saves") suspend fun list(@Header("Authorization") token: String, @Query("kind") kind: String, @Query("cursor") cursor: String?): Response<ResponseBody>
}
internal class OwnerRequests(private val auth: AuthGateway) {
    private val json = Json { ignoreUnknownKeys = true }
    private fun owner(uid: String) { if (auth.current()?.uid != uid) throw SaveException(SaveFailure.Session) }
    suspend fun text(uid: String, maxBytes: Long, call: suspend (String) -> Response<ResponseBody>): String {
        try {
            owner(uid)
            val token = auth.token(); owner(uid)
            var response = call("Bearer $token")
            if (response.code() == 401) {
                response.errorBody()?.close()
                val fresh = auth.token(force = true); owner(uid); response = call("Bearer $fresh")
            }
            val text = withContext(Dispatchers.IO) { (if (response.isSuccessful) response.body() else response.errorBody())?.use {
                if (it.source().request(maxBytes + 1)) throw SaveException(SaveFailure.Unavailable)
                it.string()
            } } ?: throw SaveException(SaveFailure.Unavailable)
            owner(uid)
            if (!response.isSuccessful) {
                val code = runCatching { json.parseToJsonElement(text).toString() }.getOrDefault("")
                throw SaveException(when {
                    response.code() in listOf(401, 403) || code.contains("ACCOUNT_NOT_FOUND") -> SaveFailure.Session
                    code.contains("SYNC_RESET_REQUIRED") -> SaveFailure.Reset
                    response.code() == 412 -> SaveFailure.Conflict
                    response.code() == 409 && code.contains("IDEMPOTENCY_CONFLICT") -> SaveFailure.Conflict
                    response.code() == 404 -> SaveFailure.Missing
                    (code.contains("SAVE_LIMIT") || code.contains("LIST_FULL") || code.contains("LIST_LIMIT")) -> SaveFailure.Full
                    response.code() == 429 -> SaveFailure.Limited
                    response.code() == 422 -> SaveFailure.InvalidDate
                    else -> SaveFailure.Unavailable
                }, response.headers()["Retry-After"]?.toIntOrNull()?.coerceIn(1, 3600) ?: 60)
            }
            return text
        } catch (_: IOException) { throw SaveException(SaveFailure.Network) }
        catch (e: AccountException) { throw SaveException(when (e.failure) {
            AccountFailure.InvalidSession, AccountFailure.Disabled, AccountFailure.Credentials, AccountFailure.NotVerified -> SaveFailure.Session
            AccountFailure.Network -> SaveFailure.Network
            AccountFailure.RateLimited -> SaveFailure.Limited
            else -> SaveFailure.Unavailable
        }) }
    }
}

class RemoteSaveApi internal constructor(private val service: SaveService, private val auth: AuthGateway) : SaveApi {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val requests = OwnerRequests(auth)
    private suspend inline fun <reified T> read(uid: String, crossinline call: suspend (String) -> Response<ResponseBody>): T {
        val text = requests.text(uid, 262144) { call(it) }
        return try { json.decodeFromString<T>(text) } catch (_: IllegalArgumentException) { throw SaveException(SaveFailure.Unavailable) }
    }
    override suspend fun get(owner: String, id: String): PlaceState = read<PlaceState>(owner) { service.get(it, id) }.also { validate(it, id) }
    override suspend fun batch(owner: String, ids: List<String>): List<PlaceState> = read<PlaceStates>(owner) {
        service.batch(it, json.encodeToString(StateIds(ids)).toRequestBody("application/json".toMediaType()))
    }.items.also { rows ->
        if (rows.size > ids.size || rows.distinctBy { it.place_id }.size != rows.size || rows.any { it.place_id !in ids }) throw SaveException(SaveFailure.Unavailable)
        rows.forEach { validate(it, it.place_id) }
    }
    override suspend fun update(owner: String, id: String, version: Int, key: String, patch: SavePatch): PlaceState =
        read<PlaceState>(owner) { service.update(it, id, "\"$version\"", key, buildJsonObject {
            patch.want_to_go?.let { put("want_to_go", it) }; patch.visited?.let { put("visited", it) }
            if (patch.visited != null || patch.visited_on != null) put("visited_on", patch.visited_on?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
        }.toString().toRequestBody("application/json".toMediaType())) }.also { validate(it, id) }
    override suspend fun list(owner: String, kind: SavedKind, cursor: String?): SavedPage = read<SavedPage>(owner) { service.list(it, kind.wire, cursor) }.also {
        if (it.items.size > 24 || it.items.distinctBy { s -> s.place_id }.size != it.items.size ||
            it.counts.want_to_go !in 0..10000 || it.counts.visited !in 0..10000 || (it.next_cursor?.length ?: 0) > 1024) throw SaveException(SaveFailure.Unavailable)
        it.items.forEach { row -> validate(row.state(), row.place_id); if (!row.matches(kind) || row.place?.id?.let { id -> id != row.place_id } == true) throw SaveException(SaveFailure.Unavailable) }
    }
    private fun validate(s: PlaceState, id: String) {
        if (s.place_id != id || s.version < 0 || (!s.visited && s.visited_on != null) ||
            s.visited_on?.let { runCatching { LocalDate.parse(it) }.isFailure } == true) throw SaveException(SaveFailure.Unavailable)
    }
    companion object {
        fun create(base: String, auth: AuthGateway): SaveApi {
            val url = base.toHttpUrlOrNull()
            if (url == null || !url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() || url.encodedPath != "/" || url.query != null || url.fragment != null) return UnavailableSaves
            return RemoteSaveApi(Retrofit.Builder().baseUrl(url).client(RemoteAccountApi.httpClient).build().create(SaveService::class.java), auth)
        }
    }
}
object UnavailableSaves : SaveApi {
    override suspend fun get(owner: String, id: String): PlaceState = throw SaveException(SaveFailure.Unavailable)
    override suspend fun update(owner: String, id: String, version: Int, key: String, patch: SavePatch): PlaceState = throw SaveException(SaveFailure.Unavailable)
    override suspend fun list(owner: String, kind: SavedKind, cursor: String?): SavedPage = throw SaveException(SaveFailure.Unavailable)
}
interface GuestSaves {
    suspend fun read(): List<SavedEntry>
    suspend fun write(entries: List<SavedEntry>)
}
class LocalGuestSaves(context: Context) : GuestSaves {
    private val prefs = context.getSharedPreferences("guest_saves", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    override suspend fun read(): List<SavedEntry> = withContext(Dispatchers.IO) {
        val raw = prefs.getString("entries", null) ?: return@withContext emptyList()
        try {
            if (raw.length > 2000000) throw IllegalArgumentException()
            json.decodeFromString<List<SavedEntry>>(raw).also { rows ->
                if (rows.size > 500 || rows.distinctBy { it.place_id }.size != rows.size || rows.any {
                    it.place?.id?.let { id -> id != it.place_id } == true || (!it.visited && it.visited_on != null) ||
                        it.visited_on?.let { date -> runCatching { LocalDate.parse(date) }.isFailure } == true
                }) throw IllegalArgumentException()
            }
        } catch (_: IllegalArgumentException) { throw SaveException(SaveFailure.Storage) }
    }
    @SuppressLint("UseKtx") // Confirm the disk commit result before reporting a guest save as successful.
    override suspend fun write(entries: List<SavedEntry>) = withContext(Dispatchers.IO) {
        val active = entries.filter { it.want_to_go || it.visited }.map { row -> row.copy(place = row.place?.let { it.copy(story = "", images = it.images.take(1)) }) }
        if (active.size > 500) throw SaveException(SaveFailure.Full)
        val raw = json.encodeToString(active)
        if (raw.length > 2000000) throw SaveException(SaveFailure.Full)
        if (!prefs.edit().putString("entries", raw).commit()) throw SaveException(SaveFailure.Storage)
    }
}
