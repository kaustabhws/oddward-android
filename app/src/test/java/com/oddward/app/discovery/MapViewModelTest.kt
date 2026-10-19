package com.oddward.app.discovery

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MapViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val area = MapArea(91.0, 26.0, 92.0, 27.0, 12, radiusKm = 5)
    private val camera = MapCamera(zoom = 12.0)
    private val place = Place("first", "River courtyard", "A story", "histories", "guwahati", "Guwahati", location = PublicLocation(26.18,91.75,"public_approximate"))
    private open inner class Api : MapApi {
        val calls = mutableListOf<Pair<MapArea, SearchFilters>>()
        var fail: DiscoveryFailure? = null
        override suspend fun map(area: MapArea, filters: SearchFilters): MapPage {
            calls += area to filters; fail?.let { throw DiscoveryException(it, 2) }
            return MapPage(listOf(MapCell("0:0",26.18,91.75,1,place)))
        }
        override suspend fun mapPlaces(area: MapArea, filters: SearchFilters, cursor: String?) =
            if (cursor == null) PlacePage(listOf(place), "next") else PlacePage(listOf(place, place.copy(id="second")), null)
    }
    @Before fun before() { Dispatchers.setMain(dispatcher) }
    @After fun after() { Dispatchers.resetMain() }
    @Test fun movingTheCameraNeverContinuouslyQueriesAndMapAndListShareAnAppliedArea() = runTest(dispatcher) {
        val api=Api(); val model=MapViewModel(api); model.bind(null,null); model.idle(area,camera); runCurrent()
        assertEquals(1,api.calls.size); assertEquals("all",api.calls.single().second.locality)
        val moved=area.copy(west=90.0); model.idle(moved,camera); model.idle(moved,camera); runCurrent()
        assertEquals(1,api.calls.size); assertTrue(model.state.moved); assertEquals(area,model.state.loaded)
        model.searchArea(); runCurrent(); assertEquals(moved,model.state.loaded); assertEquals(moved,api.calls.last().first)
        model.radius(25);runCurrent();assertEquals(25,model.state.loaded?.radiusKm)
        assertEquals("25000",model.state.loaded?.parameters(SearchFilters())?.get("radius_m"))
        model.more(); runCurrent(); assertEquals(listOf("first","second"),model.state.places.map { it.id }); assertNull(model.state.cursor)
    }
    @Test fun cancelledAreaAndAccountResponsesCannotReplaceCurrentResults() = runTest(dispatcher) {
        val gate=CompletableDeferred<Unit>()
        val api=object:Api() {
            override suspend fun map(area:MapArea,filters:SearchFilters):MapPage {
                if(area.west==91.0) withContext(NonCancellable){ gate.await() }
                return MapPage(listOf(MapCell(area.west.toString(),26.0,91.0,2,null)))
            }
        }
        val model=MapViewModel(api); model.bind("a",null); model.idle(area,camera); runCurrent()
        model.idle(area.copy(west=90.0),camera); model.searchArea(); runCurrent(); gate.complete(Unit); runCurrent()
        assertEquals("90.0",model.state.cells.single().key)
        model.bind("b",null); assertTrue(model.state.cells.isEmpty()); assertNull(model.state.position); assertNull(model.state.loaded)
    }
    @Test fun filtersHaveDraftCancelAndApplyWithoutLosingCamera() = runTest(dispatcher) {
        val api=Api(); val model=MapViewModel(api);model.bind(null,null);model.idle(area,camera);runCurrent()
        model.editFilters();model.draft(SearchFilters(fee="free"));model.dismissFilters();assertEquals(SearchFilters(),model.state.filters)
        model.editFilters();model.draft(SearchFilters(interests=setOf("nature")));model.applyFilters();runCurrent()
        assertEquals(setOf("nature"),api.calls.last().second.interests);assertEquals(camera,model.state.camera);assertNull(model.state.draft)
    }
    @Test fun failedMapKeepsSuccessfulListAndRateLimitBlocksRetriesUntilCooldown() = runTest(dispatcher) {
        val api=Api().apply{fail=DiscoveryFailure.RateLimited};val model=MapViewModel(api);model.bind(null,null);model.idle(area,camera);runCurrent()
        assertEquals(1,model.state.places.size);assertEquals(DiscoveryFailure.RateLimited,model.state.failure);assertEquals(2,model.state.retrySeconds)
        model.searchArea();runCurrent();assertEquals(1,api.calls.size)
        advanceTimeBy(2000);runCurrent();api.fail=null;model.searchArea();runCurrent();assertNull(model.state.failure);assertEquals(2,api.calls.size)
    }
    @Test fun interruptedFirstLoadResumesOnReturnAndLocationIsOnlyEphemeral() = runTest(dispatcher) {
        val gate=CompletableDeferred<Unit>();var slow=true
        val api=object:Api(){override suspend fun map(area:MapArea,filters:SearchFilters):MapPage{if(slow)gate.await();return super.map(area,filters)}}
        val model=MapViewModel(api);model.bind(null,null);model.idle(area,camera);runCurrent();model.stop();slow=false;model.resume();runCurrent()
        assertFalse(model.state.loading);assertEquals(1,model.state.cells.size)
        model.locate{Coordinates(26.1,91.7)};runCurrent();assertNotNull(model.state.position);assertEquals(1,model.state.cameraRequest)
        model.clearLocation();assertNull(model.state.position);assertFalse(model.state.locating)
        model.locate{null};runCurrent();assertTrue(model.state.locationFailed)
        model.clear();assertEquals(MapState(),model.state)
    }
    @Test fun invalidBoundsAreRejectedAndDistanceHandlesDateLineWithoutClaimingRouteTime() {
        assertTrue(MapArea(170.0,-10.0,-170.0,10.0,2).valid())
        assertFalse(area.copy(west=Double.NaN).valid());assertFalse(area.copy(north=91.0).valid());assertFalse(area.copy(east=area.west).valid())
        assertEquals(22239.0,straightLineMeters(Coordinates(0.0,179.9),PublicLocation(0.0,-179.9,"public_approximate")),2.0)
    }
    @Test fun preciseViewportIsRoundedOutwardAndStillHandlesDateLineAndMercatorEdges() {
        val rounded=catalogueViewport(91.74123,26.17123,91.76812,26.19987,16)
        assertEquals(MapArea(91.741,26.171,91.769,26.2,16),rounded);assertTrue(rounded.valid())
        val edge=catalogueViewport(179.99994,-85.05112,-179.99994,85.05112,22)
        assertTrue(edge.valid());assertEquals(179.999,edge.west,0.0);assertEquals(-179.999,edge.east,0.0)
        assertEquals(-85.051129,edge.south,0.0);assertEquals(85.051129,edge.north,0.0)
    }
    @Test fun clusterAndRecenterSearchOnceAfterArrivingAndCoincidentPointsHaveAListExit() = runTest(dispatcher) {
        var slow=true
        val api=object:Api(){override suspend fun map(area:MapArea,filters:SearchFilters):MapPage{if(slow)delay(1000);return super.map(area,filters)}}
        val model=MapViewModel(api);model.bind(null,null);model.idle(area,camera);runCurrent();assertTrue(model.state.loading)
        model.zoom(MapCell("group",26.2,91.8,4,null));assertEquals(0,api.calls.size);slow=false
        model.idle(area.copy(zoom=14),MapCamera(26.2,91.8,14.0));runCurrent();assertEquals(1,api.calls.size)
        model.locate{Coordinates(26.1,179.9)};runCurrent()
        model.idle(MapArea(179.0,26.0,-179.0,26.2,9),MapCamera(26.1,-180.1,9.5));runCurrent();assertEquals(2,api.calls.size)
        model.idle(area.copy(zoom=22),camera.copy(zoom=22.0));runCurrent()
        model.zoom(MapCell("same-point",26.1,91.8,4,null));assertTrue(model.state.list)
    }
    @Test fun directRadiusSelectionRejectsInvalidValuesAndDoesNotRepeatTheSameRequest() = runTest(dispatcher) {
        val api=Api(); val model=MapViewModel(api); model.bind(null,null); model.idle(area,camera); runCurrent()
        model.radius(25); runCurrent(); assertEquals(25,model.state.loaded?.radiusKm); assertEquals(2,api.calls.size)
        model.radius(25); model.radius(-1); model.radius(500); runCurrent(); assertEquals(2,api.calls.size)
        model.radius(null); runCurrent(); assertNull(model.state.loaded?.radiusKm); assertEquals(3,api.calls.size)
    }
    @Test fun tabPauseKeepsModeCameraAndOneShotLocationButBackgroundCancelsIt() = runTest(dispatcher) {
        val api=Api(); val model=MapViewModel(api); model.bind(null,null); model.satellite(true)
        model.locate { delay(100); Coordinates(26.2,91.8) }; runCurrent(); model.stop(cancelLocation=false)
        advanceTimeBy(100); runCurrent(); assertTrue(model.state.satellite); assertEquals(26.2,model.state.camera.latitude,0.0)
        assertNotNull(model.state.position); assertTrue(api.calls.isEmpty())
        model.locate { delay(100); Coordinates(27.0,92.0) }; runCurrent(); model.stop(); model.clearLocation()
        advanceTimeBy(100); runCurrent(); assertNull(model.state.position); assertFalse(model.state.locating)
        model.resume(); assertTrue(model.state.satellite)
    }

    @Test fun pinchZoomSeparatesClustersWithoutATapAndDebouncesIntermediateLevels() = runTest(dispatcher) {
        val api=object:Api() {
            override suspend fun map(area:MapArea,filters:SearchFilters):MapPage {
                super.map(area,filters)
                return if(area.zoom<14) MapPage(listOf(MapCell("group",26.18,91.75,3,null)))
                else MapPage((1..3).map { MapCell("$it",26.18+it*.001,91.75,1,place.copy(id="$it")) })
            }
        }
        val model=MapViewModel(api);model.bind(null,null);model.idle(area,camera);runCurrent()
        assertEquals(3,model.state.cells.single().count)
        model.idle(area.copy(zoom=13),camera.copy(zoom=13.2));advanceTimeBy(90)
        model.idle(area.copy(zoom=14),camera.copy(zoom=14.2));advanceTimeBy(179);runCurrent();assertEquals(1,api.calls.size)
        advanceTimeBy(1);runCurrent();assertEquals(2,api.calls.size);assertEquals(3,model.state.cells.size)
        assertTrue(model.state.cells.all { it.count==1 && it.place!=null })
        model.idle(area,camera);advanceTimeBy(180);runCurrent();assertEquals(3,model.state.cells.single().count)
        model.idle(area.copy(west=90.9),camera);advanceTimeBy(500);runCurrent();assertEquals(3,api.calls.size)
    }
    @Test fun pendingZoomRefreshStopsWhenHiddenAndFailedRefreshKeepsExistingMarkers() = runTest(dispatcher) {
        val api=Api();val model=MapViewModel(api);model.bind(null,null);model.idle(area,camera);runCurrent()
        val cells=model.state.cells
        model.idle(area.copy(zoom=14),camera.copy(zoom=14.0));model.stop();advanceTimeBy(200);runCurrent();assertEquals(1,api.calls.size)
        api.fail=DiscoveryFailure.Network
        model.idle(area.copy(zoom=14),camera.copy(zoom=14.0));advanceTimeBy(180);runCurrent()
        assertEquals(cells,model.state.cells);assertEquals(DiscoveryFailure.Network,model.state.failure)
    }
    @Test fun recentInMemoryLocationCentersImmediatelyWhileAFreshFixArrives() = runTest(dispatcher) {
        var now=0L;val model=MapViewModel(Api()){now};model.bind(null,null)
        model.locate{Coordinates(26.1,91.7)};runCurrent();val request=model.state.cameraRequest
        model.idle(area,MapCamera(25.0,90.0));now=1000
        val fresh=CompletableDeferred<Coordinates?>();model.locate{fresh.await()}
        assertEquals(request+1,model.state.cameraRequest);assertEquals(26.1,model.state.camera.latitude,0.0);assertTrue(model.state.locating)
        fresh.complete(Coordinates(26.2,91.8));runCurrent();assertEquals(26.2,model.state.camera.latitude,0.0)
        now=122_000;val expiredRequest=model.state.cameraRequest
        model.locate{awaitCancellation()};runCurrent();assertEquals(expiredRequest,model.state.cameraRequest);assertNull(model.state.position)
        model.clear();assertNull(model.state.position)
    }

    @Test fun recenterUsesCityScaleAndWaitsForZoomAsWellAsPosition() = runTest(dispatcher) {
        val api = Api(); val model = MapViewModel(api); model.bind(null, null)
        model.locate { Coordinates(26.1, 91.7) }; runCurrent()
        assertEquals(9.5, model.state.camera.zoom, 0.0)
        assertNull(model.state.pending?.radiusKm)
        model.idle(area, MapCamera(26.1, 91.7, 13.0)); runCurrent()
        assertTrue(api.calls.isEmpty())
        val wider = area.copy(zoom = 9)
        model.idle(wider, MapCamera(26.1, 91.7, 9.5)); runCurrent()
        assertEquals(wider, api.calls.single().first)
    }
    @Test fun emptyAreaCanWidenWithoutKeepingARadiusOrQueryingAnIntermediateViewport() = runTest(dispatcher) {
        val api = Api(); val model = MapViewModel(api); model.bind(null, null)
        model.idle(area, camera); runCurrent(); model.radius(2); runCurrent(); model.showList()
        val before = api.calls.size
        model.exploreWider(); runCurrent()
        assertFalse(model.state.list); assertNull(model.state.pending?.radiusKm)
        assertEquals(10.0, model.state.camera.zoom, 0.0)
        model.idle(area.copy(zoom = 11), camera.copy(zoom = 11.0)); runCurrent()
        assertEquals(before, api.calls.size)
        val wider = area.copy(west = 90.0, east = 93.0, zoom = 10, radiusKm = null)
        model.idle(wider, camera.copy(zoom = 10.0)); runCurrent()
        assertEquals(before + 1, api.calls.size); assertEquals(wider, model.state.loaded)
    }
    @Test fun manualSearchAfterAnInterruptedCameraMoveDoesNotBlockLaterZoomRefreshes() = runTest(dispatcher) {
        val api = Api(); val model = MapViewModel(api); model.bind(null, null)
        model.idle(area, camera); runCurrent(); model.exploreWider()
        model.searchArea(); runCurrent()
        model.idle(area.copy(zoom = 13), camera.copy(zoom = 13.0))
        advanceTimeBy(180); runCurrent()
        assertEquals(13, api.calls.last().first.zoom)
    }

    @Test fun distanceStartsAtFiveKmButAnExplicitUnrestrictedChoiceSurvivesCameraUpdates() = runTest(dispatcher) {
        val api = Api(); val model = MapViewModel(api); model.bind("first-owner", null)
        assertEquals(5, model.state.radiusKm)
        model.idle(area, camera); runCurrent()
        assertEquals("5000", api.calls.single().first.parameters(SearchFilters())["radius_m"])
        model.radius(null); runCurrent()
        model.idle(area.copy(zoom = 13), camera.copy(zoom = 13.0)); advanceTimeBy(180); runCurrent()
        assertNull(model.state.radiusKm); assertNull(model.state.loaded?.radiusKm)
        assertFalse(api.calls.last().first.parameters(SearchFilters()).containsKey("radius_m"))
        model.bind("second-owner", null)
        assertEquals(5, model.state.radiusKm)
    }

}
