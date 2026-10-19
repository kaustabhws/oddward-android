package com.oddward.app.discovery

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.mapbox.annotation.MapboxDelicateApi
import com.mapbox.annotation.MapboxExperimental
import com.mapbox.maps.extension.compose.ornaments.attribution.MapAttributionScope
import com.mapbox.maps.plugin.attribution.Attribution
import com.mapbox.maps.plugin.attribution.isMapboxFeedback
import com.oddward.app.R
import com.oddward.core.designsystem.Interface
import com.oddward.core.designsystem.OddwardColors as C
import kotlinx.coroutines.launch

@OptIn(MapboxExperimental::class, MapboxDelicateApi::class)
@Composable internal fun MapAttributionScope.OddwardCredits(bottom: Dp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember { MapAttributionScope.AttributionState() }
    var consent by remember { mutableStateOf<MapAttributionScope.UserConsentState?>(null) }
    var showCredits by remember { mutableStateOf(false) }
    var showTelemetry by remember { mutableStateOf(false) }
    var showGeofencing by remember { mutableStateOf(false) }
    val linkFailure = stringResource(R.string.map_link_failed)
    fun open(url: String) {
        val uri = url.toUri()
        if (uri.scheme !in listOf("https", "http")) return
        try { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        catch (_: ActivityNotFoundException) { Toast.makeText(context, linkFailure, Toast.LENGTH_SHORT).show() }
    }
    // Compose owns its attribution plugin/data/consent lifecycle; the native view plugin is absent.
    AttributionControl(userConsentState = consent, attributionState = state)
    Box(Modifier.fillMaxSize()) {
        val label = stringResource(R.string.map_credits_action)
        Text(stringResource(R.string.map_credits), Modifier.align(Alignment.BottomEnd).navigationBarsPadding()
            .padding(end = 12.dp, bottom = bottom).clip(RoundedCornerShape(8.dp)).background(C.Paper.copy(alpha = .92f))
            .clickable(role = Role.Button) { showCredits = true }.padding(horizontal = 6.dp, vertical = 4.dp)
            .semantics { contentDescription = label }, fontFamily = Interface, fontSize = 10.sp, color = C.Ink)
    }
    if (showCredits) AttributionDialog(state.attributions, { showCredits = false }) { attribution ->
        showCredits = false
        when (attribution.url) {
            Attribution.ABOUT_TELEMETRY_URL -> showTelemetry = true
            Attribution.GEOFENCING_URL_MARKER -> showGeofencing = true
            else -> scope.launch { open(if (attribution.isMapboxFeedback()) state.buildMapboxFeedbackUrl() else attribution.url) }
        }
    }
    if (showTelemetry) TelemetryDialog({ showTelemetry = false }, { open("https://www.mapbox.com/telemetry"); showTelemetry = false },
        { consent = (state.userConsentState?.toBuilder() ?: MapAttributionScope.UserConsentState.Builder().setTelemetryEnableState(false).setGeofencingUserConsentState(false)).setTelemetryEnableState(false).build(); showTelemetry = false },
        { consent = (state.userConsentState?.toBuilder() ?: MapAttributionScope.UserConsentState.Builder().setTelemetryEnableState(false).setGeofencingUserConsentState(false)).setTelemetryEnableState(true).build(); showTelemetry = false })
    if (showGeofencing) GeofencingConsentDialog({ showGeofencing = false },
        { consent = (state.userConsentState?.toBuilder() ?: MapAttributionScope.UserConsentState.Builder().setTelemetryEnableState(false).setGeofencingUserConsentState(false)).setGeofencingUserConsentState(false).build(); showGeofencing = false },
        { consent = (state.userConsentState?.toBuilder() ?: MapAttributionScope.UserConsentState.Builder().setTelemetryEnableState(false).setGeofencingUserConsentState(false)).setGeofencingUserConsentState(true).build(); showGeofencing = false },
        state.userConsentState?.geofencingUserConsentState ?: false)
}
