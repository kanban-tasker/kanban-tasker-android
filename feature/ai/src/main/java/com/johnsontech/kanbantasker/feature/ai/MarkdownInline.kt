package com.johnsontech.kanbantasker.feature.ai

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.task.list.items.TaskListItemMarker
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.HardLineBreak
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text as MarkdownText

internal fun inlineContent(
    node: Node,
    linkColor: Color,
    codeBackground: Color,
): AnnotatedString =
    buildAnnotatedString {
        node.children().forEach { child -> appendInline(child, SpanStyle(), linkColor, codeBackground) }
    }

private fun AnnotatedString.Builder.appendInline(
    node: Node,
    style: SpanStyle,
    linkColor: Color,
    codeBackground: Color,
) {
    when (node) {
        is MarkdownText -> withStyle(style) { append(node.literal) }
        is Code ->
            withStyle(
                style.merge(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground)),
            ) { append(node.literal) }
        is Emphasis, is StrongEmphasis, is Strikethrough -> appendStyled(node, style, linkColor, codeBackground)
        else -> appendSemantic(node, style, linkColor, codeBackground)
    }
}

private fun AnnotatedString.Builder.appendStyled(
    node: Node,
    style: SpanStyle,
    linkColor: Color,
    codeBackground: Color,
) {
    val addition =
        when (node) {
            is Emphasis -> SpanStyle(fontStyle = FontStyle.Italic)
            is StrongEmphasis -> SpanStyle(fontWeight = FontWeight.Bold)
            is Strikethrough -> SpanStyle(textDecoration = TextDecoration.LineThrough)
            else -> SpanStyle()
        }
    appendChildren(node, style.merge(addition), linkColor, codeBackground)
}

private fun AnnotatedString.Builder.appendSemantic(
    node: Node,
    style: SpanStyle,
    linkColor: Color,
    codeBackground: Color,
) {
    when (node) {
        is Link -> appendLink(node, style, linkColor, codeBackground)
        is Image -> appendImageDescription(node, style, linkColor, codeBackground)
        is SoftLineBreak -> append(' ')
        is HardLineBreak -> append('\n')
        is HtmlInline -> withStyle(style.merge(SpanStyle(fontFamily = FontFamily.Monospace))) { append(node.literal) }
        is TaskListItemMarker -> Unit
        else -> appendChildren(node, style, linkColor, codeBackground)
    }
}

private fun AnnotatedString.Builder.appendLink(
    link: Link,
    style: SpanStyle,
    linkColor: Color,
    codeBackground: Color,
) {
    val destination = link.destination
    if (!KoraLinkPolicy.isSafe(destination)) {
        appendChildren(link, style, linkColor, codeBackground)
        return
    }
    pushStringAnnotation(LINK_TAG, destination)
    appendChildren(
        link,
        style.merge(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
        linkColor,
        codeBackground,
    )
    pop()
}

private fun AnnotatedString.Builder.appendImageDescription(
    image: Image,
    style: SpanStyle,
    linkColor: Color,
    codeBackground: Color,
) {
    append("[Image: ")
    appendChildren(image, style, linkColor, codeBackground)
    append(']')
}

private fun AnnotatedString.Builder.appendChildren(
    parent: Node,
    style: SpanStyle,
    linkColor: Color,
    codeBackground: Color,
) {
    parent.children().forEach { appendInline(it, style, linkColor, codeBackground) }
}

internal const val LINK_TAG = "markdown-link"
