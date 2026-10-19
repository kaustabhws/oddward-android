package com.oddward.app

import androidx.test.platform.app.InstrumentationRegistry
import com.oddward.app.account.AccountPreferences
import com.oddward.app.discovery.*

internal fun clearDiscoverySettings() {
    InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("discovery", 0).edit().clear().commit()
}
internal class TestDiscoverySettings : DiscoverySettings {
    var preferences = AccountPreferences()
    var skippedLocation = true
    override fun locationSkipped(owner: String?) = skippedLocation
    override fun setLocationSkipped(owner: String?, skipped: Boolean) { skippedLocation = skipped }
    override fun guest() = preferences
    override fun saveGuest(preferences: AccountPreferences) { this.preferences = preferences }
}
internal class TestDiscoveryApi : DiscoveryApi {
    val places = (1..6).map { n -> Place("8aa00000-0000-4000-8000-00000000000$n", "River story $n",
        "A small discovery beside the river.", "histories", "guwahati", "Guwahati", story = "An original story for this UI test.",
        access_note = "Please confirm access.", fee_note = "Fees not confirmed.", opening_note = "Hours not confirmed.",
        source_url = "https://example.com/source", source_title = "Test source", source_checked_at = "2026-10-18") }
    override suspend fun localities() = listOf(Locality("guwahati", "Guwahati", "India", 26.1445, 91.7362, 60.0))
    override suspend fun collections(locality: String) = emptyList<EditorialCollection>()
    override suspend fun places(locality: String, interests: Set<String>, cursor: String?, collection: String?) = PlacePage(places, null)
    override suspend fun place(id: String) = places.first { it.id == id }
}
internal fun testDiscovery() = DiscoveryViewModel(TestDiscoveryApi(), TestDiscoverySettings())
