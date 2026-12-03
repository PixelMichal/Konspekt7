package com.example.konspekt7

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONException
import java.io.IOException

private const val DATASTORE_NAME = "weather_preferences"

internal val Context.weatherDataStore: DataStore<Preferences> by preferencesDataStore(
    name = DATASTORE_NAME,
    produceMigrations = { context ->
        listOf(SharedPreferencesMigration(context, DATASTORE_NAME))
    },
)

object CityPreferences {
    private val KEY_LAST_CITY = stringPreferencesKey("last_valid_city")
    private val KEY_RECENT_CITIES = stringPreferencesKey("recent_valid_cities")
    private const val MAX_RECENT_CITIES = 5

    fun recentCitiesFlow(context: Context): Flow<List<String>> =
        context.weatherDataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .map { preferences ->
                parseRecentCities(preferences)
            }

    suspend fun getLastCity(context: Context): String {
        val preferences = context.weatherDataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .first()
        return preferences[KEY_LAST_CITY].orEmpty()
    }

    suspend fun saveLastCity(context: Context, city: String) {
        val trimmed = city.trim()
        if (trimmed.isEmpty()) return

        context.weatherDataStore.edit { preferences ->
            val currentRecent = parseRecentCities(preferences)
            val updatedRecent = buildList {
                add(trimmed)
                currentRecent
                    .asSequence()
                    .filterNot { it.equals(trimmed, ignoreCase = true) }
                    .take(MAX_RECENT_CITIES - 1)
                    .forEach { add(it) }
            }

            val jsonArray = JSONArray().apply {
                updatedRecent.forEach { put(it) }
            }

            preferences[KEY_LAST_CITY] = trimmed
            preferences[KEY_RECENT_CITIES] = jsonArray.toString()
        }
    }

    private fun parseRecentCities(preferences: Preferences): List<String> {
        val rawJson = preferences[KEY_RECENT_CITIES]
        if (rawJson.isNullOrBlank()) {
            val last = preferences[KEY_LAST_CITY].orEmpty()
            return if (last.isNotBlank()) listOf(last) else emptyList()
        }

        return try {
            val array = JSONArray(rawJson)
            buildList {
                for (i in 0 until array.length()) {
                    val value = array.optString(i, "").trim()
                    if (value.isNotEmpty()) add(value)
                }
            }
        } catch (_: JSONException) {
            emptyList()
        }
    }
}
