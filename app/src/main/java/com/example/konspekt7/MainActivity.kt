package com.example.konspekt7

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.konspekt7.ui.theme.Konspekt7Theme
import kotlinx.coroutines.launch

private const val PERMISSION_LOG_TAG = "LocationPermission"
private const val NOTIFICATION_PERMISSION_LOG_TAG = "NotificationPermission"

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun openAppSystemSettings(context: Context): Boolean {
    val appSettingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        if (context !is Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    return try {
        context.startActivity(appSettingsIntent)
        true
    } catch (_: ActivityNotFoundException) {
        val fallbackIntent = Intent(Settings.ACTION_SETTINGS).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        try {
            context.startActivity(fallbackIntent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}

private fun openNotificationSystemSettings(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val notificationSettingsIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        try {
            context.startActivity(notificationSettingsIntent)
            return true
        } catch (_: ActivityNotFoundException) {
            // Fall back to general application details settings below.
        }
    }
    return openAppSystemSettings(context)
}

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
    val appContext = remember(context) { context.applicationContext }
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val isOnline by remember(appContext) {
        NetworkMonitor.observeInternetAvailability(appContext)
    }.collectAsStateWithLifecycle(initialValue = NetworkMonitor.isOnlineNow(appContext))

    var city by rememberSaveable { mutableStateOf("") }
    var initializedFromStore by rememberSaveable { mutableStateOf(false) }
    val recentCities by remember(appContext) {
        CityPreferences.recentCitiesFlow(appContext)
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val notificationsPrefEnabled by remember(appContext) {
        PermissionPreferences.notificationsEnabledFlow(appContext)
    }.collectAsStateWithLifecycle(initialValue = false)

    var canCurrentlyPostNotifications by remember {
        mutableStateOf(WeatherNotificationHelper.canPostNotifications(appContext))
    }
    var errorMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var isLaunching by remember { mutableStateOf(false) }
    var showLocationRationaleDialog by rememberSaveable { mutableStateOf(false) }
    var showNotificationRationaleDialog by rememberSaveable { mutableStateOf(false) }
    var wasRequestedBeforeCurrentLaunch by rememberSaveable { mutableStateOf(false) }
    var wasNotificationRequestedBeforeLaunch by rememberSaveable { mutableStateOf(false) }
    var lastLaunchWasLocation by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!initializedFromStore) {
            val savedCity = CityPreferences.getLastCity(appContext)
            if (city.isEmpty() && savedCity.isNotEmpty()) {
                city = savedCity
            }
            initializedFromStore = true
        }
    }

    DisposableEffect(lifecycleOwner, appContext) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val canPost = WeatherNotificationHelper.canPostNotifications(appContext)
                canCurrentlyPostNotifications = canPost
                coroutineScope.launch {
                    if (LocationHelper.hasLocationPermission(appContext)) {
                        PermissionPreferences.setLocationPermissionRequested(appContext, false)
                    }
                    if (WeatherNotificationHelper.hasNotificationRuntimePermission(appContext)) {
                        PermissionPreferences.setNotificationPermissionRequested(appContext, false)
                    }
                    val enabledInPrefs =
                        PermissionPreferences.isNotificationsEnabledInPrefs(appContext)
                    if (enabledInPrefs && canPost) {
                        WeatherWorkScheduler.schedulePeriodicWeatherSync(appContext)
                    } else {
                        WeatherWorkScheduler.cancelWeatherSync(appContext)
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val weatherLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        isLaunching = false
        if (result.resultCode == WeatherActivity.RESULT_ERROR) {
            val message = result.data?.getStringExtra(WeatherActivity.EXTRA_ERROR_MESSAGE)
            if (lastLaunchWasLocation && (message != null)) {
                errorMessage = null
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(message)
                }
            } else {
                errorMessage = message
            }
        } else {
            errorMessage = null
        }
    }

    val launchWeatherForCity = { targetCity: String ->
        if (isOnline && !isLaunching) {
            isLaunching = true
            lastLaunchWasLocation = false
            errorMessage = null
            val intent = Intent(context, WeatherActivity::class.java).apply {
                putExtra(WeatherActivity.EXTRA_CITY, targetCity)
            }
            weatherLauncher.launch(intent)
        }
    }

    val launchWeatherForLocation = {
        if (isOnline && !isLaunching) {
            isLaunching = true
            lastLaunchWasLocation = true
            errorMessage = null
            val intent = Intent(context, WeatherActivity::class.java).apply {
                putExtra(WeatherActivity.EXTRA_USE_CURRENT_LOCATION, true)
            }
            weatherLauncher.launch(intent)
        }
    }

    val permissionDeniedMessage = stringResource(R.string.error_location_permission)
    val openSettingsErrorMessage = stringResource(R.string.error_open_settings)
    val notificationDeniedMessage = stringResource(R.string.error_notification_permission)
    val notificationsDisabledInSystemMessage =
        stringResource(R.string.error_notifications_disabled_in_system)
    val backgroundSyncEnqueuedMessage =
        stringResource(R.string.background_sync_enqueued_message)

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        if (permissions.isEmpty()) {
            Log.d(PERMISSION_LOG_TAG, "Permission request cancelled without selection")
            coroutineScope.launch {
                PermissionPreferences.setLocationPermissionRequested(
                    appContext,
                    wasRequestedBeforeCurrentLaunch,
                )
            }
            return@rememberLauncherForActivityResult
        }

        val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarseGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val granted = fineGranted || coarseGranted
        Log.d(
            PERMISSION_LOG_TAG,
            "Permission result: fine=$fineGranted, coarse=$coarseGranted, granted=$granted",
        )

        if (granted) {
            coroutineScope.launch {
                PermissionPreferences.setLocationPermissionRequested(appContext, false)
            }
            launchWeatherForLocation()
        } else {
            coroutineScope.launch {
                PermissionPreferences.setLocationPermissionRequested(appContext, true)
                snackbarHostState.showSnackbar(permissionDeniedMessage)
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        if (permissions.isEmpty()) {
            Log.d(
                NOTIFICATION_PERMISSION_LOG_TAG,
                "POST_NOTIFICATIONS request cancelled without selection",
            )
            coroutineScope.launch {
                PermissionPreferences.setNotificationPermissionRequested(
                    appContext,
                    wasNotificationRequestedBeforeLaunch,
                )
            }
            return@rememberLauncherForActivityResult
        }

        val isGranted = (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) ||
            (permissions[Manifest.permission.POST_NOTIFICATIONS] == true)
        Log.d(NOTIFICATION_PERMISSION_LOG_TAG, "POST_NOTIFICATIONS result: granted=$isGranted")
        coroutineScope.launch {
            if (isGranted) {
                PermissionPreferences.setNotificationPermissionRequested(appContext, false)
                val systemEnabled =
                    WeatherNotificationHelper.areSystemAndChannelNotificationsEnabled(appContext)
                canCurrentlyPostNotifications = systemEnabled
                if (systemEnabled) {
                    PermissionPreferences.setNotificationsEnabledInPrefs(appContext, true)
                    WeatherWorkScheduler.schedulePeriodicWeatherSync(appContext)
                } else {
                    PermissionPreferences.setNotificationsEnabledInPrefs(appContext, false)
                    WeatherWorkScheduler.cancelWeatherSync(appContext)
                    snackbarHostState.showSnackbar(notificationsDisabledInSystemMessage)
                }
            } else {
                PermissionPreferences.setNotificationPermissionRequested(appContext, true)
                PermissionPreferences.setNotificationsEnabledInPrefs(appContext, false)
                WeatherWorkScheduler.cancelWeatherSync(appContext)
                canCurrentlyPostNotifications = false
                snackbarHostState.showSnackbar(notificationDeniedMessage)
            }
        }
    }

    val requestLocationPermission: suspend (Boolean) -> Unit = { previouslyRequested ->
        wasRequestedBeforeCurrentLaunch = previouslyRequested
        PermissionPreferences.setLocationPermissionRequested(appContext, true)
        locationPermissionLauncher.launch(LocationHelper.LOCATION_PERMISSIONS)
    }

    val requestNotificationPermission: suspend (Boolean) -> Unit = { previouslyRequested ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            wasNotificationRequestedBeforeLaunch = previouslyRequested
            PermissionPreferences.setNotificationPermissionRequested(appContext, true)
            notificationPermissionLauncher.launch(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            )
        } else {
            val systemEnabled =
                WeatherNotificationHelper.areSystemAndChannelNotificationsEnabled(appContext)
            canCurrentlyPostNotifications = systemEnabled
            if (systemEnabled) {
                PermissionPreferences.setNotificationsEnabledInPrefs(appContext, true)
                WeatherWorkScheduler.schedulePeriodicWeatherSync(appContext)
            } else {
                PermissionPreferences.setNotificationsEnabledInPrefs(appContext, false)
                WeatherWorkScheduler.cancelWeatherSync(appContext)
                snackbarHostState.showSnackbar(notificationsDisabledInSystemMessage)
                openNotificationSystemSettings(context)
            }
        }
    }

    val notificationsActive = notificationsPrefEnabled && canCurrentlyPostNotifications

    CityInputScreen(
        city = city,
        recentCities = recentCities,
        errorMessage = errorMessage,
        isOnline = isOnline,
        isLaunching = isLaunching,
        notificationsEnabled = notificationsActive,
        snackbarHostState = snackbarHostState,
        showLocationRationale = showLocationRationaleDialog,
        onConfirmLocationRationale = {
            showLocationRationaleDialog = false
            coroutineScope.launch {
                requestLocationPermission(true)
            }
        },
        onDismissLocationRationale = {
            showLocationRationaleDialog = false
        },
        showNotificationRationale = showNotificationRationaleDialog,
        onConfirmNotificationRationale = {
            showNotificationRationaleDialog = false
            coroutineScope.launch {
                requestNotificationPermission(true)
            }
        },
        onDismissNotificationRationale = {
            showNotificationRationaleDialog = false
        },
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
            if (isOnline && !isLaunching) {
                coroutineScope.launch {
                    val wasRequested =
                        PermissionPreferences.wasLocationPermissionRequested(appContext)
                    val activity = context.findActivity()
                    val permissionState = if (activity != null) {
                        LocationHelper.getLocationPermissionState(activity, wasRequested)
                    } else {
                        LocationHelper.resolveLocationPermissionState(
                            isGranted = LocationHelper.hasLocationPermission(context),
                            shouldShowRationale = false,
                            wasRequestedBefore = wasRequested,
                        )
                    }
                    Log.d(
                        PERMISSION_LOG_TAG,
                        "Location button clicked: state=$permissionState, wasRequested=$wasRequested",
                    )

                    when (permissionState) {
                        LocationPermissionState.GRANTED -> {
                            PermissionPreferences.setLocationPermissionRequested(appContext, false)
                            launchWeatherForLocation()
                        }

                        LocationPermissionState.NOT_REQUESTED -> {
                            requestLocationPermission(false)
                        }

                        LocationPermissionState.DENIED_SHOW_RATIONALE -> {
                            showLocationRationaleDialog = true
                        }

                        LocationPermissionState.DENIED_PERMANENTLY -> {
                            if (!openAppSystemSettings(context)) {
                                snackbarHostState.showSnackbar(openSettingsErrorMessage)
                            }
                        }
                    }
                }
            }
        },
        onToggleNotifications = { targetEnabled ->
            coroutineScope.launch {
                if (!targetEnabled) {
                    Log.d(NOTIFICATION_PERMISSION_LOG_TAG, "Notifications toggled OFF by user")
                    PermissionPreferences.setNotificationsEnabledInPrefs(appContext, false)
                    WeatherWorkScheduler.cancelWeatherSync(appContext)
                    return@launch
                }

                val wasRequested =
                    PermissionPreferences.wasNotificationPermissionRequested(appContext)
                val activity = context.findActivity()
                val permissionState = if (activity != null) {
                    WeatherNotificationHelper.getNotificationPermissionState(activity, wasRequested)
                } else {
                    WeatherNotificationHelper.resolveNotificationPermissionState(
                        sdkInt = Build.VERSION.SDK_INT,
                        isPermissionGranted =
                            WeatherNotificationHelper.hasNotificationRuntimePermission(context),
                        shouldShowRationale = false,
                        wasRequestedBefore = wasRequested,
                    )
                }
                Log.d(
                    NOTIFICATION_PERMISSION_LOG_TAG,
                    "Notifications toggled ON: state=$permissionState, wasRequested=$wasRequested",
                )

                when (permissionState) {
                    NotificationPermissionState.GRANTED -> {
                        PermissionPreferences.setNotificationPermissionRequested(appContext, false)
                        val systemEnabled =
                            WeatherNotificationHelper.areSystemAndChannelNotificationsEnabled(
                                appContext,
                            )
                        canCurrentlyPostNotifications = systemEnabled
                        if (systemEnabled) {
                            PermissionPreferences.setNotificationsEnabledInPrefs(appContext, true)
                            WeatherWorkScheduler.schedulePeriodicWeatherSync(appContext)
                        } else {
                            PermissionPreferences.setNotificationsEnabledInPrefs(appContext, false)
                            WeatherWorkScheduler.cancelWeatherSync(appContext)
                            if (!openNotificationSystemSettings(context)) {
                                snackbarHostState.showSnackbar(openSettingsErrorMessage)
                            } else {
                                snackbarHostState.showSnackbar(notificationsDisabledInSystemMessage)
                            }
                        }
                    }

                    NotificationPermissionState.NOT_REQUESTED -> {
                        requestNotificationPermission(false)
                    }

                    NotificationPermissionState.DENIED_SHOW_RATIONALE -> {
                        showNotificationRationaleDialog = true
                    }

                    NotificationPermissionState.DENIED_PERMANENTLY -> {
                        if (!openNotificationSystemSettings(context)) {
                            snackbarHostState.showSnackbar(openSettingsErrorMessage)
                        }
                    }
                }
            }
        },
        onRunBackgroundSyncNow = {
            WeatherWorkScheduler.enqueueOneTimeWeatherSync(appContext)
            coroutineScope.launch {
                snackbarHostState.showSnackbar(backgroundSyncEnqueuedMessage)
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
    isOnline: Boolean,
    isLaunching: Boolean,
    notificationsEnabled: Boolean = false,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    showLocationRationale: Boolean = false,
    onConfirmLocationRationale: () -> Unit = {},
    onDismissLocationRationale: () -> Unit = {},
    showNotificationRationale: Boolean = false,
    onConfirmNotificationRationale: () -> Unit = {},
    onDismissNotificationRationale: () -> Unit = {},
    onCityChange: (String) -> Unit,
    onSuggestionClick: (String) -> Unit,
    onSearchCity: (String) -> Unit,
    onUseCurrentLocation: () -> Unit,
    onToggleNotifications: (Boolean) -> Unit = {},
    onRunBackgroundSyncNow: () -> Unit = {},
) {
    val submitCity = {
        val trimmed = city.trim()
        if (isOnline && trimmed.isNotEmpty() && !isLaunching) {
            onSearchCity(trimmed)
        }
    }

    if (showLocationRationale) {
        AlertDialog(
            onDismissRequest = onDismissLocationRationale,
            title = { Text(text = stringResource(R.string.location_rationale_title)) },
            text = { Text(text = stringResource(R.string.location_rationale_message)) },
            confirmButton = {
                TextButton(onClick = onConfirmLocationRationale) {
                    Text(text = stringResource(R.string.location_rationale_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissLocationRationale) {
                    Text(text = stringResource(R.string.location_rationale_dismiss))
                }
            },
        )
    }

    if (showNotificationRationale) {
        AlertDialog(
            onDismissRequest = onDismissNotificationRationale,
            title = { Text(text = stringResource(R.string.notification_rationale_title)) },
            text = { Text(text = stringResource(R.string.notification_rationale_message)) },
            confirmButton = {
                TextButton(onClick = onConfirmNotificationRationale) {
                    Text(text = stringResource(R.string.location_rationale_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissNotificationRationale) {
                    Text(text = stringResource(R.string.location_rationale_dismiss))
                }
            },
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.main_screen_title)) },
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!isOnline) {
                OfflineStatusBanner(
                    text = stringResource(R.string.offline_search_banner),
                )
            }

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
                                enabled = isOnline && !isLaunching,
                                onClick = {
                                    if (isOnline && !isLaunching) {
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
                enabled = isOnline && city.isNotBlank() && !isLaunching,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.check_weather_button))
            }

            OutlinedButton(
                onClick = onUseCurrentLocation,
                enabled = isOnline && !isLaunching,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.use_current_location_button))
            }

            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.notifications_section_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = notificationsEnabled,
                            onCheckedChange = onToggleNotifications,
                        )
                    }
                    if (notificationsEnabled) {
                        OutlinedButton(
                            onClick = onRunBackgroundSyncNow,
                            enabled = isOnline,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(text = stringResource(R.string.run_background_sync_now_button))
                        }
                    }
                }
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
            isOnline = false,
            isLaunching = false,
            notificationsEnabled = true,
            onCityChange = {},
            onSuggestionClick = {},
            onSearchCity = {},
            onUseCurrentLocation = {},
        )
    }
}
