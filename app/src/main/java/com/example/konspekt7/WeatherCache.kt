package com.example.konspekt7

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

data class CachedWeather(
    val weather: WeatherData,
    val updatedAt: String,
    val iconBitmap: Bitmap?,
)

object WeatherCache {
    private val KEY_LAST_RAW_JSON = stringPreferencesKey("last_weather_raw_json")
    private val KEY_LAST_UPDATED_AT = stringPreferencesKey("last_weather_updated_at")
    private const val ICON_CACHE_FILE = "last_weather_icon.png"

    suspend fun saveLastResponse(context: Context, rawJson: String, updatedAt: String) {
        context.weatherDataStore.edit { preferences ->
            preferences[KEY_LAST_RAW_JSON] = rawJson
            preferences[KEY_LAST_UPDATED_AT] = updatedAt
        }
    }

    suspend fun saveLastIcon(context: Context, bitmap: Bitmap) = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(context.cacheDir, ICON_CACHE_FILE)
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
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
        if (rawJson.isNullOrBlank() || updatedAt.isNullOrBlank()) {
            return null
        }

        val weather = try {
            WeatherApi.parseWeatherJson(rawJson)
        } catch (_: JSONException) {
            return null
        }

        val iconBitmap = withContext(Dispatchers.IO) {
            val iconFile = File(context.cacheDir, ICON_CACHE_FILE)
            if (iconFile.exists()) {
                runCatching { BitmapFactory.decodeFile(iconFile.absolutePath) }.getOrNull()
            } else {
                null
            }
        }

        return CachedWeather(
            weather = weather,
            updatedAt = updatedAt,
            iconBitmap = iconBitmap,
        )
    }
}
