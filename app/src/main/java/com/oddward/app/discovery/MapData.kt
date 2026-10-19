package com.oddward.app.discovery

import kotlinx.serialization.Serializable
import kotlin.math.*

@Serializable data class PublicLocation(val latitude: Double, val longitude: Double, val precision: String, val source_url: String = "", val checked_at: String = "") {
    fun valid() = latitude in -85.051129..85.051129 && longitude in -180.0..180.0 && precision in listOf("public_exact", "public_approximate")
}
@Serializable data class MapCell(val key: String, val latitude: Double, val longitude: Double, val count: Int, val place: Place?)
@Serializable data class MapPage(val items: List<MapCell>)
data class MapArea(val west: Double, val south: Double, val east: Double, val north: Double, val zoom: Int, val radiusKm: Int? = null) {
    fun valid() = west in -180.0..180.0 && east in -180.0..180.0 && west != east && south >= -85.051129 && north <= 85.051129 && south < north && zoom in 0..22 && (radiusKm == null || radiusKm in 1..50)
    fun parameters(filters: SearchFilters, cursor: String? = null) = filters.parameters("", cursor) +
        ("bbox" to listOf(west, south, east, north).joinToString(",") { java.math.BigDecimal.valueOf(it).toPlainString() }) +
        (radiusKm?.let { mapOf("radius_m" to (it * 1000).toString()) } ?: emptyMap())
}
data class MapCamera(val latitude: Double = 26.175, val longitude: Double = 91.75, val zoom: Double = 9.5, val bearing: Double = 0.0)
// Round outward so a viewport centered on a precise device fix does not send that exact center.
internal fun catalogueViewport(west: Double, south: Double, east: Double, north: Double, zoom: Int) = MapArea(
    floor(west * 1000) / 1000, (floor(south * 1000) / 1000).coerceAtLeast(-85.051129),
    ceil(east * 1000) / 1000, (ceil(north * 1000) / 1000).coerceAtMost(85.051129), zoom)
fun straightLineMeters(from: Coordinates, to: PublicLocation): Double {
    val dy = Math.toRadians(to.latitude - from.latitude); val dx = Math.toRadians(to.longitude - from.longitude)
    val a = sin(dy / 2).pow(2) + cos(Math.toRadians(from.latitude)) * cos(Math.toRadians(to.latitude)) * sin(dx / 2).pow(2)
    return 6371000 * 2 * asin(sqrt(a.coerceIn(0.0, 1.0)))
}
interface MapApi {
    suspend fun map(area: MapArea, filters: SearchFilters): MapPage
    suspend fun mapPlaces(area: MapArea, filters: SearchFilters, cursor: String?): PlacePage
}
object UnavailableMap : MapApi {
    override suspend fun map(area: MapArea, filters: SearchFilters): MapPage = throw DiscoveryException(DiscoveryFailure.Unavailable)
    override suspend fun mapPlaces(area: MapArea, filters: SearchFilters, cursor: String?): PlacePage = throw DiscoveryException(DiscoveryFailure.Unavailable)
}
