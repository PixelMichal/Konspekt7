package com.example.konspekt7

import android.util.Log
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.io.IOException
import java.util.Locale

@Serializable
data class WeatherResponse(
    val name: String = "",
    val weather: List<WeatherConditionDto> = emptyList(),
    val main: MainWeatherDto,
    val wind: WindDto? = null,
    val clouds: CloudsDto? = null,
) {
    fun toWeatherData(fallbackCity: String = ""): WeatherData {
        val condition = weather.firstOrNull()
        return WeatherData(
            cityName = name.ifBlank { fallbackCity },
            temperature = main.temp,
            feelsLike = main.feelsLike ?: Double.NaN,
            description = condition?.description.orEmpty(),
            iconCode = condition?.icon.orEmpty(),
            humidity = main.humidity,
            pressure = main.pressure,
            windSpeed = wind?.speed ?: 0.0,
            clouds = clouds?.all ?: 0,
        )
    }
}

@Serializable
data class WeatherConditionDto(
    val description: String = "",
    val icon: String = "",
)

@Serializable
data class MainWeatherDto(
    val temp: Double,
    @SerialName("feels_like")
    val feelsLike: Double? = null,
    val humidity: Int = 0,
    val pressure: Int = 0,
)

@Serializable
data class WindDto(
    val speed: Double = 0.0,
)

@Serializable
data class CloudsDto(
    val all: Int = 0,
)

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

interface OpenWeatherService {
    @GET("weather")
    suspend fun getWeatherByCity(
        @Query("q") city: String,
        @Query("appid") apiKey: String = BuildConfig.OPENWEATHER_API_KEY,
        @Query("units") units: String = "metric",
        @Query("lang") lang: String = defaultApiLanguage(),
    ): WeatherResponse

    @GET("weather")
    suspend fun getWeatherByCoordinates(
        @Query("lat") latitude: Double,
        @Query("lon") longitude: Double,
        @Query("appid") apiKey: String = BuildConfig.OPENWEATHER_API_KEY,
        @Query("units") units: String = "metric",
        @Query("lang") lang: String = defaultApiLanguage(),
    ): WeatherResponse
}

private fun defaultApiLanguage(): String = Locale.getDefault().language.ifBlank { "pl" }

object WeatherApi {
    private const val TAG = "WeatherApi"
    private const val BASE_URL = "https://api.openweathermap.org/data/2.5/"
    private const val ICON_BASE_URL = "https://openweathermap.org/img/wn"

    internal val json = Json {
        ignoreUnknownKeys = true
    }

    private val service: OpenWeatherService = Retrofit.Builder()
        .baseUrl(BASE_URL)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(OpenWeatherService::class.java)

    fun buildIconUrl(iconCode: String): String? {
        val trimmedCode = iconCode.trim()
        if (trimmedCode.isEmpty()) return null
        return "$ICON_BASE_URL/$trimmedCode@4x.png"
    }

    suspend fun fetchWeather(city: String): WeatherResult {
        val trimmedCity = city.trim()
        return executeWeatherRequest(
            logLabel = trimmedCity,
            fallbackCity = trimmedCity,
        ) {
            service.getWeatherByCity(city = trimmedCity)
        }
    }

    internal fun formatCoordinatesLabel(latitude: Double, longitude: Double): String =
        String.format(Locale.US, "%.4f, %.4f", latitude, longitude)

    suspend fun fetchWeatherByCoordinates(
        latitude: Double,
        longitude: Double,
    ): WeatherResult = executeWeatherRequest(
        logLabel = "$latitude,$longitude",
        fallbackCity = formatCoordinatesLabel(latitude, longitude),
    ) {
        service.getWeatherByCoordinates(latitude = latitude, longitude = longitude)
    }

    private suspend fun executeWeatherRequest(
        logLabel: String,
        fallbackCity: String,
        request: suspend () -> WeatherResponse,
    ): WeatherResult {
        return try {
            Log.d(TAG, "Sending weather request for '$logLabel'")
            val response = request()
            Log.d(TAG, "Weather loaded for '$logLabel': $response")
            WeatherResult.Success(
                data = response.toWeatherData(fallbackCity = fallbackCity),
                rawJson = json.encodeToString(response),
            )
        } catch (e: HttpException) {
            Log.w(TAG, "HTTP ${e.code()} for '$logLabel'", e)
            when (e.code()) {
                404 -> WeatherResult.CityNotFound
                401 -> WeatherResult.Unauthorized
                429 -> WeatherResult.RateLimitExceeded
                else -> WeatherResult.ServerError(e.code())
            }
        } catch (e: SerializationException) {
            Log.e(TAG, "Failed to parse JSON response for '$logLabel'", e)
            WeatherResult.ParseError
        } catch (e: IOException) {
            Log.e(TAG, "Network error or timeout for '$logLabel'", e)
            WeatherResult.NetworkError
        }
    }

    internal fun parseWeatherJson(rawJson: String, fallbackCity: String = ""): WeatherData {
        return json.decodeFromString<WeatherResponse>(rawJson)
            .toWeatherData(fallbackCity = fallbackCity)
    }
}
