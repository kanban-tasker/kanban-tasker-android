@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.designsystem.LocalHostedCatalog
import com.johnsontech.kanbantasker.core.model.AttachmentTransfer
import com.johnsontech.kanbantasker.core.model.AttachmentTransferPhase
import com.johnsontech.kanbantasker.core.model.DownloadedAttachment
import com.johnsontech.kanbantasker.core.model.TaskAttachment
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel

@Composable
internal fun DownloadedAttachmentEffect(
    downloadedAttachment: DownloadedAttachment?,
    disposition: DownloadedAttachmentDisposition?,
    onOpenDownloadedAttachment: ((DownloadedAttachment) -> Unit)?,
    onShareDownloadedAttachment: ((DownloadedAttachment) -> Unit)?,
    onAction: (TaskEditorAction) -> Unit,
) {
    LaunchedEffect(downloadedAttachment, disposition) {
        downloadedAttachment ?: return@LaunchedEffect
        when (disposition) {
            DownloadedAttachmentDisposition.OPEN -> onOpenDownloadedAttachment?.invoke(downloadedAttachment)
            DownloadedAttachmentDisposition.SHARE -> onShareDownloadedAttachment?.invoke(downloadedAttachment)
            null -> Unit
        }
        onAction(TaskEditorAction.DownloadHandled)
    }
}

@Composable
internal fun AttachmentSection(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
    onChooseAttachment: (() -> Unit)?,
) = EditorSection("Attachments") {
    Text(
        if (LocalHostedCatalog.current) {
            "Files up to 150 MB are uploaded directly to protected storage."
        } else {
            "Files upload directly to protected storage. Your server sets the size limit."
        },
        style = MaterialTheme.typography.bodySmall,
    )
    EmptyAttachmentsMessage(state)
    SavedAttachmentCatalog(state, onAction)
    state.attachmentTransfers.filter { it.phase.isVisibleTransfer() }.forEach { transfer ->
        AttachmentTransferRow(transfer, state.attachmentBusy, onAction)
    }
    TextButton(
        onClick = { onChooseAttachment?.invoke() },
        enabled = onChooseAttachment != null && !state.attachmentBusy,
    ) { Text("Add attachments") }
}

