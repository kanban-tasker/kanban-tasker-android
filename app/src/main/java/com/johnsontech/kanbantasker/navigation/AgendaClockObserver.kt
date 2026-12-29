@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.navigation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.ZonedDateTime

/** Revalidate date-based readers once per local day/zone change, including time spent paused. */
@Composable
internal fun AgendaClockObserver(
    onChanged: () -> Unit,
    readClock: () -> ZonedDateTime = { ZonedDateTime.now() },
) {
    val context = LocalContext.current
    val currentCallback = rememberUpdatedState(onChanged)
    val currentClock = rememberUpdatedState(readClock)
    val tracker = remember { AgendaClockTracker(readClock()) }
    LifecycleResumeEffect(context) {
        fun checkClock() {
            if (tracker.update(currentClock.value())) currentCallback.value()
        }
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context?,
                    intent: Intent?,
                ) {
                    checkClock()
                }
            }
        val filter =
            IntentFilter(Intent.ACTION_DATE_CHANGED).apply {
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIME_TICK)
            }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        checkClock()
        onPauseOrDispose { context.unregisterReceiver(receiver) }
    }
}
