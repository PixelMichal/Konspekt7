package com.example.konspekt7

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface WeatherUiState {
    data object Loading : WeatherUiState
    data class Success(
        val weather: WeatherData,
        val lastUpdatedTime: String,
        val iconBitmap: ImageBitmap? = null,
        val isRefreshing: Boolean = false,
        val isStale: Boolean = false,
        @param:StringRes val refreshErrorResId: Int? = null,
    ) : WeatherUiState

    data class Error(@param:StringRes val messageResId: Int) : WeatherUiState
}

class WeatherViewModel(application: Application) : AndroidViewModel(application) {

    var uiState by mutableStateOf<WeatherUiState>(WeatherUiState.Loading)
        private set

    private var requestStarted = false
    private var requestedCity = ""
    private var useCurrentLocationMode = false

    fun loadWeather(city: String, useCurrentLocation: Boolean = false) {
        if (requestStarted) return
        requestStarted = true
        useCurrentLocationMode = useCurrentLocation

        if (useCurrentLocation) {
            uiState = WeatherUiState.Loading
            viewModelScope.launch {
                val result = fetchCurrentLocationWeather()
                applyInitialResult(result)
            }
            return
        }

        val trimmedCity = city.trim()
        requestedCity = trimmedCity
        if (trimmedCity.isEmpty()) {
            uiState = WeatherUiState.Error(R.string.error_empty_city)
            return
        }

        uiState = WeatherUiState.Loading
        viewModelScope.launch {
            val result = WeatherApi.fetchWeather(trimmedCity)
            applyInitialResult(Outcome.FromApi(result))
        }
    }

    fun refresh() {
        val currentState = uiState as? WeatherUiState.Success ?: return
        if (currentState.isRefreshing) return
        if (!useCurrentLocationMode && requestedCity.isEmpty()) return

        uiState = currentState.copy(isRefreshing = true, refreshErrorResId = null)
        viewModelScope.launch {
            val outcome = if (useCurrentLocationMode) {
                fetchCurrentLocationWeather()
            } else {
                Outcome.FromApi(WeatherApi.fetchWeather(requestedCity))
            }

            when (outcome) {
                is Outcome.FromApi -> {
                    when (val result = outcome.result) {
                        is WeatherResult.Success -> {
                            applyRefreshSuccess(currentState, result.data, result.rawJson)
                        }

                        WeatherResult.NetworkError -> {
                            applyRefreshError(
                                fallbackState = currentState,
                                errorResId = R.string.error_network,
                                markStale = true,
                            )
                        }

                        else -> {
                            applyRefreshError(
                                fallbackState = currentState,
                                errorResId = mapErrorResId(result),
                                markStale = false,
                            )
                        }
                    }
                }

                is Outcome.LocationFailed -> {
                    applyRefreshError(
                        fallbackState = currentState,
                        errorResId = outcome.errorResId,
                        markStale = false,
                    )
                }
            }
        }
    }

    fun clearRefreshError() {
        val currentState = uiState as? WeatherUiState.Success ?: return
        if (currentState.refreshErrorResId != null) {
            uiState = currentState.copy(refreshErrorResId = null)
        }
    }

    private sealed interface Outcome {
        data class FromApi(val result: WeatherResult) : Outcome
        data class LocationFailed(@param:StringRes val errorResId: Int) : Outcome
    }

    private suspend fun fetchCurrentLocationWeather(): Outcome {
        return when (val location = LocationHelper.getCurrentLocation(getApplication())) {
            is LocationResult.Success -> {
                Outcome.FromApi(
                    WeatherApi.fetchWeatherByCoordinates(
                        latitude = location.latitude,
                        longitude = location.longitude,
                    )
                )
            }

            LocationResult.PermissionDenied -> {
                Outcome.LocationFailed(R.string.error_location_permission)
            }

            LocationResult.ProviderDisabled -> {
                Outcome.LocationFailed(R.string.error_location_disabled)
            }

            LocationResult.Unavailable -> {
                Outcome.LocationFailed(R.string.error_location_unavailable)
            }
        }
    }

