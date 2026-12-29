package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// Complete-catalog operations must fail rather than publish a mixed or partial revision.
internal suspend fun <T> readCompleteCollection(
    ensureCurrent: () -> Unit,
    readPage: suspend (String?) -> CollectionPageWire<T>,
): List<T> {
    val values = mutableListOf<T>()
    val seen = mutableSetOf<String>()
    var cursor: String? = null
    var version: String? = null
    do {
        currentCoroutineContext().ensureActive()
        ensureCurrent()
        val page = readPage(cursor)
        ensureCurrent()
        require(!page.isAnchoredWindow && page.collectionVersion.isNotBlank() && page.items.size <= 100)
        require(version == null || version == page.collectionVersion) { "The collection changed during loading." }
        version = page.collectionVersion
        values.addAll(page.items)
        cursor = page.nextCursor
        require(cursor == null || (cursor.isNotBlank() && seen.add(cursor))) { "The continuation did not advance." }
    } while (cursor != null)
    currentCoroutineContext().ensureActive()
    ensureCurrent()
    return values
}
