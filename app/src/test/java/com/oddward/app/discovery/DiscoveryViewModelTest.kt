package com.oddward.app.discovery

import com.oddward.app.account.AccountPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.*
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DiscoveryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val guwahati = Locality("guwahati", "Guwahati", "India", 26.1445, 91.7362, 60.0)
    private val settings = object : DiscoverySettings {
        var saved = AccountPreferences()
        val skipped = mutableMapOf<String?, Boolean>()
        override fun locationSkipped(owner: String?) = skipped[owner] == true
        override fun setLocationSkipped(owner: String?, skipped: Boolean) { this.skipped[owner] = skipped }
        override fun guest() = saved
        override fun saveGuest(preferences: AccountPreferences) { saved = preferences }
    }
    private fun place(id: String) = Place(id, "A river story", "A summary", "histories", "guwahati", "Guwahati")
    @Before fun before() { Dispatchers.setMain(dispatcher) }
    @After fun after() { Dispatchers.resetMain() }
    @Test fun guestSetupIsDurableLocationIsOptionalAndAccountPreferencesNeverImportTheGuest() = runTest(dispatcher) {
        val api = FakeApi(); val model = DiscoveryViewModel(api, settings)
        model.open(null, null); runCurrent(); model.toggleInterest("histories"); model.chooseLocation(); model.locationDenied()
        assertEquals(LocationStatus.Denied, model.state.locationStatus)
        model.guestComplete(); runCurrent()
        assertEquals(SetupStep.Done, model.state.step); assertEquals(listOf("histories"), settings.saved.interests)
        assertEquals("guwahati", settings.saved.locality_slug)
        val restored = DiscoveryViewModel(api, settings); restored.open(null, null); runCurrent()
        assertEquals(SetupStep.Done, restored.state.step)
        restored.open("signed-in-owner", AccountPreferences()); runCurrent()
        assertEquals(SetupStep.Interests, restored.state.step); assertTrue(restored.state.interests.isEmpty())
        assertEquals(listOf("histories"), settings.saved.interests)
    }
    @Test fun failedPaginationKeepsTheExistingPageAndRetryDoesNotDuplicatePlaces() = runTest(dispatcher) {
        val api = FakeApi(); val model = DiscoveryViewModel(api, settings)
        model.open(null, AccountPreferences(setup_complete = true)); runCurrent()
        assertEquals(1, model.state.places.size)
        api.fail = true; model.loadMore(); runCurrent()
        assertEquals(1, model.state.places.size); assertEquals(DiscoveryFailure.Network, model.state.failure)
        api.fail = false; model.loadMore(); runCurrent()
        assertEquals(2, model.state.places.size); assertNull(model.state.nextCursor)
    }
    @Test fun collectionsShowAllMembersAndReturningHomeRestoresItsInterestFilter() = runTest(dispatcher) {
        var requested = emptySet<String>()
        val api = object : DiscoveryApi by FakeApi() {
            override suspend fun places(locality: String, interests: Set<String>, cursor: String?, collection: String?): PlacePage {
                requested = interests; return PlacePage(listOf(place("one")), null)
            }
        }
        val model = DiscoveryViewModel(api, settings)
        model.open(null, AccountPreferences(listOf("histories"), "guwahati", true)); runCurrent()
        assertTrue(requested.isEmpty()); assertNull(model.state.feedInterest)
        model.filterInterest("histories"); runCurrent()
        assertEquals(setOf("histories"), requested)
        assertEquals(listOf("histories"), model.state.preferences.interests)
        model.select(MainTab.You)
        model.openCollection(EditorialCollection("collection", "River stories", "Six places", "guwahati", 6)); runCurrent()
        assertEquals(MainTab.Home, model.state.tab)
        assertTrue(requested.isEmpty())
        model.closeCollection(); runCurrent(); assertEquals(setOf("histories"), requested)
    }
    @Test fun staleResponseCannotReplaceANewAccountFeed() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>(); var calls = 0
        val api = object : DiscoveryApi by FakeApi() {
            override suspend fun places(locality: String, interests: Set<String>, cursor: String?, collection: String?): PlacePage {
                calls++
                if (calls == 1) { withContext(NonCancellable) { gate.await() }; return PlacePage(listOf(place("old-owner")), null) }
                return PlacePage(listOf(place("new-owner")), null)
            }
        }
        val model = DiscoveryViewModel(api, settings)
        model.open("first", AccountPreferences(listOf("histories"), "guwahati", true)); runCurrent()
        model.open("second", AccountPreferences(listOf("nature"), "guwahati", true)); runCurrent()
        gate.complete(Unit); runCurrent()
        assertEquals(listOf("new-owner"), model.state.places.map { it.id }); assertEquals(setOf("nature"), model.state.interests)
    }
    @Test fun approximateCityMatchingNeedsNoUploadAndUnknownLocationsKeepTheLaunchRegion() = runTest(dispatcher) {
        assertEquals(guwahati, nearestLocality(26.14, 91.74, listOf(guwahati)))
        assertNull(nearestLocality(28.6, 77.2, listOf(guwahati))); assertNull(nearestLocality(Double.NaN, 91.7, listOf(guwahati)))
        val model = DiscoveryViewModel(FakeApi(), settings); model.open(null, null); runCurrent()
        model.locate { Coordinates(28.6, 77.2) }; runCurrent()
        assertEquals(LocationStatus.OutsideRegion, model.state.locationStatus); assertEquals("guwahati", model.state.locality)
        model.locate { Coordinates(26.14, 91.74) }; runCurrent(); assertEquals(LocationStatus.Matched, model.state.locationStatus)
    }
    @Test fun backAndVersionConflictsKeepDraftChoicesUntilAnExplicitSuccessfulSave() = runTest(dispatcher) {
        val model = DiscoveryViewModel(FakeApi(), settings); model.open("owner", AccountPreferences()); runCurrent()
        model.toggleInterest("nature"); model.chooseLocation(); model.backToInterests()
        assertEquals(setOf("nature"), model.state.interests)
        model.open("owner", AccountPreferences(listOf("art"), "guwahati", true))
        assertEquals(SetupStep.Interests, model.state.step); assertEquals(setOf("nature"), model.state.interests)
        model.setupSaved(AccountPreferences(listOf("nature"), "guwahati", true)); runCurrent()
        assertEquals(SetupStep.Location, model.state.step)
        model.setupSaved(model.state.preferences); runCurrent()
        assertEquals(SetupStep.Done, model.state.step)
        model.editInterests(); model.toggleInterest("museums"); model.cancelInterests()
        assertEquals(setOf("nature"), model.state.interests)
    }
    @Test fun removedPlaceIsNotKeptOnScreenAfterAFreshDetailLookup() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val api = object : DiscoveryApi by FakeApi() {
            override suspend fun place(id: String): Place { gate.await(); throw DiscoveryException(DiscoveryFailure.Missing) }
        }
        val model = DiscoveryViewModel(api, settings); model.open(null, AccountPreferences(setup_complete = true)); runCurrent()
        model.showPlace("one"); runCurrent(); assertNotNull(model.state.detail); assertTrue(model.state.detailLoading)
        gate.complete(Unit); runCurrent(); assertNull(model.state.detail); assertEquals(DiscoveryFailure.Missing, model.state.detailFailure)
    }
    @Test fun logoutClearsAccountChoicesWithoutOverwritingTheGuestPreferences() = runTest(dispatcher) {
        settings.saved = AccountPreferences(listOf("art"), "guwahati", true)
        val model = DiscoveryViewModel(FakeApi(), settings)
        model.open("owner", AccountPreferences(listOf("museums"), "guwahati", true)); runCurrent()
        model.clear(); assertEquals(DiscoveryState(), model.state)
        model.open(null, null); runCurrent()
        assertEquals(setOf("art"), model.state.interests)
    }
    @Test fun leavingLocationCancelsTheProviderAndCannotChangeTheNextScreen() = runTest(dispatcher) {
        val model = DiscoveryViewModel(FakeApi(), settings); model.open(null, null); runCurrent()
        var released = false
        model.locate { try { kotlinx.coroutines.awaitCancellation() } finally { released = true } }; runCurrent()
        assertTrue(model.state.locationBusy)
        model.cancelLocation(); runCurrent()
        assertTrue(released); assertFalse(model.state.locationBusy); assertNull(model.state.locationStatus)
    }
    @Test fun collapseNeedsConsumedDownwardTravelAndExpandsEarlierWithoutJitter() {
        val scroll = DockScrollConnection(28f, 12f)
        repeat(5) { scroll.scrolled(-5f) }; assertFalse(scroll.compact)
        scroll.scrolled(-5f); assertTrue(scroll.compact)
        scroll.scrolled(5f); assertTrue(scroll.compact); scroll.scrolled(7f); assertFalse(scroll.compact)
        repeat(50) { scroll.scrolled(-2f); scroll.scrolled(2f) }; assertFalse(scroll.compact)
        scroll.scrolled(-40f); assertTrue(scroll.compact); scroll.scrolled(0f, atTop = true); assertFalse(scroll.compact)
    }
    @Test fun cityMatchingWaitsForRegionMetadataInsteadOfMisclassifyingTheLocation() = runTest(dispatcher) {
        val metadata = CompletableDeferred<Unit>()
        val api = object : DiscoveryApi by FakeApi() {
            override suspend fun localities(): List<Locality> { metadata.await(); return listOf(guwahati) }
        }
        val model = DiscoveryViewModel(api, settings); model.open(null, null); runCurrent()
        model.locate { Coordinates(26.14, 91.74) }; runCurrent()
        assertTrue(model.state.locationBusy); assertNull(model.state.locationStatus)
        metadata.complete(Unit); runCurrent()
        assertEquals(LocationStatus.Matched, model.state.locationStatus); assertFalse(model.state.locationBusy)
    }
    @Test fun missingRegionMetadataIsRetriedAndNeverReportedAsOutsideTheRegion() = runTest(dispatcher) {
        var requests = 0
        val api = object : DiscoveryApi by FakeApi() {
            override suspend fun localities(): List<Locality> { requests++; throw DiscoveryException(DiscoveryFailure.Network) }
        }
        val model = DiscoveryViewModel(api, settings); model.open(null, null); runCurrent()
        model.locate { Coordinates(26.14, 91.74) }; runCurrent()
        assertEquals(2, requests); assertEquals(LocationStatus.CatalogueUnavailable, model.state.locationStatus)
    }
    @Test fun revokedLocationAccessCancelsAnActiveFixAndClearsTheOldResult() = runTest(dispatcher) {
        val model = DiscoveryViewModel(FakeApi(), settings); model.open(null, null); runCurrent()
        model.locationAccess(true, true); model.locate { Coordinates(26.14, 91.74) }; runCurrent()
        assertEquals(LocationStatus.Matched, model.state.locationStatus)
        var cancelled = false
        model.locate { try { kotlinx.coroutines.awaitCancellation() } finally { cancelled = true } }; runCurrent()
        model.locationAccess(false, true); runCurrent()
        assertTrue(cancelled); assertFalse(model.state.locationBusy); assertFalse(model.state.locationGranted)
        assertNull(model.state.locationStatus)
    }
    @Test fun selectingAFeedCategoryNeverChangesSavedOrDraftInterests() = runTest(dispatcher) {
        val model = DiscoveryViewModel(FakeApi(), settings)
        model.open(null, AccountPreferences(listOf("histories"), "guwahati", true)); runCurrent()
        assertNull(model.state.feedInterest)
        model.filterInterest("nature"); runCurrent()
        assertEquals("nature", model.state.feedInterest); assertEquals(setOf("histories"), model.state.interests)
        model.filterInterest("unknown"); assertEquals("nature", model.state.feedInterest)
        model.filterInterest(null); runCurrent(); assertNull(model.state.feedInterest)
        assertEquals(listOf("histories"), model.state.preferences.interests)
    }
    @Test fun completedAccountOnANewDeviceStillGetsLocationOnboardingWithItsSavedInterests() = runTest(dispatcher) {
        val p = AccountPreferences(listOf("nature"), "guwahati", true)
        val model = DiscoveryViewModel(FakeApi(), settings)
        model.open("returning-owner", p, locationGranted = false, locationEnabled = true); runCurrent()
        assertEquals(SetupStep.Location, model.state.step); assertTrue(model.state.locationOnboarding)
        assertEquals(setOf("nature"), model.state.interests); assertEquals(p, model.state.preferences)
        model.open("returning-owner", p.copy(interests = listOf("art")), false, true)
        assertEquals(SetupStep.Location, model.state.step); assertTrue(model.state.locationOnboarding)
    }
    @Test fun anExistingGrantOpensHomeButARevokedGrantPromptsOnTheNextLaunch() = runTest(dispatcher) {
        val p = AccountPreferences(locality_slug = "guwahati", setup_complete = true)
        val model = DiscoveryViewModel(FakeApi(), settings)
        model.open("owner", p, true, true); runCurrent(); assertEquals(SetupStep.Done, model.state.step)
        model.clear(); model.open("owner", p, false, true); runCurrent()
        assertEquals(SetupStep.Location, model.state.step)
    }
    @Test fun explicitSkipIsLocalToTheOwnerAndClearedAfterGrantingAccess() = runTest(dispatcher) {
        val p = AccountPreferences(locality_slug = "guwahati", setup_complete = true)
        val model = DiscoveryViewModel(FakeApi(), settings); model.open("owner", p, false, true); runCurrent()
        model.locationDenied(); model.setupSaved(p); runCurrent()
        assertTrue(settings.locationSkipped("owner"))
        model.clear(); model.open("owner", p, false, true); runCurrent(); assertEquals(SetupStep.Done, model.state.step)
        model.clear(); model.open("other-owner", p, false, true); runCurrent(); assertEquals(SetupStep.Location, model.state.step)
        model.clear(); model.open("owner", p, true, true); model.locationAccess(true, true); runCurrent()
        assertFalse(settings.locationSkipped("owner"))
        model.clear(); model.open("owner", p, false, true); runCurrent(); assertEquals(SetupStep.Location, model.state.step)
    }
    @Test fun onboardingMatchIsConsumedOnceButPreferencesRefreshNeverAutoCompletes() = runTest(dispatcher) {
        val p = AccountPreferences(listOf("nature"), "guwahati", true)
        val model = DiscoveryViewModel(FakeApi(), settings); model.open("owner", p, false, true); runCurrent()
        model.locationAccess(true, true); model.locate { Coordinates(26.14, 91.74) }; runCurrent()
        assertTrue(model.takeLocationCompletion()); assertFalse(model.takeLocationCompletion())
        model.setupSaved(p); runCurrent(); assertEquals(SetupStep.Done, model.state.step)
        assertFalse(settings.locationSkipped("owner"))
        model.chooseLocation(); model.locate { Coordinates(26.14, 91.74) }; runCurrent()
        assertFalse(model.state.locationOnboarding); assertFalse(model.takeLocationCompletion())
        assertEquals(SetupStep.Location, model.state.step)
    }
    @Test fun cancelledOrOutsideFixesCannotAutoCompleteAndDenialSurvivesResume() = runTest(dispatcher) {
        val model = DiscoveryViewModel(FakeApi(), settings)
        model.open("owner", AccountPreferences(setup_complete = true), false, true); runCurrent()
        model.locationDenied(); model.locationAccess(false, true)
        assertEquals(LocationStatus.Denied, model.state.locationStatus)
        model.locate { Coordinates(28.6, 77.2) }; runCurrent()
        assertFalse(model.takeLocationCompletion()); assertEquals(LocationStatus.OutsideRegion, model.state.locationStatus)
        val late = CompletableDeferred<Coordinates>()
        model.locate { withContext(NonCancellable) { late.await() } }; runCurrent()
        model.cancelLocation(); model.setupSaved(model.state.preferences)
        late.complete(Coordinates(26.14, 91.74)); runCurrent()
        assertEquals(SetupStep.Done, model.state.step); assertFalse(model.takeLocationCompletion())
        assertNotEquals(LocationStatus.Matched, model.state.locationStatus)
    }
    @Test fun cachedFixMustBeRecentAccurateAndWithinCoordinateBounds() {
        val point = Coordinates(26.14, 91.74)
        assertTrue(usableApproximateFix(point, 0, 1000f)); assertTrue(usableApproximateFix(point, 120_000, 10_000f))
        assertFalse(usableApproximateFix(point, 120_001, 1000f)); assertFalse(usableApproximateFix(point, -1, 1000f))
        assertFalse(usableApproximateFix(point, 1000, 10_001f)); assertFalse(usableApproximateFix(point, 1000, Float.NaN))
        assertFalse(usableApproximateFix(Coordinates(Double.NaN, 91.7), 1000, 1000f))
        assertFalse(usableApproximateFix(Coordinates(91.0, 91.7), 1000, 1000f))
    }
    @Test fun enablingDeviceLocationClearsAFailedAttemptAndAllowsANewOnboardingFix() = runTest(dispatcher) {
        val model = DiscoveryViewModel(FakeApi(), settings)
        model.open("owner", AccountPreferences(setup_complete = true), true, false); runCurrent()
        assertEquals(SetupStep.Location, model.state.step)
        model.locate { null }; runCurrent(); assertEquals(LocationStatus.Unavailable, model.state.locationStatus)
        model.locationAccess(true, true); assertNull(model.state.locationStatus)
        model.locate { Coordinates(26.14, 91.74) }; runCurrent(); assertTrue(model.takeLocationCompletion())
    }
    @Test fun finishingOnlyTheDevicePromptKeepsThePrefetchedFeedAndDoesNotWritePreferences() = runTest(dispatcher) {
        var requests = 0
        val api = object : DiscoveryApi by FakeApi() {
            override suspend fun places(locality: String, interests: Set<String>, cursor: String?, collection: String?): PlacePage {
                requests++; return PlacePage(listOf(place("ready")), null)
            }
        }
        val p = AccountPreferences(listOf("nature"), "guwahati", true)
        val model = DiscoveryViewModel(api, settings); model.open("owner", p, false, true); runCurrent()
        assertEquals(1, requests); assertEquals(SetupStep.Location, model.state.step)
        model.locationAccess(true, true); model.locate { Coordinates(26.14, 91.74) }; runCurrent()
        assertTrue(model.takeLocationCompletion()); model.finishDeviceLocation(); runCurrent()
        assertEquals(SetupStep.Done, model.state.step); assertEquals(listOf("ready"), model.state.places.map { it.id })
        assertEquals(1, requests); assertEquals(p, model.state.preferences); assertFalse(settings.locationSkipped("owner"))
    }
    private inner class FakeApi : DiscoveryApi {
        var fail = false
        override suspend fun localities() = listOf(guwahati)
        override suspend fun collections(locality: String) = emptyList<EditorialCollection>()
        override suspend fun places(locality: String, interests: Set<String>, cursor: String?, collection: String?): PlacePage {
            if (fail) throw DiscoveryException(DiscoveryFailure.Network)
            return if (cursor == null) PlacePage(listOf(place("one")), "next") else PlacePage(listOf(place("one"), place("two")), null)
        }
        override suspend fun place(id: String) = this@DiscoveryViewModelTest.place(id)
    }
}
