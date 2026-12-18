package com.example.konspekt7

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class WeatherSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "WeatherSyncWorker"
        const val NOTICEABLE_TEMPERATURE_DELTA_CELSIUS = 1.0

        internal fun hasNoticeableWeatherChange(
            previous: WeatherData,
            current: WeatherData,
            temperatureThresholdCelsius: Double = NOTICEABLE_TEMPERATURE_DELTA_CELSIUS,
        ): Boolean {
            val temperatureDelta = abs(current.temperature - previous.temperature)
            if (temperatureDelta >= temperatureThresholdCelsius) {
                return true
            }

            val previousDescription = previous.description.trim().lowercase(Locale.ROOT)
            val currentDescription = current.description.trim().lowercase(Locale.ROOT)
            if (
                previousDescription.isNotEmpty() &&
                currentDescription.isNotEmpty() &&
                (previousDescription != currentDescription)
            ) {
                return true
            }

            val previousConditionGroup = previous.iconCode.trim().take(2)
            val currentConditionGroup = current.iconCode.trim().take(2)
            return (previousConditionGroup.length == 2) &&
                (currentConditionGroup.length == 2) &&
                (previousConditionGroup != currentConditionGroup)
        }

        internal fun mapApiFailureToWorkerResult(result: WeatherResult): Result = when (result) {
            WeatherResult.NetworkError,
            WeatherResult.RateLimitExceeded,
            -> Result.retry()

            is WeatherResult.ServerError -> {
                if ((result.code >= 500) || (result.code == 408)) {
                    Result.retry()
                } else {
                    Result.failure()
                }
            }

            WeatherResult.CityNotFound,
            WeatherResult.Unauthorized,
            WeatherResult.ParseError,
            -> Result.failure()

            is WeatherResult.Success -> Result.success()
        }
    }

    private sealed interface SyncQueryOutcome {
        data class Fetched(
            val result: WeatherResult,
            val coordinates: CachedCoordinates?,
            val sourceLabel: String,
        ) : SyncQueryOutcome

        data object TemporaryLocationFailure : SyncQueryOutcome
        data object PermanentLocationFailure : SyncQueryOutcome
        data object NoTargetConfigured : SyncQueryOutcome
    }

    override suspend fun doWork(): Result {
        val context = applicationContext
        Log.d(
            TAG,
            "Starting background weather sync (id=$id, runAttemptCount=$runAttemptCount)",
        )

        return when (val outcome = fetchWeatherForBackgroundSync(context)) {
            SyncQueryOutcome.NoTargetConfigured -> {
                Log.w(
                    TAG,
                    "No location permission or saved city available yet - skipping background sync",
                )
                Result.success()
            }

            SyncQueryOutcome.TemporaryLocationFailure -> {
                Log.w(
                    TAG,
                    "Location reading temporarily unavailable and no fallback city exists - requesting retry",
                )
                Result.retry()
            }

            SyncQueryOutcome.PermanentLocationFailure -> {
                Log.w(
                    TAG,
                    "Location provider disabled and no fallback city exists - finishing attempt",
                )
                Result.failure()
            }

            is SyncQueryOutcome.Fetched -> {
                when (val apiResult = outcome.result) {
                    is WeatherResult.Success -> {
                        handleSuccessfulFetch(
                            context = context,
                            newWeather = apiResult.data,
                            rawJson = apiResult.rawJson,
                            coordinates = outcome.coordinates,
                            sourceLabel = outcome.sourceLabel,
                        )
                        Result.success()
                    }

                    else -> {
                        val mappedResult = mapApiFailureToWorkerResult(apiResult)
                        Log.w(
                            TAG,
                            "Background weather fetch failed (source=${outcome.sourceLabel}, error=$apiResult) -> returning $mappedResult",
                        )
                        mappedResult
                    }
                }
            }
        }
    }

    private suspend fun fetchWeatherForBackgroundSync(context: Context): SyncQueryOutcome {
        if (LocationHelper.hasLocationPermission(context)) {
            when (val locationResult = LocationHelper.getCurrentLocation(context)) {
                is LocationResult.Success -> {
                    val coords = CachedCoordinates(
                        latitude = locationResult.latitude,
                        longitude = locationResult.longitude,
                    )
                    Log.d(
                        TAG,
                        "Syncing weather using live device location: lat=${coords.latitude}, lon=${coords.longitude}",
                    )
                    return SyncQueryOutcome.Fetched(
                        result = WeatherApi.fetchWeatherByCoordinates(
                            latitude = coords.latitude,
                            longitude = coords.longitude,
                        ),
                        coordinates = coords,
                        sourceLabel = "live-location(${coords.latitude},${coords.longitude})",
                    )
                }

                LocationResult.Unavailable -> {
                    Log.w(
                        TAG,
                        "Live location unavailable in background - checking cached coordinates or city fallback",
                    )
                    val fallback = fetchUsingCachedCoordinatesOrCity(context)
                    return fallback ?: SyncQueryOutcome.TemporaryLocationFailure
                }

                LocationResult.ProviderDisabled,
                LocationResult.PermissionDenied,
                -> {
                    Log.w(
                        TAG,
                        "Live location not usable ($locationResult) - checking cached coordinates or city fallback",
                    )
                    val fallback = fetchUsingCachedCoordinatesOrCity(context)
                    return fallback ?: SyncQueryOutcome.PermanentLocationFailure
                }
            }
        }

        return fetchUsingSavedCity(context) ?: SyncQueryOutcome.NoTargetConfigured
    }

    private suspend fun fetchUsingCachedCoordinatesOrCity(context: Context): SyncQueryOutcome? {
        val cachedCoords = WeatherCache.getLastCoordinates(context)
        if (cachedCoords != null) {
            Log.d(
                TAG,
                "Syncing weather using cached coordinates: lat=${cachedCoords.latitude}, lon=${cachedCoords.longitude}",
            )
            return SyncQueryOutcome.Fetched(
                result = WeatherApi.fetchWeatherByCoordinates(
                    latitude = cachedCoords.latitude,
                    longitude = cachedCoords.longitude,
                ),
                coordinates = cachedCoords,
                sourceLabel = "cached-coords(${cachedCoords.latitude},${cachedCoords.longitude})",
            )
        }
        return fetchUsingSavedCity(context)
    }

    private suspend fun fetchUsingSavedCity(context: Context): SyncQueryOutcome? {
        val savedCity = CityPreferences.getLastCity(context).trim().ifEmpty {
            WeatherCache.getLastResponse(context)?.weather?.cityName?.trim().orEmpty()
        }
        if (savedCity.isEmpty()) {
            return null
        }
        Log.d(TAG, "Syncing weather using saved city: '$savedCity'")
        return SyncQueryOutcome.Fetched(
            result = WeatherApi.fetchWeather(savedCity),
            coordinates = null,
            sourceLabel = "city($savedCity)",
        )
    }

    private suspend fun handleSuccessfulFetch(
        context: Context,
        newWeather: WeatherData,
        rawJson: String,
        coordinates: CachedCoordinates?,
        sourceLabel: String,
    ) {
        val previousBaseline = WeatherCache.getNotificationBaseline(context)
        val nowMs = System.currentTimeMillis()
        val updatedAt = SimpleDateFormat("dd.MM.yyyy, HH:mm:ss", Locale.getDefault())
            .format(Date(nowMs))

        if (previousBaseline == null) {
            Log.d(
                TAG,
                "Initial weather baseline recorded (source=$sourceLabel): city='${newWeather.cityName}', temp=${newWeather.temperature} °C, desc='${newWeather.description}'",
            )
            WeatherCache.saveLastResponse(
                context = context,
                rawJson = rawJson,
                updatedAt = updatedAt,
                updatedEpochMs = nowMs,
                coordinates = coordinates,
                updateNotificationBaseline = true,
            )
            return
        }

        val noticeableChange = hasNoticeableWeatherChange(
            previous = previousBaseline,
            current = newWeather,
        )

        if (noticeableChange) {
            Log.d(
                TAG,
                "Noticeable weather change detected (source=$sourceLabel): '${previousBaseline.cityName}' ${previousBaseline.temperature} °C ('${previousBaseline.description}') -> '${newWeather.cityName}' ${newWeather.temperature} °C ('${newWeather.description}')",
            )
            val notificationsEnabledInPrefs =
                PermissionPreferences.isNotificationsEnabledInPrefs(context)
            if (notificationsEnabledInPrefs && WeatherNotificationHelper.canPostNotifications(context)) {
                WeatherNotificationHelper.showWeatherChangeNotification(
                    context = context,
                    cityName = newWeather.cityName,
                    previousTemperature = previousBaseline.temperature,
                    currentTemperature = newWeather.temperature,
                    description = newWeather.description,
                )
            } else {
                Log.d(
                    TAG,
                    "Notification skipped despite weather change (prefEnabled=$notificationsEnabledInPrefs)",
                )
            }
            WeatherCache.saveLastResponse(
                context = context,
                rawJson = rawJson,
                updatedAt = updatedAt,
                updatedEpochMs = nowMs,
                coordinates = coordinates,
                updateNotificationBaseline = true,
            )
        } else {
            Log.d(
                TAG,
                "Background weather refreshed (source=$sourceLabel): city='${newWeather.cityName}', temp=${newWeather.temperature} °C ('${newWeather.description}') - no noticeable change vs baseline (${previousBaseline.temperature} °C, '${previousBaseline.description}'), notification skipped",
            )
            WeatherCache.saveLastResponse(
                context = context,
                rawJson = rawJson,
                updatedAt = updatedAt,
                updatedEpochMs = nowMs,
                coordinates = coordinates,
                updateNotificationBaseline = false,
            )
        }
    }
}

