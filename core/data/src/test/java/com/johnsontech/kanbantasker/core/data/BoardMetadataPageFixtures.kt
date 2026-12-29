package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.network.BoardCatalogWire
import com.johnsontech.kanbantasker.core.network.BoardSummaryWire

internal fun List<Board>.asBoardMetadataPage(): BoardCatalogWire =
    BoardCatalogWire(
        items =
            map { board ->
                BoardSummaryWire(
                    board.id,
                    board.workspaceId,
                    board.name,
                    board.notes.orEmpty().take(256),
                    board.createdAt,
                    board.archivedAt,
                    0,
                    board.copy(notes = board.notes.orEmpty()),
                )
            },
        collectionVersion = "fixture",
        totalCount = size,
    )
