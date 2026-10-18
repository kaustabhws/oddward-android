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
}
