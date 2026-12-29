@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.task.list.items.TaskListItemMarker
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.ThematicBreak

@Composable
fun MarkdownMessage(
    markdown: String,
    modifier: Modifier = Modifier,
    onOpenLink: (String) -> Unit = {},
    onCopyCode: (String) -> Unit = {},
) {
    val document = remember(markdown) { parseMarkdown(markdown) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        document.children().forEach { node -> MarkdownBlock(node, onOpenLink, onCopyCode) }
    }
}

@Composable
private fun MarkdownBlock(
    node: Node,
    onOpenLink: (String) -> Unit,
    onCopyCode: (String) -> Unit,
) {
    when (node) {
        is Paragraph -> InlineText(node, MaterialTheme.typography.bodyMedium, onOpenLink)
        is Heading -> InlineText(node, headingStyle(node.level), onOpenLink)
        is BlockQuote -> QuoteBlock(node, onOpenLink, onCopyCode)
        is HtmlBlock -> LiteralHtml(node.literal)
        else -> MarkdownStructuralBlock(node, onOpenLink, onCopyCode)
    }
}

@Composable
private fun MarkdownStructuralBlock(
    node: Node,
    onOpenLink: (String) -> Unit,
    onCopyCode: (String) -> Unit,
) {
    when (node) {
        is BulletList -> MarkdownList(node, ordered = false, onOpenLink, onCopyCode)
        is OrderedList -> MarkdownList(node, ordered = true, onOpenLink, onCopyCode)
        is FencedCodeBlock -> CodeBlock(node.literal, node.info, onCopyCode)
        is IndentedCodeBlock -> CodeBlock(node.literal, null, onCopyCode)
        is TableBlock -> MarkdownTable(node, onOpenLink)
        is ThematicBreak -> HorizontalDivider()
        else -> node.children().forEach { MarkdownBlock(it, onOpenLink, onCopyCode) }
    }
}

@Composable
private fun QuoteBlock(
    block: BlockQuote,
    onOpenLink: (String) -> Unit,
    onCopyCode: (String) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.small,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            block.children().forEach { MarkdownBlock(it, onOpenLink, onCopyCode) }
        }
    }
}

@Composable
private fun MarkdownList(
    list: Node,
    ordered: Boolean,
    onOpenLink: (String) -> Unit,
    onCopyCode: (String) -> Unit,
) {
    val start = (list as? OrderedList)?.markerStartNumber ?: 1
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        list.children().filterIsInstance<ListItem>().forEachIndexed { index, item ->
            val taskMarker = item.descendants().filterIsInstance<TaskListItemMarker>().firstOrNull()
            val marker = listMarker(taskMarker, ordered, start + index)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(marker, style = MaterialTheme.typography.bodyMedium)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item.children().forEach { MarkdownBlock(it, onOpenLink, onCopyCode) }
                }
            }
        }
    }
}

private fun listMarker(
    taskMarker: TaskListItemMarker?,
    ordered: Boolean,
    number: Int,
): String =
    when {
        taskMarker != null -> if (taskMarker.isChecked) "\u2611" else "\u2610"
        ordered -> "$number."
        else -> "\u2022"
    }

@Composable
private fun CodeBlock(
    code: String,
    language: String?,
    onCopyCode: (String) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.small,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    language.orEmpty().trim().ifBlank { "Code" },
                    Modifier.padding(vertical = 12.dp),
                    style = MaterialTheme.typography.labelMedium,
                )
                IconButton(onClick = { onCopyCode(code) }) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy code")
                }
            }
            HorizontalDivider()
            SelectionContainer {
                Text(
                    text = code.trimEnd(),
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(12.dp),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun MarkdownTable(
    table: TableBlock,
    onOpenLink: (String) -> Unit,
) {
    val rows = remember(table) { table.descendants().filterIsInstance<TableRow>().toList() }
    Surface(
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.small,
    ) {
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            rows.forEachIndexed { rowIndex, row ->
                Row {
                    row.children().filterIsInstance<TableCell>().forEach { cell ->
                        Box(
                            Modifier
                                .widthIn(min = 140.dp, max = 260.dp)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            InlineText(cell, tableCellStyle(cell), onOpenLink)
                        }
                    }
                }
                if (rowIndex < rows.lastIndex) HorizontalDivider()
            }
        }
    }
}

@Composable
private fun tableCellStyle(cell: TableCell): TextStyle =
    if (cell.isHeader) {
        MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
    } else {
        MaterialTheme.typography.bodyMedium
    }

@Composable
private fun LiteralHtml(literal: String) {
    SelectionContainer {
        Text(literal, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
@Suppress("DEPRECATION")
private fun InlineText(
    node: Node,
    style: TextStyle,
    onOpenLink: (String) -> Unit,
) {
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBackground = MaterialTheme.colorScheme.surfaceContainerHighest
    val annotated = remember(node, linkColor, codeBackground) { inlineContent(node, linkColor, codeBackground) }
    SelectionContainer {
        ClickableText(
            text = annotated,
            style = style.copy(color = MaterialTheme.colorScheme.onSurface),
            onClick = { offset ->
                annotated
                    .getStringAnnotations(LINK_TAG, offset, offset)
                    .firstOrNull()
                    ?.item
                    ?.let(onOpenLink)
            },
        )
    }
}

@Composable
private fun headingStyle(level: Int): TextStyle =
    when (level) {
        1 -> MaterialTheme.typography.headlineSmall
        2 -> MaterialTheme.typography.titleLarge
        3 -> MaterialTheme.typography.titleMedium
        else -> MaterialTheme.typography.titleSmall
    }
