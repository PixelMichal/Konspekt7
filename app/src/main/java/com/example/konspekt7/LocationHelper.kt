package com.example.konspekt7

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds

enum class LocationPermissionState {
    NOT_REQUESTED,
    GRANTED,
    DENIED_SHOW_RATIONALE,
    DENIED_PERMANENTLY,
}

sealed interface LocationResult {
    data class Success(val latitude: Double, val longitude: Double) : LocationResult
    data object PermissionDenied : LocationResult
    data object ProviderDisabled : LocationResult
    data object Unavailable : LocationResult
}

object LocationHelper {
    private const val TAG = "LocationHelper"
    private val LOCATION_TIMEOUT = 10.seconds

    val LOCATION_PERMISSIONS: Array<String> = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    )

    fun hasFineLocationPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasCoarseLocationPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasLocationPermission(context: Context): Boolean {
        return hasFineLocationPermission(context) || hasCoarseLocationPermission(context)
    }

    fun shouldShowLocationRationale(activity: Activity): Boolean {
        return ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) || ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
    }

    fun resolveLocationPermissionState(
        isGranted: Boolean,
        shouldShowRationale: Boolean,
        wasRequestedBefore: Boolean,
    ): LocationPermissionState = when {
        isGranted -> LocationPermissionState.GRANTED
        shouldShowRationale -> LocationPermissionState.DENIED_SHOW_RATIONALE
        wasRequestedBefore -> LocationPermissionState.DENIED_PERMANENTLY
        else -> LocationPermissionState.NOT_REQUESTED
    }

    fun getLocationPermissionState(
        activity: Activity,
        wasRequestedBefore: Boolean,
    ): LocationPermissionState = resolveLocationPermissionState(
        isGranted = hasLocationPermission(activity),
        shouldShowRationale = shouldShowLocationRationale(activity),
        wasRequestedBefore = wasRequestedBefore,
    )

    @SuppressLint("InlinedApi")
    internal fun selectCandidateProviders(
        sdkInt: Int,
        fineGranted: Boolean,
        coarseGranted: Boolean,
    ): List<String> {
        if (!fineGranted && !coarseGranted) return emptyList()
        return buildList {
            if (sdkInt >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
                add(LocationManager.NETWORK_PROVIDER)
                add(LocationManager.GPS_PROVIDER)
            } else {
                add(LocationManager.NETWORK_PROVIDER)
                if (fineGranted) {
                    add(LocationManager.GPS_PROVIDER)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentLocation(context: Context): LocationResult {
        val fineGranted = hasFineLocationPermission(context)
        val coarseGranted = hasCoarseLocationPermission(context)
        if (!fineGranted && !coarseGranted) {
            Log.w(TAG, "Cannot fetch location: neither fine nor coarse permission granted")
            return LocationResult.PermissionDenied
        }

        val locationManager = context.getSystemService(LocationManager::class.java)
        if (locationManager == null) {
            Log.w(TAG, "LocationManager system service is unavailable")
            return LocationResult.Unavailable
        }

        if (!LocationManagerCompat.isLocationEnabled(locationManager)) {
            Log.w(TAG, "Location services are disabled on the device")
            return LocationResult.ProviderDisabled
        }

        val candidateProviders = selectCandidateProviders(
            sdkInt = Build.VERSION.SDK_INT,
            fineGranted = fineGranted,
            coarseGranted = coarseGranted,
        )
        val enabledProviders = candidateProviders.filter { provider ->
            runCatching { locationManager.isProviderEnabled(provider) }
                .getOrDefault(defaultValue = false)
        }

        if (enabledProviders.isEmpty()) {
            Log.w(TAG, "No enabled location providers available (candidates=$candidateProviders)")
            return LocationResult.ProviderDisabled
        }

        val precisionLabel = if (fineGranted) "FINE" else "COARSE"
        Log.d(
            TAG,
            "Requesting current location (precision=$precisionLabel, providers=$enabledProviders)",
        )

        val freshLocation = withTimeoutOrNull(LOCATION_TIMEOUT) {
            requestFreshLocation(context, locationManager, enabledProviders)
        }

        return if (freshLocation != null) {
            Log.d(
                TAG,
                "Current location acquired (provider=${freshLocation.provider}, precision=$precisionLabel, accuracy=${freshLocation.accuracy}m): lat=${freshLocation.latitude}, lon=${freshLocation.longitude}",
            )
            LocationResult.Success(
                latitude = freshLocation.latitude,
                longitude = freshLocation.longitude,
            )
        } else {
            Log.w(
                TAG,
                "Failed to determine current location (null reading or timeout from providers=$enabledProviders)",
            )
            LocationResult.Unavailable
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestFreshLocation(
        context: Context,
        locationManager: LocationManager,
        providers: List<String>,
    ): Location? = suspendCancellableCoroutine { continuation ->
        val signals = providers.map { CancellationSignal() }
        val remaining = AtomicInteger(providers.size)
        val completed = AtomicBoolean(false)
        val executor = ContextCompat.getMainExecutor(context)

        fun finishIfAllFailed() {
            if ((remaining.decrementAndGet() == 0) && completed.compareAndSet(false, true)) {
                if (continuation.isActive) {
                    continuation.resume(null)
                }
            }
        }

        continuation.invokeOnCancellation {
            signals.forEach { it.cancel() }
        }

        providers.forEachIndexed { index, provider ->
            try {
                LocationManagerCompat.getCurrentLocation(
                    locationManager,
                    provider,
                    signals[index],
                    executor,
                ) { location ->
                    if (location != null) {
                        if (completed.compareAndSet(false, true)) {
                            signals.forEach { it.cancel() }
                            if (continuation.isActive) {
                                continuation.resume(location)
                            }
                        }
                    } else {
                        Log.d(TAG, "Provider '$provider' returned null location")
                        finishIfAllFailed()
                    }
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "Provider '$provider' rejected current permission level", e)
                finishIfAllFailed()
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Provider '$provider' is not available on this device", e)
                finishIfAllFailed()
            }
        }
    }
}
