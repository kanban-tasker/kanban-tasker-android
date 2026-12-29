package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.ui.TaskTagPresentationResolver
import java.util.Locale

internal object TaskEditorTagSelectionPolicy {
    fun fromLegacyValue(value: String?): List<String> = TaskTagPresentationResolver.parseTagNames(value)

    fun toggle(
        selected: List<String>,
        name: String,
    ): List<String> {
        val existing = selected.indexOfFirst { matches(it, name) }
        return if (existing >= 0) selected.filterIndexed { index, _ -> index != existing } else selected + name.trim()
    }

    fun remove(
        selected: List<String>,
        name: String,
    ): List<String> = selected.filterNot { matches(it, name) }

    fun filterCatalog(
        catalog: List<TaskTag>,
        query: String,
    ): List<TaskTag> {
        val normalizedQuery = normalize(query)
        return catalog
            .asSequence()
            .filter { normalizedQuery.isEmpty() || normalize(it.name).contains(normalizedQuery) }
            .distinctBy { normalize(it.name) }
            .sortedBy { normalize(it.name) }
            .toList()
    }

    fun isSelected(
        selected: List<String>,
        name: String,
    ): Boolean = selected.any { matches(it, name) }

    private fun matches(
        left: String,
        right: String,
    ): Boolean = normalize(left) == normalize(right)

    private fun normalize(value: String): String = value.trim().lowercase(Locale.ROOT)
}
