package com.example.konspekt7

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

data class WeatherData(
    val cityName: String,
    val temperature: Double,
    val feelsLike: Double,
    val description: String,
    val iconCode: String,
    val humidity: Int,
    val pressure: Int,
    val windSpeed: Double,
    val clouds: Int,
)

sealed interface WeatherResult {
    data class Success(
        val data: WeatherData,
        val rawJson: String,
    ) : WeatherResult

    data object CityNotFound : WeatherResult
    data object Unauthorized : WeatherResult
    data object RateLimitExceeded : WeatherResult
    data object NetworkError : WeatherResult
    data object ParseError : WeatherResult
    data class ServerError(val code: Int) : WeatherResult
}

object WeatherApi {
    private const val TAG = "WeatherApi"
    private const val BASE_URL = "https://api.openweathermap.org/data/2.5/weather"
    private const val ICON_BASE_URL = "https://openweathermap.org/img/wn"
    private const val HTTP_TOO_MANY_REQUESTS = 429
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 10_000

    suspend fun fetchWeather(city: String): WeatherResult = withContext(Dispatchers.IO) {
        val encodedCity = URLEncoder.encode(city.trim(), StandardCharsets.UTF_8.name())
        val lang = Locale.getDefault().language.ifBlank { "pl" }
        val urlString =
            "$BASE_URL?q=$encodedCity&appid=${BuildConfig.OPENWEATHER_API_KEY}&units=metric&lang=$lang"
        fetchWeatherFromUrl(
            urlString = urlString,
            logLabel = city,
            fallbackCity = city,
        )
    }

    suspend fun fetchWeatherByCoordinates(
        latitude: Double,
        longitude: Double,
    ): WeatherResult = withContext(Dispatchers.IO) {
        val lang = Locale.getDefault().language.ifBlank { "pl" }
        val urlString = String.format(
            Locale.US,
            "%s?lat=%f&lon=%f&appid=%s&units=metric&lang=%s",
            BASE_URL,
            latitude,
            longitude,
            BuildConfig.OPENWEATHER_API_KEY,
            lang,
        )
        fetchWeatherFromUrl(
            urlString = urlString,
            logLabel = "$latitude,$longitude",
            fallbackCity = "",
        )
    }

    private fun fetchWeatherFromUrl(
        urlString: String,
        logLabel: String,
        fallbackCity: String,
    ): WeatherResult {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
            }

            val responseCode = connection.responseCode
            Log.d(TAG, "HTTP $responseCode for '$logLabel'")

            when (responseCode) {
                in 200..299 -> {
                    val rawResponse = connection.inputStream.bufferedReader().use { it.readText() }
                    Log.d(TAG, "Body for '$logLabel': $rawResponse")
                    WeatherResult.Success(
                        data = parseWeatherJson(rawResponse, fallbackCity = fallbackCity),
                        rawJson = rawResponse,
                    )
                }

                HttpURLConnection.HTTP_NOT_FOUND -> {
                    Log.w(TAG, "Location/city not found (HTTP 404): '$logLabel'")
                    WeatherResult.CityNotFound
                }

                HttpURLConnection.HTTP_UNAUTHORIZED -> {
                    Log.e(
                        TAG,
                        "OpenWeather API key rejected (HTTP 401). Check OPENWEATHER_API_KEY in local.properties."
                    )
                    WeatherResult.Unauthorized
                }

                HTTP_TOO_MANY_REQUESTS -> {
                    val errorBody = connection.errorStream?.bufferedReader()?.use { it.readText() }
                    Log.w(TAG, "Rate limit exceeded (HTTP 429) for '$logLabel': $errorBody")
                    WeatherResult.RateLimitExceeded
                }

                else -> {
                    val errorBody = connection.errorStream?.bufferedReader()?.use { it.readText() }
                    Log.e(TAG, "Unexpected HTTP $responseCode for '$logLabel': $errorBody")
                    WeatherResult.ServerError(responseCode)
                }
            }
        } catch (e: JSONException) {
            Log.e(TAG, "Failed to parse JSON response for '$logLabel'", e)
            WeatherResult.ParseError
        } catch (e: IOException) {
            Log.e(TAG, "Network error or timeout for '$logLabel'", e)
            WeatherResult.NetworkError
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun fetchWeatherIcon(iconCode: String): Bitmap? = withContext(Dispatchers.IO) {
        val trimmedCode = iconCode.trim()
        if (trimmedCode.isEmpty()) return@withContext null

        val encodedCode = URLEncoder.encode(trimmedCode, StandardCharsets.UTF_8.name())
        val urlString = "$ICON_BASE_URL/$encodedCode@4x.png"

        var connection: HttpURLConnection? = null
        try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
            }

            val responseCode = connection.responseCode
            if (responseCode in 200..299) {
                connection.inputStream.use { input ->
                    BitmapFactory.decodeStream(input)
                }
            } else {
                Log.w(TAG, "Failed to fetch icon '$trimmedCode': HTTP $responseCode")
                null
            }
        } catch (e: IOException) {
            Log.w(TAG, "Network error while fetching icon '$trimmedCode'", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    internal fun parseWeatherJson(rawJson: String, fallbackCity: String = ""): WeatherData {
        val root = JSONObject(rawJson)
        val weatherArray = root.getJSONArray("weather")
        val weatherObject = if (weatherArray.length() > 0) weatherArray.getJSONObject(0) else null
        val description = weatherObject?.optString("description", "").orEmpty()
        val iconCode = weatherObject?.optString("icon", "").orEmpty()
        val main = root.getJSONObject("main")
        val wind = root.optJSONObject("wind")
        val clouds = root.optJSONObject("clouds")

        return WeatherData(
            cityName = root.optString("name", fallbackCity).ifBlank { fallbackCity },
            temperature = main.getDouble("temp"),
            feelsLike = main.optDouble("feels_like", Double.NaN),
            description = description,
            iconCode = iconCode,
            humidity = main.optInt("humidity", 0),
            pressure = main.optInt("pressure", 0),
            windSpeed = wind?.optDouble("speed", 0.0) ?: 0.0,
            clouds = clouds?.optInt("all", 0) ?: 0,
        )
    }
}
