@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskTag

@Composable
fun RichTaskCard(
    presentation: TaskCardPresentation,
    actions: TaskSummaryCardActions,
    modifier: Modifier = Modifier,
    inlineChecklist: (@Composable () -> Unit)? = null,
) {
    val priorityColors = taskPriorityColors(presentation.priority)
    val accessibilityLabel = presentation.accessibilityDescription(actions.openOverflow != null)
    val semantics =
        modifier.semantics(mergeDescendants = true) {
            contentDescription = accessibilityLabel
            val accessibilityActions = taskCardAccessibilityActions(actions.additionalAccessibilityActions, actions.openOverflow)
            if (accessibilityActions.isNotEmpty()) {
                customActions = accessibilityActions
            }
        }
    OutlinedCard(
        modifier =
            semantics
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = actions.open),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(PRIORITY_RAIL_WIDTH)
                    .fillMaxHeight()
                    .background(priorityColors.rail),
            )
            TaskCardBody(presentation, priorityColors, actions.openOverflow, inlineChecklist)
        }
    }
}

@Composable
fun TaskSummaryCard(
    task: KanbanTask,
    actions: TaskSummaryCardActions,
    modifier: Modifier = Modifier,
    options: TaskSummaryCardOptions = TaskSummaryCardOptions(),
) {
    val preferences = LocalTaskDisplayPreferences.current
    val page = LocalAgendaDisplayPage.current
    val workspaceId = task.workspaceId ?: LocalBoardTaskWorkspace.current
    val checklistKey = workspaceId?.let { InlineChecklistKey(it, task.boardId, task.id) }
    val board = options.variant == TaskCardContextVariant.BOARD
    val detailed = if (board) preferences.boardDetailed else page != null && page in preferences.detailedPages
    val descriptionLines = cardDescriptionLines(board)
    RichTaskCard(
        presentation =
            TaskCardPresentationPolicy
                .present(
                    task = task,
                    variant = options.variant,
                    tagCatalog = options.tagCatalog,
                    useCatalogTagColors = options.useCatalogTagColors,
                ).copy(descriptionLines = descriptionLines),
        actions = actions,
        modifier = modifier,
        inlineChecklist =
            if (detailed && checklistKey != null && task.effectiveChecklistCount > 0) {
                { InlineChecklist(checklistKey, actions.open, listOf(task.updatedAt, task.checklistCount, task.completedChecklistCount)) }
            } else {
                null
            },
    )
}

@Composable
private fun cardDescriptionLines(board: Boolean): Int {
    val preferences = LocalTaskDisplayPreferences.current
    val page = LocalAgendaDisplayPage.current
    return when {
        board -> if (preferences.boardDetailed) preferences.boardDescriptionLines else 0
        page != null -> preferences.descriptionLines(page)
        else -> 1
    }
}

class TaskSummaryCardActions(
    val open: () -> Unit,
    val openOverflow: (() -> Unit)? = null,
    val additionalAccessibilityActions: List<CustomAccessibilityAction> = emptyList(),
)

private fun taskCardAccessibilityActions(
    additionalActions: List<CustomAccessibilityAction>,
    onOverflowClick: (() -> Unit)?,
): List<CustomAccessibilityAction> =
    if (onOverflowClick == null) {
        additionalActions
    } else {
        additionalActions +
            CustomAccessibilityAction("Open task actions") {
                onOverflowClick()
                true
            }
    }

data class TaskSummaryCardOptions(
    val variant: TaskCardContextVariant = TaskCardContextVariant.BOARD,
    val tagCatalog: List<TaskTag> = emptyList(),
    val useCatalogTagColors: Boolean = tagCatalog.isNotEmpty(),
)

@Composable
private fun RowScope.TaskCardBody(
    presentation: TaskCardPresentation,
    priorityColors: TaskPriorityColors,
    onOverflowClick: (() -> Unit)?,
    inlineChecklist: (@Composable () -> Unit)?,
) {
    Column(
        Modifier
            .weight(1f)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        TaskCardHeader(presentation, priorityColors, onOverflowClick)
        presentation.supportingDescription?.takeIf { presentation.descriptionLines > 0 }?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = presentation.descriptionLines.coerceIn(1, 10),
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (presentation.contextMetadata.isNotEmpty()) {
            Text(
                text = presentation.contextMetadata.joinToString(" • "),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TaskTagBadges(presentation.tags)
        inlineChecklist?.invoke()
        TaskFacts(if (inlineChecklist == null) presentation else presentation.copy(checklist = null))
    }
}

@Composable
private fun TaskCardHeader(
    presentation: TaskCardPresentation,
    priorityColors: TaskPriorityColors,
    onOverflowClick: (() -> Unit)?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = presentation.title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        presentation.priorityBadgeLabel?.let { PriorityBadge(it, priorityColors) }
        if (onOverflowClick != null) {
            IconButton(
                onClick = onOverflowClick,
                modifier =
                    Modifier
                        .size(48.dp)
                        .clearAndSetSemantics { },
            ) {
                Icon(Icons.Outlined.MoreVert, contentDescription = null)
            }
        }
    }
}

@Composable
private fun PriorityBadge(
    label: String,
    colors: TaskPriorityColors,
) {
    Surface(
        color = colors.badgeContainer,
        contentColor = colors.badgeContent,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}

@Composable
private fun TaskFacts(presentation: TaskCardPresentation) {
    if (presentation.due == null && presentation.checklist == null) return
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        presentation.due?.let { due ->
            Fact(
                label = due.label,
                icon = { Icon(Icons.Outlined.Event, contentDescription = null, modifier = Modifier.size(16.dp)) },
                color = if (due.overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        presentation.checklist?.let { checklist ->
            Fact(
                label = checklist.label,
                icon = { Icon(Icons.Outlined.Checklist, contentDescription = null, modifier = Modifier.size(16.dp)) },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Fact(
    label: String,
    icon: @Composable () -> Unit,
    color: Color,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(color = Color.Transparent, contentColor = color) { icon() }
        Text(label, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
    }
}

@Composable
private fun TaskTagBadges(tags: TaskTagsPresentation) {
    if (tags.badges.isEmpty() && tags.overflowCount == 0) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tags.badges.forEach { badge -> TaskTagBadge(badge) }
        if (tags.overflowCount > 0) {
            TaskTagBadge(TaskTagBadgePresentation(name = "+${tags.overflowCount}"))
        }
    }
}

@Composable
private fun TaskTagBadge(badge: TaskTagBadgePresentation) {
    val background = badge.backgroundHex?.toComposeColor() ?: MaterialTheme.colorScheme.surfaceVariant
    val foreground = badge.foregroundHex?.toComposeColor() ?: MaterialTheme.colorScheme.onSurfaceVariant
    Surface(color = background, contentColor = foreground, shape = MaterialTheme.shapes.small) {
        Text(
            text = badge.name,
            modifier =
                Modifier
                    .widthIn(max = 128.dp)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun String.toComposeColor(): Color? {
    if (!matches(HEX_COLOR_PATTERN)) return null
    return Color(OPAQUE_COLOR_MASK or removePrefix("#").toLong(16))
}

private val PRIORITY_RAIL_WIDTH = 5.dp
private const val OPAQUE_COLOR_MASK = 0xFF000000L
private val HEX_COLOR_PATTERN = Regex("^#[0-9A-Fa-f]{6}$")
