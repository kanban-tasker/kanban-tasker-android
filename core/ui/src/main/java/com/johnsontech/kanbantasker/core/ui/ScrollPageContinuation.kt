@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.core.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics

/** Place at a lazy collection boundary: composition/prefetch approaches it only near the end. */
@Composable
fun ScrollPageContinuation(
    requestKey: String,
    enabled: Boolean,
    loading: Boolean,
    loadMore: () -> Unit,
) {
    val gate = remember { ScrollPageRequestGate() }
    val currentLoadMore by rememberUpdatedState(loadMore)
    LaunchedEffect(requestKey, enabled, loading) {
        if (gate.claim(requestKey, enabled && !loading)) currentLoadMore()
    }
    if (loading) {
        LinearProgressIndicator(
            Modifier.fillMaxWidth().semantics {
                contentDescription = "Loading more"
                liveRegion = LiveRegionMode.Polite
            },
        )
    }
}
