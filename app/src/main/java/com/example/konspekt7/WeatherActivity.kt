package com.example.konspekt7

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.example.konspekt7.ui.theme.Konspekt7Theme
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

class WeatherActivity : ComponentActivity() {

    companion object {
        const val EXTRA_CITY = "com.example.konspekt7.EXTRA_CITY"
        const val EXTRA_USE_CURRENT_LOCATION = "com.example.konspekt7.EXTRA_USE_CURRENT_LOCATION"
        const val EXTRA_ERROR_MESSAGE = "com.example.konspekt7.EXTRA_ERROR_MESSAGE"
        const val RESULT_ERROR = RESULT_FIRST_USER
    }

    private val weatherViewModel: WeatherViewModel by lazy {
        ViewModelProvider(this)[WeatherViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            Konspekt7Theme {
                WeatherRoute(
                    onError = { messageResId -> returnErrorAndFinish(messageResId) },
                    onBack = { finish() },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        weatherViewModel.onForeground()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            weatherViewModel.onBackground()
        }
    }

    private fun returnErrorAndFinish(@StringRes messageResId: Int) {
        val resultIntent = Intent().apply {
            putExtra(EXTRA_ERROR_MESSAGE, getString(messageResId))
        }
        setResult(RESULT_ERROR, resultIntent)
        finish()
    }
}

@Composable
fun WeatherRoute(
    onError: (Int) -> Unit,
    onBack: () -> Unit,
    viewModel: WeatherViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    WeatherScreen(
        uiState = uiState,
        onRefresh = viewModel::refresh,
        onRefreshErrorShown = viewModel::clearRefreshError,
        onError = onError,
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeatherScreen(
    uiState: WeatherUiState,
    onRefresh: () -> Unit,
    onRefreshErrorShown: () -> Unit,
    onError: (Int) -> Unit,
    onBack: () -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val pullToRefreshState = rememberPullToRefreshState()

    val fatalErrorResId = uiState.fatalErrorResId
    LaunchedEffect(fatalErrorResId) {
        if (fatalErrorResId != null) {
            onError(fatalErrorResId)
        }
    }

    val refreshErrorResId = uiState.refreshErrorResId
    val refreshErrorMessage = refreshErrorResId?.let { stringResource(it) }
    LaunchedEffect(refreshErrorMessage) {
        if (refreshErrorMessage != null) {
            snackbarHostState.showSnackbar(refreshErrorMessage)
            onRefreshErrorShown()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.weather_screen_title)) },
            )
        }
    ) { innerPadding ->
        when {
            uiState.weather != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .pullToRefresh(
                            isRefreshing = uiState.isRefreshing,
                            state = pullToRefreshState,
                            enabled = uiState.isOnline,
                            onRefresh = onRefresh,
                        ),
                ) {
                    WeatherSuccessContent(
                        weather = uiState.weather,
                        lastUpdatedTime = uiState.lastUpdatedTime.orEmpty(),
                        lastUpdatedEpochMs = uiState.lastUpdatedEpochMs,
                        isRefreshing = uiState.isRefreshing,
                        isOnline = uiState.isOnline,
                        isStale = uiState.isStale,
                        onRefresh = onRefresh,
                        onBack = onBack,
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp),
                    )
                    if (uiState.isOnline || uiState.isRefreshing) {
                        PullToRefreshDefaults.Indicator(
                            modifier = Modifier.align(Alignment.TopCenter),
                            isRefreshing = uiState.isRefreshing,
                            state = pullToRefreshState,
                        )
                    }
                }
            }

            uiState.isLoading -> {
                WeatherLoadingContent(
                    city = uiState.requestedCity,
                    useCurrentLocation = uiState.useCurrentLocation,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                )
            }

            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                )
            }
        }
    }
}

