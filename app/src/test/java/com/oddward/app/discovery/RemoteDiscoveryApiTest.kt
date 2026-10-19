package com.oddward.app.discovery

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Retrofit
import java.io.File

class RemoteDiscoveryApiTest {
    private fun fixture(name: String) = File(requireNotNull(System.getProperty("oddward.contractFixtures")), name).readText()
    @Test fun spatialRequestsUseOnlyTheViewportAndPublicFiltersWithBoundedSharedFixtures() = runTest {
        MockWebServer().use { server ->
            server.start(); val api = RemoteDiscoveryApi(Retrofit.Builder().baseUrl(server.url("/")).build().create(DiscoveryService::class.java))
            val area=MapArea(91.0,26.0,92.0,27.0,12)
            server.enqueue(MockResponse.Builder().body(fixture("map-clusters.json")).build())
            assertEquals(4,api.map(area,SearchFilters()).items.last().count)
            val map=server.takeRequest();assertTrue(map.target.startsWith("/v1/map-clusters?"));assertTrue(map.target.contains("zoom=12"));assertFalse(map.target.contains("limit="));assertNull(map.headers["Authorization"])
            server.enqueue(MockResponse.Builder().body(fixture("map-places.json")).build())
            assertEquals("public_approximate",api.mapPlaces(area,SearchFilters(),null).items.single().location?.precision)
            val list=server.takeRequest();assertTrue(list.target.contains("bbox="));assertTrue(list.target.contains("locality=all"));assertFalse(list.target.contains("latitude="))
            server.enqueue(MockResponse.Builder().body(fixture("map-clusters.json").replace("\"count\": 4","\"count\": 1")).build())
            try {api.map(area,SearchFilters());fail("Singleton without a place accepted")}catch(e:DiscoveryException){assertEquals(DiscoveryFailure.Unavailable,e.failure)}
        }
    }
    @Test fun guestsUsePublicRequestsWithNoCredentialsAndReadTheBackendFixtures() = runTest {
        MockWebServer().use { server ->
            server.start(); val api = RemoteDiscoveryApi(Retrofit.Builder().baseUrl(server.url("/")).build().create(DiscoveryService::class.java))
            server.enqueue(MockResponse.Builder().body(fixture("places.json")).build())
            val page = api.places("guwahati", setOf("histories")); assertEquals("Navagraha Temple", page.items.single().title)
            val request = server.takeRequest(); assertNull(request.headers["Authorization"]); assertTrue(request.target.contains("locality=guwahati"))
            server.enqueue(MockResponse.Builder().body(fixture("place.json")).build())
            assertTrue(api.place(page.items.single().id).story.isNotBlank())
            server.enqueue(MockResponse.Builder().body(fixture("localities.json")).build()); assertEquals("guwahati", api.localities().single().slug)
            server.enqueue(MockResponse.Builder().body(fixture("collections.json")).build()); assertEquals(6, api.collections("guwahati").single().place_count)
        }
    }
    @Test fun removedPlacesOversizedBodiesAndInsecureUrlsFailSafely() = runTest {
        assertSame(UnavailableDiscovery, RemoteDiscoveryApi.create("http://example.com/"))
        assertSame(UnavailableDiscovery, RemoteDiscoveryApi.create("https://user:password@example.com/"))
        MockWebServer().use { server ->
            server.start(); val api = RemoteDiscoveryApi(Retrofit.Builder().baseUrl(server.url("/")).build().create(DiscoveryService::class.java))
            server.enqueue(MockResponse.Builder().code(404).body("{}").build())
            try { api.place("missing"); fail("Missing place accepted") } catch (e: DiscoveryException) { assertEquals(DiscoveryFailure.Missing, e.failure) }
            server.enqueue(MockResponse.Builder().body("x".repeat(262145)).build())
            try { api.localities(); fail("Oversized body accepted") } catch (e: DiscoveryException) { assertEquals(DiscoveryFailure.Unavailable, e.failure) }
        }
    }
    @Test fun searchUsesBoundedPublicFiltersAndPreservesRetryAfterWithoutLeakingCredentials() = runTest {
        MockWebServer().use { server ->
            server.start(); val api = RemoteDiscoveryApi(Retrofit.Builder().baseUrl(server.url("/")).build().create(DiscoveryService::class.java))
            server.enqueue(MockResponse.Builder().body(fixture("search-places.json")).build())
            val page = api.searchPlaces("নদী", SearchFilters(interests = setOf("nature"), fee = "free", includeUnknown = false), null)
            assertNull(page.items.single().fee_category)
            val request = server.takeRequest(); assertNull(request.headers["Authorization"])
            assertTrue(request.target.contains("locality=all")); assertTrue(request.target.contains("include_unknown=false")); assertTrue(request.target.contains("interests=nature"))
            server.enqueue(MockResponse.Builder().body(fixture("search-collections.json")).build())
            assertEquals(6, api.searchCollections("stories", SearchFilters(), null).items.single().place_count)
            server.enqueue(MockResponse.Builder().code(429).addHeader("Retry-After", "4").body("{}").build())
            try { api.searchPlaces("court", SearchFilters(), null); fail("Rate limit ignored") }
            catch (e: DiscoveryException) { assertEquals(DiscoveryFailure.RateLimited, e.failure); assertEquals(4, e.retryAfterSeconds) }
            try { api.searchPlaces("x".repeat(121), SearchFilters(), null); fail("Unbounded query accepted") }
            catch (e: DiscoveryException) { assertEquals(DiscoveryFailure.InvalidQuery, e.failure) }
        }
    }
}
