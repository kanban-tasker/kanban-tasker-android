@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.account

import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import com.johnsontech.kanbantasker.core.designsystem.LocalHostedCatalog
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role

@Composable
internal fun ImportIntegrationSettings(onOpenMicrosoftTodo: () -> Unit) {
    SettingsSection("Import & integrations") {
        ListItem(
            headlineContent = { Text("Import from Microsoft To Do (Beta)") },
            supportingContent = {
                Text(
                    "Bring selected tasks into Kanban as independent copies, not an ongoing sync. " +
                        if (LocalCommerceVisible.current && LocalHostedCatalog.current) {
                            "Import is included with Personal; existing connections can also be managed here."
                        } else {
                            "Manage your import connection."
                        },
                )
            },
            leadingContent = { Icon(Icons.Outlined.Link, contentDescription = null) },
            trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable(role = Role.Button, onClick = onOpenMicrosoftTodo),
        )
    }
}
