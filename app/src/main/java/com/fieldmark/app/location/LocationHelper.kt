package com.fieldmark.app.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

data class GpsFix(val latitude: Double, val longitude: Double, val accuracyM: Float?)

/**
 * Gets the phone's position. County and state come from [RegionLocator] (offline boundaries);
 * Android's geocoder is only asked for a nearby town name, and only if it answers quickly.
 */
object LocationHelper {
    val permissions = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    )

    fun hasPermission(context: Context) = permissions.any {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    sealed interface Result {
        data class Found(val fix: GpsFix) : Result
        data object NoPermission : Result
        data object LocationOff : Result
        data object NoFix : Result
    }

    /** Gets a position, reusing a fix up to [maxAgeMs] old (pass a small value to force a fresh one). */
    suspend fun locate(context: Context, maxAgeMs: Long = 60_000L): Result {
        if (!hasPermission(context)) return Result.NoPermission
        val lm = context.getSystemService(LocationManager::class.java) ?: return Result.NoFix
        if (!LocationManagerCompat.isLocationEnabled(lm)) return Result.LocationOff
        val location = currentLocation(context, lm, maxAgeMs) ?: return Result.NoFix
        return Result.Found(
            GpsFix(location.latitude, location.longitude, if (location.hasAccuracy()) location.accuracy else null)
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun currentLocation(context: Context, lm: LocationManager, maxAgeMs: Long): Location? {
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }.filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }

        val recent = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        if (recent != null && System.currentTimeMillis() - recent.time < maxAgeMs) return recent

        for (provider in providers) {
            val fix = withTimeoutOrNull(20_000L) {
                suspendCancellableCoroutine<Location?> { cont ->
                    val signal = CancellationSignal()
                    cont.invokeOnCancellation { signal.cancel() }
                    LocationManagerCompat.getCurrentLocation(
                        lm, provider, signal, ContextCompat.getMainExecutor(context)
                    ) { loc -> if (cont.isActive) cont.resume(loc) }
                }
            }
            if (fix != null) return fix
        }
        return recent
    }

    /** A nearby town name from Android's geocoder, or null if it isn't available or is slow. */
    suspend fun townName(context: Context, latitude: Double, longitude: Double): String? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.US)
        val address: Address? = withTimeoutOrNull(5_000L) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(
                        latitude, longitude, 1,
                        object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) {
                                if (cont.isActive) cont.resume(addresses.firstOrNull())
                            }

                            override fun onError(errorMessage: String?) {
                                if (cont.isActive) cont.resume(null)
                            }
                        },
                    )
                }
            } else {
                withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    runCatching { geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull() }.getOrNull()
                }
            }
        }
        return address?.let { it.locality ?: it.subLocality }
    }

    /** Great-circle distance in metres. */
    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val out = FloatArray(1)
        Location.distanceBetween(lat1, lon1, lat2, lon2, out)
        return out[0].toDouble()
    }
}
