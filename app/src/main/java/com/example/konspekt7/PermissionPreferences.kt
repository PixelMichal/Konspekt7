package com.example.konspekt7

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File
import java.io.IOException

object PermissionPreferences {
    private const val DATASTORE_FILE_NAME = "permission_preferences.preferences_pb"
    private val KEY_LOCATION_PERMISSION_REQUESTED =
        booleanPreferencesKey("location_permission_requested")
    private val KEY_NOTIFICATION_PERMISSION_REQUESTED =
        booleanPreferencesKey("notification_permission_requested")
    private val KEY_NOTIFICATIONS_ENABLED =
        booleanPreferencesKey("weather_notifications_enabled")

    @Volatile
    private var dataStoreInstance: DataStore<Preferences>? = null

    private fun getDataStore(context: Context): DataStore<Preferences> {
        return dataStoreInstance ?: synchronized(this) {
            dataStoreInstance ?: PreferenceDataStoreFactory.create {
                File(context.applicationContext.noBackupFilesDir, DATASTORE_FILE_NAME)
            }.also { created ->
                dataStoreInstance = created
            }
        }
    }

    private fun preferencesFlow(context: Context): Flow<Preferences> =
        getDataStore(context).data.catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }

    suspend fun wasLocationPermissionRequested(context: Context): Boolean {
        return preferencesFlow(context).first()[KEY_LOCATION_PERMISSION_REQUESTED] ?: false
    }

    suspend fun setLocationPermissionRequested(context: Context, requested: Boolean) {
        getDataStore(context).edit { preferences ->
            preferences[KEY_LOCATION_PERMISSION_REQUESTED] = requested
        }
    }

    suspend fun wasNotificationPermissionRequested(context: Context): Boolean {
        return preferencesFlow(context).first()[KEY_NOTIFICATION_PERMISSION_REQUESTED] ?: false
    }

    suspend fun setNotificationPermissionRequested(context: Context, requested: Boolean) {
        getDataStore(context).edit { preferences ->
            preferences[KEY_NOTIFICATION_PERMISSION_REQUESTED] = requested
        }
    }

    fun notificationsEnabledFlow(context: Context): Flow<Boolean> =
        preferencesFlow(context).map { preferences ->
            preferences[KEY_NOTIFICATIONS_ENABLED] ?: false
        }

    suspend fun isNotificationsEnabledInPrefs(context: Context): Boolean {
        return preferencesFlow(context).first()[KEY_NOTIFICATIONS_ENABLED] ?: false
    }

    suspend fun setNotificationsEnabledInPrefs(context: Context, enabled: Boolean) {
        getDataStore(context).edit { preferences ->
            preferences[KEY_NOTIFICATIONS_ENABLED] = enabled
        }
    }
}
