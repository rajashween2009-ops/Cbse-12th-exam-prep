package com.cbse.boardprephub2027.offline

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper

/**
 * Observes system network availability and notifies listeners on the main thread.
 */
class NetworkMonitor(
    context: Context,
    private val onConnectivityChanged: (Boolean) -> Unit
) {

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            notifyCurrentState()
        }

        override fun onLost(network: Network) {
            notifyCurrentState()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            notifyCurrentState()
        }
    }

    fun isOnline(): Boolean {
        val activeNetwork = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun register() {
        if (registered) return
        try {
            connectivityManager.registerDefaultNetworkCallback(callback)
            registered = true
        } catch (_: Exception) {
            registered = false
        }
    }

    fun unregister() {
        if (!registered) return
        try {
            connectivityManager.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
            // Ignore if already unregistered
        } finally {
            registered = false
        }
    }

    private fun notifyCurrentState() {
        val online = isOnline()
        mainHandler.post {
            onConnectivityChanged(online)
        }
    }
}
