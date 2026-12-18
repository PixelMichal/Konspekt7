package com.example.konspekt7

import android.location.LocationManager
import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationPermissionStateTest {

    @Test
    fun notRequested_whenNotGrantedNoRationaleAndNeverAsked() {
        val state = LocationHelper.resolveLocationPermissionState(
            isGranted = false,
            shouldShowRationale = false,
            wasRequestedBefore = false,
        )

        assertEquals(LocationPermissionState.NOT_REQUESTED, state)
    }

    @Test
    fun granted_whenPermissionGrantedRegardlessOfHistory() {
        val combinations = listOf(
            false to false,
            true to false,
            false to true,
            true to true,
        )

        for ((shouldShowRationale, wasRequestedBefore) in combinations) {
            val state = LocationHelper.resolveLocationPermissionState(
                isGranted = true,
                shouldShowRationale = shouldShowRationale,
                wasRequestedBefore = wasRequestedBefore,
            )

            assertEquals(LocationPermissionState.GRANTED, state)
        }
    }

    @Test
    fun deniedShowRationale_whenNotGrantedAndSystemRequestsRationale() {
        val stateWithoutFlag = LocationHelper.resolveLocationPermissionState(
            isGranted = false,
            shouldShowRationale = true,
            wasRequestedBefore = false,
        )
        val stateWithFlag = LocationHelper.resolveLocationPermissionState(
            isGranted = false,
            shouldShowRationale = true,
            wasRequestedBefore = true,
        )

        assertEquals(LocationPermissionState.DENIED_SHOW_RATIONALE, stateWithoutFlag)
        assertEquals(LocationPermissionState.DENIED_SHOW_RATIONALE, stateWithFlag)
    }

    @Test
    fun deniedPermanently_whenNotGrantedNoRationaleAndPreviouslyAsked() {
        val state = LocationHelper.resolveLocationPermissionState(
            isGranted = false,
            shouldShowRationale = false,
            wasRequestedBefore = true,
        )

        assertEquals(LocationPermissionState.DENIED_PERMANENTLY, state)
    }

    @Test
    fun selectCandidateProviders_supportsApproximateLocationAcrossApiLevels() {
        val api31CoarseOnly = LocationHelper.selectCandidateProviders(
            sdkInt = Build.VERSION_CODES.S,
            fineGranted = false,
            coarseGranted = true,
        )
        assertEquals(
            listOf(
                LocationManager.FUSED_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.GPS_PROVIDER,
            ),
            api31CoarseOnly,
        )

        val api29CoarseOnly = LocationHelper.selectCandidateProviders(
            sdkInt = Build.VERSION_CODES.Q,
            fineGranted = false,
            coarseGranted = true,
        )
        assertTrue(LocationManager.NETWORK_PROVIDER in api29CoarseOnly)
        assertFalse(LocationManager.GPS_PROVIDER in api29CoarseOnly)

        val noPermission = LocationHelper.selectCandidateProviders(
            sdkInt = Build.VERSION_CODES.S,
            fineGranted = false,
            coarseGranted = false,
        )
        assertTrue(noPermission.isEmpty())
    }
}
