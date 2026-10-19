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
import retrofit2.http.QueryMap
import java.io.IOException
import java.util.UUID

interface DiscoveryService {
    @GET("v1/localities") suspend fun localities(): Response<ResponseBody>
    @GET("v1/collections") suspend fun collections(@Query("locality") locality: String): Response<ResponseBody>
    @GET("v1/places") suspend fun places(@Query("locality") locality: String, @Query("interests") interests: String?,
        @Query("cursor") cursor: String?, @Query("collection") collection: String?, @Query("limit") limit: Int = 12): Response<ResponseBody>
    @GET("v1/places/{id}") suspend fun place(@Path("id") id: String): Response<ResponseBody>
    @GET("v1/places") suspend fun searchPlaces(@QueryMap parameters: Map<String, String>): Response<ResponseBody>
    @GET("v1/collections") suspend fun searchCollections(@QueryMap parameters: Map<String, String>): Response<ResponseBody>
    @GET("v1/map-clusters") suspend fun map(@QueryMap parameters: Map<String, String>): Response<ResponseBody>
}
class RemoteDiscoveryApi internal constructor(private val service: DiscoveryService) : DiscoveryApi, SearchApi, MapApi {
    private val json = Json { ignoreUnknownKeys = true }
    private suspend inline fun <reified T> read(crossinline call: suspend () -> Response<ResponseBody>): T = withContext(Dispatchers.IO) {
        val response = try { call() } catch (_: IOException) { throw DiscoveryException(DiscoveryFailure.Network) }
        val text = (if (response.isSuccessful) response.body() else response.errorBody())?.use {
            if (it.source().request(262145)) throw DiscoveryException(DiscoveryFailure.Unavailable)
            it.source().readUtf8()
        } ?: throw DiscoveryException(DiscoveryFailure.Unavailable)
        if (!response.isSuccessful) throw DiscoveryException(when (response.code()) {
            404 -> DiscoveryFailure.Missing; 429 -> DiscoveryFailure.RateLimited; 422 -> DiscoveryFailure.InvalidQuery; else -> DiscoveryFailure.Unavailable
        }, response.headers()["Retry-After"]?.toIntOrNull()?.coerceIn(1, 300) ?: 60)
        try { json.decodeFromString<T>(text) } catch (_: IllegalArgumentException) { throw DiscoveryException(DiscoveryFailure.Unavailable) }
    }
    private fun valid(place: Place): Place {
        val id = runCatching { UUID.fromString(place.id).toString() }.getOrNull()
        val locationSource = place.location?.source_url?.toHttpUrlOrNull()
        if (place.location != null && (locationSource == null || !locationSource.isHttps || locationSource.username.isNotEmpty() || locationSource.password.isNotEmpty() ||
                !Regex("\\d{4}-\\d{2}-\\d{2}").matches(place.location.checked_at))) throw DiscoveryException(DiscoveryFailure.Unavailable)
        if (id != place.id || place.title.length !in 3..120 || place.summary.length > 280 || place.story.length > 10000 ||
            (place.duration_minutes != null && place.duration_minutes !in 1..1440) || (place.fee_category != null && place.fee_category !in listOf("free", "paid")) ||
            (listOf(place.duration_minutes, place.fee_category, place.appointment_free, place.step_free, place.seating).any { it != null } &&
                (place.facts_checked_at == null || !Regex("\\d{4}-\\d{2}-\\d{2}").matches(place.facts_checked_at))) ||
            place.location?.valid() == false || place.category !in InterestIds || place.images.size > 8 || place.images.any { image ->
                val u = image.url.toHttpUrlOrNull(); u == null || !u.isHttps || u.username.isNotEmpty() || u.password.isNotEmpty() || image.attribution.isBlank()
            }) throw DiscoveryException(DiscoveryFailure.Unavailable)
        return place
    }
    override suspend fun localities(): List<Locality> = read<LocalityPage> { service.localities() }.items.also { list ->
        if (list.size > 100 || list.any { !Regex("[a-z][a-z0-9-]{1,63}").matches(it.slug) || it.name.isBlank() || it.name.length > 120 || it.country.length > 120 ||
                it.latitude !in -90.0..90.0 || it.longitude !in -180.0..180.0 || it.radius_km !in 0.1..200.0 })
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
    private fun checkSearch(query: String, filters: SearchFilters, cursor: String?) {
        if (!validSearch(query) || !filters.valid() || (cursor != null && (cursor.isEmpty() || cursor.length > 1024)))
            throw DiscoveryException(DiscoveryFailure.InvalidQuery)
    }
    override suspend fun searchPlaces(query: String, filters: SearchFilters, cursor: String?): PlacePage {
        checkSearch(query, filters, cursor)
        return read<PlacePage> { service.searchPlaces(filters.parameters(query, cursor)) }.also {
            if (it.items.size > 12 || (it.next_cursor != null && (it.next_cursor.isEmpty() || it.next_cursor.length > 1024)) || it.items.map { p -> p.id }.distinct().size != it.items.size)
                throw DiscoveryException(DiscoveryFailure.Unavailable)
            it.items.forEach(::valid)
        }
    }
    override suspend fun searchCollections(query: String, filters: SearchFilters, cursor: String?): SearchCollectionPage {
        checkSearch(query, filters, cursor)
        return read<SearchCollectionPage> { service.searchCollections(filters.parameters(query, cursor)) }.also {
            if (it.items.size > 12 || (it.next_cursor != null && (it.next_cursor.isEmpty() || it.next_cursor.length > 1024)) || it.items.map { c -> c.id }.distinct().size != it.items.size ||
                it.items.any { c -> runCatching { UUID.fromString(c.id).toString() }.getOrNull() != c.id || c.title.isBlank() || c.title.length > 120 ||
                    c.summary.length > 280 || c.place_count < 0 || !Regex("[a-z][a-z0-9-]{1,63}").matches(c.locality_slug) })
                throw DiscoveryException(DiscoveryFailure.Unavailable)
        }
    }
    companion object {
        fun maps(base: String): MapApi = create(base) as? MapApi ?: UnavailableMap
        fun search(base: String): SearchApi = create(base) as? SearchApi ?: UnavailableSearch
        fun create(base: String): DiscoveryApi {
            val u = base.toHttpUrlOrNull()
            if (u == null || !u.isHttps || u.username.isNotEmpty() || u.password.isNotEmpty() || u.encodedPath != "/" || u.query != null || u.fragment != null) return UnavailableDiscovery
            return RemoteDiscoveryApi(Retrofit.Builder().baseUrl(u).client(RemoteAccountApi.httpClient).build().create(DiscoveryService::class.java))
        }
    }
    override suspend fun map(area: MapArea, filters: SearchFilters): MapPage {
        if (!area.valid() || !filters.valid()) throw DiscoveryException(DiscoveryFailure.InvalidQuery)
        return read<MapPage> { service.map((area.parameters(filters) - "limit") + ("zoom" to area.zoom.toString())) }.also { page ->
            if (page.items.size > 128 || page.items.map { it.key }.distinct().size != page.items.size || page.items.any {
                it.key.length !in 1..100 || it.latitude !in -85.051129..85.051129 || it.longitude !in -180.0..180.0 || it.count < 1 ||
                    (it.count == 1) != (it.place != null) || (it.place != null && it.place.location == null)
            }) throw DiscoveryException(DiscoveryFailure.Unavailable)
            page.items.mapNotNull { it.place }.forEach(::valid)
        }
    }
    override suspend fun mapPlaces(area: MapArea, filters: SearchFilters, cursor: String?): PlacePage {
        if (!area.valid()) throw DiscoveryException(DiscoveryFailure.InvalidQuery)
        checkSearch("", filters, cursor)
        return read<PlacePage> { service.searchPlaces(area.parameters(filters, cursor)) }.also { page ->
            if (page.items.size > 12 || (page.next_cursor?.length ?: 0) > 1024 || page.items.map { it.id }.distinct().size != page.items.size || page.items.any { it.location == null })
                throw DiscoveryException(DiscoveryFailure.Unavailable)
            page.items.forEach(::valid)
        }
    }
}
