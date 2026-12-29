package com.johnsontech.kanbantasker.attachment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentSharePolicyTest {
    @Test
    fun `share name strips paths controls and unsafe empty names`() {
        assertEquals("evidence.png", AttachmentSharePolicy.safeFileName("../../evidence.png"))
        assertEquals("attachment", AttachmentSharePolicy.safeFileName(".."))
        assertEquals("report.pdf", AttachmentSharePolicy.safeFileName("report\u0000.pdf"))
    }

    @Test
    fun `invalid MIME values fall back to generic binary`() {
        assertEquals("image/png", AttachmentSharePolicy.safeContentType("image/png"))
        assertEquals("application/octet-stream", AttachmentSharePolicy.safeContentType("text/plain; charset=utf-8"))
        assertEquals("application/octet-stream", AttachmentSharePolicy.safeContentType(""))
    }

    @Test
    fun `share copy expires after one hour`() {
        val now = 10_000_000L
        assertFalse(AttachmentSharePolicy.isExpired(now - 3_599_999L, now))
        assertTrue(AttachmentSharePolicy.isExpired(now - 3_600_000L, now))
    }
}
