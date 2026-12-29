package com.johnsontech.kanbantasker.attachment

import org.junit.Assert.assertEquals
import org.junit.Test

class AttachmentSelectionPolicyTest {
    @Test
    fun `selection is deduplicated and limited to twenty in provider order`() {
        val uris = (1..22).map { "content://files/$it" } + "content://files/2"

        val result = AttachmentSelectionPolicy.normalize(uris)

        assertEquals((1..20).map { "content://files/$it" }, result.contentUris)
        assertEquals(2, result.rejectedCount)
    }

    @Test
    fun `empty provider result produces no selection`() {
        assertEquals(AttachmentSelection(emptyList(), 0), AttachmentSelectionPolicy.normalize(emptyList()))
    }
}
