package org.koitharu.kotatsu.legado

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** Observe the active default network; no probes, polling or requests to source sites. */
internal fun observeComicConnectivity(context: Context): Flow<Boolean?> = callbackFlow {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    if (manager == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
        trySend(null)
        close()
        return@callbackFlow
    }
    fun publish() {
        val available = runCatching {
            val active = manager.activeNetwork
            if (active == null) false
            else manager.getNetworkCapabilities(active)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrNull()
        trySend(available)
    }
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = publish()
        override fun onLost(network: Network) = publish()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = publish()
    }
    try {
        manager.registerDefaultNetworkCallback(callback)
    } catch (_: Exception) {
        trySend(null)
        close()
        return@callbackFlow
    }
    publish()
    awaitClose { runCatching { manager.unregisterNetworkCallback(callback) } }
}.distinctUntilChanged()
