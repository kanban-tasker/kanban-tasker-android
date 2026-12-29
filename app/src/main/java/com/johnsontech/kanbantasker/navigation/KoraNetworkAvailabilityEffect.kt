@file:Suppress("FunctionNaming", "ktlint:standard:function-naming")

package com.johnsontech.kanbantasker.navigation

import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

/** Observe only connectivity while Kora is visible. The server resolves the request location. */
@Composable
internal fun KoraNetworkAvailabilityEffect(refresh: () -> Unit) {
    val context = LocalContext.current
    val currentRefresh by rememberUpdatedState(refresh)
    LifecycleResumeEffect(context) {
        val handler = Handler(Looper.getMainLooper())
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    handler.post { currentRefresh() }
                }

                override fun onLost(network: Network) {
                    handler.post { currentRefresh() }
                }
            }
        currentRefresh()
        manager.registerDefaultNetworkCallback(callback)
        onPauseOrDispose {
            manager.unregisterNetworkCallback(callback)
            handler.removeCallbacksAndMessages(null)
        }
    }
}
