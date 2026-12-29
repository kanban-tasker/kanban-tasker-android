@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val TimedCardPadding = 6.dp

/** Reserve complete text lines; the parent card always exposes the full time to accessibility. */
@Composable
internal fun ScheduleTimedCardContent(
    title: String,
    timeLabel: String,
    height: Dp,
    titleHeight: Dp,
    timeHeight: Dp,
) {
    val titleStyle = MaterialTheme.typography.labelMedium
    val timeStyle = MaterialTheme.typography.labelSmall
    val available = height - TimedCardPadding * 2
    val showTime = available >= titleHeight + timeHeight
    val titleLines = if (showTime && available >= titleHeight * 2 + timeHeight) 2 else 1

    Column(Modifier.padding(TimedCardPadding)) {
        Text(title, maxLines = titleLines, overflow = TextOverflow.Ellipsis, style = titleStyle)
        if (showTime) {
            Text(timeLabel, maxLines = 1, overflow = TextOverflow.Ellipsis, style = timeStyle)
        }
    }
}
