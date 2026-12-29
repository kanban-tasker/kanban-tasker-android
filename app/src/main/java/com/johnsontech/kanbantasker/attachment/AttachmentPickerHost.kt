@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.attachment

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.johnsontech.kanbantasker.core.ui.KanbanModalSheet

internal const val MAX_ATTACHMENTS_PER_SELECTION = 20

internal data class AttachmentSelection(
    val contentUris: List<String>,
    val rejectedCount: Int,
)

internal object AttachmentSelectionPolicy {
    fun normalize(contentUris: List<String>): AttachmentSelection {
        val distinct = contentUris.distinct()
        return AttachmentSelection(
            contentUris = distinct.take(MAX_ATTACHMENTS_PER_SELECTION),
            rejectedCount = (distinct.size - MAX_ATTACHMENTS_PER_SELECTION).coerceAtLeast(0),
        )
    }
}

/**
 * Owns Android's system activity-result contracts while exposing only content URI strings to the
 * feature layer. Selected files are copied into the encrypted-account-scoped upload outbox by the
 * attachment repository; no storage permission or long-lived provider URI is required.
 */
@Composable
internal fun AttachmentPickerHost(
    onAttachmentsSelected: (List<String>) -> Unit,
    content: @Composable (openPicker: () -> Unit) -> Unit,
) {
    var showSourceSheet by remember { mutableStateOf(false) }
    var selectionNotice by remember { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    fun accept(uris: List<Uri>) {
        val selection = AttachmentSelectionPolicy.normalize(uris.map(Uri::toString))
        if (selection.contentUris.isNotEmpty()) onAttachmentsSelected(selection.contentUris)
        if (selection.rejectedCount > 0) {
            selectionNotice =
                "Only the first $MAX_ATTACHMENTS_PER_SELECTION files were added. " +
                "${selection.rejectedCount} extra selection(s) were skipped."
        }
    }

    val filesLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::accept)
    val photosLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.PickMultipleVisualMedia(MAX_ATTACHMENTS_PER_SELECTION),
            ::accept,
        )

    LaunchedEffect(selectionNotice) {
        val notice = selectionNotice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(notice, duration = SnackbarDuration.Long)
        selectionNotice = null
    }

    Box(Modifier.fillMaxSize()) {
        content { showSourceSheet = true }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    if (showSourceSheet) {
        AttachmentSourceSheet(
            onDismiss = { showSourceSheet = false },
            onFiles = {
                showSourceSheet = false
                filesLauncher.launch(arrayOf("*/*"))
            },
            onPhotos = {
                showSourceSheet = false
                photosLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
        )
    }
}

@Composable
private fun AttachmentSourceSheet(
    onDismiss: () -> Unit,
    onFiles: () -> Unit,
    onPhotos: () -> Unit,
) {
    KanbanModalSheet(
        title = "Add attachments",
        supportingText = "Choose a source. Each file is staged and uploaded independently.",
        onDismissRequest = onDismiss,
    ) {
        ListItem(
            headlineContent = { Text("Files") },
            supportingContent = { Text("Choose up to 20 documents from the system file picker.") },
            leadingContent = { Icon(Icons.Outlined.FolderOpen, contentDescription = null) },
            modifier = Modifier.clickable(onClick = onFiles),
        )
        ListItem(
            headlineContent = { Text("Photos") },
            supportingContent = { Text("Choose up to 20 images with the private system photo picker.") },
            leadingContent = { Icon(Icons.Outlined.PhotoLibrary, contentDescription = null) },
            modifier = Modifier.clickable(onClick = onPhotos),
        )
    }
}
