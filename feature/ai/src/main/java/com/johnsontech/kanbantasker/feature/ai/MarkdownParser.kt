package com.johnsontech.kanbantasker.feature.ai

import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.parser.Parser

private val markdownParser: Parser =
    Parser
        .builder()
        .extensions(
            listOf(
                AutolinkExtension.create(),
                TablesExtension.create(),
                StrikethroughExtension.create(),
                TaskListItemsExtension.create(),
            ),
        ).build()

internal fun parseMarkdown(markdown: String): Node = markdownParser.parse(markdown)

internal fun safeMarkdownLinks(markdown: String): List<String> =
    parseMarkdown(markdown)
        .descendants()
        .filterIsInstance<Link>()
        .map { it.destination }
        .filter(KoraLinkPolicy::isSafe)
        .toList()

internal fun Node.children(): Sequence<Node> = generateSequence(firstChild) { it.next }

internal fun Node.descendants(): Sequence<Node> =
    sequence {
        children().forEach { child ->
            yield(child)
            yieldAll(child.descendants())
        }
    }
