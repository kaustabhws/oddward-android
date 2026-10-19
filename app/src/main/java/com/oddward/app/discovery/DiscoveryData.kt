package com.oddward.app.discovery

import kotlinx.serialization.Serializable
import com.oddward.app.account.AccountPreferences

val InterestIds = listOf("architecture", "histories", "museums", "nature", "art", "engineering")
@Serializable data class Locality(val slug: String, val name: String, val country: String,
    val latitude: Double, val longitude: Double, val radius_km: Double)
@Serializable data class PlaceImage(val url: String, val attribution: String)
@Serializable data class Place(val id: String, val title: String, val summary: String, val category: String,
    val locality_slug: String, val locality_name: String, val images: List<PlaceImage> = emptyList(), val rank: Int = 0,
    val story: String = "", val access_note: String = "", val fee_note: String = "", val opening_note: String = "",
    val source_url: String = "", val source_title: String = "", val source_checked_at: String = "", val updated_at: String = "",
    val duration_minutes: Int? = null, val fee_category: String? = null, val appointment_free: Boolean? = null,
    val step_free: Boolean? = null, val seating: Boolean? = null, val facts_checked_at: String? = null, val location: PublicLocation? = null)
@Serializable data class EditorialCollection(val id: String, val title: String, val summary: String,
    val locality_slug: String, val place_count: Int)
@Serializable data class PlacePage(val items: List<Place>, val next_cursor: String?)
@Serializable data class LocalityPage(val items: List<Locality>)
@Serializable data class CollectionPage(val items: List<EditorialCollection>)
interface DiscoveryApi {
    suspend fun localities(): List<Locality>
    suspend fun collections(locality: String): List<EditorialCollection>
    suspend fun places(locality: String, interests: Set<String>, cursor: String? = null, collection: String? = null): PlacePage
    suspend fun place(id: String): Place
}
enum class DiscoveryFailure { Network, Unavailable, RateLimited, Missing, InvalidQuery }
class DiscoveryException(val failure: DiscoveryFailure, val retryAfterSeconds: Int = 60) : Exception(failure.name)
object UnavailableDiscovery : DiscoveryApi {
    private fun unavailable(): Nothing = throw DiscoveryException(DiscoveryFailure.Unavailable)
    override suspend fun localities(): List<Locality> = unavailable()
    override suspend fun collections(locality: String): List<EditorialCollection> = unavailable()
    override suspend fun places(locality: String, interests: Set<String>, cursor: String?, collection: String?): PlacePage = unavailable()
    override suspend fun place(id: String): Place = unavailable()
}
fun validPreferences(p: AccountPreferences) = p.interests.size <= 6 && p.interests.distinct().size == p.interests.size &&
    p.interests.all { it in InterestIds } && (p.locality_slug == null || Regex("[a-z][a-z0-9-]{1,63}").matches(p.locality_slug))
