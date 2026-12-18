package com.example.konspekt7

import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationPermissionStateTest {

    @Test
    fun preApi33_alwaysTreatsRuntimePermissionAsGranted() {
        val state = WeatherNotificationHelper.resolveNotificationPermissionState(
            sdkInt = Build.VERSION_CODES.S_V2,
            isPermissionGranted = false,
            shouldShowRationale = false,
            wasRequestedBefore = true,
        )

        assertEquals(NotificationPermissionState.GRANTED, state)
    }

    @Test
    fun api33AndHigher_distinguishesAllFourPermissionStates() {
        assertEquals(
            NotificationPermissionState.NOT_REQUESTED,
            WeatherNotificationHelper.resolveNotificationPermissionState(
                sdkInt = Build.VERSION_CODES.TIRAMISU,
                isPermissionGranted = false,
                shouldShowRationale = false,
                wasRequestedBefore = false,
            ),
        )

        assertEquals(
            NotificationPermissionState.DENIED_SHOW_RATIONALE,
            WeatherNotificationHelper.resolveNotificationPermissionState(
                sdkInt = Build.VERSION_CODES.TIRAMISU,
                isPermissionGranted = false,
                shouldShowRationale = true,
                wasRequestedBefore = true,
            ),
        )

        assertEquals(
            NotificationPermissionState.DENIED_PERMANENTLY,
            WeatherNotificationHelper.resolveNotificationPermissionState(
                sdkInt = Build.VERSION_CODES.TIRAMISU,
                isPermissionGranted = false,
                shouldShowRationale = false,
                wasRequestedBefore = true,
            ),
        )

        assertEquals(
            NotificationPermissionState.GRANTED,
            WeatherNotificationHelper.resolveNotificationPermissionState(
                sdkInt = Build.VERSION_CODES.TIRAMISU,
                isPermissionGranted = true,
                shouldShowRationale = false,
                wasRequestedBefore = true,
            ),
        )
    }
}
