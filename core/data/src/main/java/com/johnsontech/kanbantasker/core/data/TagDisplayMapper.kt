package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.TagDisplay
import com.johnsontech.kanbantasker.core.network.TagDisplayWire

/** A page-local lookup; never a cross-session or negative cache. */
internal class TagDisplayMapper(
    display: List<TagDisplayWire>?,
) {
    private val entries = display?.associateBy { it.workspaceId to it.rawName }

    init {
        require(display == null || entries?.size == display.size)
        require(display?.all { it.workspaceId > 0 && it.tagId?.let { id -> id > 0 } != false } != false)
    }

    fun resolve(
        workspaceId: Int?,
        tags: String?,
    ): List<TagDisplay>? {
        val index = entries ?: return null
        val names =
            tags
                .orEmpty()
                .split(',')
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinct()

        return names.map { name ->
            val entry = requireNotNull(index[workspaceId to name]) { "Tag display does not match its row." }
            TagDisplay(entry.workspaceId, entry.rawName, entry.tagId, entry.name, entry.colorHex)
        }
    }
}
