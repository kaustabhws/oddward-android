package com.oddward.app.account

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ContractTest {
    @Test fun androidReadsTheSameAccountFixturesAsTheWorker() {
        val directory = File(requireNotNull(System.getProperty("oddward.contractFixtures")))
        val account = Json.decodeFromString<Account>(File(directory, "account.json").readText())
        val config = Json.decodeFromString<AccountConfig>(File(directory, "config.json").readText())
        assertEquals(2, account.version); assertEquals("Curious Walker", account.display_name)
        assertEquals(config.terms_version, account.accepted_policies.terms_version)
        assertEquals(config.community_version, account.accepted_policies.community_version)
        val testingConfig = Json.decodeFromString<AccountConfig>(File(directory, "config-testing.json").readText())
        val testingAccount = Json.decodeFromString<Account>(File(directory, "account-testing.json").readText())
        assertFalse(testingConfig.policies_required)
        assertNull(testingConfig.terms_url); assertNull(testingConfig.community_url); assertNull(testingConfig.privacy_url)
        assertEquals(AccountPolicies(null, null), testingAccount.accepted_policies)
        val suggestion = Json.decodeFromString<NameSuggestion>(File(directory, "name-suggestion.json").readText())
        assertEquals("Moonlit Cove Seeker", suggestion.display_name)
        val availability = Json.decodeFromString<NameAvailabilityResult>(File(directory, "name-availability.json").readText())
        assertEquals(suggestion.display_name, availability.display_name); assertTrue(availability.available)
    }
}
