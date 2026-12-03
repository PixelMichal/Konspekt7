package com.example.konspekt7

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

sealed interface LocationResult {
    data class Success(val latitude: Double, val longitude: Double) : LocationResult
    data object PermissionDenied : LocationResult
    data object ProviderDisabled : LocationResult
    data object Unavailable : LocationResult
}

object LocationHelper {
    private const val LOCATION_TIMEOUT_MS = 8_000L

    fun hasLocationPermission(context: Context): Boolean {
        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return fineGranted || coarseGranted
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentLocation(context: Context): LocationResult {
        if (!hasLocationPermission(context)) {
            return LocationResult.PermissionDenied
        }

        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return LocationResult.Unavailable

        val candidateProviders = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }

        val enabledProviders = candidateProviders.filter { provider ->
            runCatching { locationManager.isProviderEnabled(provider) }.getOrDefault(false)
        }

        if (enabledProviders.isEmpty()) {
            return LocationResult.ProviderDisabled
        }

        val freshLocation = withTimeoutOrNull(LOCATION_TIMEOUT_MS) {
            requestFreshLocation(context, locationManager, enabledProviders)
        }
        if (freshLocation != null) {
            return LocationResult.Success(freshLocation.latitude, freshLocation.longitude)
        }

        val fallbackLocation = getBestLastKnownLocation(locationManager)
        return if (fallbackLocation != null) {
            LocationResult.Success(fallbackLocation.latitude, fallbackLocation.longitude)
        } else {
            LocationResult.Unavailable
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestFreshLocation(
        context: Context,
        locationManager: LocationManager,
        providers: List<String>,
    ): Location? = suspendCancellableCoroutine { continuation ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val signals = providers.map { CancellationSignal() }
            val remaining = AtomicInteger(providers.size)
            val executor = ContextCompat.getMainExecutor(context)

            continuation.invokeOnCancellation {
                signals.forEach { it.cancel() }
            }

            providers.forEachIndexed { index, provider ->
                try {
                    locationManager.getCurrentLocation(
                        provider,
                        signals[index],
                        executor,
                    ) { location ->
                        if (location != null) {
                            if (continuation.isActive) {
                                signals.forEach { it.cancel() }
                                continuation.resume(location)
                            }
                        } else if (remaining.decrementAndGet() == 0 && continuation.isActive) {
                            continuation.resume(null)
                        }
                    }
                } catch (_: SecurityException) {
                    if (remaining.decrementAndGet() == 0 && continuation.isActive) {
                        continuation.resume(null)
                    }
                } catch (_: IllegalArgumentException) {
                    if (remaining.decrementAndGet() == 0 && continuation.isActive) {
                        continuation.resume(null)
                    }
                }
            }
        } else {
            val listeners = mutableListOf<LocationListener>()
            val cleanup = {
                listeners.forEach { listener ->
                    runCatching { locationManager.removeUpdates(listener) }
                }
            }
            continuation.invokeOnCancellation { cleanup() }

            providers.forEach { provider ->
                val listener = LocationListener { location ->
                    if (continuation.isActive) {
                        cleanup()
                        continuation.resume(location)
                    }
                }
                listeners.add(listener)
                try {
                    @Suppress("DEPRECATION")
                    locationManager.requestSingleUpdate(
                        provider,
                        listener,
                        Looper.getMainLooper(),
                    )
                } catch (_: Exception) {
                    runCatching { locationManager.removeUpdates(listener) }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun getBestLastKnownLocation(locationManager: LocationManager): Location? {
        val providers = locationManager.getProviders(true)
        var best: Location? = null
        for (provider in providers) {
            val loc = runCatching { locationManager.getLastKnownLocation(provider) }.getOrNull()
                ?: continue
            if (best == null || loc.time > best.time) {
                best = loc
            }
        }
        return best
    }
}
