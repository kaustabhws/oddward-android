package com.oddward.app.offline

import com.oddward.app.account.*
import com.oddward.app.saves.*
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Retrofit
import java.io.File

class RemoteSyncApiTest {
    private fun fixture(name: String) = File(requireNotNull(System.getProperty("oddward.contractFixtures")), name).readText()
    private fun api(s: MockWebServer) = RemoteSyncApi(Retrofit.Builder().baseUrl(s.url("/")).build().create(SyncService::class.java), object : AuthGateway by UnavailableAuth {
        override fun current() = AuthIdentity("owner", null, true)
        override suspend fun token(force: Boolean) = if (force) "fresh" else "token"
    })
    @Test fun sharedFeedDownloadAndPublicationContractsMatchAndroid() = runTest {
        MockWebServer().use { s -> s.start(); val api = api(s)
            s.enqueue(MockResponse.Builder().body(fixture("sync-page.json")).build()); assertEquals(2, api.pull("owner", null).changes.size)
            val page = kotlinx.serialization.json.Json.decodeFromString<DownloadPage>(fixture("download-page.json"))
            s.enqueue(MockResponse.Builder().body(fixture("download-page.json")).build()); assertEquals(1, api.download("owner", page.list_id, page.version, null).places.size)
            s.enqueue(MockResponse.Builder().body(fixture("publication-check.json")).build()); assertEquals(1, api.published("owner", listOf(page.places[0].id)).published.size)
            s.takeRequest(); s.takeRequest(); val request = s.takeRequest()
            assertEquals("POST", request.method); assertFalse(request.target.contains(page.places[0].id)); assertTrue(request.body!!.utf8().contains(page.places[0].id))
        }
    }
    @Test fun expiredCursorIsAResetAnd401RefreshesExactlyOnce() = runTest {
        MockWebServer().use { s -> s.start(); val api = api(s)
            s.enqueue(MockResponse.Builder().code(409).body("{\"error\":{\"code\":\"SYNC_RESET_REQUIRED\"}}").build())
            try { api.pull("owner", "expired"); fail() } catch (e: SaveException) { assertEquals(SaveFailure.Reset, e.failure) }
            s.takeRequest()
            s.enqueue(MockResponse.Builder().code(401).body("{}").build()); s.enqueue(MockResponse.Builder().body(fixture("sync-page.json")).build()); api.pull("owner", null)
            assertEquals("Bearer token", s.takeRequest().headers["Authorization"]); assertEquals("Bearer fresh", s.takeRequest().headers["Authorization"])
            try { api.pull("other", null); fail() } catch (e: SaveException) { assertEquals(SaveFailure.Session, e.failure) }
            assertEquals(3, s.requestCount)
        }
    }
    @Test fun duplicateOrUnorderedFeedEventsAreRejectedBeforeCacheApplication() = runTest {
        MockWebServer().use { s -> s.start(); s.enqueue(MockResponse.Builder().body(fixture("sync-page.json").replace("\"seq\": 2", "\"seq\": 1")).build())
            try { api(s).pull("owner", null); fail() } catch (e: SaveException) { assertEquals(SaveFailure.Unavailable, e.failure) }
        }
    }
    @Test fun expiredCreateReplayIsAConflictInsteadOfAnAutomaticDependencyRetry() = runTest {
        MockWebServer().use { s -> s.start(); s.enqueue(MockResponse.Builder().code(409).body("{\"error\":{\"code\":\"IDEMPOTENCY_CONFLICT\"}}").build())
            try { api(s).pull("owner", null); fail() } catch (e: SaveException) { assertEquals(SaveFailure.Conflict, e.failure) }
        }
    }
    @Test fun missingAccountStopsSyncAsASessionFailureRatherThanRetryingForever() = runTest {
        MockWebServer().use { s -> s.start(); s.enqueue(MockResponse.Builder().code(404).body("{\"error\":{\"code\":\"ACCOUNT_NOT_FOUND\"}}").build())
            try { api(s).pull("owner", null); fail() } catch (e: SaveException) { assertEquals(SaveFailure.Session, e.failure) }
        }
    }
}
