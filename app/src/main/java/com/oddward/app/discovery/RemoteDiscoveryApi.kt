package com.oddward.app.discovery

import com.oddward.app.account.RemoteAccountApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import java.io.IOException
import java.util.UUID

interface DiscoveryService {
    @GET("v1/localities") suspend fun localities(): Response<ResponseBody>
    @GET("v1/collections") suspend fun collections(@Query("locality") locality: String): Response<ResponseBody>
    @GET("v1/places") suspend fun places(@Query("locality") locality: String, @Query("interests") interests: String?,
        @Query("cursor") cursor: String?, @Query("collection") collection: String?, @Query("limit") limit: Int = 12): Response<ResponseBody>
    @GET("v1/places/{id}") suspend fun place(@Path("id") id: String): Response<ResponseBody>
}
class RemoteDiscoveryApi internal constructor(private val service: DiscoveryService) : DiscoveryApi {
    private val json = Json { ignoreUnknownKeys = true }
    private suspend inline fun <reified T> read(crossinline call: suspend () -> Response<ResponseBody>): T = withContext(Dispatchers.IO) {
        val response = try { call() } catch (_: IOException) { throw DiscoveryException(DiscoveryFailure.Network) }
        val text = (if (response.isSuccessful) response.body() else response.errorBody())?.use {
            if (it.source().request(262145)) throw DiscoveryException(DiscoveryFailure.Unavailable)
            it.source().readUtf8()
        } ?: throw DiscoveryException(DiscoveryFailure.Unavailable)
        if (!response.isSuccessful) throw DiscoveryException(when (response.code()) {
            404 -> DiscoveryFailure.Missing; 429 -> DiscoveryFailure.RateLimited; else -> DiscoveryFailure.Unavailable
        })
        try { json.decodeFromString<T>(text) } catch (_: IllegalArgumentException) { throw DiscoveryException(DiscoveryFailure.Unavailable) }
    }
    private fun valid(place: Place): Place {
        val id = runCatching { UUID.fromString(place.id).toString() }.getOrNull()
        if (id != place.id || place.title.length !in 3..120 || place.summary.length > 280 || place.story.length > 10000 ||
            place.category !in InterestIds || place.images.size > 8 || place.images.any { image ->
                val u = image.url.toHttpUrlOrNull(); u == null || !u.isHttps || u.username.isNotEmpty() || u.password.isNotEmpty() || image.attribution.isBlank()
            }) throw DiscoveryException(DiscoveryFailure.Unavailable)
        return place
    }
    override suspend fun localities(): List<Locality> = read<LocalityPage> { service.localities() }.items.also { list ->
        if (list.size > 100 || list.any { it.latitude !in -90.0..90.0 || it.longitude !in -180.0..180.0 || it.radius_km !in 0.1..200.0 })
            throw DiscoveryException(DiscoveryFailure.Unavailable)
    }
    override suspend fun collections(locality: String): List<EditorialCollection> = read<CollectionPage> { service.collections(locality) }.items.also {
        if (it.size > 12) throw DiscoveryException(DiscoveryFailure.Unavailable)
    }
    override suspend fun places(locality: String, interests: Set<String>, cursor: String?, collection: String?): PlacePage =
        read<PlacePage> { service.places(locality, interests.sorted().joinToString(",").ifEmpty { null }, cursor, collection) }.also { page ->
            if (page.items.size > 12 || (page.next_cursor?.length ?: 0) > 1024) throw DiscoveryException(DiscoveryFailure.Unavailable)
            page.items.forEach(::valid)
        }
    override suspend fun place(id: String): Place = valid(read { service.place(id) }).also {
        val u = it.source_url.toHttpUrlOrNull()
        if (it.id != id || u == null || !u.isHttps || u.username.isNotEmpty() || u.password.isNotEmpty()) throw DiscoveryException(DiscoveryFailure.Unavailable)
    }
    companion object {
        fun create(base: String): DiscoveryApi {
            val u = base.toHttpUrlOrNull()
            if (u == null || !u.isHttps || u.username.isNotEmpty() || u.password.isNotEmpty() || u.encodedPath != "/" || u.query != null || u.fragment != null) return UnavailableDiscovery
            return RemoteDiscoveryApi(Retrofit.Builder().baseUrl(u).client(RemoteAccountApi.httpClient).build().create(DiscoveryService::class.java))
        }
    }
}
