package com.example.konspekt7

import android.app.Application
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.time.Duration.Companion.minutes

data class WeatherUiState(
    val requestedCity: String = "",
    val useCurrentLocation: Boolean = false,
    val weather: WeatherData? = null,
    val lastUpdatedTime: String? = null,
    val lastUpdatedEpochMs: Long? = null,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isOnline: Boolean = true,
    val isStale: Boolean = false,
    @param:StringRes val fatalErrorResId: Int? = null,
    @param:StringRes val refreshErrorResId: Int? = null,
)

class WeatherViewModel(
    application: Application,
    savedStateHandle: SavedStateHandle,
) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "WeatherViewModel"
        private val AUTO_REFRESH_INTERVAL = 5.minutes
    }

    private val requestedCity: String =
        savedStateHandle.get<String>(WeatherActivity.EXTRA_CITY).orEmpty().trim()
    private val useCurrentLocationMode: Boolean =
        savedStateHandle.get<Boolean>(WeatherActivity.EXTRA_USE_CURRENT_LOCATION) ?: false

    private val _uiState = MutableStateFlow(
        WeatherUiState(
            requestedCity = requestedCity,
            useCurrentLocation = useCurrentLocationMode,
            isLoading = true,
            isOnline = NetworkMonitor.isOnlineNow(application),
        )
    )
    val uiState: StateFlow<WeatherUiState> = _uiState.asStateFlow()

    private var autoRefreshJob: Job? = null
    private var networkObserverJob: Job? = null
    private var isInForeground: Boolean = false

    init {
        Log.d(
            TAG,
            "[${currentTimeFormatted()}] ViewModel initialized: city='$requestedCity', useCurrentLocation=$useCurrentLocationMode, isOnline=${_uiState.value.isOnline}"
        )
        loadInitialWeather()
    }

    fun onForeground() {
        if (isInForeground) return
        isInForeground = true
        observeNetworkState()
        if (_uiState.value.isOnline) {
            startAutoRefreshLoop()
        }
    }

    fun onBackground() {
        if (!isInForeground) return
        isInForeground = false
        stopAutoRefreshLoop("app moved to background")
        networkObserverJob?.cancel()
        networkObserverJob = null
        Log.d(TAG, "[${currentTimeFormatted()}] Stopped network observer (app moved to background)")
    }

    private fun observeNetworkState() {
        if (networkObserverJob?.isActive == true) return
        networkObserverJob = viewModelScope.launch {
            NetworkMonitor.observeInternetAvailability(getApplication()).collect { online ->
                val previous = _uiState.value
                val wasOffline = !previous.isOnline
                Log.d(
                    TAG,
                    "[${currentTimeFormatted()}] Connectivity changed: isOnline=$online (wasOffline=$wasOffline)"
                )

                _uiState.update { it.copy(isOnline = online) }

                if (!online) {
                    stopAutoRefreshLoop("network lost")
                } else {
                    startAutoRefreshLoop()
                    if (wasOffline) {
                        if (previous.weather != null) {
                            Log.d(
                                TAG,
                                "[${currentTimeFormatted()}] Network restored - refreshing weather automatically"
                            )
                            performRefresh(source = "network-restored")
                        } else if (!previous.isLoading) {
                            Log.d(
                                TAG,
                                "[${currentTimeFormatted()}] Network restored - loading initial weather"
                            )
                            loadInitialWeather()
                        }
                    }
                }
            }
        }
    }

    private fun startAutoRefreshLoop() {
        if (!isInForeground || !_uiState.value.isOnline) return
        if (autoRefreshJob?.isActive == true) return
        Log.d(TAG, "[${currentTimeFormatted()}] Auto-refresh countdown started (every 5 min)")
        autoRefreshJob = viewModelScope.launch {
            while (true) {
                delay(AUTO_REFRESH_INTERVAL)
                val current = _uiState.value
                if (current.weather != null && current.isOnline) {
                    Log.d(TAG, "[${currentTimeFormatted()}] Auto-refresh triggered (5 min elapsed)")
                    performRefresh(source = "auto-5min")
                }
            }
        }
    }

    private fun stopAutoRefreshLoop(reason: String) {
        if (autoRefreshJob == null) return
        autoRefreshJob?.cancel()
        autoRefreshJob = null
        Log.d(TAG, "[${currentTimeFormatted()}] Auto-refresh paused ($reason)")
    }

    private fun loadInitialWeather() {
        if (!NetworkMonitor.isOnlineNow(getApplication())) {
            Log.d(TAG, "[${currentTimeFormatted()}] Offline before initial request - checking cache")
            _uiState.update { it.copy(isOnline = false, isLoading = true, fatalErrorResId = null) }
            viewModelScope.launch {
                applyInitialResult(Outcome.FromApi(WeatherResult.NetworkError))
            }
            return
        }

        if (useCurrentLocationMode) {
            _uiState.update { it.copy(isLoading = true, fatalErrorResId = null) }
            viewModelScope.launch {
                Log.d(TAG, "[${currentTimeFormatted()}] Initial weather request (current location)")
                val outcome = fetchCurrentLocationWeather()
                applyInitialResult(outcome)
            }
            return
        }

        if (requestedCity.isEmpty()) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    fatalErrorResId = R.string.error_empty_city,
                )
            }
            return
        }

        _uiState.update { it.copy(isLoading = true, fatalErrorResId = null) }
        viewModelScope.launch {
            Log.d(TAG, "[${currentTimeFormatted()}] Initial weather request for '$requestedCity'")
            val result = WeatherApi.fetchWeather(requestedCity)
            applyInitialResult(Outcome.FromApi(result))
        }
    }

    fun refresh() {
        val currentState = _uiState.value
        if (!currentState.isOnline) {
            Log.d(TAG, "[${currentTimeFormatted()}] Manual refresh ignored - offline")
            return
        }
        if (currentState.weather == null || currentState.isRefreshing) return
        if (!useCurrentLocationMode && requestedCity.isEmpty()) return

        viewModelScope.launch {
            performRefresh(source = "manual")
        }
    }

    private suspend fun performRefresh(source: String) {
        val currentState = _uiState.value
        if (!currentState.isOnline || currentState.weather == null || currentState.isRefreshing) {
            return
        }
        if (!useCurrentLocationMode && requestedCity.isEmpty()) return

        Log.d(TAG, "[${currentTimeFormatted()}] Starting refresh (source=$source)")
        _uiState.update { it.copy(isRefreshing = true, refreshErrorResId = null) }
        try {
            val outcome = if (useCurrentLocationMode) {
                fetchCurrentLocationWeather()
            } else {
                Outcome.FromApi(WeatherApi.fetchWeather(requestedCity))
            }

            when (outcome) {
                is Outcome.FromApi -> {
                    when (val result = outcome.result) {
                        is WeatherResult.Success -> {
                            applyRefreshSuccess(
                                newWeather = result.data,
                                rawJson = result.rawJson,
                                coordinates = outcome.coordinates,
                            )
                        }

                        WeatherResult.NetworkError -> {
                            applyRefreshError(
                                errorResId = R.string.error_network,
                                markStale = true,
                            )
                        }

                        else -> {
                            applyRefreshError(
                                errorResId = mapErrorResId(result),
                                markStale = false,
                            )
                        }
                    }
                }

                is Outcome.LocationFailed -> {
                    applyRefreshError(
                        errorResId = outcome.errorResId,
                        markStale = false,
                    )
                }
            }
        } finally {
            _uiState.update { it.copy(isRefreshing = false) }
        }
    }

    fun clearRefreshError() {
        _uiState.update { state ->
            if (state.refreshErrorResId != null) {
                state.copy(refreshErrorResId = null)
            } else {
                state
            }
        }
    }

    private sealed interface Outcome {
        data class FromApi(
            val result: WeatherResult,
            val coordinates: CachedCoordinates? = null,
        ) : Outcome
        data class LocationFailed(@param:StringRes val errorResId: Int) : Outcome
    }

    private suspend fun fetchCurrentLocationWeather(): Outcome {
        return when (val location = LocationHelper.getCurrentLocation(getApplication())) {
            is LocationResult.Success -> {
                Log.d(
                    TAG,
                    "[${currentTimeFormatted()}] Requesting weather for coordinates: lat=${location.latitude}, lon=${location.longitude}",
                )
                val coords = CachedCoordinates(
                    latitude = location.latitude,
                    longitude = location.longitude,
                )
                Outcome.FromApi(
                    result = WeatherApi.fetchWeatherByCoordinates(
                        latitude = location.latitude,
                        longitude = location.longitude,
                    ),
                    coordinates = coords,
                )
            }

            LocationResult.PermissionDenied -> {
                Log.w(TAG, "[${currentTimeFormatted()}] Location failed: permission denied")
                Outcome.LocationFailed(R.string.error_location_permission)
            }

            LocationResult.ProviderDisabled -> {
                Log.w(TAG, "[${currentTimeFormatted()}] Location failed: location services disabled")
                Outcome.LocationFailed(R.string.error_location_disabled)
            }

            LocationResult.Unavailable -> {
                Log.w(TAG, "[${currentTimeFormatted()}] Location failed: location unavailable (null)")
                Outcome.LocationFailed(R.string.error_location_unavailable)
            }
        }
    }

    private suspend fun applyInitialResult(outcome: Outcome) {
        when (outcome) {
            is Outcome.FromApi -> {
                when (val result = outcome.result) {
                    is WeatherResult.Success -> {
                        val nowMs = System.currentTimeMillis()
                        val updatedAt = formatTime(nowMs)
                        if (!useCurrentLocationMode) {
                            CityPreferences.saveLastCity(getApplication(), result.data.cityName)
                        }
                        WeatherCache.saveLastResponse(
                            context = getApplication(),
                            rawJson = result.rawJson,
                            updatedAt = updatedAt,
                            updatedEpochMs = nowMs,
                            coordinates = outcome.coordinates,
                        )
                        _uiState.update {
                            it.copy(
                                weather = result.data,
                                lastUpdatedTime = updatedAt,
                                lastUpdatedEpochMs = nowMs,
                                isLoading = false,
                                isStale = false,
                                fatalErrorResId = null,
                            )
                        }
                    }

                    WeatherResult.NetworkError -> {
                        val cached = WeatherCache.getLastResponse(getApplication())
                        if (cached != null) {
                            _uiState.update {
                                it.copy(
                                    weather = cached.weather,
                                    lastUpdatedTime = cached.updatedAt,
                                    lastUpdatedEpochMs = cached.updatedEpochMs,
                                    isLoading = false,
                                    isStale = true,
                                    fatalErrorResId = null,
                                )
                            }
                        } else {
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    fatalErrorResId = R.string.error_network,
                                )
                            }
                        }
                    }

                    else -> {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                fatalErrorResId = mapErrorResId(result),
                            )
                        }
                    }
                }
            }

            is Outcome.LocationFailed -> {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        fatalErrorResId = outcome.errorResId,
                    )
                }
            }
        }
    }

    private suspend fun applyRefreshSuccess(
        newWeather: WeatherData,
        rawJson: String,
        coordinates: CachedCoordinates? = null,
    ) {
        val nowMs = System.currentTimeMillis()
        val updatedAt = formatTime(nowMs)
        if (!useCurrentLocationMode) {
            CityPreferences.saveLastCity(getApplication(), newWeather.cityName)
        }
        WeatherCache.saveLastResponse(
            context = getApplication(),
            rawJson = rawJson,
            updatedAt = updatedAt,
            updatedEpochMs = nowMs,
            coordinates = coordinates,
        )
        _uiState.update { current ->
            current.copy(
                weather = newWeather,
                lastUpdatedTime = updatedAt,
                lastUpdatedEpochMs = nowMs,
                isStale = false,
                refreshErrorResId = null,
            )
        }
    }

    private fun applyRefreshError(
        @StringRes errorResId: Int,
        markStale: Boolean,
    ) {
        _uiState.update { current ->
            current.copy(
                isStale = current.isStale || markStale,
                refreshErrorResId = errorResId,
            )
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

    private fun currentTimeFormatted(): String = formatTime(System.currentTimeMillis())

    private fun formatTime(epochMs: Long): String {
        val formatter = SimpleDateFormat("dd.MM.yyyy, HH:mm:ss", Locale.getDefault())
        return formatter.format(Date(epochMs))
    }
}
