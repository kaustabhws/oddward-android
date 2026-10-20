package com.oddward.app.discovery

import android.annotation.SuppressLint
import androidx.core.content.edit
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mapbox.common.MapboxOptions
import com.mapbox.maps.module.telemetry.MapTelemetryImpl
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.Style
import com.mapbox.maps.extension.compose.*
import com.mapbox.maps.extension.compose.animation.viewport.MapViewportState
import com.mapbox.maps.extension.compose.annotation.generated.CircleAnnotation
import com.mapbox.maps.extension.compose.annotation.generated.CircleAnnotationGroup
import com.mapbox.maps.extension.compose.annotation.generated.PointAnnotationGroup
import com.mapbox.maps.plugin.annotation.generated.CircleAnnotationOptions
import com.mapbox.maps.plugin.annotation.generated.PointAnnotationOptions
import com.mapbox.maps.plugin.gestures.gestures
import com.mapbox.maps.extension.compose.style.MapStyle
import com.oddward.app.BuildConfig
import com.oddward.app.R
import com.oddward.app.ui.*
import com.oddward.core.designsystem.Editorial
import com.oddward.core.designsystem.Interface
import com.oddward.core.designsystem.OddwardColors as C
import com.oddward.core.designsystem.glass.GlassScene
import com.oddward.core.designsystem.glass.GlassSurface
import com.oddward.core.designsystem.glass.OddwardGlassMaterial
import kotlinx.coroutines.delay
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.roundToInt

