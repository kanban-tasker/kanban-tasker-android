@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.AdaptiveWindowWidthClass

@Composable
internal fun MyPlateEmpty(
    totalCount: Int,
    query: String,
    activeFilterCount: Int,
) {
    val message =
        when {
            totalCount == 0 -> "Tasks assigned to your plate will appear here."
            query.isNotBlank() || activeFilterCount > 0 -> "No tasks match the current search and filters."
            else -> "Nothing is visible in this workspace scope."
        }
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Nothing on your plate", style = MaterialTheme.typography.titleMedium)
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal object MyPlateLayoutPolicy {
    fun showsInlineGrouping(widthClass: AdaptiveWindowWidthClass): Boolean = widthClass != AdaptiveWindowWidthClass.COMPACT
}
