package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgendaReadFailurePolicyTest {
    @Test
    fun `expired cursors require explicit refresh rather than repeated continuation`() {
        assertTrue(AppError.Validation("Expired", code = "paging_cursor_invalid").requiresAgendaRefresh())
        assertTrue(AppError.Conflict("Changed", "paging_collection_changed").requiresAgendaRefresh())
        assertFalse(AppError.Network("Offline").requiresAgendaRefresh())
    }

    @Test
    fun `membership nondisclosure clears cached content like explicit denial`() {
        listOf(AppError.NotFound(), AppError.Access("Denied"), AppError.Authentication("Expired"), AppError.FeatureDenied("Unavailable"))
            .forEach { assertTrue(it.removesAgendaAccess()) }
        listOf(AppError.Network("Offline"), AppError.RateLimited(1000), AppError.Conflict("Changed", "paging_collection_changed"))
            .forEach { assertFalse(it.removesAgendaAccess()) }
    }
}
