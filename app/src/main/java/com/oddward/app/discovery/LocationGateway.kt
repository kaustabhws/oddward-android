package com.oddward.app.discovery

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.resume

data class Coordinates(val latitude: Double, val longitude: Double)
fun interface LocationGateway { suspend fun current(): Coordinates? }
class AndroidLocationGateway(context: Context) : LocationGateway {
    private val app = context.applicationContext
    override suspend fun current(): Coordinates? = withTimeoutOrNull(15000) {
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return@withTimeoutOrNull null
        val manager = app.getSystemService(LocationManager::class.java) ?: return@withTimeoutOrNull null
        if (!LocationManagerCompat.isLocationEnabled(manager)) return@withTimeoutOrNull null
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }.filter { it in manager.allProviders && manager.isProviderEnabled(it) }
        coroutineScope {
            val results = Channel<Coordinates?>(providers.size.coerceAtLeast(1))
            val requests = providers.map { provider -> launch { results.send(current(manager, provider)) } }
            try {
                repeat(providers.size) { results.receive()?.let { return@coroutineScope it } }
                null
            } finally { requests.forEach { it.cancel() }; results.cancel() }
        }
    }
    private suspend fun current(manager: LocationManager, provider: String): Coordinates? =
        suspendCancellableCoroutine { continuation ->
            val cancellation = CancellationSignal()
            continuation.invokeOnCancellation { cancellation.cancel() }
            try {
                @Suppress("MissingPermission")
                LocationManagerCompat.getCurrentLocation(manager, provider, cancellation, ContextCompat.getMainExecutor(app)) { location ->
                    if (continuation.isActive) continuation.resume(location?.let { Coordinates(it.latitude, it.longitude) })
                }
            } catch (_: SecurityException) { if (continuation.isActive) continuation.resume(null) }
            catch (_: IllegalArgumentException) { if (continuation.isActive) continuation.resume(null) }
        }
}
