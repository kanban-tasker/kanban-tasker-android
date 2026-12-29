package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.TaskTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskEditorTagSelectionPolicyTest {
    @Test
    fun `legacy values retain unknown names and remove duplicates`() {
        val selected = TaskEditorTagSelectionPolicy.fromLegacyValue("Known, Legacy,known")

        assertEquals(listOf("Known", "Legacy"), selected)
    }

    @Test
    fun `toggle and remove compare names case insensitively`() {
        val selected = listOf("Known", "Legacy")

        assertEquals(listOf("Legacy"), TaskEditorTagSelectionPolicy.toggle(selected, "known"))
        assertEquals(listOf("Known"), TaskEditorTagSelectionPolicy.remove(selected, "LEGACY"))
        assertEquals(listOf("Known", "Legacy", "New"), TaskEditorTagSelectionPolicy.toggle(selected, "New"))
    }

    @Test
    fun `catalog filtering is searchable ordered and deduplicated`() {
        val catalog =
            listOf(
                TaskTag(1, 9, "Release", colorHex = "#000000"),
                TaskTag(2, 9, "Android", colorHex = "#000000"),
                TaskTag(3, 9, "release", colorHex = "#FFFFFF"),
            )

        val filtered = TaskEditorTagSelectionPolicy.filterCatalog(catalog, "LEA")

        assertEquals(listOf("Release"), filtered.map(TaskTag::name))
        assertTrue(TaskEditorTagSelectionPolicy.isSelected(listOf("release"), "Release"))
        assertFalse(TaskEditorTagSelectionPolicy.isSelected(listOf("Android"), "Release"))
    }
}
