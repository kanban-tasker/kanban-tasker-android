package com.johnsontech.kanbantasker.feature.workspaces

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceExportStatusTest {
    @Test
    fun `queued and processing exports continue polling`() {
        assertFalse(isTerminalExportStatus("queued"))
        assertFalse(isTerminalExportStatus("processing"))
    }

    @Test
    fun `all authoritative terminal states stop polling`() {
        listOf("completed", "failed", "canceled", "expired").forEach { status ->
            assertTrue(isTerminalExportStatus(status))
        }
    }
}
