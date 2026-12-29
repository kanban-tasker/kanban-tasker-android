package com.johnsontech.kanbantasker.widget

import com.johnsontech.kanbantasker.core.model.WidgetTaskSummary
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

internal data class TodayWidgetPresentation(
    val summaryLines: List<String>,
    val tasks: List<TodayWidgetTaskPresentation>,
    val hiddenTaskCount: Int,
    val openLabel: String,
    val refreshLabel: String?,
)

internal data class TodayWidgetTaskPresentation(
    val summary: WidgetTaskSummary,
    val detail: String,
)

internal enum class TodayWidgetSize(
    val taskLimit: Int,
) {
    COMPACT(0),
    SMALL(1),
    MEDIUM(2),
    LARGE(5),
}

internal fun todayWidgetSize(
    heightDp: Float,
    fontScale: Float,
): TodayWidgetSize =
    when {
        heightDp / fontScale.coerceAtLeast(1f) < 190f -> TodayWidgetSize.COMPACT
        heightDp / fontScale.coerceAtLeast(1f) < 250f -> TodayWidgetSize.SMALL
        heightDp / fontScale.coerceAtLeast(1f) < 440f -> TodayWidgetSize.MEDIUM
        else -> TodayWidgetSize.LARGE
    }

internal fun WidgetState.toPresentation(
    size: TodayWidgetSize = TodayWidgetSize.LARGE,
    zoneId: ZoneId = ZoneId.systemDefault(),
): TodayWidgetPresentation =
    when (this) {
        WidgetState.SignedOut ->
            TodayWidgetPresentation(
                summaryLines = listOf("Sign in to see today's summary."),
                tasks = emptyList(),
                hiddenTaskCount = 0,
                openLabel = "Sign in",
                refreshLabel = null,
            )
        WidgetState.Unavailable ->
            TodayWidgetPresentation(
                summaryLines = listOf("Cloud access must be revalidated."),
                tasks = emptyList(),
                hiddenTaskCount = 0,
                openLabel = "Open app",
                refreshLabel = "Retry",
            )
        is WidgetState.Available -> {
            val visible = tasks.take(size.taskLimit)
            TodayWidgetPresentation(
                summaryLines = listOf("$dueToday due today · $overdue overdue"),
                tasks = visible.map { TodayWidgetTaskPresentation(it, it.detail(zoneId)) },
                hiddenTaskCount = if (size == TodayWidgetSize.COMPACT) 0 else (tasks.size - visible.size).coerceAtLeast(0),
                openLabel = "Open Today",
                refreshLabel = "Refresh",
            )
        }
    }

private fun WidgetTaskSummary.detail(zoneId: ZoneId): String {
    val facts = mutableListOf<String>()
    dueAt?.value?.let { due ->
        val utcDue = due.atOffset(ZoneOffset.UTC)
        facts +=
            if (utcDue.toLocalTime() == LocalTime.MIDNIGHT) {
                utcDue.format(DATE_FORMATTER)
            } else {
                due.atZone(zoneId).format(TIME_FORMATTER)
            }
    }
    if (priority.wireValue != "None") facts += priority.wireValue
    if (checklistCount > 0) facts += "$completedChecklistCount/$checklistCount checklist"
    return facts.joinToString(" · ")
}

private val DATE_FORMATTER = DateTimeFormatter.ofPattern("MMM d")
private val TIME_FORMATTER = DateTimeFormatter.ofPattern("h:mm a")
