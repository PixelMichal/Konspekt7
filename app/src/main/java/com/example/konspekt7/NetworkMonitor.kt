package com.example.konspekt7

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

object NetworkMonitor {
    private const val TAG = "NetworkMonitor"

    fun isOnlineNow(context: Context): Boolean {
        val connectivityManager = context.applicationContext
            .getSystemService(ConnectivityManager::class.java) ?: return false
        return connectivityManager
            .getNetworkCapabilities(connectivityManager.activeNetwork)
            .hasValidatedInternet()
    }

    fun observeInternetAvailability(context: Context): Flow<Boolean> = callbackFlow {
        val connectivityManager = context.applicationContext
            .getSystemService(ConnectivityManager::class.java)

        if (connectivityManager == null) {
            Log.w(TAG, "ConnectivityManager unavailable; reporting offline")
            trySend(false)
            close()
            return@callbackFlow
        }

        fun emitState(isOnline: Boolean, event: String) {
            Log.d(TAG, "Network event ($event): validatedInternet=$isOnline")
            trySend(isOnline)
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val validated = connectivityManager
                    .getNetworkCapabilities(network)
                    .hasValidatedInternet()
                emitState(validated, "onAvailable")
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                val validated = networkCapabilities.hasValidatedInternet()
                emitState(validated, "onCapabilitiesChanged")
            }

            override fun onLost(network: Network) {
                val activeNetwork = connectivityManager.activeNetwork
                val validated = if (activeNetwork == null || activeNetwork == network) {
                    false
                } else {
                    connectivityManager
                        .getNetworkCapabilities(activeNetwork)
                        .hasValidatedInternet()
                }
                emitState(validated, "onLost")
            }

            override fun onUnavailable() {
                emitState(false, "onUnavailable")
            }
        }

        val initial = connectivityManager
            .getNetworkCapabilities(connectivityManager.activeNetwork)
            .hasValidatedInternet()
        emitState(initial, "initial")

        Log.d(TAG, "Registering default network callback")
        connectivityManager.registerDefaultNetworkCallback(callback)

        awaitClose {
            Log.d(TAG, "Unregistering default network callback")
            runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        }
    }.distinctUntilChanged()

    private fun NetworkCapabilities?.hasValidatedInternet(): Boolean {
        if (this == null) return false
        return hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
