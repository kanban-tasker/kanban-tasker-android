package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.model.TaskStep

data class InlineChecklistKey(
    val workspaceId: Int,
    val boardId: Int,
    val taskId: Int,
)

data class InlineChecklistState(
    val steps: List<TaskStep> = emptyList(),
    val total: Int? = null,
    val completed: Int? = null,
    val visibleCount: Int = 3,
    val loading: Boolean = true,
    val saving: Boolean = false,
    val error: String? = null,
    val publication: Long = 0,
) {
    val visibleSteps: List<TaskStep> get() = steps.take(visibleCount)
    val canExpand: Boolean get() = visibleCount < minOf(steps.size, MAX_INLINE_STEPS)
    val canToggle: Boolean get() = !loading && !saving && error == null
    val summary: String get() = total?.let { "Checklist · ${completed ?: 0}/$it complete" } ?: "Checklist"

    companion object {
        const val MAX_INLINE_STEPS = 20
    }
}

sealed interface InlineChecklistAction {
    val key: InlineChecklistKey

    data class Attach(
        override val key: InlineChecklistKey,
        val lease: Any,
    ) : InlineChecklistAction

    data class Detach(
        override val key: InlineChecklistKey,
        val lease: Any,
    ) : InlineChecklistAction

    data class Refresh(
        override val key: InlineChecklistKey,
    ) : InlineChecklistAction

    data class Expand(
        override val key: InlineChecklistKey,
    ) : InlineChecklistAction

    data class Collapse(
        override val key: InlineChecklistKey,
    ) : InlineChecklistAction

    data class Toggle(
        override val key: InlineChecklistKey,
        val step: TaskStep,
        val publication: Long,
    ) : InlineChecklistAction
}