object WeatherWorkScheduler {
    private const val TAG = "WeatherWorkScheduler"
    const val UNIQUE_PERIODIC_WORK_NAME = "weather_periodic_sync"
    const val UNIQUE_ONE_TIME_WORK_NAME = "weather_one_time_sync"
    private const val PERIODIC_INTERVAL_MINUTES = 15L

    private fun buildNetworkConstraints(): Constraints =
        Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

    fun schedulePeriodicWeatherSync(
        context: Context,
        policy: ExistingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.KEEP,
    ) {
        val appContext = context.applicationContext
        val periodicRequest = PeriodicWorkRequestBuilder<WeatherSyncWorker>(
            PERIODIC_INTERVAL_MINUTES,
            TimeUnit.MINUTES,
        )
            .setConstraints(buildNetworkConstraints())
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                WorkRequest.MIN_BACKOFF_MILLIS,
                TimeUnit.MILLISECONDS,
            )
            .build()

        WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_WORK_NAME,
            policy,
            periodicRequest,
        )
        Log.d(
            TAG,
            "Scheduled unique periodic weather sync '$UNIQUE_PERIODIC_WORK_NAME' (interval=${PERIODIC_INTERVAL_MINUTES}m, policy=$policy)",
        )
    }

    fun enqueueOneTimeWeatherSync(context: Context) {
        val appContext = context.applicationContext
        val oneTimeRequest = OneTimeWorkRequestBuilder<WeatherSyncWorker>()
            .setConstraints(buildNetworkConstraints())
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                WorkRequest.MIN_BACKOFF_MILLIS,
                TimeUnit.MILLISECONDS,
            )
            .build()

        WorkManager.getInstance(appContext).enqueueUniqueWork(
            UNIQUE_ONE_TIME_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            oneTimeRequest,
        )
        Log.d(TAG, "Enqueued one-time weather sync '$UNIQUE_ONE_TIME_WORK_NAME'")
    }

    fun cancelWeatherSync(context: Context) {
        val appContext = context.applicationContext
        val workManager = WorkManager.getInstance(appContext)
        workManager.cancelUniqueWork(UNIQUE_PERIODIC_WORK_NAME)
        workManager.cancelUniqueWork(UNIQUE_ONE_TIME_WORK_NAME)
        Log.d(
            TAG,
            "Cancelled background weather sync ('$UNIQUE_PERIODIC_WORK_NAME' and '$UNIQUE_ONE_TIME_WORK_NAME')",
        )
    }
}
