package com.oddward.app

import androidx.lifecycle.SavedStateHandle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.oddward.app.discovery.*
import com.oddward.app.account.AccountPreferences
import com.oddward.app.account.AccountViewModel
import com.oddward.core.designsystem.OddwardTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SearchJourneyTest {
    @get:Rule val compose = createComposeRule()
    private val catalogue = TestDiscoveryApi()
    private val api = object : SearchApi {
        override suspend fun searchPlaces(query: String, filters: SearchFilters, cursor: String?) = PlacePage(catalogue.places, null)
        override suspend fun searchCollections(query: String, filters: SearchFilters, cursor: String?) = SearchCollectionPage(emptyList())
    }
    private val history = object : SearchHistory {
        override fun read(owner: String) = emptyList<String>()
        override fun write(owner: String, queries: List<String>) {}
        override fun clear(owner: String) {}
    }
    @Test fun startupHeaderRendersOnHomeWithoutRepeatingOnYou() {
        val settings = TestDiscoverySettings().apply { preferences = AccountPreferences(locality_slug = "guwahati", setup_complete = true) }
        val discovery = DiscoveryViewModel(catalogue, settings)
        val search = SearchViewModel(api, history, SavedStateHandle())
        val account = AccountViewModel()
        compose.setContent { OddwardTheme { DiscoveryHost(account, discovery, {}, {}, {}, search) } }
        compose.onNodeWithTag("home-feed").assertIsDisplayed()
        val home = compose.onRoot().captureToImage()
        assertTrue(home.width > 0 && home.height > 0)
        compose.onNodeWithTag("open-search").assertHasClickAction()
        compose.onNodeWithTag("nav-you").performClick()
        val you = compose.onRoot().captureToImage()
        assertTrue(you.width > 0 && you.height > 0)
        compose.onNodeWithTag("open-search").assertDoesNotExist()
        compose.onNodeWithTag("discovery-brand").assertDoesNotExist()
    }
    @Test fun filterCancelDiscardsEditsAndApplyReturnsToRealSearchResults() {
        val model = SearchViewModel(api, history, SavedStateHandle()).apply { bind(null); open() }
        compose.setContent { OddwardTheme {
            val list = rememberLazyListState()
            if (model.state.draft != null) SearchFiltersScreen(model, emptyList())
            else SearchScreen(model, list, false, {}, {}, {})
        } }
        compose.onNodeWithContentDescription("Filters · 0 active").performClick()
        compose.onNodeWithText("Step-free entry observed").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Close filters without applying").performClick()
        compose.runOnIdle { assertTrue(model.state.filters.access.isEmpty()) }
        compose.onNodeWithContentDescription("Filters · 0 active").performClick()
        compose.onNodeWithText("Nature").performScrollTo().performClick()
        compose.onNodeWithText("Show results").assertIsDisplayed().performClick()
        compose.onNodeWithText("River story 1").assertIsDisplayed()
        compose.runOnIdle { assertEquals(setOf("nature"), model.state.filters.interests) }
    }
    @Test fun failedPlacesHaveARetryAndSuccessfulCollectionsRemainVisible() {
        var failing = true
        val fault = object : SearchApi by api {
            override suspend fun searchPlaces(query: String, filters: SearchFilters, cursor: String?): PlacePage {
                if (failing) throw DiscoveryException(DiscoveryFailure.Network)
                return PlacePage(catalogue.places, null)
            }
            override suspend fun searchCollections(query: String, filters: SearchFilters, cursor: String?) = SearchCollectionPage(listOf(
                EditorialCollection("collection", "Small river wonders", "An editorial guide", "guwahati", 6)))
        }
        val model = SearchViewModel(fault, history, SavedStateHandle()).apply { bind(null); open(); submit() }
        compose.setContent { OddwardTheme { SearchScreen(model, rememberLazyListState(), false, {}, {}, {}) } }
        compose.onNodeWithText("Try again").performScrollTo().assertIsEnabled()
        compose.onNodeWithText("Small river wonders").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { failing = false }
        compose.onNodeWithText("Try again").performScrollTo().performClick()
        compose.onNodeWithText("River story 1").performScrollTo().assertIsDisplayed()
    }
    @Test fun readingAResultAndGoingBackKeepsTheQueryAndScrollPosition() {
        val settings = TestDiscoverySettings().apply { preferences = AccountPreferences(locality_slug = "guwahati", setup_complete = true) }
        val discovery = DiscoveryViewModel(catalogue, settings)
        val search = SearchViewModel(api, history, SavedStateHandle())
        val account = AccountViewModel()
        lateinit var activity: ComponentActivity
        compose.setContent {
            activity = LocalActivity.current as ComponentActivity
            OddwardTheme { DiscoveryHost(account, discovery, {}, {}, {}, search) }
        }
        compose.onNodeWithTag("open-search").performClick()
        compose.onNodeWithTag("catalogue-search").performTextInput("river")
        compose.onNodeWithTag("catalogue-search").performImeAction()
        compose.onNodeWithText("River story 4").performScrollTo().performClick()
        compose.onNodeWithText("The story").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("catalogue-search").assertTextEquals("river")
        compose.onNodeWithText("River story 4").assertIsDisplayed()
    }
    @Test fun compactSearchExpandsAndCancelRestoresTheSameControlAtLargeText() {
        val settings = TestDiscoverySettings().apply { preferences = AccountPreferences(locality_slug = "guwahati", setup_complete = true) }
        val discovery = DiscoveryViewModel(catalogue, settings)
        val search = SearchViewModel(api, history, SavedStateHandle())
        val account = AccountViewModel()
        var density = 1f
        compose.setContent {
            val deviceDensity = LocalDensity.current
            density = deviceDensity.density
            CompositionLocalProvider(LocalDensity provides Density(density, 2f)) {
                OddwardTheme { DiscoveryHost(account, discovery, {}, {}, {}, search) }
            }
        }
        compose.onNodeWithTag("discovery-city").assertDoesNotExist()
        compose.onNodeWithContentDescription("Filters").assertDoesNotExist()
        val brand = compose.onNodeWithTag("discovery-brand").fetchSemanticsNode().boundsInRoot
        val button = compose.onNodeWithTag("open-search")
        val compact = button.fetchSemanticsNode().boundsInRoot
        assertTrue("48 dp touch area, allowing pixel rounding: $compact at $density", compact.height + 1f >= 48f * density)
        val glass = compose.onNodeWithTag("search-glass", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(36f * density, glass.width, 1f)
        button.performClick()
        compose.onNodeWithTag("catalogue-search").assertIsDisplayed()
        val expanded = compose.onNodeWithTag("search-glass", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(expanded.width > compact.width)
        assertEquals(compact.right, expanded.right, 1f)
        assertEquals(compact.center.y, expanded.center.y, 1f)
        compose.onNodeWithTag("catalogue-search").performTextInput("river")
        compose.onNodeWithTag("catalogue-search").performImeAction()
        compose.onNodeWithTag("catalogue-search").assertIsNotFocused()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithTag("open-search").assertIsDisplayed()
        assertEquals(brand, compose.onNodeWithTag("discovery-brand").fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { assertFalse(search.state.active) }
    }
    @Test fun oneGlassSurfaceGrowsLeftwardThroughIntermediateWidthsAndReverses() {
        val settings = TestDiscoverySettings().apply { preferences = AccountPreferences(locality_slug = "guwahati", setup_complete = true) }
        val discovery = DiscoveryViewModel(catalogue, settings)
        val search = SearchViewModel(api, history, SavedStateHandle())
        val account = AccountViewModel()
        compose.setContent { OddwardTheme { DiscoveryHost(account, discovery, {}, {}, {}, search) } }
        val source = compose.onNodeWithTag("search-glass", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("open-search").performClick()
        compose.mainClock.advanceTimeBy(80)
        val first = compose.onNodeWithTag("search-glass", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        compose.mainClock.advanceTimeBy(80)
        val second = compose.onNodeWithTag("search-glass", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(first.width > source.width); assertTrue(second.width >= first.width)
        assertEquals(source.right, first.right, 1f); assertEquals(source.right, second.right, 1f)
        compose.onAllNodesWithTag("search-glass", useUnmergedTree = true).assertCountEquals(1)
        compose.mainClock.autoAdvance = true; compose.waitForIdle()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithTag("open-search").assertIsDisplayed()
        val returned = compose.onNodeWithTag("search-glass", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(source, returned)
    }
    @Test fun searchFromHomeOpensACollectionAndBackReturnsToSearch() {
        val settings = TestDiscoverySettings().apply { preferences = AccountPreferences(locality_slug = "guwahati", setup_complete = true) }
        val discovery = DiscoveryViewModel(catalogue, settings)
        val collection = EditorialCollection("guide", "River guide", "An editorial guide", "guwahati", 6)
        val collections = object : SearchApi by api {
            override suspend fun searchCollections(query: String, filters: SearchFilters, cursor: String?) = SearchCollectionPage(listOf(collection))
        }
        val search = SearchViewModel(collections, history, SavedStateHandle())
        val account = AccountViewModel()
        lateinit var activity: ComponentActivity
        compose.setContent {
            activity = LocalActivity.current as ComponentActivity
            OddwardTheme { DiscoveryHost(account, discovery, {}, {}, {}, search) }
        }
        compose.onNodeWithTag("open-search").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithTag("nav-home").assertIsSelected()
        compose.onNodeWithTag("open-search").performClick()
        compose.onNodeWithText("Browse all places").performScrollTo().performClick()
        compose.onNodeWithTag("search-results").performScrollToNode(hasText("River guide"))
        compose.onNodeWithText("River guide").performClick()
        compose.onNodeWithTag("home-feed").assertIsDisplayed()
        compose.onNodeWithText("River guide").assertIsDisplayed()
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("catalogue-search").assertIsDisplayed()
        compose.onNodeWithTag("search-results").performScrollToNode(hasText("River guide"))
        compose.onNodeWithText("River guide").assertIsDisplayed()
    }
}
