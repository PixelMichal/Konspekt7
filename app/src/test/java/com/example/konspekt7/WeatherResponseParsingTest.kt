package com.example.konspekt7

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WeatherResponseParsingTest {

    private fun readResource(path: String): String {
        val stream = requireNotNull(javaClass.getResourceAsStream(path)) {
            "Test resource not found: $path"
        }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    @Test
    fun parseSavedResponse_returnsExpectedFieldValues() {
        val rawJson = readResource("/weather_tarnow.json")

        val weather = WeatherApi.parseWeatherJson(rawJson)

        assertEquals("Tarnów", weather.cityName)
        assertEquals(17.24, weather.temperature, 0.001)
        assertEquals(16.81, weather.feelsLike, 0.001)
        assertEquals("zachmurzenie małe", weather.description)
        assertEquals("02d", weather.iconCode)
        assertEquals(62, weather.humidity)
        assertEquals(1013, weather.pressure)
        assertEquals(3.6, weather.windSpeed, 0.001)
        assertEquals(20, weather.clouds)
    }

    @Test
    fun parseResponseWithAdditionalUnknownField_succeedsWithoutCodeChanges() {
        val jsonWithUnknownFields = """
            {
              "name": "Kraków",
              "weather": [
                {
                  "description": "bezchmurnie",
                  "icon": "01n",
                  "future_condition_tag": "clear_night_v2"
                }
              ],
              "main": {
                "temp": 9.5,
                "feels_like": 8.1,
                "humidity": 71,
                "pressure": 1021,
                "dew_point": 4.2
              },
              "wind": {
                "speed": 2.1
              },
              "clouds": {
                "all": 0
              },
              "unexpected_api_field": "added_without_notice",
              "uv_index": 0.0
            }
        """.trimIndent()

        val weather = WeatherApi.parseWeatherJson(jsonWithUnknownFields)

        assertEquals("Kraków", weather.cityName)
        assertEquals(9.5, weather.temperature, 0.001)
        assertEquals(8.1, weather.feelsLike, 0.001)
        assertEquals("bezchmurnie", weather.description)
        assertEquals("01n", weather.iconCode)
        assertEquals(71, weather.humidity)
        assertEquals(1021, weather.pressure)
        assertEquals(2.1, weather.windSpeed, 0.001)
        assertEquals(0, weather.clouds)
    }

    @Test
    fun buildIconUrl_buildsExpectedUrls() {
        assertEquals(
            "https://openweathermap.org/img/wn/02d@4x.png",
            WeatherApi.buildIconUrl("02d"),
        )
        assertEquals(
            "https://openweathermap.org/img/wn/01n@4x.png",
            WeatherApi.buildIconUrl("01n"),
        )
        assertNotNull(WeatherApi.buildIconUrl("10d"))
        assertNull(WeatherApi.buildIconUrl("   "))
    }

    @Test
    fun parseCoordinateResponseWithoutCityName_usesFormattedCoordinatesFallback() {
        val unnamedCoordinateJson = """
            {
              "name": "",
              "weather": [
                {
                  "description": "bezchmurnie",
                  "icon": "01d"
                }
              ],
              "main": {
                "temp": 14.0,
                "feels_like": 13.5,
                "humidity": 55,
                "pressure": 1015
              }
            }
        """.trimIndent()

        val fallback = WeatherApi.formatCoordinatesLabel(50.2886, 18.6778)
        val weather = WeatherApi.parseWeatherJson(unnamedCoordinateJson, fallbackCity = fallback)

        assertEquals("50.2886, 18.6778", weather.cityName)
        assertEquals(14.0, weather.temperature, 0.001)
    }
}
