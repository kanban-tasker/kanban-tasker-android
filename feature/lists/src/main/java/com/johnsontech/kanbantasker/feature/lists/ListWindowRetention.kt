package com.johnsontech.kanbantasker.feature.lists

/** Only windows outside the actual viewport are eligible for LRU eviction. */
internal class ListWindowRetention(
    private val hiddenWindowLimit: Int = 8,
) {
    private val recent = linkedSetOf<Int>()
    private val anchors = mutableMapOf<Int, Int>()
    private val tags = mutableMapOf<Int, ListTagWindowViewport>()

    init {
        require(hiddenWindowLimit >= 0)
    }

    fun visible(listIds: List<Int>): List<Int> {
        val visible = listIds.toSet()
        listIds.forEach {
            recent.remove(it)
            recent.add(it)
        }
        val hidden = recent.filter { it !in visible }
        val evicted = hidden.take((hidden.size - hiddenWindowLimit).coerceAtLeast(0))
        recent.removeAll(evicted.toSet())
        return evicted
    }

    fun remember(
        listId: Int,
        itemId: Int?,
        tag: ListTagWindowViewport? = null,
    ) {
        if (itemId != null) anchors[listId] = itemId
        if (tag != null) tags[listId] = tag
    }

    fun anchor(listId: Int): Int? = anchors[listId]

    fun tag(listId: Int): ListTagWindowViewport? = tags[listId]

    fun retain(listIds: Set<Int>) {
        recent.retainAll(listIds)
        anchors.keys.retainAll(listIds)
        tags.keys.retainAll(listIds)
    }

    fun clear() {
        recent.clear()
        anchors.clear()
        tags.clear()
    }

    fun clearWindows() = recent.clear()
}
