package com.oddward.app.account

import org.junit.Assert.*
import org.junit.Test

class AccountCacheTest {
    private val account = Account("11111111-1111-4111-8111-111111111111", "Mossy River Scout", "2026-10-18T00:00:00Z", 3,
        AccountPolicies(null, null), AccountPreferences(listOf("histories"), "guwahati", true))
    private fun record(value: Account = account, uid: String = "owner", scope: String = "https://api.example/|project", schema: Int = 1) =
        snapshotJson.encodeToString(AccountSnapshot(uid, scope, value, schema))
    @Test fun snapshotRestoresOnlyThePublicProfileAndPreferencesWithoutCredentials() {
        val raw = record()
        assertEquals(account, decodeSnapshot(raw, "owner", "https://api.example/|project"))
        for (name in listOf("password", "email", "token", "credential", "is_logged_in")) assertFalse(raw.contains(name))
    }
    @Test fun corruptOversizedOtherOwnerOtherEnvironmentAndUnknownFormatsAreIgnored() {
        assertNull(decodeSnapshot(record(), "another", "https://api.example/|project"))
        assertNull(decodeSnapshot(record(), "owner", "https://other.example/|project"))
        assertNull(decodeSnapshot(record(), "owner", "https://api.example/|other-project"))
        assertNull(decodeSnapshot(record(schema = 2), "owner", "https://api.example/|project"))
        for (raw in listOf("{", "true", "null", "x".repeat(16385))) assertNull(decodeSnapshot(raw, "owner", "https://api.example/|project"))
    }
    @Test fun unfinishedSetupAndInvalidProfilesCannotSkipTheVerifiedAccountJourney() {
        for (a in listOf(account.copy(display_name = null), account.copy(display_name = "<name>"), account.copy(id = "bad"),
            account.copy(version = 0), account.copy(preferences = AccountPreferences()),
            account.copy(preferences = account.preferences.copy(interests = listOf("unknown"))))) {
            assertFalse(cacheableAccount(a)); assertNull(decodeSnapshot(record(a), "owner", "https://api.example/|project"))
        }
    }
}
