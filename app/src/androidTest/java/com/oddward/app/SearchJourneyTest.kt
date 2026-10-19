package com.oddward.app

import androidx.lifecycle.SavedStateHandle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity

import androidx.compose.foundation.lazy.rememberLazyListState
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
        compose.onNodeWithText("Courtyards, odd museums, stories…").performScrollTo().performClick()
        compose.onNodeWithTag("catalogue-search").performTextInput("river")
        compose.onNodeWithTag("catalogue-search").performImeAction()
        compose.onNodeWithText("River story 4").performScrollTo().performClick()
        compose.onNodeWithText("The story").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("catalogue-search").assertTextEquals("river")
        compose.onNodeWithText("River story 4").assertIsDisplayed()
    }
}
