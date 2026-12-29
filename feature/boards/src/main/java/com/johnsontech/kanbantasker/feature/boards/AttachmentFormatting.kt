package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.AttachmentTransferPhase

internal fun formatBytes(sizeBytes: Long): String =
    when {
        sizeBytes >= BYTES_PER_MEGABYTE -> "%.1f MB".format(sizeBytes / BYTES_PER_MEGABYTE.toDouble())
        sizeBytes >= BYTES_PER_KILOBYTE -> "%.1f KB".format(sizeBytes / BYTES_PER_KILOBYTE.toDouble())
        else -> "$sizeBytes bytes"
    }

internal fun AttachmentTransferPhase.isVisibleTransfer(): Boolean =
    this !in setOf(AttachmentTransferPhase.COMPLETED, AttachmentTransferPhase.CANCELED)

internal fun AttachmentTransferPhase.displayName(): String =
    when (this) {
        AttachmentTransferPhase.STAGING -> "Preparing file"
        AttachmentTransferPhase.QUEUED -> "Waiting for network"
        AttachmentTransferPhase.UPLOADING -> "Uploading"
        AttachmentTransferPhase.FAILED -> "Upload failed"
        AttachmentTransferPhase.COMPLETED -> "Uploaded"
        AttachmentTransferPhase.CANCELED -> "Canceled"
    }

private const val BYTES_PER_KILOBYTE = 1024L
private const val BYTES_PER_MEGABYTE = BYTES_PER_KILOBYTE * BYTES_PER_KILOBYTE
