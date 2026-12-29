@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalDate

@Composable
internal fun MonthCountDayCell(
    presentation: MonthCountDayPresentation,
    testTagPrefix: String,
    cellHeight: Dp,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val date = presentation.date
    val selected = presentation.selected
    val container = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer
    val content = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Card(
        modifier =
            modifier
                .height(cellHeight)
                .padding(2.dp)
                .testTag("$testTagPrefix-day-$date")
                .semantics { this.contentDescription = presentation.contentDescription }
                .selectable(selected, enabled = presentation.enabled, role = Role.Button, onClick = { onSelect(date) }),
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
        border =
            when {
                selected -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                presentation.today -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                else -> null
            },
    ) {
        Column(Modifier.fillMaxSize().padding(5.dp)) {
            Text(
                text = date.dayOfMonth.toString(),
                color = if (presentation.currentMonth || selected) content else MaterialTheme.colorScheme.outline,
            )
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                if (presentation.count > 0) {
                    Surface(
                        modifier = Modifier.testTag("$testTagPrefix-count-$date"),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Text(
                            text = presentation.count.toString(),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}
