package com.example.konspekt7

import android.content.Context
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerializationException
import java.io.IOException

data class CachedWeather(
    val weather: WeatherData,
    val updatedAt: String,
    val updatedEpochMs: Long?,
)

data class CachedCoordinates(
    val latitude: Double,
    val longitude: Double,
)

object WeatherCache {
    private val KEY_LAST_RAW_JSON = stringPreferencesKey("last_weather_raw_json")
    private val KEY_LAST_UPDATED_AT = stringPreferencesKey("last_weather_updated_at")
    private val KEY_LAST_UPDATED_EPOCH_MS = longPreferencesKey("last_weather_updated_epoch_ms")
    private val KEY_BASELINE_RAW_JSON = stringPreferencesKey("baseline_weather_raw_json")
    private val KEY_LAST_LATITUDE = doublePreferencesKey("last_weather_latitude")
    private val KEY_LAST_LONGITUDE = doublePreferencesKey("last_weather_longitude")

    suspend fun saveLastResponse(
        context: Context,
        rawJson: String,
        updatedAt: String,
        updatedEpochMs: Long,
        coordinates: CachedCoordinates? = null,
        updateNotificationBaseline: Boolean = true,
    ) {
        context.weatherDataStore.edit { preferences ->
            preferences[KEY_LAST_RAW_JSON] = rawJson
            preferences[KEY_LAST_UPDATED_AT] = updatedAt
            preferences[KEY_LAST_UPDATED_EPOCH_MS] = updatedEpochMs
            if (updateNotificationBaseline) {
                preferences[KEY_BASELINE_RAW_JSON] = rawJson
            }
            if (coordinates != null) {
                preferences[KEY_LAST_LATITUDE] = coordinates.latitude
                preferences[KEY_LAST_LONGITUDE] = coordinates.longitude
            } else {
                preferences.remove(KEY_LAST_LATITUDE)
                preferences.remove(KEY_LAST_LONGITUDE)
            }
        }
    }

    suspend fun getLastResponse(context: Context): CachedWeather? {
        val preferences = readPreferences(context)
        val rawJson = preferences[KEY_LAST_RAW_JSON]
        val updatedAt = preferences[KEY_LAST_UPDATED_AT]
        val updatedEpochMs = preferences[KEY_LAST_UPDATED_EPOCH_MS]
        if (rawJson.isNullOrBlank() || updatedAt.isNullOrBlank()) {
            return null
        }

        val weather = parseWeatherOrNull(rawJson) ?: return null
        return CachedWeather(
            weather = weather,
            updatedAt = updatedAt,
            updatedEpochMs = updatedEpochMs,
        )
    }

    suspend fun getNotificationBaseline(context: Context): WeatherData? {
        val preferences = readPreferences(context)
        val baselineJson = preferences[KEY_BASELINE_RAW_JSON] ?: preferences[KEY_LAST_RAW_JSON]
        if (baselineJson.isNullOrBlank()) {
            return null
        }
        return parseWeatherOrNull(baselineJson)
    }

    suspend fun getLastCoordinates(context: Context): CachedCoordinates? {
        val preferences = readPreferences(context)
        val lat = preferences[KEY_LAST_LATITUDE]
        val lon = preferences[KEY_LAST_LONGITUDE]
        return if ((lat != null) && (lon != null)) {
            CachedCoordinates(latitude = lat, longitude = lon)
        } else {
            null
        }
    }

    private suspend fun readPreferences(context: Context) =
        context.weatherDataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .first()

    private fun parseWeatherOrNull(rawJson: String): WeatherData? {
        return try {
            WeatherApi.parseWeatherJson(rawJson)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
