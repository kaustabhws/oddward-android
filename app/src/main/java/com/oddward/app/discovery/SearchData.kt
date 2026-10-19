package com.oddward.app.discovery

import kotlinx.serialization.Serializable
import java.text.Normalizer

@Serializable data class SearchFilters(val interests: Set<String> = emptySet(), val locality: String = "all",
    val duration: String = "any", val fee: String = "any", val includeUnknown: Boolean = true, val access: Set<String> = emptySet()) {
    val count: Int get() = interests.size + (if (locality != "all") 1 else 0) + (if (duration != "any") 1 else 0) +
        (if (fee != "any") 1 else 0) + (if (!includeUnknown) 1 else 0) + access.size
    fun valid() = interests.size <= 6 && interests.all { it in InterestIds } && Regex("[a-z][a-z0-9-]{1,63}").matches(locality) &&
        duration in listOf("any", "short", "medium", "long") && fee in listOf("any", "free", "paid") &&
        access.size <= 3 && access.all { it in listOf("appointment_free", "step_free", "seating") }
    fun parameters(query: String, cursor: String?) = buildMap {
        put("locality", locality); put("q", normalizedSearch(query)); put("limit", "12")
        if (interests.isNotEmpty()) put("interests", interests.sorted().joinToString(","))
        put("duration", duration); put("fee", fee); put("include_unknown", includeUnknown.toString())
        if (access.isNotEmpty()) put("access", access.sorted().joinToString(","))
        cursor?.let { put("cursor", it) }
    }
}
fun normalizedSearch(value: String) = Normalizer.normalize(value, Normalizer.Form.NFC).trim()
fun validSearch(value: String): Boolean {
    val normalized = normalizedSearch(value)
    return normalized.codePointCount(0, normalized.length) <= 120 && normalized.codePoints().noneMatch {
        Character.getType(it) in listOf(Character.CONTROL.toInt(), Character.FORMAT.toInt()) || it == '<'.code || it == '>'.code
    }
}
@Serializable data class SearchCollectionPage(val items: List<EditorialCollection>, val next_cursor: String? = null)
interface SearchApi {
    suspend fun searchPlaces(query: String, filters: SearchFilters, cursor: String?): PlacePage
    suspend fun searchCollections(query: String, filters: SearchFilters, cursor: String?): SearchCollectionPage
}
object UnavailableSearch : SearchApi {
    override suspend fun searchPlaces(query: String, filters: SearchFilters, cursor: String?): PlacePage = throw DiscoveryException(DiscoveryFailure.Unavailable)
    override suspend fun searchCollections(query: String, filters: SearchFilters, cursor: String?): SearchCollectionPage = throw DiscoveryException(DiscoveryFailure.Unavailable)
}
