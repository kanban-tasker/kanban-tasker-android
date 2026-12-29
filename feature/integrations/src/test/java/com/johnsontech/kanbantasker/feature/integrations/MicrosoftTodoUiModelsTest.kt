package com.johnsontech.kanbantasker.feature.integrations

import org.junit.Assert.assertEquals
import org.junit.Test

class MicrosoftTodoUiModelsTest {
    @Test
    fun `filter count excludes search and list selection`() {
        val filters =
            MicrosoftTodoFilters(
                listId = "provider-list",
                search = "milk",
                today = true,
                planned = true,
                showCompleted = true,
            )

        assertEquals(3, MicrosoftTodoFilterPresentationPolicy.activeCount(filters))
    }

    @Test
    fun `bulk import request preserves qualified task identities once`() {
        val first = MicrosoftTodoTaskKey("list-a", "task")
        val second = MicrosoftTodoTaskKey("list-b", "task")

        val request = MicrosoftTodoImportRequest.bulk(listOf(first, second, first))

        assertEquals(MicrosoftTodoImportMode.BULK, request.mode)
        assertEquals(listOf(first, second), request.tasks)
    }
}
