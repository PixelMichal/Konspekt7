package com.example.konspekt7

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

enum class NotificationPermissionState {
    NOT_REQUESTED,
    GRANTED,
    DENIED_SHOW_RATIONALE,
    DENIED_PERMANENTLY,
}

object WeatherNotificationHelper {
    private const val TAG = "WeatherNotifications"
    const val CHANNEL_ID = "weather_changes"
    const val NOTIFICATION_ID_WEATHER_CHANGE = 1001

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val appContext = context.applicationContext
            val notificationManager =
                appContext.getSystemService(NotificationManager::class.java) ?: return

            val channelName = appContext.getString(R.string.notification_channel_name)
            val channelDescription = appContext.getString(R.string.notification_channel_description)
            val channel = NotificationChannel(
                CHANNEL_ID,
                channelName,
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = channelDescription
            }
            notificationManager.createNotificationChannel(channel)
            Log.d(TAG, "Notification channel ensured: id='$CHANNEL_ID', name='$channelName'")
        }
    }

    fun hasNotificationRuntimePermission(context: Context): Boolean {
        return (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) ||
            (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED)
    }

    fun shouldShowNotificationRationale(activity: Activity): Boolean {
        return (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) &&
            ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.POST_NOTIFICATIONS,
            )
    }

    fun resolveNotificationPermissionState(
        sdkInt: Int,
        isPermissionGranted: Boolean,
        shouldShowRationale: Boolean,
        wasRequestedBefore: Boolean,
    ): NotificationPermissionState {
        if (sdkInt < Build.VERSION_CODES.TIRAMISU) {
            return NotificationPermissionState.GRANTED
        }
        return when {
            isPermissionGranted -> NotificationPermissionState.GRANTED
            shouldShowRationale -> NotificationPermissionState.DENIED_SHOW_RATIONALE
            wasRequestedBefore -> NotificationPermissionState.DENIED_PERMANENTLY
            else -> NotificationPermissionState.NOT_REQUESTED
        }
    }

    fun getNotificationPermissionState(
        activity: Activity,
        wasRequestedBefore: Boolean,
    ): NotificationPermissionState = resolveNotificationPermissionState(
        sdkInt = Build.VERSION.SDK_INT,
        isPermissionGranted = hasNotificationRuntimePermission(activity),
        shouldShowRationale = shouldShowNotificationRationale(activity),
        wasRequestedBefore = wasRequestedBefore,
    )

    fun areSystemAndChannelNotificationsEnabled(context: Context): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) {
            Log.w(TAG, "Notifications are disabled for the entire app in system settings")
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = manager.getNotificationChannel(CHANNEL_ID)
            if ((channel != null) && (channel.importance == NotificationManager.IMPORTANCE_NONE)) {
                Log.w(TAG, "Notification channel '$CHANNEL_ID' is muted in system settings")
                return false
            }
        }
        return true
    }

    fun canPostNotifications(context: Context): Boolean {
        return hasNotificationRuntimePermission(context) &&
            areSystemAndChannelNotificationsEnabled(context)
    }

    fun showWeatherChangeNotification(
        context: Context,
        cityName: String,
        previousTemperature: Double,
        currentTemperature: Double,
        description: String,
    ): Boolean {
        val appContext = context.applicationContext
        val trimmedCity = cityName.trim()
        val title = if (trimmedCity.isNotEmpty()) {
            appContext.getString(R.string.notification_title_change, trimmedCity)
        } else {
            appContext.getString(R.string.notification_title_change_default)
        }
        val cleanDescription = description.trim().ifEmpty {
            appContext.getString(R.string.app_name)
        }
        val body = appContext.getString(
            R.string.notification_body_change,
            previousTemperature,
            currentTemperature,
            cleanDescription,
        )
        return postNotification(appContext = appContext, title = title, body = body)
    }

    @SuppressLint("MissingPermission")
    private fun postNotification(
        appContext: Context,
        title: String,
        body: String,
    ): Boolean {
        createNotificationChannel(appContext)

        if (!hasNotificationRuntimePermission(appContext)) {
            Log.w(TAG, "Skipping notification: POST_NOTIFICATIONS permission not granted")
            return false
        }
        if (!areSystemAndChannelNotificationsEnabled(appContext)) {
            Log.w(TAG, "Skipping notification: disabled in system/channel settings")
            return false
        }

        val openAppIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            appContext,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_weather)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .build()

        NotificationManagerCompat.from(appContext)
            .notify(NOTIFICATION_ID_WEATHER_CHANGE, notification)
        Log.d(TAG, "Notification posted on channel '$CHANNEL_ID': title='$title', body='$body'")
        return true
    }
}
