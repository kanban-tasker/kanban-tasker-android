package com.johnsontech.kanbantasker.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class TodayWidgetRefreshReceiver : BroadcastReceiver() {
    @Inject lateinit var refreshGate: TodayWidgetRefreshGate

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (!TodayWidgetActions.isRefresh(intent, context.packageName)) return
        refreshGate.reconcilePlacement(refreshNow = true)
    }
}
