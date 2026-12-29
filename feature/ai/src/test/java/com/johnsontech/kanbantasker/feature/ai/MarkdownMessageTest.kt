package com.johnsontech.kanbantasker.feature.ai

import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.task.list.items.TaskListItemMarker
import org.commonmark.node.BlockQuote
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownMessageTest {
    @Test
    fun `parser enables the supported GFM block extensions`() {
        val document =
            parseMarkdown(
                """
                |1. First
                |2. Second
                |
                |- [x] Complete
                |- [ ] Pending
                |
                |> Quote
                |
                || Name | State |
                || --- | --- |
                || Kora | Ready |
                |
                |```kotlin
                |val ready = true
                |```
                |
                |~~obsolete~~
                """.trimMargin(),
            )

        assertTrue(document.hasNode<OrderedList>())
        assertTrue(document.hasNode<TaskListItemMarker>())
        assertTrue(document.hasNode<BlockQuote>())
        assertTrue(document.hasNode<TableBlock>())
        assertTrue(document.hasNode<FencedCodeBlock>())
        assertTrue(document.hasNode<Strikethrough>())
    }

    @Test
    fun `only safe markdown destinations are exposed to the platform`() {
        val links =
            safeMarkdownLinks(
                """
                [Web](https://kanbantasker.app)
                [Mail](mailto:support@kanbantasker.app)
                [Unsafe](javascript:alert(1))
                <http://example.com>
                """.trimIndent(),
            )

        assertEquals(
            listOf(
                "https://kanbantasker.app",
                "mailto:support@kanbantasker.app",
                "http://example.com",
            ),
            links,
        )
        assertFalse(links.any { it.startsWith("javascript:") })
    }

    @Test
    fun `link policy is case insensitive and rejects relative and executable schemes`() {
        assertTrue(KoraLinkPolicy.isSafe("HTTPS://kanbantasker.app/help"))
        assertTrue(KoraLinkPolicy.isSafe("mailto:support@kanbantasker.app"))
        assertFalse(KoraLinkPolicy.isSafe("/relative/path"))
        assertFalse(KoraLinkPolicy.isSafe("javascript:alert(1)"))
        assertFalse(KoraLinkPolicy.isSafe("file:///data/user/0/secret"))
    }
}

private inline fun <reified T : Node> Node.hasNode(): Boolean {
    var current: Node? = this
    while (current != null) {
        if (current is T) return true
        current = current.nextDepthFirst(this)
    }
    return false
}

private fun Node.nextDepthFirst(root: Node): Node? {
    firstChild?.let { return it }
    var current: Node? = this
    while (current != null && current !== root) {
        current.next?.let { return it }
        current = current.parent
    }
    return null
}