    private suspend fun applyInitialResult(outcome: Outcome) {
        when (outcome) {
            is Outcome.FromApi -> {
                when (val result = outcome.result) {
                    is WeatherResult.Success -> {
                        val updatedAt = currentTimeFormatted()
                        CityPreferences.saveLastCity(getApplication(), result.data.cityName)
                        WeatherCache.saveLastResponse(
                            context = getApplication(),
                            rawJson = result.rawJson,
                            updatedAt = updatedAt,
                        )
                        uiState = WeatherUiState.Success(
                            weather = result.data,
                            lastUpdatedTime = updatedAt,
                            isStale = false,
                        )
                        fetchAndAttachIcon(result.data, updatedAt)
                    }

                    WeatherResult.NetworkError -> {
                        val cached = WeatherCache.getLastResponse(getApplication())
                        uiState = if (cached != null) {
                            WeatherUiState.Success(
                                weather = cached.weather,
                                lastUpdatedTime = cached.updatedAt,
                                iconBitmap = cached.iconBitmap?.asImageBitmap(),
                                isStale = true,
                            )
                        } else {
                            WeatherUiState.Error(R.string.error_network)
                        }
                    }

                    else -> {
                        uiState = WeatherUiState.Error(mapErrorResId(result))
                    }
                }
            }

            is Outcome.LocationFailed -> {
                uiState = WeatherUiState.Error(outcome.errorResId)
            }
        }
    }

    private suspend fun applyRefreshSuccess(
        fallbackState: WeatherUiState.Success,
        newWeather: WeatherData,
        rawJson: String,
    ) {
        val updatedAt = currentTimeFormatted()
        CityPreferences.saveLastCity(getApplication(), newWeather.cityName)
        WeatherCache.saveLastResponse(
            context = getApplication(),
            rawJson = rawJson,
            updatedAt = updatedAt,
        )
        val latest = uiState as? WeatherUiState.Success ?: fallbackState
        uiState = latest.copy(
            weather = newWeather,
            lastUpdatedTime = updatedAt,
            iconBitmap = if (newWeather.iconCode == latest.weather.iconCode) {
                latest.iconBitmap
            } else {
                null
            },
            isRefreshing = false,
            isStale = false,
            refreshErrorResId = null,
        )
        fetchAndAttachIcon(newWeather, updatedAt)
    }

    private fun applyRefreshError(
        fallbackState: WeatherUiState.Success,
        @StringRes errorResId: Int,
        markStale: Boolean,
    ) {
        val latest = uiState as? WeatherUiState.Success ?: fallbackState
        uiState = latest.copy(
            isRefreshing = false,
            isStale = latest.isStale || markStale,
            refreshErrorResId = errorResId,
        )
    }

    private suspend fun fetchAndAttachIcon(weather: WeatherData, updatedAt: String) {
        val bitmap = WeatherApi.fetchWeatherIcon(weather.iconCode) ?: return
        WeatherCache.saveLastIcon(getApplication(), bitmap)
        val latest = uiState as? WeatherUiState.Success ?: return
        if (!latest.isStale && latest.lastUpdatedTime == updatedAt && latest.weather == weather) {
            uiState = latest.copy(iconBitmap = bitmap.asImageBitmap())
        }
    }

    @StringRes
    private fun mapErrorResId(result: WeatherResult): Int = when (result) {
        WeatherResult.CityNotFound -> R.string.error_city_not_found
        WeatherResult.NetworkError -> R.string.error_network
        WeatherResult.Unauthorized -> R.string.error_unauthorized
        WeatherResult.RateLimitExceeded -> R.string.error_rate_limit
        WeatherResult.ParseError -> R.string.error_parse
        is WeatherResult.ServerError -> R.string.error_server
        is WeatherResult.Success -> R.string.error_server
    }

    private fun currentTimeFormatted(): String {
        val formatter = SimpleDateFormat("dd.MM.yyyy, HH:mm:ss", Locale.getDefault())
        return formatter.format(Date())
    }
}
