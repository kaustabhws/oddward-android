package com.oddward.app.account

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.ConnectionSpec
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Retrofit
import java.io.File

class RemoteAccountApiTest {
    @Test fun availabilityNamesStayInTheBodyAndResponsesMustMatchTheCandidate() = runTest {
        MockWebServer().use { server ->
            server.start()
            val auth = object : AuthGateway by UnavailableAuth { override suspend fun token(force: Boolean) = "test-token" }
            val api = RemoteAccountApi(Retrofit.Builder().baseUrl(server.url("/")).build().create(AccountService::class.java), auth)
            val fixture = File(requireNotNull(System.getProperty("oddward.contractFixtures")), "name-availability.json").readText()
            server.enqueue(MockResponse.Builder().body(fixture).build())
            assertTrue(api.nameAvailability("Moonlit Cove Seeker").available)
            val request = server.takeRequest()
            assertEquals("POST", request.method); assertEquals("/v1/me/name-availability", request.target)
            assertTrue(request.body!!.utf8().contains("Moonlit Cove Seeker"))
            server.enqueue(MockResponse.Builder().body(fixture).build())
            try { api.nameAvailability("Another Name"); fail("Unrelated availability accepted") }
            catch (e: AccountException) { assertEquals(AccountFailure.Unavailable, e.failure) }
        }
    }
    @Test fun suggestionsUseAuthenticatedPostAndNameConflictsHaveTheirOwnFailure() = runTest {
        MockWebServer().use { server ->
            server.start()
            val auth = object : AuthGateway by UnavailableAuth { override suspend fun token(force: Boolean) = "test-token" }
            val api = RemoteAccountApi(Retrofit.Builder().baseUrl(server.url("/")).build().create(AccountService::class.java), auth)
            val fixture = File(requireNotNull(System.getProperty("oddward.contractFixtures")), "name-suggestion.json").readText()
            server.enqueue(MockResponse.Builder().body(fixture).build())
            assertEquals("Moonlit Cove Seeker", api.suggestName().display_name)
            val request = server.takeRequest()
            assertEquals("POST", request.method); assertEquals("/v1/me/name-suggestion", request.target)
            assertEquals("Bearer test-token", request.headers["Authorization"])
            server.enqueue(MockResponse.Builder().code(409).body("""{"error":{"code":"DISPLAY_NAME_TAKEN"}}""").build())
            try { api.update(1, "Taken Name"); fail("Name conflict ignored") }
            catch (e: AccountException) { assertEquals(AccountFailure.AliasTaken, e.failure) }
        }
    }
    @Test fun testingConfigMustExplicitlyDeclareNoPoliciesAndCannotSmugglePolicyValues() = runTest {
        MockWebServer().use { server ->
            server.start()
            val api = RemoteAccountApi(Retrofit.Builder().baseUrl(server.url("/")).build().create(AccountService::class.java), UnavailableAuth)
            val testing = """{"policies_required":false,"terms_version":null,"community_version":null,"terms_url":null,"community_url":null,"privacy_url":null}"""
            server.enqueue(MockResponse.Builder().body(testing).build())
            if (com.oddward.app.BuildConfig.DEBUG || com.oddward.app.BuildConfig.INTERNAL_TESTING) {
                assertFalse(api.config().policies_required)
            } else {
                try { api.config(); fail("Public release accepted staging policy bypass") }
                catch (e: AccountException) { assertEquals(AccountFailure.PoliciesNotConfigured, e.failure) }
            }
            server.enqueue(MockResponse.Builder().body(testing.replace("\"terms_version\":null", "\"terms_version\":\"pretend-consent\"")).build())
            try { api.config(); fail("Mixed testing configuration accepted") }
            catch (e: AccountException) { assertEquals(AccountFailure.PoliciesNotConfigured, e.failure) }
        }
    }
    @Test fun missingServerPoliciesAreNotReportedAsANetworkOrCredentialFailure() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().code(503).body("""{"error":{"code":"POLICIES_NOT_CONFIGURED"}}""").build())
            val api = RemoteAccountApi(Retrofit.Builder().baseUrl(server.url("/")).build().create(AccountService::class.java), UnavailableAuth)
            try { api.config(); fail("Missing policies accepted") }
            catch (e: AccountException) { assertEquals(AccountFailure.PoliciesNotConfigured, e.failure) }
        }
    }
    private val config = """{"terms_version":"v1","community_version":"v1","terms_url":"https://example.com/terms","community_url":"https://example.com/community","privacy_url":"https://example.com/privacy"}"""
    @Test fun configIsStrictAboutPolicyLinksAndProductionRejectsUnsafeBaseUrls() = runTest {
        for (url in listOf("", "http://example.com/", "https://user:pass@example.com/", "https://example.com/evil/", "https://example.com/?query=bad"))
            assertSame(UnavailableApi, RemoteAccountApi.create(url, UnavailableAuth))
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().body(config.replace("https://example.com/terms", "javascript:alert(1)")).build())
            val api = RemoteAccountApi(Retrofit.Builder().baseUrl(server.url("/")).build().create(AccountService::class.java), UnavailableAuth)
            try { api.config(); fail("Unsafe policy URL accepted") } catch (e: AccountException) { assertEquals(AccountFailure.Unavailable, e.failure) }
        }
    }
    @Test fun refusesOversizedOrMalformedResponses() = runTest {
        MockWebServer().use { server ->
            server.start()
            val api = RemoteAccountApi(Retrofit.Builder().baseUrl(server.url("/")).build().create(AccountService::class.java), UnavailableAuth)
            for (body in listOf("not json", "x".repeat(65537))) {
                server.enqueue(MockResponse.Builder().body(body).build())
                try { api.config(); fail("Invalid response accepted") } catch (e: AccountException) { assertEquals(AccountFailure.Unavailable, e.failure) }
            }
        }
    }
    @Test fun refreshesOnceAndRetriesBootstrapWithTheSameKeyAndBody() = runTest {
        MockWebServer().use { server ->
            server.start()
            val forces = mutableListOf<Boolean>()
            val auth = object : AuthGateway by UnavailableAuth {
                override suspend fun token(force: Boolean): String { forces.add(force); return if (force) "fresh-token" else "old-token" }
            }
            val account = File(requireNotNull(System.getProperty("oddward.contractFixtures")), "account.json").readText()
            server.enqueue(MockResponse.Builder().code(401).body("""{"error":{"code":"INVALID_SESSION"}}""").build())
            server.enqueue(MockResponse.Builder().body(account).build())
            val api = RemoteAccountApi(Retrofit.Builder().baseUrl(server.url("/")).build().create(AccountService::class.java), auth)
            api.bootstrap("11111111-1111-4111-8111-111111111111", AccountConsent("2026-01", "2026-01"))
            val first = server.takeRequest(); val second = server.takeRequest()
            assertEquals(listOf(false, true), forces)
            assertEquals("Bearer old-token", first.headers["Authorization"])
            assertEquals("Bearer fresh-token", second.headers["Authorization"])
            assertEquals(first.headers["Idempotency-Key"], second.headers["Idempotency-Key"])
            assertEquals(first.body!!.utf8(), second.body!!.utf8())
            assertEquals("/v1/me/bootstrap", first.target)
        }
    }
    @Test fun doesNotForwardBearerCredentialsAcrossRedirects() = runTest {
        MockWebServer().use { server -> MockWebServer().use { destination ->
            server.start(); destination.start()
            server.enqueue(MockResponse.Builder().code(302).addHeader("Location", destination.url("/private")).build())
            destination.enqueue(MockResponse.Builder().body("{}").build())
            val auth = object : AuthGateway by UnavailableAuth { override suspend fun token(force: Boolean) = "private-token" }
            // Only TLS is relaxed for the local test socket; production redirect/timeout settings are retained.
            val client = RemoteAccountApi.httpClient.newBuilder().connectionSpecs(listOf(ConnectionSpec.CLEARTEXT)).build()
            val api = RemoteAccountApi(Retrofit.Builder().baseUrl(server.url("/")).client(client).build().create(AccountService::class.java), auth)
            try { api.get(); fail("Redirect followed") } catch (e: AccountException) { assertEquals(AccountFailure.Unavailable, e.failure) }
            assertEquals(0, destination.requestCount)
            assertEquals("Bearer private-token", server.takeRequest().headers["Authorization"])
        } }
    }
}
