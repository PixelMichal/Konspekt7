package com.example.konspekt7

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.konspekt7.ui.theme.Konspekt7Theme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            Konspekt7Theme {
                MainScreen()
            }
        }
    }
}

@Composable
fun MainScreen() {
    val context = LocalContext.current
    var city by rememberSaveable { mutableStateOf("") }
    var initializedFromStore by rememberSaveable { mutableStateOf(false) }
    val recentCities by remember(context) {
        CityPreferences.recentCitiesFlow(context)
    }.collectAsState(initial = emptyList())
    var errorMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var isLaunching by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!initializedFromStore) {
            val savedCity = CityPreferences.getLastCity(context)
            if (city.isEmpty() && savedCity.isNotEmpty()) {
                city = savedCity
            }
            initializedFromStore = true
        }
    }

    val weatherLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        isLaunching = false
        errorMessage = if (result.resultCode == WeatherActivity.RESULT_ERROR) {
            result.data?.getStringExtra(WeatherActivity.EXTRA_ERROR_MESSAGE)
        } else {
            null
        }
    }

    val launchWeatherForCity = { targetCity: String ->
        if (!isLaunching) {
            isLaunching = true
            errorMessage = null
            val intent = Intent(context, WeatherActivity::class.java).apply {
                putExtra(WeatherActivity.EXTRA_CITY, targetCity)
            }
            weatherLauncher.launch(intent)
        }
    }

    val launchWeatherForLocation = {
        if (!isLaunching) {
            isLaunching = true
            errorMessage = null
            val intent = Intent(context, WeatherActivity::class.java).apply {
                putExtra(WeatherActivity.EXTRA_USE_CURRENT_LOCATION, true)
            }
            weatherLauncher.launch(intent)
        }
    }

    val permissionDeniedMessage = stringResource(R.string.error_location_permission)
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            launchWeatherForLocation()
        } else {
            errorMessage = permissionDeniedMessage
        }
    }

    CityInputScreen(
        city = city,
        recentCities = recentCities,
        errorMessage = errorMessage,
        isLaunching = isLaunching,
        onCityChange = { newValue ->
            city = newValue
            if (errorMessage != null) {
                errorMessage = null
            }
        },
        onSuggestionClick = { suggestedCity ->
            city = suggestedCity
            launchWeatherForCity(suggestedCity)
        },
        onSearchCity = launchWeatherForCity,
        onUseCurrentLocation = {
            if (!isLaunching) {
                if (LocationHelper.hasLocationPermission(context)) {
                    launchWeatherForLocation()
                } else {
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        )
                    )
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CityInputScreen(
    city: String,
    recentCities: List<String>,
    errorMessage: String?,
    isLaunching: Boolean,
    onCityChange: (String) -> Unit,
    onSuggestionClick: (String) -> Unit,
    onSearchCity: (String) -> Unit,
    onUseCurrentLocation: () -> Unit,
) {
    val submitCity = {
        val trimmed = city.trim()
        if (trimmed.isNotEmpty() && !isLaunching) {
            onSearchCity(trimmed)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.main_screen_title)) }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = city,
                onValueChange = onCityChange,
                label = { Text(text = stringResource(R.string.city_input_label)) },
                isError = errorMessage != null,
                supportingText = errorMessage?.let { message ->
                    { Text(text = message) }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submitCity() }),
                modifier = Modifier.fillMaxWidth(),
            )

            if (recentCities.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.recent_cities_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        recentCities.forEach { suggestedCity ->
                            SuggestionChip(
                                onClick = {
                                    if (!isLaunching) {
                                        onSuggestionClick(suggestedCity)
                                    }
                                },
                                label = { Text(text = suggestedCity) },
                            )
                        }
                    }
                }
            }

            Button(
                onClick = submitCity,
                enabled = city.isNotBlank() && !isLaunching,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.check_weather_button))
            }

            OutlinedButton(
                onClick = onUseCurrentLocation,
                enabled = !isLaunching,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.use_current_location_button))
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun CityInputScreenPreview() {
    Konspekt7Theme {
        CityInputScreen(
            city = "Tarnoww",
            recentCities = listOf("Tarnów", "Zielona Góra", "Kraków"),
            errorMessage = "Nie znaleziono miasta o podanej nazwie. Sprawdź pisownię.",
            isLaunching = false,
            onCityChange = {},
            onSuggestionClick = {},
            onSearchCity = {},
            onUseCurrentLocation = {},
        )
    }
}
