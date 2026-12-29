package com.johnsontech.kanbantasker.feature.lists

/** Recent repeats fail immediately; Brent's checkpoint also detects cycles longer than the bounded history. */
internal class ListCursorHistory {
    private val recent = linkedSetOf<String>()
    private var checkpoint: String? = null
    private var span = 1L
    private var distance = 0L

    val size: Int
        get() = recent.size

    operator fun contains(cursor: String): Boolean = cursor in recent || cursor == checkpoint

    fun add(cursor: String) {
        recent.add(cursor)
        while (recent.size > ListPagingLimits.ROWS_PER_WINDOW) recent.remove(recent.first())

        if (checkpoint == null) {
            checkpoint = cursor
            return
        }

        distance++
        if (distance == span) {
            checkpoint = cursor
            span = if (span <= Long.MAX_VALUE / 2) span * 2 else Long.MAX_VALUE
            distance = 0
        }
    }

    fun clear() {
        recent.clear()
        checkpoint = null
        span = 1
        distance = 0
    }
}
