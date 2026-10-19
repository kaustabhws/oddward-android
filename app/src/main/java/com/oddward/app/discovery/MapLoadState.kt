package com.oddward.app.discovery

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mapbox.maps.MapLoadingErrorType

internal class MapLoadState {
    var ready by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set

    fun rendered() { ready = true; failed = false }
    fun error(type: MapLoadingErrorType, foreground: Boolean) {
        // A cancelled tile request on resume does not invalidate an already usable map.
        if (foreground && !ready && type == MapLoadingErrorType.STYLE) failed = true
    }
    fun timedOut() { if (!ready) failed = true }
}
