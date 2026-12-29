@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.announcements

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Announcement
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.AppAnnouncement
import com.johnsontech.kanbantasker.core.ui.KanbanModalSheet
import com.johnsontech.kanbantasker.core.ui.LocalOperationErrorPresence
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorBanner

@Composable
fun GlobalAnnouncementHost(
    state: GlobalAnnouncementState,
    actions: GlobalAnnouncementActions,
    content: @Composable () -> Unit,
) {
    var detail by remember(state.current?.id) { mutableStateOf<AppAnnouncement?>(null) }
    val announcement = state.current
    val persistentNotice = announcement?.dismissible == false
    val safeEdges = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    // Give required notices and recovery actions their own space so they cannot obscure a control.
    val inlineInsets = if (persistentNotice || state.error != null) Modifier.windowInsetsPadding(safeEdges) else Modifier
    Column(Modifier.fillMaxSize().then(inlineInsets)) {
        if (announcement != null && persistentNotice) {
            GlobalAnnouncementBanner(announcement, onDetails = { detail = announcement }, onDismiss = null)
        }
        state.error?.let { error ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                OperationErrorBanner(
                    error,
                    OperationErrorActions(retry = actions.retry, viewPlans = actions.viewPlans),
                )
                TextButton(onClick = actions.dismissError) { Text("Dismiss") }
            }
        }
        AnnouncementOverlay(
            announcement = announcement?.takeIf { it.dismissible && state.error == null },
            onDetails = { detail = it },
            onDismiss = actions.dismiss,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            content = content,
        )
    }
    detail?.let { announcement ->
        AnnouncementDetailSheet(
            announcement = announcement,
            onOpenUrl = actions.openUrl,
            onDismiss = { detail = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnnouncementOverlay(
    announcement: AppAnnouncement?,
    onDetails: (AppAnnouncement) -> Unit,
    onDismiss: (Long) -> Unit,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    var pageErrors by remember { mutableIntStateOf(0) }
    val reportErrorPresence = remember { { visible: Boolean -> pageErrors += if (visible) 1 else -1 } }
    Box(modifier) {
        CompositionLocalProvider(LocalOperationErrorPresence provides reportErrorPresence, content = content)
        if (announcement != null && pageErrors == 0) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(top = TopAppBarDefaults.TopAppBarExpandedHeight + 8.dp)
                    .padding(horizontal = 12.dp)
                    .widthIn(max = 480.dp),
            ) {
                GlobalAnnouncementBanner(
                    announcement,
                    onDetails = { onDetails(announcement) },
                    onDismiss = { onDismiss(announcement.id) },
                )
            }
        }
    }
}

data class GlobalAnnouncementActions(
    val dismiss: (Long) -> Unit,
    val openUrl: (String) -> Unit,
    val retry: () -> Unit,
    val viewPlans: () -> Unit,
    val dismissError: () -> Unit,
)

@Composable
private fun GlobalAnnouncementBanner(
    announcement: AppAnnouncement,
    onDetails: () -> Unit,
    onDismiss: (() -> Unit)?,
) {
    val colors = announcementColors(announcement.severity)
    Surface(
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = colors.first,
        contentColor = colors.second,
        shape = MaterialTheme.shapes.medium,
        shadowElevation = 4.dp,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(Icons.AutoMirrored.Outlined.Announcement, contentDescription = null, modifier = Modifier.padding(top = 4.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Text(
                    announcement.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    announcement.body.trim(),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = onDetails) { Text("Details") }
            }
            if (onDismiss != null) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "Dismiss announcement")
                }
            }
        }
    }
}

@Composable
private fun AnnouncementDetailSheet(
    announcement: AppAnnouncement,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val safeUrl = GlobalAnnouncementPolicy.safeActionUrl(announcement.actionUrl)
    KanbanModalSheet(
        title = announcement.title,
        onDismissRequest = onDismiss,
        actions = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(announcement.body, style = MaterialTheme.typography.bodyLarge)
            safeUrl?.let { url ->
                TextButton(
                    onClick = {
                        onOpenUrl(url)
                        onDismiss()
                    },
                ) {
                    Text(announcement.actionText?.takeIf(String::isNotBlank) ?: "Learn more")
                }
            }
        }
    }
}

@Composable
private fun announcementColors(severity: String): Pair<Color, Color> =
    when (severity.trim().lowercase()) {
        "critical" -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        "warning" -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    }
