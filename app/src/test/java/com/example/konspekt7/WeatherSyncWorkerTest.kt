package com.example.konspekt7

import androidx.work.ListenableWorker.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherSyncWorkerTest {

    private fun sampleWeather(
        city: String = "Gliwice",
        temp: Double = 18.0,
        description: String = "bezchmurnie",
        iconCode: String = "01d",
    ) = WeatherData(
        cityName = city,
        temperature = temp,
        feelsLike = temp,
        description = description,
        iconCode = iconCode,
        humidity = 55,
        pressure = 1015,
        windSpeed = 3.0,
        clouds = 0,
    )

    @Test
    fun hasNoticeableWeatherChange_returnsFalseForMinorTempFluctuationAndDayNightIconSwitch() {
        val previous = sampleWeather(temp = 18.0, description = "bezchmurnie", iconCode = "01d")
        val current = sampleWeather(temp = 18.6, description = "Bezchmurnie", iconCode = "01n")

        assertFalse(WeatherSyncWorker.hasNoticeableWeatherChange(previous, current))
    }

    @Test
    fun hasNoticeableWeatherChange_returnsTrueWhenTemperatureChangesByAtLeastOneDegree() {
        val previous = sampleWeather(temp = 18.0)
        val warmer = sampleWeather(temp = 19.0)
        val colder = sampleWeather(temp = 16.5)

        assertTrue(WeatherSyncWorker.hasNoticeableWeatherChange(previous, warmer))
        assertTrue(WeatherSyncWorker.hasNoticeableWeatherChange(previous, colder))
    }

    @Test
    fun hasNoticeableWeatherChange_returnsTrueWhenWeatherConditionChanges() {
        val previous = sampleWeather(temp = 18.0, description = "bezchmurnie", iconCode = "01d")
        val rainy = sampleWeather(temp = 18.2, description = "umiarkowane opady deszczu", iconCode = "10d")

        assertTrue(WeatherSyncWorker.hasNoticeableWeatherChange(previous, rainy))
    }

    @Test
    fun mapApiFailureToWorkerResult_returnsRetryOnTransientFailuresAndFailureOnPermanentOnes() {
        assertEquals(
            Result.retry(),
            WeatherSyncWorker.mapApiFailureToWorkerResult(WeatherResult.NetworkError),
        )
        assertEquals(
            Result.retry(),
            WeatherSyncWorker.mapApiFailureToWorkerResult(WeatherResult.RateLimitExceeded),
        )
        assertEquals(
            Result.retry(),
            WeatherSyncWorker.mapApiFailureToWorkerResult(WeatherResult.ServerError(503)),
        )
        assertEquals(
            Result.retry(),
            WeatherSyncWorker.mapApiFailureToWorkerResult(WeatherResult.ServerError(408)),
        )

        assertEquals(
            Result.failure(),
            WeatherSyncWorker.mapApiFailureToWorkerResult(WeatherResult.CityNotFound),
        )
        assertEquals(
            Result.failure(),
            WeatherSyncWorker.mapApiFailureToWorkerResult(WeatherResult.Unauthorized),
        )
        assertEquals(
            Result.failure(),
            WeatherSyncWorker.mapApiFailureToWorkerResult(WeatherResult.ParseError),
        )
        assertEquals(
            Result.failure(),
            WeatherSyncWorker.mapApiFailureToWorkerResult(WeatherResult.ServerError(400)),
        )
    }
}
