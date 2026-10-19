package com.oddward.app.discovery

import com.mapbox.maps.plugin.MapPlugin
import com.mapbox.maps.plugin.attribution.attribution
import com.mapbox.maps.plugin.delegates.MapPluginProviderDelegate
import org.junit.Assert.assertThrows
import org.junit.Test

class MapboxIntegrationTest {
    @Test fun nativeAttributionLookupRequiresARegisteredPlugin() {
        val composePlugins = object : MapPluginProviderDelegate {
            override fun <T : MapPlugin> getPlugin(id: String): T? = null
        }
        // The real SDK getter force-unwraps; Compose omits this native plugin by default.
        assertThrows(NullPointerException::class.java) { composePlugins.attribution }
    }
}
