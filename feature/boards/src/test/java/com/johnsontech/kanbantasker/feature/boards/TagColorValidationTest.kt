package com.johnsontech.kanbantasker.feature.boards

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TagColorValidationTest {
    @Test
    fun `tag colors accept six digit values with an optional hash`() {
        assertTrue("#2563EB".isValidTagColor())
        assertTrue("#abcdef".isValidTagColor())
        assertTrue("2563EB".isValidTagColor())
    }

    @Test
    fun `tag colors reject malformed values before mutation`() {
        assertFalse("".isValidTagColor())
        assertFalse("#123".isValidTagColor())
        assertFalse("#GGGGGG".isValidTagColor())
        assertFalse("#FF000080".isValidTagColor())
    }
}
