package com.johnsontech.kanbantasker.core.model

import kotlinx.serialization.Serializable

@Serializable
data class TaskAttachment(
    val id: Int,
    val taskId: Int,
    val displayName: String,
    val contentType: String,
    val sizeBytes: Long,
    val uploadState: String,
    val createdAt: InstantValue,
    val updatedAt: InstantValue? = null,
)

@Serializable
data class AttachmentUploadSession(
    val attachment: TaskAttachment,
    val uploadUrl: String,
    val uploadMethod: String,
    val requiredHeaders: Map<String, String> = emptyMap(),
    val expiresAt: InstantValue,
    val blockSizeBytes: Int? = null,
)

@Serializable
data class AttachmentDownloadLink(
    val url: String,
    val expiresAt: InstantValue,
    val fileName: String,
    val contentType: String? = null,
)

data class LocalContentSelection(
    val contentUri: String,
)

enum class AttachmentTransferPhase {
    STAGING,
    QUEUED,
    UPLOADING,
    COMPLETED,
    FAILED,
    CANCELED,
}

data class AttachmentTransfer(
    val clientUploadId: String,
    val workspaceId: Int,
    val taskId: Int,
    val attachmentId: Int? = null,
    val fileName: String,
    val sizeBytes: Long,
    val bytesTransferred: Long = 0,
    val phase: AttachmentTransferPhase,
    val message: String? = null,
)

data class DownloadedAttachment(
    val localPath: String,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
)

data class FeedbackScreenshotSelection(
    val contentUri: String,
)

data class FeedbackUploadProgress(
    val bytesTransferred: Long,
    val totalBytes: Long,
    val completedImages: Int,
    val totalImages: Int,
) {
    val fraction: Float
        get() =
            if (totalBytes <= 0L) {
                0f
            } else {
                (bytesTransferred.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
            }
}

data class FeedbackScreenshotConfig(
    val enabled: Boolean,
    val available: Boolean,
    val maxImages: Int,
    val maxImageSizeBytes: Long,
    val maxTotalSizeBytes: Long,
    val acceptedContentTypes: List<String>,
)

@Serializable
data class AppAnnouncement(
    val id: Long,
    val title: String,
    val body: String,
    val severity: String,
    val placement: String,
    val audience: String,
    val startsAt: InstantValue,
    val endsAt: InstantValue? = null,
    val dismissible: Boolean = true,
    val actionText: String? = null,
    val actionUrl: String? = null,
)

enum class FeedbackCategory(
    val wireValue: String,
    val displayLabel: String,
) {
    BUG("bug", "Bug"),
    FEATURE_REQUEST("feature_request", "Feature Request"),
    BILLING_ACCOUNT("billing_account", "Billing / Account"),
    QUESTION_HELP("question_help", "Question / Help"),
    OTHER("other", "Other"),
    ;

    fun label(commerceVisible: Boolean): String =
        if (this == BILLING_ACCOUNT && !commerceVisible) "Account" else displayLabel
}

@Serializable
data class FeedbackDraft(
    val category: String,
    val message: String,
    val canContact: Boolean,
    val workspaceId: Int? = null,
    val clientKind: String,
    val appVersion: String? = null,
    val pageOrView: String? = null,
    val osOrBrowser: String? = null,
)

@Serializable
data class UserFeedback(
    val id: Long,
    val category: String,
    val message: String,
    val status: String,
    val submissionState: String? = null,
    val createdAt: InstantValue,
)
