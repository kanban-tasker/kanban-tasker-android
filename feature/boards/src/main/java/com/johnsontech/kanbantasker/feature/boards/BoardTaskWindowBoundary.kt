package com.johnsontech.kanbantasker.feature.boards

/** One claim per actual retained edge; recomposition, failed reads and refused eviction never retry-loop. */
internal class BoardTaskWindowBoundary {
    private var previous: Edge? = null
    private var next: Edge? = null

    fun claim(
        state: BoardTaskWindowState,
        viewport: BoardTaskViewport,
        lastTaskId: Int,
    ): Direction? {
        if (!state.loaded || state.loading || state.error != null) return null
        val first = state.items.indexOfFirst { it.id == viewport.taskId }
        val last = state.items.indexOfFirst { it.id == lastTaskId }
        if (first < 0 || last < first) return null
        return claimEdge(state, first, last)
    }

    private fun claimEdge(
        state: BoardTaskWindowState,
        first: Int,
        last: Int,
    ): Direction? {
        val edge = Edge(state.items.first().id, state.items.last().id, state.collectionVersion, state.interactionVersion)
        if (first < PREFETCH && state.hasEarlier && previous != edge) {
            previous = edge
            return Direction.PREVIOUS
        }
        if (last >= state.items.size - PREFETCH && state.hasMore && next != edge) {
            next = edge
            return Direction.NEXT
        }
        return null
    }

    enum class Direction { PREVIOUS, NEXT }

    private data class Edge(
        val first: Int,
        val last: Int,
        val version: String?,
        val interaction: Long,
    )

    private companion object {
        const val PREFETCH = 8
    }
}