@Composable
private fun WeatherLoadingContent(
    city: String,
    useCurrentLocation: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (!useCurrentLocation && city.isNotBlank()) {
            Text(
                text = city,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Medium,
            )
            Spacer(modifier = Modifier.height(24.dp))
        }
        CircularProgressIndicator()
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(
                if (useCurrentLocation) R.string.loading_location else R.string.loading_weather
            ),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun WeatherSuccessContent(
    weather: WeatherData,
    lastUpdatedTime: String,
    lastUpdatedEpochMs: Long?,
    isRefreshing: Boolean,
    isOnline: Boolean,
    isStale: Boolean,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lastUpdatedEpochMs, isOnline, isStale) {
        if (lastUpdatedEpochMs != null && (!isOnline || isStale)) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(30.seconds)
            }
        }
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (!isOnline) {
            OfflineStatusBanner(
                text = stringResource(R.string.offline_weather_banner),
            )
        } else if (isStale) {
            OfflineStatusBanner(
                text = stringResource(R.string.offline_stale_banner),
            )
        }

        Text(
            text = weather.cityName,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )

        WeatherConditionIcon(
            iconCode = weather.iconCode,
            description = weather.description,
        )

        Text(
            text = stringResource(R.string.unit_celsius, weather.temperature),
            style = MaterialTheme.typography.displayLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )

        val formattedDescription = weather.description.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
        }
        Text(
            text = formattedDescription,
            style = MaterialTheme.typography.titleLarge,
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.last_updated, lastUpdatedTime),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (lastUpdatedEpochMs != null && (!isOnline || isStale)) {
                Text(
                    text = formatDataAge(elapsedMs = (nowMs - lastUpdatedEpochMs).coerceAtLeast(0L)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!weather.feelsLike.isNaN()) {
                    WeatherDetailRow(
                        label = stringResource(R.string.label_feels_like),
                        value = stringResource(R.string.unit_celsius, weather.feelsLike),
                    )
                    HorizontalDivider()
                }
                WeatherDetailRow(
                    label = stringResource(R.string.label_humidity),
                    value = stringResource(R.string.unit_percent, weather.humidity),
                )
                HorizontalDivider()
                WeatherDetailRow(
                    label = stringResource(R.string.label_pressure),
                    value = stringResource(R.string.unit_hpa, weather.pressure),
                )
                HorizontalDivider()
                WeatherDetailRow(
                    label = stringResource(R.string.label_wind),
                    value = stringResource(R.string.unit_ms, weather.windSpeed),
                )
                HorizontalDivider()
                WeatherDetailRow(
                    label = stringResource(R.string.label_clouds),
                    value = stringResource(R.string.unit_percent, weather.clouds),
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Button(
            onClick = onRefresh,
            enabled = isOnline && !isRefreshing,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (isRefreshing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = stringResource(R.string.refreshing_weather))
            } else {
                Text(text = stringResource(R.string.refresh_button))
            }
        }

        OutlinedButton(
            onClick = onBack,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = stringResource(R.string.back_button))
        }
    }
}

@Composable
internal fun OfflineStatusBanner(
    text: String,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
        )
    }
}

@Composable
private fun formatDataAge(elapsedMs: Long): String {
    val totalMinutes = elapsedMs / 60_000L
    return when {
        totalMinutes < 1L -> stringResource(R.string.data_age_just_now)
        totalMinutes < 60L -> stringResource(R.string.data_age_minutes, totalMinutes)
        else -> stringResource(R.string.data_age_hours, totalMinutes / 60L)
    }
}

@Composable
private fun WeatherConditionIcon(
    iconCode: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    val iconUrl = remember(iconCode) { WeatherApi.buildIconUrl(iconCode) }
    val contentDescription = if (description.isNotBlank()) {
        stringResource(R.string.cd_weather_icon, description)
    } else {
        stringResource(R.string.cd_weather_icon_default)
    }

    Surface(
        modifier = modifier.size(96.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        AsyncImage(
            model = iconUrl,
            contentDescription = contentDescription,
            placeholder = painterResource(R.drawable.ic_weather_placeholder),
            error = painterResource(R.drawable.ic_weather_error),
            fallback = painterResource(R.drawable.ic_weather_error),
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
        )
    }
}

@Composable
private fun WeatherDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun WeatherLoadingPreview() {
    Konspekt7Theme {
        WeatherScreen(
            uiState = WeatherUiState(
                requestedCity = "Tarnów",
                useCurrentLocation = false,
                isLoading = true,
            ),
            onRefresh = {},
            onRefreshErrorShown = {},
            onError = {},
            onBack = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun WeatherSuccessPreview() {
    Konspekt7Theme {
        WeatherScreen(
            uiState = WeatherUiState(
                requestedCity = "Tarnów",
                weather = WeatherData(
                    cityName = "Tarnów",
                    temperature = 17.2,
                    feelsLike = 16.8,
                    description = "zachmurzenie małe",
                    iconCode = "02d",
                    humidity = 62,
                    pressure = 1013,
                    windSpeed = 3.6,
                    clouds = 20,
                ),
                lastUpdatedTime = "03.12.2026, 18:02:15",
                lastUpdatedEpochMs = System.currentTimeMillis() - 12 * 60_000L,
                isLoading = false,
                isOnline = false,
                isStale = true,
            ),
            onRefresh = {},
            onRefreshErrorShown = {},
            onError = {},
            onBack = {},
        )
    }
}
