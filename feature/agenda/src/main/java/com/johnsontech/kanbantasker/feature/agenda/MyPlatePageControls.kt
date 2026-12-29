package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel
import com.johnsontech.kanbantasker.core.ui.ScrollPageContinuation

internal fun LazyListScope.myPlateMoreGroups(
    state: MyPlateUiState,
    actions: MyPlateActions,
) {
    val content = state.pagedContent ?: return
    if (state.queryChanging || !content.headerPosition.hasMore) return
    item("my-plate-more-groups") {
        ScrollPageContinuation(
            "${content.query}:${state.readerGeneration}:${content.summary.collectionVersion}:${content.nextGroupCursor}",
            !content.invalidated && state.error == null && !state.refreshing,
            content.loadingGroups,
            { actions.continueWindow(state.continuation(null, false)) },
        )
    }
}

internal fun LazyListScope.myPlateGroupControls(
    group: MyPlateTaskGroup,
    actions: MyPlateActions,
) {
    if (group.totalCount > MY_PLATE_GROUP_PREVIEW_LIMIT || group.expanded) {
        item("group-toggle-${group.identity.stableKey}") {
            TextButton(onClick = { actions.toggleGroup(group.identity) }, enabled = !group.loading && !group.invalidated) {
                Text(
                    if (group.expanded) {
                        "Show fewer"
                    } else if (group.paged) {
                        "Show more"
                    } else {
                        "Show all ${group.totalCount}"
                    },
                )
            }
        }
    }
}

internal fun LazyListScope.myPlateGroupContinuation(
    group: MyPlateTaskGroup,
    actions: MyPlateActions,
    state: MyPlateUiState,
) {
    if (group.paged && group.expanded && group.hasMore) {
        item("group-more-${group.identity.stableKey}") {
            Column {
                ScrollPageContinuation(
                    "${state.readerGeneration}:${group.identity.stableKey}:${group.tasks.lastOrNull()?.task?.id}",
                    !state.refreshing && !state.loading && !group.invalidated && group.error == null,
                    group.loading,
                    { actions.continueWindow(state.continuation(group.identity.value, false)) },
                )
                group.error?.let {
                    Text(it.message, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = actions.refresh, enabled = !group.loading) { RecoveryActionLabel("Retry") }
                }
            }
        }
    }
}

internal fun LazyListScope.myPlatePreviousGroups(
    state: MyPlateUiState,
    actions: MyPlateActions,
) {
    if (state.pagedContent?.headerPosition?.hasEarlier != true) return
    val request = state.continuation(null, true)
    item("my-plate-previous-groups") {
        TextButton(
            onClick = { actions.continueWindow(request) },
            enabled = !state.refreshing && state.error == null,
        ) { Text("Previous groups") }
    }
}

internal fun LazyListScope.myPlatePreviousTasks(
    group: MyPlateTaskGroup,
    actions: MyPlateActions,
    state: MyPlateUiState,
) {
    if (!group.expanded || !group.hasEarlier) return
    val request = state.continuation(group.identity.value, true)
    item("group-previous-${group.identity.stableKey}") {
        TextButton(onClick = {
            actions.continueWindow(request)
        }, enabled = !group.loading && !group.invalidated && state.error == null) { Text("Previous tasks") }
    }
}
