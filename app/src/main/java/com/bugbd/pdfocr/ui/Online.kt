package com.bugbd.pdfocr.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.LiveData

/** Whether the phone has working internet, watched only while something on screen wants to know. */
class Online private constructor(context: Context) : LiveData<Boolean>(true) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val goOffline = Runnable { update(false) }

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
            changed(capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))

        override fun onLost(network: Network) = changed(false)
    }

    override fun onActive() {
        // With no network at all the callback stays silent, so that case is checked here.
        if (connectivity.activeNetwork == null) changed(false)
        connectivity.registerDefaultNetworkCallback(callback)
    }

    override fun onInactive() {
        connectivity.unregisterNetworkCallback(callback)
        main.removeCallbacksAndMessages(null)
    }

    private fun changed(connected: Boolean) {
        main.post {
            main.removeCallbacks(goOffline)
            // A network that is just connecting is unchecked for a moment; that must not flash the icon.
            if (connected) update(true) else main.postDelayed(goOffline, OFFLINE_DELAY)
        }
    }

    private fun update(connected: Boolean) {
        if (value != connected) value = connected
    }

    companion object {
        private const val OFFLINE_DELAY = 1500L
        private var instance: Online? = null

        fun of(context: Context) = instance ?: Online(context.applicationContext).also { instance = it }
    }
}
