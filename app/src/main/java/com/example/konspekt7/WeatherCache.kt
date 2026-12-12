package com.example.konspekt7

import android.content.Context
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

object WeatherCache {
    private val KEY_LAST_RAW_JSON = stringPreferencesKey("last_weather_raw_json")
    private val KEY_LAST_UPDATED_AT = stringPreferencesKey("last_weather_updated_at")
    private val KEY_LAST_UPDATED_EPOCH_MS = longPreferencesKey("last_weather_updated_epoch_ms")

    suspend fun saveLastResponse(
        context: Context,
        rawJson: String,
        updatedAt: String,
        updatedEpochMs: Long,
    ) {
        context.weatherDataStore.edit { preferences ->
            preferences[KEY_LAST_RAW_JSON] = rawJson
            preferences[KEY_LAST_UPDATED_AT] = updatedAt
            preferences[KEY_LAST_UPDATED_EPOCH_MS] = updatedEpochMs
        }
    }

    suspend fun getLastResponse(context: Context): CachedWeather? {
        val preferences = context.weatherDataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .first()

        val rawJson = preferences[KEY_LAST_RAW_JSON]
        val updatedAt = preferences[KEY_LAST_UPDATED_AT]
        val updatedEpochMs = preferences[KEY_LAST_UPDATED_EPOCH_MS]
        if (rawJson.isNullOrBlank() || updatedAt.isNullOrBlank()) {
            return null
        }

        val weather = try {
            WeatherApi.parseWeatherJson(rawJson)
        } catch (_: SerializationException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        }

        return CachedWeather(
            weather = weather,
            updatedAt = updatedAt,
            updatedEpochMs = updatedEpochMs,
        )
    }
}
