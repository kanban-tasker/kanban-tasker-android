@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.account

import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.RateReview
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.designsystem.KanbanTaskerLogo
import com.johnsontech.kanbantasker.core.model.NotificationPreferences

@Composable
internal fun NotificationSettings(
    value: NotificationPreferences,
    saving: Boolean,
    onSave: (NotificationPreferences) -> Unit,
    localPushAvailable: Boolean,
) {
    SettingsSection("Notifications") {
        ListItem(
            modifier =
                Modifier.toggleable(value.dueRemindersPushEnabled, enabled = !saving, role = Role.Switch) {
                    onSave(value.copy(dueRemindersPushEnabled = it))
                },
            headlineContent = { Text("Due-date reminders") },
            supportingContent = {
                Text(
                    if (localPushAvailable) {
                        "Receive push reminders for hosted tasks."
                    } else {
                        "Applies to other devices with push enabled. This build cannot receive push reminders."
                    },
                )
            },
            trailingContent = {
                Switch(
                    checked = value.dueRemindersPushEnabled,
                    onCheckedChange = null,
                    enabled = !saving,
                )
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

@Composable
internal fun DestinationSettings(actions: AccountSettingsActions) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (LocalCommerceVisible.current) SettingsDestination(
            sectionTitle = "Billing",
            actionLabel = "Manage billing",
            subtitle = "Subscription, storage, limits, and credits",
            icon = Icons.Outlined.Payments,
            onClick = actions.openBilling,
        )
        SettingsDestination(
            sectionTitle = "Feedback & updates",
            actionLabel = "Send feedback",
            subtitle = "Send feedback and review product updates",
            icon = Icons.Outlined.Feedback,
            onClick = actions.openFeedback,
        )
    }
}

@Composable
internal fun AboutSettings(
    about: AccountAboutInfo,
    actions: AccountSettingsActions,
) {
    var showNotices by rememberSaveable { mutableStateOf(false) }
    if (showNotices) NoticeDialog { showNotices = false }
    SettingsSection("About") {
        ListItem(
            headlineContent = { Text(about.appName) },
            supportingContent = {
                Column {
                    val version =
                        if (about.versionName.isBlank()) {
                            "Version unavailable"
                        } else {
                            "Version ${about.versionName} (${about.versionCode})"
                        }
                    Text(version)
                    about.environmentLabel?.let { Text("Environment: $it") }
                }
            },
            leadingContent = { KanbanTaskerLogo(Modifier.size(48.dp), contentDescription = null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
        WhatsNewSettings(about, actions.openExternalUri)
        AboutDestination(
            label = "Source code",
            icon = Icons.Outlined.Code,
            onClick = { actions.openExternalUri(ANDROID_SOURCE_URL) },
            supportingText = "Explore the Android project on GitHub",
        )
        AboutDestination("Licenses and notices", Icons.Outlined.Description, { showNotices = true })
        actions.openPrivacy?.let { AboutDestination("Privacy policy", Icons.Outlined.PrivacyTip, it) }
        actions.openSupport?.let { AboutDestination("Support", Icons.Outlined.SupportAgent, it) }
        if (about.reviewAvailable) {
            AboutDestination(
                label = "Review on Google Play",
                icon = Icons.Outlined.RateReview,
                onClick = actions.openPlayReview,
                supportingText = "Open the Kanban Tasker Play listing.",
            )
        }
    }
}

@Composable
private fun AboutDestination(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    enabled: Boolean = true,
    supportingText: String? = null,
) {
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = supportingText?.let { text -> { Text(text) } },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier =
            Modifier.clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
    )
}

@Composable
internal fun DangerZone(actions: AccountSettingsActions) {
    SettingsSection("Danger zone") {
        ListItem(
            headlineContent = { Text("Delete account", color = MaterialTheme.colorScheme.error) },
            supportingContent = { Text("Permanently remove your Kanban Tasker cloud account.") },
            leadingContent = {
                Icon(
                    Icons.Outlined.DeleteForever,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable(role = Role.Button, onClick = actions.openDeleteAccount),
        )
    }
}

@Composable
private fun SettingsDestination(
    sectionTitle: String,
    actionLabel: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    SettingsSection(sectionTitle) {
        ListItem(
            headlineContent = { Text(actionLabel) },
            supportingContent = { Text(subtitle) },
            leadingContent = { Icon(icon, contentDescription = null) },
            trailingContent = { Icon(Icons.Outlined.ChevronRight, contentDescription = null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
        )
    }
}

@Composable
internal fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        OutlinedCard(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            content = content,
        )
    }
}
