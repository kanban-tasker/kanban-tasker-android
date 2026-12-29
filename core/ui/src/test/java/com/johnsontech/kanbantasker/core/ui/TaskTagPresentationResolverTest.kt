package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.model.TaskTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskTagPresentationResolverTest {
    @Test
    fun `parsing trims and deduplicates names case insensitively in source order`() {
        val result = TaskTagPresentationResolver.parseTagNames(" Launch, blocked,launch, BLOCKED , Legacy ")

        assertEquals(listOf("Launch", "blocked", "Legacy"), result)
    }

    @Test
    fun `catalog matching is case insensitive and selects an accessible foreground`() {
        val catalog = listOf(TaskTag(1, 9, "Blocked", colorHex = "#2563eb"))

        val badge = TaskTagPresentationResolver.resolve("blocked", catalog).badges.single()

        assertEquals("blocked", badge.name)
        assertEquals("#2563EB", badge.backgroundHex)
        assertEquals("#FFFFFF", badge.foregroundHex)
        assertFalse(badge.usesNeutralColors)
    }

    @Test
    fun `unknown and malformed catalog colors use neutral presentation without hiding names`() {
        val catalog = listOf(TaskTag(1, 9, "Malformed", colorHex = "blue"))

        val result = TaskTagPresentationResolver.resolve("Unknown, Malformed", catalog)

        assertEquals(listOf("Unknown", "Malformed"), result.badges.map(TaskTagBadgePresentation::name))
        result.badges.forEach { badge ->
            assertNull(badge.backgroundHex)
            assertNull(badge.foregroundHex)
            assertTrue(badge.usesNeutralColors)
        }
    }

    @Test
    fun `resolver limits visible badges and reports overflow`() {
        val result = TaskTagPresentationResolver.resolve("One,Two,Three,Four,Five", emptyList())

        assertEquals(listOf("One", "Two", "Three"), result.badges.map(TaskTagBadgePresentation::name))
        assertEquals(2, result.overflowCount)
        assertEquals(listOf("One", "Two", "Three", "Four", "Five"), result.allNames)
    }

    @Test
    fun `cross workspace presentation can force neutral colors`() {
        val catalog = listOf(TaskTag(1, 9, "Launch", colorHex = "#FFFFFF"))

        val badge = TaskTagPresentationResolver.resolve("Launch", catalog, useCatalogColors = false).badges.single()

        assertTrue(badge.usesNeutralColors)
    }
}
