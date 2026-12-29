package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.model.TagDisplay
import com.johnsontech.kanbantasker.core.model.TaskTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InlineTagDisplayTest {
    @Test
    fun `inline metadata wins over old catalog and unresolved stays neutral`() {
        val catalog = listOf(TaskTag(3, 7, "Exact", colorHex = "#FFFFFF"), TaskTag(4, 7, "Unknown", colorHex = "#ABCDEF"))
        val display = listOf(TagDisplay(7, "Exact", 3, "EXACT", "#123456"), TagDisplay(7, "Unknown", null, "Unknown", null))

        val result = TaskTagPresentationResolver.resolve("Exact,Unknown", catalog, display = display)

        assertEquals("#123456", result.badges[0].backgroundHex)
        assertTrue(result.badges[1].usesNeutralColors)
    }
}
