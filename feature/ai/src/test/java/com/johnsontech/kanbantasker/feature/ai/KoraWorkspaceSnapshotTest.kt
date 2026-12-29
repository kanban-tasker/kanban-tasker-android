package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.model.AiWorkspaceContext
import com.johnsontech.kanbantasker.core.model.AiWorkspaceSnapshot
import com.johnsontech.kanbantasker.core.model.Priority
import org.junit.Assert.assertTrue
import org.junit.Test

class KoraWorkspaceSnapshotTest {
    @Test
    fun `prompt uses authoritative context not loaded cards and preserves server task order`() {
        val snapshot =
            AiWorkspaceSnapshot(
                listOf(AiWorkspaceSnapshot.ContextBoard(4, "Not loaded", listOf("Backlog"))),
                listOf(20, 10).map {
                    AiWorkspaceSnapshot.ContextTask(it, 4, "Task $it", "Backlog", Priority.HIGH, null, "tag", emptyList())
                },
                500,
            )
        val prompt = KoraWorkspaceContextBuilder.build(AiWorkspaceContext(1, "Workspace", emptyList(), snapshot), null)
        assertTrue(prompt.contains("Board 4: Not loaded; columns: Backlog"))
        assertTrue(prompt.contains("priority=High; due=none; tags=tag"))
        assertTrue(prompt.indexOf("Task 20:") < prompt.indexOf("Task 10:"))
    }
}
