package com.example.konspekt7

import android.app.Application

class WeatherApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        WeatherNotificationHelper.createNotificationChannel(this)
    }
}
