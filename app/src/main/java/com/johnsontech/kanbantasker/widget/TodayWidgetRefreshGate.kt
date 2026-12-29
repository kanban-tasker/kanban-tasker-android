package com.johnsontech.kanbantasker.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Query the launcher on every decision. Work can survive process death or widget removal. */
@Singleton
class TodayWidgetPlacement
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        fun isPlaced(): Boolean {
            val manager = context.getSystemService(AppWidgetManager::class.java) ?: return false
            return manager.getAppWidgetIds(ComponentName(context, TodayWidgetReceiver::class.java)).isNotEmpty()
        }
    }

@Singleton
class TodayWidgetRefreshGate
    @Inject
    constructor(
        private val placement: TodayWidgetPlacement,
        private val scheduler: TodayWidgetScheduler,
    ) {
        /** At process startup this also retires periodic work left behind by earlier versions. */
        fun reconcilePlacement(refreshNow: Boolean) {
            if (!placement.isPlaced()) {
                scheduler.cancelRefreshes()
                return
            }
            scheduler.schedulePeriodicRefresh()
            if (refreshNow) scheduler.requestRefresh()
        }

        fun requestRefresh() {
            if (placement.isPlaced()) scheduler.requestRefresh()
        }

        suspend fun refreshIfPlaced(refresh: suspend () -> TodayWidgetRefreshResult): TodayWidgetRefreshResult? =
            if (placement.isPlaced()) refresh() else null
    }
