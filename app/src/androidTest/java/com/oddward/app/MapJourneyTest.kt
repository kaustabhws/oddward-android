package com.oddward.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.oddward.app.discovery.*
import com.oddward.core.designsystem.OddwardTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.Before
import androidx.test.platform.app.InstrumentationRegistry
import androidx.core.content.edit
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.CompletableDeferred

class MapJourneyTest {
    @get:Rule val compose = createComposeRule()
    @Before fun resetMapStyle() {
        InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("map_preferences", android.content.Context.MODE_PRIVATE)
            .edit { clear() }
    }
    private val place = Place("map-place", "River courtyard", "An original story", "histories", "guwahati", "Guwahati",
        location = PublicLocation(26.18,91.75,"public_approximate"))
    private val api=object:MapApi {
        override suspend fun map(area:MapArea,filters:SearchFilters)=MapPage(listOf(MapCell("0:0",26.18,91.75,1,place)))
        override suspend fun mapPlaces(area:MapArea,filters:SearchFilters,cursor:String?)=PlacePage(listOf(place),null)
    }
    @Test fun preloadedMapCanOpenComposeAttributionWithoutANativePlugin() {
        org.junit.Assume.assumeTrue(BuildConfig.MAPBOX_ACCESS_TOKEN.startsWith("pk."))
        val model=MapViewModel(api);model.bind(null,null)
        var active by mutableStateOf(false)
        compose.setContent { OddwardTheme { MapScreen(model,false,{}, {},active=active) } }
        compose.waitForIdle()
        compose.runOnIdle { active=true }
        compose.onNodeWithContentDescription("Map credits and privacy choices").performClick()
        compose.onNode(isDialog()).assertExists()
    }
    @Test fun accessibleListOpensTheSameStoryAndFiltersKeepTheirDraftUntilApplied() {
        val model=MapViewModel(api);model.bind(null,null);model.idle(MapArea(91.0,26.0,92.0,27.0,12),MapCamera())
        var opened:String?=null
        compose.setContent { OddwardTheme {
            model.state.draft?.let { CatalogueFilters(it,emptyList(),model::draft,model::dismissFilters,model::resetDraft,model::applyFilters) }
                ?: MapScreen(model,false,{}, { opened=it })
        } }
        compose.onNodeWithText("List view").performClick()
        compose.onNodeWithText("River courtyard").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("map-place",opened) }
        compose.onNodeWithContentDescription("Close places drawer").performClick()
        compose.onNodeWithText("Filters").performClick()
        compose.onNodeWithText("Nature").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Close filters without applying").performClick()
        compose.runOnIdle { assertTrue(model.state.filters.interests.isEmpty()) }
        compose.onNodeWithText("Filters").performClick()
        compose.onNodeWithText("Nature").performScrollTo().performClick()
        compose.onNodeWithText("Show results").performClick()
        compose.runOnIdle { assertEquals(setOf("nature"),model.state.filters.interests) }
        compose.onNodeWithText("List view").performClick()
        compose.onNodeWithText("River courtyard").assertIsDisplayed()
    }
    @Test fun distanceSurfaceExpandsFromItsOwnAnchorAndSelectsTwentyFiveDirectly() {
        val model=MapViewModel(api); model.bind(null,null); model.idle(MapArea(91.0,26.0,92.0,27.0,12),MapCamera())
        compose.setContent { OddwardTheme { MapScreen(model,false,{}, {}) } }
        val before=compose.onNodeWithTag("map-distance").fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance=false
        compose.onNodeWithText("5 km").performClick()
        compose.mainClock.advanceTimeBy(80)
        val during=compose.onNodeWithTag("map-distance").fetchSemanticsNode().boundsInRoot
        assertTrue(during.width>before.width);assertTrue(during.height>before.height)
        assertEquals(before.right,during.right,1f);assertEquals(before.top,during.top,1f)
        compose.mainClock.autoAdvance=true;compose.waitForIdle()
        compose.onNodeWithText("25 km").performClick()
        compose.onNodeWithText("Distance from map center").assertDoesNotExist()
        compose.runOnIdle { assertEquals(25,model.state.loaded?.radiusKm) }
        val after=compose.onNodeWithTag("map-distance").fetchSemanticsNode().boundsInRoot
        assertEquals(before.right,after.right,1f); assertEquals(before.top,after.top,1f)
        compose.onNodeWithContentDescription("Satellite map").performClick()
        compose.onNodeWithContentDescription("Street map").assertIsDisplayed()
    }

    @Test fun drawerKeepsOneHeightThroughRepeatedEndOfListOverscroll() {
        val many = (1..40).map { place.copy(id = "place-$it", title = "Courtyard $it") }
        val manyApi = object : MapApi by api {
            override suspend fun mapPlaces(area: MapArea, filters: SearchFilters, cursor: String?) = PlacePage(many, null)
        }
        val model = MapViewModel(manyApi)
        model.bind(null, null); model.idle(MapArea(91.0, 26.0, 92.0, 27.0, 12), MapCamera())
        compose.setContent { OddwardTheme { MapPlacesDrawer(model, {}) } }
        compose.waitForIdle()
        val bounds = compose.onNodeWithTag("map-places-drawer").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("map-places-list").performScrollToIndex(39)
        repeat(6) {
            compose.onNodeWithTag("map-places-list").performTouchInput { swipeUp() }
            compose.waitForIdle()
            assertEquals(bounds, compose.onNodeWithTag("map-places-drawer").fetchSemanticsNode().boundsInRoot)
            compose.onNodeWithText("Courtyard 40").assertIsDisplayed()
        }
        compose.onNodeWithTag("map-places-list").performScrollToIndex(0)
        assertEquals(bounds, compose.onNodeWithTag("map-places-drawer").fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithText("Courtyard 1").assertIsDisplayed()
    }

    @Test fun emptyDrawerWrapsItsContentAndWideningReturnsToTheMap() {
        val response = CompletableDeferred<PlacePage>()
        val emptyApi = object : MapApi {
            override suspend fun map(area: MapArea, filters: SearchFilters) = MapPage(emptyList())
            override suspend fun mapPlaces(area: MapArea, filters: SearchFilters, cursor: String?) = response.await()
        }
        val model = MapViewModel(emptyApi); model.bind(null, null)
        model.idle(MapArea(91.0, 26.0, 92.0, 27.0, 9), MapCamera()); model.showList()
        var windowHeight = 0
        compose.setContent { windowHeight = LocalWindowInfo.current.containerSize.height; OddwardTheme {
            if (model.state.list) MapPlacesDrawer(model, {})
        } }
        compose.onNodeWithTag("map-list-empty").assertDoesNotExist()
        compose.runOnIdle { response.complete(PlacePage(emptyList(), null)) }
        compose.onNodeWithTag("map-list-empty").assertIsDisplayed()
        val bounds = compose.onNodeWithTag("map-places-drawer").fetchSemanticsNode().boundsInRoot
        assertTrue("Empty drawer must not reserve the full result-list height", bounds.height < windowHeight * .65f)
        compose.onNodeWithText("Explore wider area").assertIsDisplayed().performClick()
        compose.onNodeWithTag("map-places-drawer").assertDoesNotExist()
        compose.runOnIdle { assertEquals(7.5, model.state.camera.zoom, 0.0) }
    }

    @Test fun listFailureIsNotShownAsAnEmptyAreaAndRetryCanRecover() {
        var fail = true
        val emptyApi = object : MapApi {
            override suspend fun map(area: MapArea, filters: SearchFilters) = MapPage(emptyList())
            override suspend fun mapPlaces(area: MapArea, filters: SearchFilters, cursor: String?): PlacePage {
                if (fail) throw DiscoveryException(DiscoveryFailure.Network)
                return PlacePage(emptyList(), null)
            }
        }
        val model = MapViewModel(emptyApi); model.bind(null, null)
        model.idle(MapArea(91.0, 26.0, 92.0, 27.0, 9), MapCamera()); model.showList()
        compose.setContent { OddwardTheme { if (model.state.list) MapPlacesDrawer(model, {}) } }
        compose.onNodeWithTag("map-list-empty").assertDoesNotExist()
        compose.onNodeWithText("Try again").assertIsDisplayed()
        compose.runOnIdle { fail = false }
        compose.onNodeWithText("Try again").performClick()
        compose.onNodeWithTag("map-list-empty").assertIsDisplayed()
        compose.onNodeWithText("Change filters").performClick()
        compose.runOnIdle { assertNotNull(model.state.draft); assertFalse(model.state.list) }
    }

}
