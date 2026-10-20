package com.oddward.app.lists

import com.oddward.app.account.*
import com.oddward.app.saves.*
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Retrofit
import java.io.File

class RemoteListApiTest {
    private fun fixture(name: String) = File(requireNotNull(System.getProperty("oddward.contractFixtures")), name).readText()
    private val id = "8cc00000-0000-4000-8000-000000000001"
    private fun api(server: MockWebServer) = RemoteListApi(Retrofit.Builder().baseUrl(server.url("/")).build().create(ListService::class.java), object : AuthGateway by UnavailableAuth {
        override fun current() = AuthIdentity("owner", null, true)
        override suspend fun token(force: Boolean) = if (force) "fresh" else "token"
    })
    @Test fun decodesSharedPrivateFixturesWithUnavailablePlaceNotesAndNoDeviceCoordinates() = runTest {
        MockWebServer().use { s -> s.start(); val a = api(s)
            s.enqueue(MockResponse.Builder().body(fixture("private-lists.json")).build()); assertEquals(1, a.index("owner", null).items.size)
            s.enqueue(MockResponse.Builder().body(fixture("private-list.json")).build()); val detail = a.detail("owner", id)
            assertNull(detail.items[1].place); assertEquals("My note survives withdrawal.", detail.items[1].private_note)
        }
    }
    @Test fun noteAndTitleAreOnlyInBodyAndMutationsCarryVersionAndOperationKey() = runTest {
        MockWebServer().use { s -> s.start(); s.enqueue(MockResponse.Builder().body(fixture("list-ack.json")).build())
            api(s).mutate("owner", ListCommand(ListAction.Note, id, 2, "operation", ListPayload(private_note = "A secret <note>"), "place"))
            val r = s.takeRequest(); assertEquals("PATCH", r.method); assertFalse(r.target.contains("secret")); assertEquals("\"2\"", r.headers["If-Match"])
            assertEquals("operation", r.headers["Idempotency-Key"]); assertEquals("Bearer token", r.headers["Authorization"])
            assertTrue(r.body!!.utf8().contains("A secret <note>"))
        }
    }
    @Test fun validatesResponseIDsPositionsAndRepeatedIDsInsteadOfRenderingCorruptLists() = runTest {
        MockWebServer().use { s -> s.start(); val a = api(s)
            for (body in listOf(fixture("private-list.json").replace(id, "another"), fixture("private-list.json").replace("\"position\": 1", "\"position\": 0"))) {
                s.enqueue(MockResponse.Builder().body(body).build()); try { a.detail("owner", id); fail("Invalid list accepted") } catch (e: SaveException) { assertEquals(SaveFailure.Unavailable, e.failure) }
            }
        }
    }
    @Test fun retries401OnceAndNeverSendsAnotherOwnerRequest() = runTest {
        MockWebServer().use { s -> s.start(); val a = api(s)
            s.enqueue(MockResponse.Builder().code(401).body("{}").build()); s.enqueue(MockResponse.Builder().body(fixture("private-list.json")).build()); a.detail("owner", id)
            assertEquals("Bearer token", s.takeRequest().headers["Authorization"]); assertEquals("Bearer fresh", s.takeRequest().headers["Authorization"])
            try { a.index("other", null); fail("Cross owner request sent") } catch (e: SaveException) { assertEquals(SaveFailure.Session, e.failure) }; assertEquals(2, s.requestCount)
        }
    }
}
