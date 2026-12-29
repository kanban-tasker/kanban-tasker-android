@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.EmptyState
import com.johnsontech.kanbantasker.core.ui.LoadingState
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorBanner

@Composable
internal fun PagedListsResults(
    state: ListsUiState,
    actions: ListActions,
    errorActions: OperationErrorActions,
) {
    val page = state.paging ?: return
    val catalog = page.catalog
    val rows = remember(page) { pagedListRows(page) }
    val scroll = rememberLazyListState()
    ListPagedViewportEffect(page, rows, scroll, actions.paging)
    Column(Modifier.fillMaxSize()) {
        catalog.totalCount?.let {
            val listsLabel = if (it == 1) "list" else "lists"
            Text(
                "$it $listsLabel • ${catalog.matchedItemCount ?: "—"} matching items",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(
            state = scroll,
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            pagedRowsContent(page, rows, state, actions, errorActions)
            page.session?.let { session ->
                if (rows.isNotEmpty()) {
                    item {
                        ListPageControls(
                            ListPageControlState(
                                catalog.loading,
                                catalog.error,
                            ),
                            { actions.paging(ListPagedAction.Catalog(session, it)) },
                            errorActions.viewPlans,
                        )
                    }
                }
            }
        }
    }
}

private fun LazyListScope.pagedRowsContent(
    page: ListsPagingState,
    rows: List<ListPagedRow>,
    state: ListsUiState,
    actions: ListActions,
    errors: OperationErrorActions,
) {
    val catalog = page.catalog
    when {
        catalog.loading && rows.isEmpty() -> item { LoadingState("Loading lists", Modifier.fillParentMaxSize()) }
        catalog.error != null && rows.isEmpty() -> item { OperationErrorBanner(catalog.error, errors) }
        rows.isEmpty() -> item { EmptyState("No matching lists", "Create a list or change the search.", Modifier.fillParentMaxSize()) }
        else ->
            itemsIndexed(rows, key = { _, row -> row.key }) { _, row ->
                page.session?.let { ListPagedRowContent(row, ListPageTarget(it, row.listId), state, actions, errors) }
            }
    }
}
