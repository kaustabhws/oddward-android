package com.oddward.app.discovery

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.location.Location
import android.os.SystemClock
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
internal fun usableApproximateFix(point: Coordinates, ageMillis: Long, accuracyMeters: Float): Boolean =
    ageMillis in 0..120_000 && accuracyMeters.isFinite() && accuracyMeters in 0f..10_000f &&
        point.latitude in -90.0..90.0 && point.longitude in -180.0..180.0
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
        // Android may already have a recent approximate fix; never accept an old or unbounded-accuracy cache entry.
        providers.mapNotNull { provider ->
            try {
                @Suppress("MissingPermission")
                val cached = manager.getLastKnownLocation(provider)
                cached?.let { location -> coordinates(location)?.let { location.elapsedRealtimeNanos to it } }
            } catch (_: SecurityException) { null } catch (_: IllegalArgumentException) { null }
        }.maxByOrNull { it.first }?.second?.let { return@withTimeoutOrNull it }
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
                    if (continuation.isActive) continuation.resume(location?.let { coordinates(it) })
                }
            } catch (_: SecurityException) { if (continuation.isActive) continuation.resume(null) }
            catch (_: IllegalArgumentException) { if (continuation.isActive) continuation.resume(null) }
        }
    private fun coordinates(location: Location): Coordinates? {
        val point = Coordinates(location.latitude, location.longitude)
        val ageMillis = (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000
        return point.takeIf { location.hasAccuracy() && usableApproximateFix(it, ageMillis, location.accuracy) }
    }

}
