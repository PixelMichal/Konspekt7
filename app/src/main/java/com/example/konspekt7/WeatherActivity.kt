package com.example.konspekt7

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import com.example.konspekt7.ui.theme.Konspekt7Theme
import java.util.Locale

class WeatherActivity : ComponentActivity() {

    companion object {
        const val EXTRA_CITY = "com.example.konspekt7.EXTRA_CITY"
        const val EXTRA_USE_CURRENT_LOCATION = "com.example.konspekt7.EXTRA_USE_CURRENT_LOCATION"
        const val EXTRA_ERROR_MESSAGE = "com.example.konspekt7.EXTRA_ERROR_MESSAGE"
        const val RESULT_ERROR = RESULT_FIRST_USER
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val city = intent.getStringExtra(EXTRA_CITY).orEmpty()
        val useCurrentLocation = intent.getBooleanExtra(EXTRA_USE_CURRENT_LOCATION, false)
        val viewModel = ViewModelProvider(this)[WeatherViewModel::class.java]
        viewModel.loadWeather(city = city, useCurrentLocation = useCurrentLocation)

        setContent {
            Konspekt7Theme {
                WeatherScreen(
                    city = city,
                    useCurrentLocation = useCurrentLocation,
                    uiState = viewModel.uiState,
                    onRefresh = { viewModel.refresh() },
                    onRefreshErrorShown = { viewModel.clearRefreshError() },
                    onError = { messageResId -> returnErrorAndFinish(messageResId) },
                    onBack = { finish() },
                )
            }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeatherScreen(
    city: String,
    useCurrentLocation: Boolean,
    uiState: WeatherUiState,
    onRefresh: () -> Unit,
    onRefreshErrorShown: () -> Unit,
    onError: (Int) -> Unit,
    onBack: () -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val successState = uiState as? WeatherUiState.Success

    val errorResId = (uiState as? WeatherUiState.Error)?.messageResId
    LaunchedEffect(errorResId) {
        if (errorResId != null) {
            onError(errorResId)
        }
    }

    val refreshErrorResId = successState?.refreshErrorResId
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
                title = { Text(text = stringResource(R.string.weather_screen_title)) }
            )
        }
    ) { innerPadding ->
        val contentModifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .padding(24.dp)

        when (uiState) {
            WeatherUiState.Loading -> {
                WeatherLoadingContent(
                    city = city,
                    useCurrentLocation = useCurrentLocation,
                    modifier = contentModifier,
                )
            }

            is WeatherUiState.Success -> {
                WeatherSuccessContent(
                    weather = uiState.weather,
                    lastUpdatedTime = uiState.lastUpdatedTime,
                    iconBitmap = uiState.iconBitmap,
                    isRefreshing = uiState.isRefreshing,
                    isStale = uiState.isStale,
                    onRefresh = onRefresh,
                    onBack = onBack,
                    modifier = contentModifier,
                )
            }

            is WeatherUiState.Error -> {
                Box(modifier = contentModifier)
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
    iconBitmap: ImageBitmap?,
    isRefreshing: Boolean,
    isStale: Boolean,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (isStale) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
            ) {
                Text(
                    text = stringResource(R.string.offline_stale_banner),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                )
            }
        }

        Text(
            text = weather.cityName,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )

        if (iconBitmap != null) {
            Surface(
                modifier = Modifier.size(104.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Image(
                    bitmap = iconBitmap,
                    contentDescription = stringResource(
                        R.string.cd_weather_icon,
                        weather.description,
                    ),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp),
                )
            }
        }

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

        Text(
            text = stringResource(R.string.last_updated, lastUpdatedTime),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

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
            enabled = !isRefreshing,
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
            city = "Tarnów",
            useCurrentLocation = false,
            uiState = WeatherUiState.Loading,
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
            city = "Tarnów",
            useCurrentLocation = false,
            uiState = WeatherUiState.Success(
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
                isStale = true,
            ),
            onRefresh = {},
            onRefreshErrorShown = {},
            onError = {},
            onBack = {},
        )
    }
}
