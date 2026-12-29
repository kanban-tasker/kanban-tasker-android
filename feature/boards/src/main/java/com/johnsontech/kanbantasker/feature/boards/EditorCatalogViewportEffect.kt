@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow

@Composable
@Suppress("LongParameterList") // The immutable viewport sample carries the owned restoration inputs.
internal fun EditorCatalogViewportEffect(
    list: LazyListState,
    ids: List<Int>,
    generation: Long,
    publication: Long,
    viewport: EditorCatalogViewport?,
    hasEarlier: Boolean,
    observe: (EditorCatalogViewport) -> Unit,
) {
    val latestIds by rememberUpdatedState(ids)
    val latestGeneration by rememberUpdatedState(generation)
    val latestPublication by rememberUpdatedState(publication)
    val latestObserve by rememberUpdatedState(observe)
    LaunchedEffect(list) {
        snapshotFlow {
            list.layoutInfo.visibleItemsInfo
                .firstOrNull { it.key is Int }
                ?.let { (it.key as Int) to it.offset }
        }.collect { row ->
            if (row != null &&
                row.first in latestIds
            ) {
                latestObserve(EditorCatalogViewport(row.first, -row.second, latestGeneration, latestPublication))
            }
        }
    }
    LaunchedEffect(generation, publication) {
        val saved = viewport ?: return@LaunchedEffect
        if (!editorCatalogViewportMatches(saved, generation, publication)) return@LaunchedEffect
        if (latestGeneration != generation || latestPublication != publication) return@LaunchedEffect
        val index = editorCatalogRestoreIndex(ids, saved, list, hasEarlier) ?: return@LaunchedEffect
        list.scrollToItem(index, saved.offset)
    }
}

private fun editorCatalogViewportMatches(
    saved: EditorCatalogViewport,
    generation: Long,
    publication: Long,
) = saved.generation == generation && saved.publication == publication

private fun editorCatalogRestoreIndex(
    ids: List<Int>,
    saved: EditorCatalogViewport,
    list: LazyListState,
    hasEarlier: Boolean,
): Int? {
    val position = ids.indexOf(saved.id)
    if (position < 0 || list.isScrollInProgress) return null
    val current = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key is Int } ?: return null
    if (current.key != saved.id || -current.offset != saved.offset) return null
    return position + if (hasEarlier) 1 else 0
}
