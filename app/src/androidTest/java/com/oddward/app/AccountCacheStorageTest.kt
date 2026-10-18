package com.oddward.app

import androidx.test.platform.app.InstrumentationRegistry
import com.oddward.app.account.*
import org.junit.Assert.*
import org.junit.Test

class AccountCacheStorageTest {
    @Test fun privateSnapshotSurvivesRecreationButNeverAnotherOwnerOrBackend() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cache = LocalAccountCache(context, "https://fixture.example/")
        val account = Account("11111111-1111-4111-8111-111111111111", "River Scout", "2026-10-18T00:00:00Z", 2,
            AccountPolicies(null, null), AccountPreferences(setup_complete = true))
        try {
            cache.clear(); cache.save("owner", account)
            assertEquals(account, LocalAccountCache(context, "https://fixture.example/").load("owner"))
            assertNull(LocalAccountCache(context, "https://other.example/").load("owner"))
            cache.save("owner", account); assertNull(cache.load("another-owner")); assertNull(cache.load("owner"))
            cache.save("owner", account); cache.clear()
            assertNull(LocalAccountCache(context, "https://fixture.example/").load("owner"))
        } finally { cache.clear() }
    }
}
