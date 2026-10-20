package com.oddward.app.lists

import com.oddward.app.account.*
import com.oddward.app.discovery.Place
import com.oddward.app.saves.OwnerRequests
import com.oddward.app.saves.SaveException
import com.oddward.app.saves.SaveFailure
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.*
import java.text.Normalizer

@Serializable data class PrivateList(val id: String, val title: String, val version: Int, val created_at: String, val updated_at: String,
    val item_count: Int, val covers: List<Place> = emptyList())
@Serializable data class ListItem(val place_id: String, val position: Int, val private_note: String, val version: Int, val place: Place?)
@Serializable data class ListDetail(val id: String, val title: String, val version: Int, val created_at: String, val updated_at: String,
    val item_count: Int, val covers: List<Place> = emptyList(), val items: List<ListItem>)
@Serializable data class ListPage(val items: List<PrivateList>, val next_cursor: String?)
@Serializable data class ListAck(val list_id: String, val version: Int, val deleted: Boolean)
@Serializable data class ListPayload(val title: String? = null, val private_note: String? = null, val place_ids: List<String>? = null)
enum class ListAction { Create, Rename, Delete, Add, Remove, Note, Order }
@Serializable data class ListCommand(val action: ListAction, val id: String?, val version: Int, val key: String, val data: ListPayload = ListPayload(), val placeId: String? = null, val place: Place? = null)
fun listTitle(text: String) = Normalizer.normalize(text, Normalizer.Form.NFC).trim()
fun validListTitle(text: String) = listTitle(text).let { v -> v.codePointCount(0, v.length) in 1..40 && v.codePoints().noneMatch { Character.getType(it) in listOf(Character.CONTROL.toInt(), Character.FORMAT.toInt()) } }
fun validPrivateNote(text: String) = text.codePointCount(0, text.length) <= 2000 && !Regex("[\\u0000-\\u0008\\u000b\\u000c\\u000e-\\u001f\\u007f]").containsMatchIn(text)
interface ListApi {
    suspend fun index(owner: String, cursor: String?): ListPage
    suspend fun detail(owner: String, id: String): ListDetail
    suspend fun mutate(owner: String, command: ListCommand): ListAck
}
interface ListService {
    @GET("v1/me/lists") suspend fun index(@Header("Authorization") token: String, @Query("cursor") cursor: String?): Response<ResponseBody>
    @GET("v1/me/lists/{id}") suspend fun detail(@Header("Authorization") token: String, @Path("id") id: String): Response<ResponseBody>
    @POST("v1/me/lists") suspend fun create(@Header("Authorization") token: String, @Header("Idempotency-Key") key: String, @Body body: RequestBody): Response<ResponseBody>
    @PATCH("v1/me/lists/{id}") suspend fun rename(@Header("Authorization") token: String, @Path("id") id: String, @Header("If-Match") version: String, @Header("Idempotency-Key") key: String, @Body body: RequestBody): Response<ResponseBody>
    @DELETE("v1/me/lists/{id}") suspend fun delete(@Header("Authorization") token: String, @Path("id") id: String, @Header("If-Match") version: String, @Header("Idempotency-Key") key: String): Response<ResponseBody>
    @PUT("v1/me/lists/{id}/items/{place}") suspend fun add(@Header("Authorization") token: String, @Path("id") id: String, @Path("place") place: String, @Header("If-Match") version: String, @Header("Idempotency-Key") key: String): Response<ResponseBody>
    @DELETE("v1/me/lists/{id}/items/{place}") suspend fun remove(@Header("Authorization") token: String, @Path("id") id: String, @Path("place") place: String, @Header("If-Match") version: String, @Header("Idempotency-Key") key: String): Response<ResponseBody>
    @PATCH("v1/me/lists/{id}/items/{place}") suspend fun note(@Header("Authorization") token: String, @Path("id") id: String, @Path("place") place: String, @Header("If-Match") version: String, @Header("Idempotency-Key") key: String, @Body body: RequestBody): Response<ResponseBody>
    @PUT("v1/me/lists/{id}/order") suspend fun order(@Header("Authorization") token: String, @Path("id") id: String, @Header("If-Match") version: String, @Header("Idempotency-Key") key: String, @Body body: RequestBody): Response<ResponseBody>
}
class RemoteListApi internal constructor(private val service: ListService, auth: AuthGateway) : ListApi {
    private val requests = OwnerRequests(auth)
    private val json = Json { ignoreUnknownKeys = true }
    private suspend inline fun <reified T> read(owner: String, crossinline call: suspend (String) -> Response<ResponseBody>): T {
        val raw = requests.text(owner, 8388608) { call(it) }
        return try { json.decodeFromString<T>(raw) } catch (_: IllegalArgumentException) { throw SaveException(SaveFailure.Unavailable) }
    }
    override suspend fun index(owner: String, cursor: String?): ListPage = read<ListPage>(owner) { service.index(it, cursor) }.also {
        if (it.items.size > 24 || it.items.distinctBy { row -> row.id }.size != it.items.size || (it.next_cursor?.length ?: 0) > 1024 ||
            it.items.any { row -> row.version <= 0 || !validListTitle(row.title) || row.item_count !in 0..200 || row.covers.size > 4 }) throw SaveException(SaveFailure.Unavailable)
    }
    override suspend fun detail(owner: String, id: String): ListDetail = read<ListDetail>(owner) { service.detail(it, id) }.also { d ->
        if (d.id != id || d.version <= 0 || !validListTitle(d.title) || d.items.size > 200 || d.item_count != d.items.size ||
            d.items.map { it.position } != d.items.indices.toList() || d.items.distinctBy { it.place_id }.size != d.items.size ||
            d.items.any { !validPrivateNote(it.private_note) || it.version <= 0 || (it.place != null && it.place.id != it.place_id) }) throw SaveException(SaveFailure.Unavailable)
    }
    override suspend fun mutate(owner: String, command: ListCommand): ListAck {
        val c = command; val version = "\"${c.version}\""; val id = c.id.orEmpty(); val place = c.placeId.orEmpty()
        val body = json.encodeToString(c.data).toRequestBody("application/json".toMediaType())
        return read<ListAck>(owner) { token -> when (c.action) {
            ListAction.Create -> service.create(token, c.key, body)
            ListAction.Rename -> service.rename(token, id, version, c.key, body)
            ListAction.Delete -> service.delete(token, id, version, c.key)
            ListAction.Add -> service.add(token, id, place, version, c.key)
            ListAction.Remove -> service.remove(token, id, place, version, c.key)
            ListAction.Note -> service.note(token, id, place, version, c.key, body)
            ListAction.Order -> service.order(token, id, version, c.key, body)
        } }.also { if (it.version <= 0 || (c.id != null && it.list_id != c.id) || it.deleted != (c.action == ListAction.Delete)) throw SaveException(SaveFailure.Unavailable) }
    }
    companion object {
        fun create(base: String, auth: AuthGateway): ListApi {
            val url = base.toHttpUrlOrNull()
            if (url == null || !url.isHttps || url.encodedPath != "/" || url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null) return UnavailableLists
            return RemoteListApi(Retrofit.Builder().baseUrl(url).client(RemoteAccountApi.httpClient).build().create(ListService::class.java), auth)
        }
    }
}
object UnavailableLists : ListApi {
    override suspend fun index(owner: String, cursor: String?): ListPage = throw SaveException(SaveFailure.Unavailable)
    override suspend fun detail(owner: String, id: String): ListDetail = throw SaveException(SaveFailure.Unavailable)
    override suspend fun mutate(owner: String, command: ListCommand): ListAck = throw SaveException(SaveFailure.Unavailable)
}
