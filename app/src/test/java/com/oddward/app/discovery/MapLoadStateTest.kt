package com.oddward.app.discovery

import com.mapbox.maps.MapLoadingErrorType
import org.junit.Assert.*
import org.junit.Test

class MapLoadStateTest {
    @Test fun backgroundAndTileErrorsDoNotInvalidateRenderedMap() {
        val load = MapLoadState()
        load.rendered()
        MapLoadingErrorType.entries.forEach { load.error(it, foreground = false) }
        load.error(MapLoadingErrorType.TILE, foreground = true)
        load.error(MapLoadingErrorType.SOURCE, foreground = true)
        load.timedOut()
        assertTrue(load.ready); assertFalse(load.failed)
    }
    @Test fun failedInitialStyleAndTimeoutRecoverWhenRenderingSucceeds() {
        val load = MapLoadState()
        load.error(MapLoadingErrorType.TILE, foreground = true)
        assertFalse(load.failed)
        load.error(MapLoadingErrorType.STYLE, foreground = false)
        assertFalse(load.failed)
        load.error(MapLoadingErrorType.STYLE, foreground = true)
        assertTrue(load.failed); assertFalse(load.ready)
        load.rendered()
        assertTrue(load.ready); assertFalse(load.failed)
        val retry = MapLoadState()
        retry.timedOut(); assertTrue(retry.failed)
        retry.rendered(); assertFalse(retry.failed)
    }
}