// The SDK follows Activity lifecycle; hidden tabs additionally need their renderer paused.
@SuppressLint("Lifecycle")
@Composable internal fun MapScreen(model: MapViewModel, locationAllowed: Boolean, requestLocation: () -> Unit, onPlace: (String) -> Unit, modifier: Modifier = Modifier, active: Boolean = true, dock: @Composable BoxScope.() -> Unit = {}) {
    val s = model.state
    val context = LocalContext.current
    val gateway = remember(context) { AndroidLocationGateway(context) }
    val configured = BuildConfig.MAPBOX_ACCESS_TOKEN.startsWith("pk.")
    var reload by remember { mutableIntStateOf(0) }
    val load = remember(reload) { MapLoadState() }
    val mapFailed = load.failed
    val mapReady = load.ready
    val preferences = remember(context) { context.getSharedPreferences("map_preferences", android.content.Context.MODE_PRIVATE) }
    LaunchedEffect(model) { model.satellite(preferences.getBoolean("satellite", false)) }
    var distanceOpen by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val density = LocalDensity.current
    val bottomGap = with(density) { 14.sp.toDp() }.coerceAtLeast(18.dp) + 74.dp
    val dots = remember(s.cells, s.selected?.id) { s.cells.map { cell ->
        val selected = cell.place != null && cell.place.id == s.selected?.id
        CircleAnnotationOptions().withPoint(Point.fromLngLat(cell.longitude, cell.latitude))
            .withCircleRadius(if (cell.count > 1) 20.0 else if (selected) 17.0 else 12.0)
            .withCircleColor((if (selected) C.Ink else C.Moss).toArgb()).withCircleStrokeColor(Color.White.toArgb()).withCircleStrokeWidth(3.0)
    } }
    val counts = remember(s.cells) { s.cells.filter { it.count > 1 }.map { cell ->
        PointAnnotationOptions().withPoint(Point.fromLngLat(cell.longitude,cell.latitude)).withTextField(cell.count.toString())
            .withTextSize(13.0).withTextColor(Color.White.toArgb())
    } }
    val visible by rememberUpdatedState(active && foreground)
    val camera = s.camera
    // Camera and location stay in memory; do not put them into rememberSaveable's device state bundle.
    val viewport = remember { MapViewportState().apply { setCameraOptions {
        center(Point.fromLngLat(camera.longitude, camera.latitude)); zoom(camera.zoom); bearing(camera.bearing); pitch(0.0)
    } } }
    val mapState = remember { com.mapbox.maps.extension.compose.MapState() }
    val pixelRatio = LocalDensity.current.density
    val init = remember(pixelRatio) { ComposeMapInitOptions(pixelRatio, textureView = true) }
    LaunchedEffect(configured, reload, foreground, mapReady) {
        if (configured && foreground && !mapReady) { delay(12000); load.timedOut() }
    }
    LaunchedEffect(s.cameraRequest) {
        if (s.cameraRequest > 0) viewport.easeTo(CameraOptions.Builder().center(Point.fromLngLat(s.camera.longitude, s.camera.latitude))
            .zoom(s.camera.zoom).bearing(s.camera.bearing).pitch(0.0).build())
    }
    LaunchedEffect(locationAllowed, foreground) {
        if (locationAllowed && foreground && model.state.position == null) model.locate(gateway)
        else if (!locationAllowed) model.clearLocation()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { foreground = false; model.stop(); model.clearLocation() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        foreground = true
        if (active) { model.resume(); if (locationAllowed && model.state.position == null) model.locate(gateway) }
    }
    LaunchedEffect(active) { distanceOpen = false; if (active) model.resume() else model.stop(cancelLocation = false) }
    val locationFailureMessage = stringResource(if (s.position == null) R.string.map_location_failed else R.string.map_location_cached)
    LaunchedEffect(active, s.locationFailed, locationFailureMessage) {
        if (active && s.locationFailed) android.widget.Toast.makeText(context, locationFailureMessage, android.widget.Toast.LENGTH_LONG).show()
    }
    DisposableEffect(Unit) { onDispose { model.stop() } }
    BackHandler(active && (distanceOpen || s.selected != null || s.list)) {
        if (distanceOpen) distanceOpen = false else if (s.selected != null) model.select(null) else model.showList()
    }
    LaunchedEffect(configured, active) {
        if (active && !configured && s.pending == null) model.idle(MapArea(camera.longitude - .12, camera.latitude - .08, camera.longitude + .12, camera.latitude + .08, camera.zoom.toInt()), camera)
    }
    fun recordArea(view: com.mapbox.maps.MapView) {
        val c = view.mapboxMap.cameraState
        val b = view.mapboxMap.coordinateBoundsForCamera(CameraOptions.Builder().center(c.center).zoom(c.zoom).bearing(c.bearing).pitch(0.0).build())
        fun lon(value: Double) = ((value + 180) % 360 + 360) % 360 - 180
        val west = if (b.east() - b.west() >= 359.99) -180.0 else lon(b.west())
        val east = if (b.east() - b.west() >= 359.99) 180.0 else lon(b.east())
        model.idle(catalogueViewport(west, b.south(), east, b.north(), floor(c.zoom).toInt().coerceIn(0,22)),
            MapCamera(c.center.latitude(), c.center.longitude(), c.zoom, c.bearing))
    }
    GlassScene(modifier.fillMaxSize().graphicsLayer { alpha = if (active) 1f else 0f }
        .then(if (active) Modifier.testTag("discovery-map") else Modifier.clearAndSetSemantics { hideFromAccessibility() })
        .background(C.Porcelain), background = {
        if (configured) {
            remember {
                MapboxOptions.accessToken = BuildConfig.MAPBOX_ACCESS_TOKEN
                val privacy = context.getSharedPreferences("map_privacy", android.content.Context.MODE_PRIVATE)
                if (!privacy.getBoolean("initialized", false)) {
                    val telemetry = MapTelemetryImpl(context.applicationContext)
                    telemetry.setUserTelemetryRequestState(false)
                    if (!telemetry.getUserTelemetryRequestState()) privacy.edit { putBoolean("initialized", true) }
                }
                true
            }
            key(reload) {
                MapboxMap(Modifier.fillMaxSize(), composeMapInitOptions = init, mapViewportState = viewport, mapState = mapState,
                    compass = {}, scaleBar = {},
                    logo = { Logo(Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 8.dp, bottom = bottomGap - 16.dp)) },
                    attribution = { OddwardCredits(bottomGap - 16.dp) },
                    onMapClickListener = { model.select(null); false },
                    style = { MapStyle(if (s.satellite) Style.SATELLITE_STREETS else Style.MAPBOX_STREETS) }) {
                    MapEffect(active, foreground, mapReady, mapFailed) { view ->
                        view.importantForAccessibility = if (active) android.view.View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                        view.gestures.updateSettings { scrollEnabled = active; pinchToZoomEnabled = active; rotateEnabled = active; pitchEnabled = false; doubleTapToZoomInEnabled = active; doubleTouchToZoomOutEnabled = active; quickZoomEnabled = active }
                        // Warm once behind Home; pause rendering on hidden tabs and in the background.
                        if (foreground && (active || (!mapReady && !mapFailed))) view.onStart() else view.onStop()
                        if (active && foreground && mapReady) recordArea(view)
                    }
                    MapEffect(Unit) { view ->
                        launch { mapState.mapLoadedEvents.collect { load.rendered() } }
                        launch { mapState.mapLoadingErrorEvents.collect { load.error(it.type, lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) } }
                        launch { mapState.renderFrameFinishedEvents.collect {
                            if (it.renderMode == com.mapbox.maps.RenderModeType.FULL && view.mapboxMap.getStyle() != null) load.rendered()
                        } }
                        launch { mapState.mapIdleEvents.collect {
                            if (view.mapboxMap.getStyle() != null) load.rendered()
                            if (visible) recordArea(view)
                        } }
                        awaitCancellation()
                    }
                    fun selectAt(point: Point): Boolean {
                        val cell = s.cells.firstOrNull { kotlin.math.abs(it.latitude-point.latitude())<0.000001 && kotlin.math.abs(it.longitude-point.longitude())<0.000001 } ?: return false
                        if (cell.place == null) model.zoom(cell) else model.select(cell.place)
                        return true
                    }
                    CircleAnnotationGroup(annotations = dots) { interactionsState.onClicked { selectAt(it.point) } }
                    PointAnnotationGroup(annotations = counts) { interactionsState.onClicked { selectAt(it.point) } }
                    s.position?.let { position ->
                        CircleAnnotation(Point.fromLngLat(position.longitude, position.latitude)) {
                            circleRadius = 8.0; circleColor = Color(0xFF4285F4); circleStrokeColor = Color.White; circleStrokeWidth = 3.0
                        }
                    }
                }
            }
        }
    }, controls = {
        if (!active) return@GlassScene
        Column(Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(Modifier.fillMaxWidth().padding(end = 126.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MapPill(stringResource(if (s.list) R.string.map_show_map else R.string.map_show_list), if (s.list) GlyphKind.Map else GlyphKind.List, { distanceOpen = false; model.showList() })
                MapPill(if (s.filters.count == 0) stringResource(R.string.search_filters) else stringResource(R.string.map_filters_active, s.filters.count), GlyphKind.Filter, model::editFilters)
            }
            if (s.loading) MapNotice(stringResource(R.string.map_searching))
            else if (s.failure != null) MapRetry(s.failure, s.retrySeconds, model::searchArea)
            else if (!s.moved && s.loaded != null && s.cells.isEmpty()) Column(Modifier.clip(RoundedCornerShape(14.dp)).background(C.Paper).padding(horizontal = 12.dp, vertical = 4.dp)) {
                Text(stringResource(R.string.map_empty), fontFamily = Interface, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
                TextAction(stringResource(R.string.map_explore_wider), model::exploreWider,
                    enabled = s.retrySeconds == 0 && (s.camera.zoom > 0 || s.pending?.radiusKm != null))
            }
            if (!configured || mapFailed) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.Paper).padding(12.dp)) {
                Copy(stringResource(if (!configured) R.string.map_not_configured else R.string.map_tiles_failed))
                if (configured) TextAction(stringResource(R.string.retry), { reload++ })
            }
        }
        if (!s.list && s.selected == null) Column(Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).navigationBarsPadding().padding(end = 16.dp, bottom = bottomGap + 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MapRound(stringResource(R.string.map_north), GlyphKind.North, model::north, rotation = -s.camera.bearing.toFloat())
            MapRound(stringResource(if (s.satellite) R.string.map_streets else R.string.map_satellite), GlyphKind.Layers, {
                model.satellite(!s.satellite); preferences.edit { putBoolean("satellite", model.state.satellite) }
            })
            MapRound(stringResource(R.string.map_recenter), GlyphKind.Locate, {
                requestLocation()
            }, busy = s.locating)
        }
        if (s.moved && !s.loading && !s.list && s.selected == null) Box(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).navigationBarsPadding().padding(bottom = bottomGap + 24.dp)) {
            MapPill(stringResource(R.string.map_search_area), GlyphKind.Search, model::searchArea, enabled = s.retrySeconds == 0)
        }
        dock()
        AnimatedVisibility(s.selected != null && !s.list, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = bottomGap + 24.dp), enter = fadeIn(), exit = fadeOut()) {
            s.selected?.let { place ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(C.Paper).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PlaceArtwork(place, Modifier.size(92.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button) { onPlace(place.id) }, showBadge = false)
                    Column(Modifier.weight(1f).clickable(role = Role.Button) { onPlace(place.id) }.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Eyebrow(stringResource(InterestLabels[InterestIds.indexOf(place.category).coerceAtLeast(0)]))
                        Text(place.title, fontFamily = Editorial, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = C.Ink)
                        MapDistance(s.position, place.location)
                        val facts = listOfNotNull(place.duration_minutes?.let { stringResource(R.string.search_visit_minutes, it) },
                            place.fee_category?.let { stringResource(if (it == "free") R.string.search_free else R.string.search_paid) })
                        Text(facts.joinToString(" · ").ifBlank { place.locality_name }, fontFamily = Interface, fontSize = 12.sp, color = C.Muted)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
                        com.oddward.app.saves.SaveAction(place, compact = true, bare = true)
                        val openLabel = stringResource(R.string.map_open_place, place.title)
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(50)).clickable(role = Role.Button) { onPlace(place.id) }
                            .semantics { contentDescription = openLabel }, contentAlignment = Alignment.Center) {
                            Box(Modifier.size(32.dp).background(C.Ink, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                                Glyph(GlyphKind.Back, Modifier.size(17.dp).rotate(180f), Color.White)
                            }
                        }
                    }
                }
            }
        }
        if (distanceOpen) Box(Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { distanceOpen = false })
        MapDistanceSelector(s.radiusKm, distanceOpen, { distanceOpen = !distanceOpen }, { model.radius(it); distanceOpen = false },
            Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .navigationBarsPadding().padding(top = 14.dp, end = 16.dp, bottom = bottomGap + 24.dp),
            enabled = s.pending != null && s.retrySeconds == 0)

    })
    if (active && s.list) MapPlacesDrawer(model, onPlace)
}
@Composable internal fun MapDistance(position: Coordinates?, point: PublicLocation?) {
    if (point?.precision == "public_approximate") Text(stringResource(R.string.map_approximate), fontFamily = Interface, fontSize = 12.sp, color = C.Muted)
    if (position != null && point != null) Text(stringResource(R.string.map_distance, (straightLineMeters(position, point) / 100).roundToInt() / 10.0),
        fontFamily = Interface, fontSize = 12.sp, color = C.Muted)
}
@Composable private fun MapNotice(text: String) {
    Text(text, Modifier.clip(RoundedCornerShape(14.dp)).background(C.Paper).padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        fontFamily = Interface, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
}
@Composable internal fun MapRetry(failure: DiscoveryFailure, seconds: Int, retry: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(18.dp)).background(C.Paper).padding(12.dp)) {
        Copy(stringResource(if (failure == DiscoveryFailure.Network) R.string.catalogue_offline else if (failure == DiscoveryFailure.RateLimited) R.string.catalogue_limited else R.string.catalogue_error))
        TextAction(stringResource(if (seconds > 0) R.string.search_retry_seconds else R.string.retry, seconds), retry, enabled = seconds == 0)
    }
}
@Composable private fun MapPill(label: String, icon: GlyphKind, action: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
      GlassSurface(onClick = if (enabled) action else null, wash = OddwardGlassMaterial.SelectionWashAlpha) {
        Row(Modifier.heightIn(min = 36.dp).padding(horizontal = 10.dp, vertical = 6.dp).semantics { if (!enabled) disabled() }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Glyph(icon, Modifier.size(15.dp), C.Moss)
            Text(label, fontFamily = Interface, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = C.Ink, maxLines = 1)
        }
      }
    }
}
@Composable private fun MapRound(label: String, icon: GlyphKind, action: () -> Unit, enabled: Boolean = true, busy: Boolean = false, rotation: Float = 0f) {
    GlassSurface(Modifier.size(48.dp).semantics { contentDescription = label; if (!enabled) disabled() }, onClick = if (enabled) action else null, wash = OddwardGlassMaterial.SelectionWashAlpha) {
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = C.Moss, strokeWidth = 2.dp)
        else Glyph(icon, Modifier.size(20.dp).rotate(rotation), C.Moss)
    }
}