@Composable
private fun EmptyAttachmentsMessage(state: TaskEditorUiState) {
    val noActiveTransfers = state.attachmentTransfers.none { it.phase.isVisibleTransfer() }
    val catalog = state.attachmentCatalog
    val emptyCatalog = catalog.loaded && !catalog.loading && catalog.totalCount == 0
    if (!emptyCatalog || catalog.error != null || !noActiveTransfers) return
    Text("No attachments yet.", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun SavedAttachmentCatalog(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    val catalog = state.attachmentCatalog
    val list = remember(catalog.identity) { LazyListState() }
    var visible by remember(catalog.identity) { mutableStateOf(false) }
    catalog.totalCount?.let { Text(if (it == 1) "1 saved file" else "$it saved files", style = MaterialTheme.typography.bodySmall) }
    if (catalog.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    catalog.error?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }
    SavedAttachmentRows(state, list, { visible = it }, onAction)
    AttachmentViewportEffect(catalog, list, visible, state.attachmentBusy, onAction)
    SavedAttachmentPagingActions(state, onAction)
}

@Composable
private fun SavedAttachmentRows(
    state: TaskEditorUiState,
    list: LazyListState,
    onVisible: (Boolean) -> Unit,
    onAction: (TaskEditorAction) -> Unit,
) {
    val catalog = state.attachmentCatalog
    if (catalog.items.isEmpty()) return
    LazyColumn(
        state = list,
        modifier =
            Modifier.fillMaxWidth().heightIn(max = 320.dp).onGloballyPositioned {
                val bounds = it.boundsInWindow()
                onVisible(bounds.width > 0 && bounds.height > 0)
            },
    ) {
        items(catalog.items, key = TaskAttachment::id) { attachment ->
            AttachedFileRow(attachment, state.attachmentBusy || catalog.authorityLost, catalog.identity, onAction)
        }
    }
}

@Composable
private fun SavedAttachmentPagingActions(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    val catalog = state.attachmentCatalog
    Row {
        if (catalog.hasEarlier) {
            TextButton(
                onClick = { onAction(TaskEditorAction.ContinueAttachments(catalog.identity, preceding = true)) },
                enabled = !catalog.loading && catalog.error == null && !state.attachmentBusy,
            ) { Text("Previous files") }
        }
        if (catalog.hasMore) {
            TextButton(
                onClick = { onAction(TaskEditorAction.ContinueAttachments(catalog.identity, preceding = false)) },
                enabled = !catalog.loading && catalog.error == null && !state.attachmentBusy,
            ) { Text("More files") }
        }
        TextButton(onClick = { onAction(TaskEditorAction.RefreshAttachments) }, enabled = !catalog.loading) {
            RecoveryActionLabel("Refresh files")
        }
    }
}

@Composable
private fun AttachmentViewportEffect(
    window: TaskAttachmentWindowState,
    list: LazyListState,
    visible: Boolean,
    busy: Boolean,
    onAction: (TaskEditorAction) -> Unit,
) {
    if (window.items.isEmpty()) return
    val current by rememberUpdatedState(window)
    val admitted by rememberUpdatedState(visible)
    val mutationBusy by rememberUpdatedState(busy)
    val actions by rememberUpdatedState(onAction)
    LaunchedEffect(list) {
        var claimed: String? = null
        snapshotFlow {
            Triple(current, attachmentViewportIds(list, admitted), mutationBusy)
        }.collect { (state, ids, isBusy) ->
            actions(TaskEditorAction.AttachmentViewport(state.identity, ids))
            if (ids.isEmpty()) {
                claimed = null
                return@collect
            }
            if (state.loading || state.error != null || isBusy) return@collect
            val preceding = TaskAttachmentWindowPlan.direction(state, ids.first(), ids.last())
            if (preceding == null) {
                claimed = null
                return@collect
            }
            val edge = if (preceding) state.items.firstOrNull()?.id else state.items.lastOrNull()?.id
            val claim = "${state.identity}:$preceding:$edge"
            if (claim != claimed) {
                claimed = claim
                actions(TaskEditorAction.ContinueAttachments(state.identity, preceding))
            }
        }
    }
}

private fun attachmentViewportIds(
    list: LazyListState,
    visible: Boolean,
): List<Int> {
    if (!visible) return emptyList()
    return list.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Int }
}

@Composable
private fun AttachedFileRow(
    attachment: TaskAttachment,
    attachmentBusy: Boolean,
    identity: Long,
    onAction: (TaskEditorAction) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(attachment.displayName)
            Text(formatBytes(attachment.sizeBytes), style = MaterialTheme.typography.bodySmall)
        }
        IconButton(
            onClick = {
                onAction(
                    TaskEditorAction.DownloadAttachment(
                        attachment.id,
                        DownloadedAttachmentDisposition.OPEN,
                        identity,
                    ),
                )
            },
            enabled = !attachmentBusy,
        ) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, "Open ${attachment.displayName}") }
        IconButton(
            onClick = {
                onAction(
                    TaskEditorAction.DownloadAttachment(
                        attachment.id,
                        DownloadedAttachmentDisposition.SHARE,
                        identity,
                    ),
                )
            },
            enabled = !attachmentBusy,
        ) { Icon(Icons.Outlined.Share, "Share ${attachment.displayName}") }
        IconButton(
            onClick = { onAction(TaskEditorAction.DeleteAttachment(attachment.id, identity)) },
            enabled = !attachmentBusy,
        ) { Icon(Icons.Outlined.Delete, "Delete ${attachment.displayName}") }
    }
}

@Composable
private fun AttachmentTransferRow(
    transfer: AttachmentTransfer,
    attachmentBusy: Boolean,
    onAction: (TaskEditorAction) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(transfer.fileName)
                Text(transfer.message ?: transfer.phase.displayName(), style = MaterialTheme.typography.bodySmall)
            }
            AttachmentTransferAction(transfer, attachmentBusy, onAction)
        }
        AttachmentTransferProgress(transfer)
    }
}

@Composable
private fun AttachmentTransferAction(
    transfer: AttachmentTransfer,
    attachmentBusy: Boolean,
    onAction: (TaskEditorAction) -> Unit,
) {
    if (transfer.phase == AttachmentTransferPhase.FAILED) {
        IconButton(
            onClick = { onAction(TaskEditorAction.RetryAttachment(transfer.clientUploadId)) },
            enabled = !attachmentBusy,
        ) { Icon(Icons.Outlined.Refresh, "Retry ${transfer.fileName}") }
    } else {
        IconButton(
            onClick = { onAction(TaskEditorAction.CancelAttachment(transfer.clientUploadId)) },
            enabled = !attachmentBusy,
        ) { Icon(Icons.Outlined.Close, "Cancel ${transfer.fileName}") }
    }
}

@Composable
private fun AttachmentTransferProgress(transfer: AttachmentTransfer) {
    if (transfer.phase != AttachmentTransferPhase.UPLOADING || transfer.sizeBytes <= 0) return
    LinearProgressIndicator(
        progress = { transfer.bytesTransferred.toFloat() / transfer.sizeBytes.toFloat() },
        modifier = Modifier.fillMaxWidth(),
    )
}
