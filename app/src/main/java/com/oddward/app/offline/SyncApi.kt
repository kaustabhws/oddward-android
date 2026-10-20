package com.oddward.app.offline

import com.oddward.app.account.AuthGateway
import com.oddward.app.account.RemoteAccountApi
import com.oddward.app.discovery.Place
import com.oddward.app.lists.PrivateList
import com.oddward.app.saves.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.*

@Serializable data class SyncChange(val kind: String, val seq: Long, val state: PlaceState? = null, val place: Place? = null,
    val id: String? = null, val version: Int? = null, val deleted: Boolean = false, val list: PrivateList? = null)
@Serializable data class SyncPage(val changes: List<SyncChange>, val cursor: String, val has_more: Boolean, val server_time: Long)
@Serializable data class Published(val id: String, val updated_at: String)
@Serializable data class PublicationResult(val published: List<Published>, val server_time: Long)
@Serializable data class DownloadPage(val list_id: String, val version: Int, val places: List<Place>, val next_cursor: String?, val server_time: Long)
@Serializable data class SaveCommand(val id: String, val version: Int, val key: String, val patch: SavePatch)
interface SyncApi {
    suspend fun pull(owner: String, cursor: String?): SyncPage
    suspend fun published(owner: String, ids: List<String>): PublicationResult
    suspend fun download(owner: String, id: String, version: Int, cursor: String?): DownloadPage
}
interface SyncService {
    @GET("v1/me/sync") suspend fun pull(@Header("Authorization") token: String, @Query("cursor") cursor: String?): Response<ResponseBody>
    @POST("v1/me/download-check") suspend fun published(@Header("Authorization") token: String, @Body body: RequestBody): Response<ResponseBody>
    @GET("v1/me/lists/{id}/download") suspend fun download(@Header("Authorization") token: String, @Path("id") id: String, @Query("version") version: Int, @Query("cursor") cursor: String?): Response<ResponseBody>
}
class RemoteSyncApi internal constructor(private val service: SyncService, auth: AuthGateway) : SyncApi {
    constructor(base: String, auth: AuthGateway) : this(Retrofit.Builder().baseUrl(safeBase(base)).client(RemoteAccountApi.httpClient).build().create(SyncService::class.java), auth)
    companion object {
        private fun safeBase(base: String) = base.toHttpUrlOrNull()?.takeIf { it.isHttps && it.encodedPath == "/" && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null }?.toString() ?: "https://invalid.invalid/"
    }
    private val requests = OwnerRequests(auth)
    private val json = Json { ignoreUnknownKeys = true }
    private suspend inline fun <reified T> read(owner: String, crossinline call: suspend (String) -> Response<ResponseBody>): T =
        try { json.decodeFromString<T>(requests.text(owner, 4194304) { call(it) }) } catch (_: IllegalArgumentException) { throw SaveException(SaveFailure.Unavailable) }
    override suspend fun pull(owner: String, cursor: String?) = read<SyncPage>(owner) { service.pull(it, cursor) }.also { p ->
        if (p.changes.size > 100 || p.cursor.length > 1024 || p.server_time <= 0 || p.changes.zipWithNext().any { it.first.seq >= it.second.seq } ||
            p.changes.any { it.state?.let { row -> row.version < 0 || (!row.visited && row.visited_on != null) || row.visited_on?.let { date -> runCatching { java.time.LocalDate.parse(date) }.isFailure } == true || (it.place != null && it.place.id != row.place_id) } == true || it.list?.let { row -> row.version <= 0 || row.id != it.id || row.version != it.version || row.item_count !in 0..200 || !com.oddward.app.lists.validListTitle(row.title) || row.covers.size > 4 } == true || (it.deleted && it.list != null) || it.seq <= 0 || (it.kind == "state" && it.state == null) || (it.kind == "list" && (it.id == null || it.version == null || (!it.deleted && it.list?.id != it.id))) || it.kind !in listOf("list", "state") }) throw SaveException(SaveFailure.Unavailable)
    }
    override suspend fun published(owner: String, ids: List<String>) = read<PublicationResult>(owner) {
        service.published(it, json.encodeToString(mapOf("ids" to ids)).toRequestBody("application/json".toMediaType()))
    }.also { if (it.published.any { row -> row.id !in ids } || it.published.distinctBy { row -> row.id }.size != it.published.size) throw SaveException(SaveFailure.Unavailable) }
    override suspend fun download(owner: String, id: String, version: Int, cursor: String?) = read<DownloadPage>(owner) { service.download(it, id, version, cursor) }.also {
        if (it.list_id != id || it.version != version || it.places.size > 12 || it.places.distinctBy { p -> p.id }.size != it.places.size || (it.next_cursor?.length ?: 0) > 1024) throw SaveException(SaveFailure.Unavailable)
    }
}
