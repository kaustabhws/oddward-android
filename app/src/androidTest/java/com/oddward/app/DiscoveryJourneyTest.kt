package com.oddward.app

import androidx.compose.ui.test.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import kotlin.math.abs
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import com.oddward.app.account.AccountViewModel
import com.oddward.app.account.AccountPreferences
import com.oddward.app.account.*
import kotlinx.coroutines.CompletableDeferred
import com.oddward.app.discovery.*
import com.oddward.core.designsystem.OddwardTheme
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class DiscoveryJourneyTest {
    @get:Rule val compose = createComposeRule()
    @Before fun reset() = clearDiscoverySettings()
    @Test fun heldSelectionMagnifiesWhileOuterDockAndAddKeepTheirBounds() {
        var tab by androidx.compose.runtime.mutableStateOf(MainTab.Home)
        compose.setContent { OddwardTheme {
            com.oddward.core.designsystem.glass.GlassScene(background = {}, controls = {
                DiscoveryDock(tab, false, { tab = it }, {}, Modifier.align(Alignment.Center))
            })
        } }
        val before = compose.onNodeWithTag("nav-home").fetchSemanticsNode().boundsInRoot
        val dock = compose.onNodeWithTag("main-nav-pill").fetchSemanticsNode().boundsInRoot
        val add = compose.onNodeWithTag("add-nav-pill").fetchSemanticsNode().boundsInRoot
        val idlePixels = compose.onRoot().captureToImage().toPixelMap()
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { down(before.center) }
        compose.mainClock.advanceTimeBy(240)
        val pressed = compose.onNodeWithTag("nav-home").fetchSemanticsNode().boundsInRoot
        assertTrue(pressed.width > before.width * 1.05f)
        // Rendered pixels, not layout bounds: a clipped lens previously passed the geometry checks.
        val heldPixels = compose.onRoot().captureToImage().toPixelMap()
        var changedAboveBar = 0
        for (y in dock.top.toInt() - 8 until dock.top.toInt() - 2) {
            for (x in before.center.x.toInt() - 12..before.center.x.toInt() + 12) {
                val idle = idlePixels[x, y]; val held = heldPixels[x, y]
                if (abs(idle.red - held.red) + abs(idle.green - held.green) + abs(idle.blue - held.blue) > .03f) changedAboveBar++
            }
        }
        assertTrue("Pressed lens must draw above the outer capsule", changedAboveBar > 3)
        assertEquals(dock, compose.onNodeWithTag("main-nav-pill").fetchSemanticsNode().boundsInRoot)
        assertEquals(add, compose.onNodeWithTag("add-nav-pill").fetchSemanticsNode().boundsInRoot)
        val saved = compose.onNodeWithTag("nav-saved").fetchSemanticsNode().boundsInRoot.center
        compose.onRoot().performTouchInput { moveTo(saved, delayMillis = 200) }
        compose.mainClock.advanceTimeBy(120)
        assertEquals(dock, compose.onNodeWithTag("main-nav-pill").fetchSemanticsNode().boundsInRoot)
        assertEquals(add, compose.onNodeWithTag("add-nav-pill").fetchSemanticsNode().boundsInRoot)
        compose.onRoot().performTouchInput { cancel() }
        compose.mainClock.advanceTimeBy(1600)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("nav-home").assertIsSelected()
        assertEquals(before.width, compose.onNodeWithTag("nav-home").fetchSemanticsNode().boundsInRoot.width, 1f)
        assertEquals(dock, compose.onNodeWithTag("main-nav-pill").fetchSemanticsNode().boundsInRoot)
    }
    @Test fun cachedAccountOpensHomeBeforeServerValidationAndRevocationRemovesItsData() {
        var identity: AuthIdentity? = AuthIdentity("cached-owner", "fixture@example.com", true)
        val auth = object : AuthGateway by UnavailableAuth {
            override fun current() = identity
            override suspend fun signOut() { identity = null }
        }
        val stored = Account("11111111-1111-4111-8111-111111111111", "Cached Walker", "2026-10-18T00:00:00Z", 2,
            AccountPolicies("v1", "v1"), AccountPreferences(locality_slug = "guwahati", setup_complete = true))
        var snapshot: Account? = stored
        val cache = object : AccountCache {
            override fun load(uid: String) = snapshot
            override fun save(uid: String, account: Account) { snapshot = account }
            override fun clear() { snapshot = null }
        }
        val gate = CompletableDeferred<Unit>()
        val api = object : AccountApi by UnavailableApi {
            override suspend fun config() = AccountConfig("v1", "v1", "https://example.com/terms", "https://example.com/community", "https://example.com/privacy")
            override suspend fun get(): Account { gate.await(); throw AccountException(AccountFailure.InvalidSession) }
        }
        val account = AccountViewModel(auth, api, cache); val discovery = testDiscovery()
        compose.setContent { OddwardTheme { OddwardApp(account, discovery) } }
        compose.onNodeWithTag("home-feed").assertIsDisplayed()
        compose.onNodeWithTag("account-startup").assertDoesNotExist()
        compose.onNodeWithTag("nav-you").performClick()
        compose.onNodeWithText("CACHED WALKER").assertIsDisplayed()
        compose.onNodeWithText("Edit public name").assertIsNotEnabled()
        compose.runOnIdle { gate.complete(Unit) }
        compose.onNodeWithText("CACHED WALKER").assertDoesNotExist()
        compose.runOnIdle { assertNull(snapshot); assertNull(identity); assertNull(account.state.account) }
    }
    @Test fun guestCanSkipLocationReadAStoryAndReturnToTheSameFeed() {
        val settings = TestDiscoverySettings(); val model = DiscoveryViewModel(TestDiscoveryApi(), settings)
        val account = AccountViewModel()
        lateinit var activity: ComponentActivity
        compose.setContent { activity = LocalActivity.current as ComponentActivity; OddwardTheme { OddwardApp(account, model) } }
        compose.onNodeWithText("Browse as a guest").performScrollTo().performClick()
        compose.onNodeWithTag("interest-histories").performScrollTo().performClick()
        compose.onNodeWithText("Continue · 1 chosen").performScrollTo().performClick()
        compose.onNodeWithText("Find the unusual, nearby.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Not now · explore Guwahati").assertDoesNotExist()
        compose.onNodeWithText("Start exploring").performClick()
        compose.runOnIdle { assertEquals(AccountPreferences(listOf("histories"), "guwahati", true), settings.preferences) }
        compose.onNodeWithTag("place-8aa00000-0000-4000-8000-000000000001").performScrollTo().performClick()
        compose.onNodeWithText("The story").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("An original story for this UI test.").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("main-nav-pill").assertIsDisplayed()
        compose.onNodeWithTag("nav-you").performClick()
        compose.onNodeWithText("Your kind of wandering.").assertIsDisplayed()
    }
    @Test fun scrollingShrinksBothPillsKeepsFourIconsAndExpandsOnTheWayBack() {
        val settings = TestDiscoverySettings().apply { preferences = AccountPreferences(locality_slug = "guwahati", setup_complete = true) }
        val model = DiscoveryViewModel(TestDiscoveryApi(), settings); val account = AccountViewModel()
        compose.setContent { OddwardTheme { DiscoveryHost(account, model, {}, {}, {}) } }
        val expanded = compose.onNodeWithTag("main-nav-pill").fetchSemanticsNode().boundsInRoot.width
        compose.onNodeWithTag("home-feed").performTouchInput { swipeUp() }
        compose.waitForIdle()
        val compact = compose.onNodeWithTag("main-nav-pill").fetchSemanticsNode().boundsInRoot.width
        assertTrue(compact < expanded)
        listOf("home", "map", "saved", "you").forEach { compose.onNodeWithTag("nav-$it").assertIsDisplayed().assertHasClickAction() }
        compose.onNodeWithText("Home").assertDoesNotExist()
        val main = compose.onNodeWithTag("main-nav-pill").fetchSemanticsNode().boundsInRoot
        val add = compose.onNodeWithTag("add-nav-pill").fetchSemanticsNode().boundsInRoot
        assertTrue(add.left > main.right)
        compose.onNodeWithTag("home-feed").performTouchInput { swipeDown() }
        compose.onNodeWithText("Home").assertIsDisplayed()
        compose.onNodeWithTag("add-nav-pill").performClick()
        compose.onNodeWithText("Something worth sharing?").assertIsDisplayed()
    }
    @Test fun selectedPuckNavigatesOnlyOnReleaseAndCancelledDragsStayOnTheCurrentTab() {
        val settings = TestDiscoverySettings().apply { preferences = AccountPreferences(setup_complete = true) }
        val model = DiscoveryViewModel(TestDiscoveryApi(), settings)
        val account = AccountViewModel()
        compose.setContent { OddwardTheme { DiscoveryHost(account, model, {}, {}, {}) } }
        compose.onNodeWithTag("nav-home").assertIsSelected()
        val home = compose.onNodeWithTag("nav-home").fetchSemanticsNode().boundsInRoot.center
        val map = compose.onNodeWithTag("nav-map").fetchSemanticsNode().boundsInRoot.center
        compose.onRoot().performTouchInput { down(home); moveTo(map, delayMillis = 200) }
        compose.runOnIdle { assertEquals(MainTab.Home, model.state.tab) }
        compose.onRoot().performTouchInput { up() }
        compose.onNodeWithTag("nav-map").assertIsSelected()
        val selected = compose.onNodeWithTag("nav-map").fetchSemanticsNode().boundsInRoot.center
        val saved = compose.onNodeWithTag("nav-saved").fetchSemanticsNode().boundsInRoot.center
        compose.onRoot().performTouchInput { down(selected); moveTo(saved, delayMillis = 200); cancel() }
        compose.onNodeWithTag("nav-map").assertIsSelected()
        compose.onRoot().performTouchInput { down(selected); moveTo(Offset(saved.x, selected.y - 150f), delayMillis = 200); up() }
        compose.onNodeWithTag("nav-map").assertIsSelected()
    }
    @Test fun onlyHomeHasTheSearchHeaderAndReturningKeepsItsPosition() {
        val settings = TestDiscoverySettings().apply { preferences = AccountPreferences(listOf("histories"), "guwahati", true) }
        val model = DiscoveryViewModel(TestDiscoveryApi(), settings)
        val account = AccountViewModel()
        compose.setContent { OddwardTheme { DiscoveryHost(account, model, {}, {}, {}) } }
        compose.onNodeWithText("All curiosities").assertIsSelected()
        val brand = compose.onNodeWithTag("discovery-brand").fetchSemanticsNode().boundsInRoot
        val search = compose.onNodeWithTag("open-search").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("nav-you").performClick()
        compose.onNodeWithTag("discovery-brand").assertDoesNotExist()
        compose.onNodeWithTag("open-search").assertDoesNotExist()
        compose.onNodeWithTag("nav-saved").performClick()
        compose.onNodeWithTag("open-search").assertDoesNotExist()
        compose.onNodeWithTag("nav-home").performClick()
        assertEquals(brand, compose.onNodeWithTag("discovery-brand").fetchSemanticsNode().boundsInRoot)
        assertEquals(search, compose.onNodeWithTag("open-search").fetchSemanticsNode().boundsInRoot)
    }
    @Test fun locationActionsStayPinnedAtLargeTextAndGrantedPreferencesDoNotRepeatOnboarding() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                OddwardTheme {
                    LocationScreen(DiscoveryState(preferences = AccountPreferences(setup_complete = true), locationGranted = true, locationEnabled = true),
                        false, false, {}, {}, {}, {}, {})
                }
            }
        }
        compose.onNodeWithText("Allow location access").assertDoesNotExist()
        compose.onNodeWithText("Start exploring").assertDoesNotExist()
        compose.onNodeWithText("Refresh my city").assertIsDisplayed()
        val before = compose.onNodeWithTag("location-access-action").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("location-explanation").performTouchInput { swipeUp() }
        assertEquals(before, compose.onNodeWithTag("location-access-action").fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithText("Done").assertIsDisplayed()
    }
    @Test fun locationDotStaysFixedWhileItsRipplesAnimate() {
        compose.setContent { OddwardTheme { LocationScreen(DiscoveryState(), false, false, {}, {}, {}, {}, {}) } }
        compose.mainClock.autoAdvance = false
        val before = compose.onNodeWithTag("location-dot", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        compose.mainClock.advanceTimeBy(700)
        assertEquals(before, compose.onNodeWithTag("location-dot", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot)
        compose.mainClock.autoAdvance = true
    }

    @Test fun plainCardBadgesStayNonInteractiveAndGlassFiltersKeepTheirSelectionSemantics() {
        val settings = TestDiscoverySettings().apply { preferences = AccountPreferences(setup_complete = true) }
        val model = DiscoveryViewModel(TestDiscoveryApi(), settings)
        val account = AccountViewModel()
        compose.setContent { OddwardTheme { DiscoveryHost(account, model, {}, {}, {}) } }
        compose.onNodeWithTag("filter-all").assertIsSelected().assertHasClickAction()
        compose.onNodeWithTag("filter-architecture").performClick().assertIsSelected()
        compose.onNodeWithTag("filter-all").assertIsNotSelected()
        compose.onNodeWithTag("category-8aa00000-0000-4000-8000-000000000001", useUnmergedTree = true)
            .assert(androidx.compose.ui.test.SemanticsMatcher.keyNotDefined(androidx.compose.ui.semantics.SemanticsActions.OnClick))
        compose.runOnIdle { assertEquals("architecture", model.state.feedInterest); assertTrue(model.state.preferences.interests.isEmpty()) }
    }
    @Test fun illustrationSharesTheSafeBackRowAndDirectionsSitsAtTheBottomRight() {
        val place = TestDiscoveryApi().places.first()
        val model = testDiscovery()
        var safeTop = 0; var safeBottom = 0
        compose.setContent {
            val density = LocalDensity.current
            safeTop = WindowInsets.safeDrawing.getTop(density)
            safeBottom = WindowInsets.safeDrawing.getBottom(density)
            OddwardTheme { PlaceDetailScreen(DiscoveryState(detailId = place.id, detail = place, step = SetupStep.Done), model) }
        }
        val back = compose.onNodeWithTag("detail-back").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val badge = compose.onNodeWithTag("detail-illustration").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(back.top >= safeTop); assertTrue(badge.top >= safeTop)
        assertTrue(abs(back.center.y - badge.center.y) <= 1f)
        assertTrue(badge.left > back.right)
        val action = compose.onNodeWithTag("directions-action").assertIsDisplayed().assertHasClickAction().fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(action.center.x > root.center.x)
        assertTrue(action.bottom <= root.bottom - safeBottom + 1f)
        assertTrue(action.top > root.center.y)
    }

    @Test fun solidDirectionsPillCollapsesOnScrollAndExpandsAgainWithoutMovingItsRightEdge() {
        val place = TestDiscoveryApi().places.first()
        val model = testDiscovery()
        compose.setContent {
            OddwardTheme { PlaceDetailScreen(DiscoveryState(detailId = place.id, detail = place, step = SetupStep.Done), model) }
        }
        val expanded = compose.onNodeWithTag("directions-action").assertIsDisplayed().assertHasClickAction().fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText("Directions", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("place-detail-scroll").performTouchInput { swipeUp() }
        compose.waitForIdle()
        val compact = compose.onNodeWithTag("directions-action").assertIsDisplayed().assertHasClickAction().fetchSemanticsNode().boundsInRoot
        assertTrue(compact.width < expanded.width)
        assertTrue(abs(compact.right - expanded.right) <= 1f)
        assertTrue(abs(compact.bottom - expanded.bottom) <= 1f)
        compose.onNodeWithText("Directions", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Directions").assertHasClickAction()
        compose.onNodeWithTag("place-detail-scroll").performTouchInput { swipeDown() }
        compose.onNodeWithText("Directions", useUnmergedTree = true).assertIsDisplayed()
        assertTrue(abs(compose.onNodeWithTag("directions-action").fetchSemanticsNode().boundsInRoot.width - expanded.width) <= 1f)
    }

    @Test fun returningAccountLocationPromptKeepsSavedInterestsAndCanContinueDuringDetection() {
        var continued = false
        val state = DiscoveryState(preferences = AccountPreferences(listOf("nature"), "guwahati", true),
            interests = setOf("nature"), step = SetupStep.Location, locationOnboarding = true, locationBusy = true)
        compose.setContent { OddwardTheme { LocationScreen(state, false, false, {}, { continued = true }, {}, {}, {}) } }
        compose.onNodeWithText("Find the unusual, nearby.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Start exploring").assertIsEnabled().performClick()
        compose.runOnIdle { assertTrue(continued) }
        compose.onNodeWithText("Done").assertDoesNotExist()
    }
    @Test fun locationChoiceSurvivesSettingsRecreationWithoutCrossingGuestOrAccountBoundaries() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = LocalDiscoverySettings(context)
        assertFalse(settings.locationSkipped("owner")); assertFalse(settings.locationSkipped(null))
        settings.setLocationSkipped("owner", true)
        val restored = LocalDiscoverySettings(context)
        assertTrue(restored.locationSkipped("owner")); assertFalse(restored.locationSkipped("other-owner"))
        assertFalse(restored.locationSkipped(null))
        restored.setLocationSkipped(null, true)
        assertFalse(restored.locationSkipped("guest"))
        restored.setLocationSkipped("owner", false)
        assertFalse(LocalDiscoverySettings(context).locationSkipped("owner"))
    }
    @Test fun savingHasExplicitDisabledStatesInLocationSetup() {
        val state = DiscoveryState(locationOnboarding = true)
        compose.setContent { OddwardTheme { LocationScreen(state, true, false, {}, {}, {}, {}, {}) } }
        compose.onNodeWithText("Saving your choices…").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Back").assertIsNotEnabled()

    }

    @Test fun anUnconfirmedSessionShowsCheckingAndAnActionableRetryInsteadOfPretendingToSave() {
        var retried = false
        compose.setContent { OddwardTheme { LocationScreen(DiscoveryState(locationOnboarding = true), false, false,
            {}, {}, {}, {}, {}, waitingForSession = true, onRetrySession = { retried = true }) } }
        compose.onNodeWithText("Checking your account…").assertIsNotEnabled()
        compose.onNodeWithText("Allow location access").assertIsEnabled()
        compose.onNodeWithText("Try again").performClick()
        compose.runOnIdle { assertTrue(retried) }
    }

}
