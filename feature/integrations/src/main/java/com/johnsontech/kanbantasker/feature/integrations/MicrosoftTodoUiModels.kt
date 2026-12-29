package com.johnsontech.kanbantasker.feature.integrations

enum class MicrosoftTodoImportMode {
    SINGLE,
    BULK,
}

data class MicrosoftTodoImportRequest(
    val tasks: List<MicrosoftTodoTaskKey>,
    val mode: MicrosoftTodoImportMode,
) {
    val count: Int
        get() = tasks.size

    companion object {
        fun single(task: MicrosoftTodoTaskKey): MicrosoftTodoImportRequest =
            MicrosoftTodoImportRequest(listOf(task), MicrosoftTodoImportMode.SINGLE)

        fun bulk(tasks: Collection<MicrosoftTodoTaskKey>): MicrosoftTodoImportRequest =
            MicrosoftTodoImportRequest(tasks.distinct(), MicrosoftTodoImportMode.BULK)
    }
}

object MicrosoftTodoFilterPresentationPolicy {
    fun activeCount(filters: MicrosoftTodoFilters): Int =
        listOf(filters.today, filters.important, filters.planned, filters.showCompleted).count { it }
}
