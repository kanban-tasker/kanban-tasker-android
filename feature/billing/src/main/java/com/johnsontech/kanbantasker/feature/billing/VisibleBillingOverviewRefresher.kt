package com.johnsontech.kanbantasker.feature.billing

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.BillingOverview
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

internal class VisibleBillingOverviewRefresher(
    private val scope: CoroutineScope,
    private val isIdle: () -> Boolean,
    private val refresh: suspend () -> Outcome<BillingOverview>,
    private val onOverview: (BillingOverview) -> Unit,
) {
    private var refreshJob: Job? = null
    var isRefreshInFlight: Boolean = false
        private set

    fun setVisible(visible: Boolean) {
        if (!visible) {
            refreshJob?.cancel()
            refreshJob = null
            return
        }
        if (refreshJob?.isActive == true) return
        refreshJob =
            scope.launch {
                while (true) {
                    delay(REFRESH_INTERVAL_MILLIS)
                    refreshIfIdle()
                }
            }
    }

    private suspend fun refreshIfIdle() {
        if (!isIdle()) return
        isRefreshInFlight = true
        try {
            val result = refresh()
            if (result is Outcome.Success) {
                onOverview(result.value)
                yield()
            }
        } finally {
            isRefreshInFlight = false
        }
    }

    private companion object {
        const val REFRESH_INTERVAL_MILLIS = 30_000L
    }
}
