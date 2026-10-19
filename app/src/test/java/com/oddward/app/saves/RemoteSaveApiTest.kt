package com.oddward.app.saves

import com.oddward.app.account.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Retrofit
import java.io.File

class RemoteSaveApiTest {
    private val id = "8aa00000-0000-4000-8000-000000000001"
    private val fixture get() = File(requireNotNull(System.getProperty("oddward.contractFixtures")), "place-state.json").readText()
    private fun api(server: MockWebServer, auth: AuthGateway = object : AuthGateway by UnavailableAuth {
        override fun current() = AuthIdentity("owner", null, true)
        override suspend fun token(force: Boolean) = if (force) "fresh-token" else "test-token"
    }) = RemoteSaveApi(Retrofit.Builder().baseUrl(server.url("/")).build().create(SaveService::class.java), auth)
    @Test fun mutationsCarryVersionsOperationIDsAndExplicitDateClearingWithoutOwnerInPayload() = runTest {
        MockWebServer().use { server ->
            server.start(); server.enqueue(MockResponse.Builder().body(fixture).build())
            api(server).update("owner", id, 1, "operation", SavePatch(visited = true))
            val request = server.takeRequest(); assertEquals("PATCH", request.method)
            assertEquals("Bearer test-token", request.headers["Authorization"]); assertEquals("\"1\"", request.headers["If-Match"])
            assertEquals("operation", request.headers["Idempotency-Key"])
            val data = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
            assertEquals(setOf("visited", "visited_on"), data.keys); assertEquals(JsonNull, data["visited_on"])
        }
    }
    @Test fun refreshes401OnceAndRejectsCrossAccountRequestsBeforeNetwork() = runTest {
        MockWebServer().use { server ->
            server.start(); server.enqueue(MockResponse.Builder().code(401).body("{}").build()); server.enqueue(MockResponse.Builder().body(fixture).build())
            val remote = api(server); remote.get("owner", id)
            assertEquals("Bearer test-token", server.takeRequest().headers["Authorization"])
            assertEquals("Bearer fresh-token", server.takeRequest().headers["Authorization"])
            try { remote.get("other", id); fail("Wrong owner reached the service") } catch (e: SaveException) { assertEquals(SaveFailure.Session, e.failure) }
            assertEquals(2, server.requestCount)
        }
    }
    @Test fun validatesSharedPageFixtureAndRejectsMalformedOrMismatchedState() = runTest {
        MockWebServer().use { server ->
            server.start(); val remote = api(server)
            server.enqueue(MockResponse.Builder().body(File(requireNotNull(System.getProperty("oddward.contractFixtures")), "saved-page.json").readText()).build())
            val page = remote.list("owner", SavedKind.WantToGo, null); assertNull(page.items[1].place); assertEquals("2026-10-10", page.items[0].visited_on)
            for (body in listOf(fixture.replace(id, "unrelated"), fixture.replace("2026-10-10", "not-a-date"), "[]")) {
                server.enqueue(MockResponse.Builder().body(body).build())
                try { remote.get("owner", id); fail("Invalid state accepted") } catch (e: SaveException) { assertEquals(SaveFailure.Unavailable, e.failure) }
            }
        }
    }
    @Test fun batchesOnlyVisibleIDsAndReportsRateLimitAndConflictSeparately() = runTest {
        MockWebServer().use { server ->
            server.start(); val remote = api(server)
            server.enqueue(MockResponse.Builder().body("{\"items\":[$fixture]}").build()); assertEquals(1, remote.batch("owner", listOf(id)).size)
            val request = server.takeRequest(); assertEquals("/v1/me/place-states", request.target); assertEquals(setOf("ids"), Json.parseToJsonElement(request.body!!.utf8()).jsonObject.keys)
            server.enqueue(MockResponse.Builder().code(429).addHeader("Retry-After", "7").body("{}").build())
            try { remote.get("owner", id); fail("Rate limit ignored") } catch (e: SaveException) { assertEquals(SaveFailure.Limited, e.failure); assertEquals(7, e.retrySeconds) }
            server.enqueue(MockResponse.Builder().code(412).body("{}").build())
            try { remote.update("owner", id, 1, "operation", SavePatch(want_to_go = true)); fail("Conflict ignored") } catch (e: SaveException) { assertEquals(SaveFailure.Conflict, e.failure) }
        }
    }
}
