@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.account

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.KanbanModalSheet

/** Explicit, offline release notes. Opening them never changes account or billing state. */
@Composable
fun WhatsNewSettings(about: AccountAboutInfo) {
    var visible by rememberSaveable { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text("What's new") },
        supportingContent = { Text("Recent improvements in Kanban Tasker for Android") },
        leadingContent = { Icon(Icons.Outlined.AutoAwesome, contentDescription = null) },
        trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(role = Role.Button) { visible = true },
    )
    if (visible) WhatsNewSheet(about) { visible = false }
}

@Composable
private fun WhatsNewSheet(
    about: AccountAboutInfo,
    dismiss: () -> Unit,
) {
    KanbanModalSheet(
        title = "What's new",
        supportingText = about.versionName.takeIf(String::isNotBlank)?.let { "Version $it" },
        onDismissRequest = dismiss,
        expandOnOpen = true,
        actions = { TextButton(onClick = dismiss) { Text("Done") } },
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            AndroidReleaseHighlights.current.forEach { highlight ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(highlight.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                    Text(highlight.message, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
