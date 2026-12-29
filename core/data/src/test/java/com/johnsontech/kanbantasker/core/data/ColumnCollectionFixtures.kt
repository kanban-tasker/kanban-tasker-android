package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.ColumnCatalogWire

internal fun List<KanbanColumn>.asColumnPage(): CollectionPageWire<ColumnCatalogWire> =
    CollectionPageWire(map { ColumnCatalogWire(it.id, it.boardId, it.columnName, it.position, it) }, null, "v1")
