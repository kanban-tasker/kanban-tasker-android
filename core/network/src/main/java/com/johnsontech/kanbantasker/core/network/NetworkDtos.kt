package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.AiConversationAction
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoImportOptions
import kotlinx.serialization.Serializable

@Serializable data class AuthSessionRequest(
    val clientKind: String,
    val deviceName: String,
)

@Serializable data class AuthRefreshRequest(
    val refreshToken: String,
    val clientKind: String,
    val deviceName: String,
)

@Serializable data class AuthLogoutRequest(
    val refreshToken: String,
)

@Serializable data class SessionCodeExchangeRequest(
    val code: String,
    val clientKind: String,
    val deviceName: String,
)

@Serializable data class ProviderConnectRequest(
    val returnUrl: String,
    val clientKind: String,
)

@Serializable data class MicrosoftIdentityLinkRequest(
    val accessToken: String,
    val clientKind: String,
    val deviceName: String,
)

@Serializable data class GoogleChallengeRequest(
    val purpose: String,
    val clientKind: String,
    val targetIdentityId: Int? = null,
)

@Serializable data class GoogleCredentialRequest(
    val challengeHandle: String,
    val idToken: String? = null,
    val authorizationCode: String? = null,
    val clientKind: String,
    val deviceName: String,
)

@Serializable data class IdentityReauthorizationRequest(
    val accessToken: String,
    val clientKind: String,
    val deviceName: String,
    val returnUrl: String? = null,
)

@Serializable data class IdentityUnlinkRequest(
    val reauthorizationGrant: String,
    val clientKind: String,
    val deviceName: String,
)

@Serializable data class IdentityLinkResponseWire(
    val user: AuthUser,
    val result: String,
)

@Serializable data class BillingContactUpdateRequest(
    val email: String,
)

@Serializable data class AccountDeletionRequest(
    val confirmation: String,
    val appleReauthorizationGrant: String? = null,
    val saveLocalFirst: Boolean = false,
)

@Serializable data class ReorderIdsRequest(
    val orderedColumnIds: List<Int>,
)

@Serializable data class ReorderItemsRequest(
    val orderedItemIds: List<Int>,
)

@Serializable data class ReorderStepsRequest(
    val orderedStepIds: List<Int>,
)

@Serializable data class ScheduleOccurrenceWire(
    val id: String,
    val sourceType: String = "Task",
    val taskId: Int,
    val boardId: Int,
    val workspaceId: Int,
    val title: String,
    val descriptionPreview: String = "",
    val workspaceName: String = "",
    val boardName: String = "",
    val columnName: String = "",
    val tags: String = "",
    val priority: String = "None",
    val colorKey: String = "None",
    val kind: String = "Due",
    val startsAt: InstantValue,
    val endsAt: InstantValue,
    val taskStartAt: InstantValue? = null,
    val taskDueAt: InstantValue? = null,
    val taskEndAt: InstantValue? = null,
    val isAllDay: Boolean = false,
    val isCompleted: Boolean = false,
    val isArchived: Boolean = false,
    val isOverdue: Boolean = false,
    val isRecurring: Boolean = false,
    val recurrenceKind: String = "None",
    val recurrenceInterval: Int = 1,
    val sourceTaskId: Int? = null,
)

@Serializable data class StepDraft(
    val id: Int = 0,
    val taskId: Int,
    val title: String,
    val isComplete: Boolean,
    val position: Int,
)

@Serializable data class ActivityBodyRequest(
    val body: String,
)

@Serializable data class TaskTagWriteRequest(
    val name: String,
    val colorHex: String,
)

@Serializable data class ToggleItemRequest(
    val isCompleted: Boolean,
)

@Serializable data class ConvertListItemRequest(
    val boardId: Int,
    val columnName: String? = null,
    val expectedColumnId: Int? = null,
    val operationId: String? = null,
)

@Serializable data class ConvertTaskRequest(
    val taskId: Int,
)

@Serializable data class CreateAttachmentUploadRequest(
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val sha256: String? = null,
    val clientUploadId: String? = null,
)

@Serializable data class CompleteAttachmentUploadRequest(
    val sha256: String? = null,
    val eTag: String? = null,
    val sizeBytes: Long? = null,
)

@Serializable data class TaskAttachmentWire(
    val id: Int,
    val workspaceId: Int,
    val taskId: Int,
    val fileName: String,
    val originalFileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val isCloudAttachment: Boolean,
    val uploadStatus: String,
    val createdAt: InstantValue,
    val completedAt: InstantValue? = null,
)

@Serializable data class AttachmentUploadSessionWire(
    val attachment: TaskAttachmentWire,
    val uploadUrl: String,
    val expiresAt: InstantValue,
    val requiredHeaders: Map<String, String> = emptyMap(),
    val transferMode: String,
    val singleUploadThresholdBytes: Long,
    val blockSizeBytes: Int,
    val blockUploadConcurrency: Int,
    val maxFileSizeBytes: Long,
)

@Serializable data class AttachmentDownloadLinkWire(
    val downloadUrl: String,
    val expiresAt: InstantValue,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
)

@Serializable data class MicrosoftTodoCompletionRequest(
    val isCompleted: Boolean,
)

@Serializable data class MicrosoftTodoTaskReference(
    val listId: String,
    val taskId: String,
)

@Serializable data class MicrosoftTodoBulkImportRequest(
    val tasks: List<MicrosoftTodoTaskReference>,
    val options: MicrosoftTodoImportOptions,
)

@Serializable data class CreateAiConversationRequest(
    val boardId: Int? = null,
    val title: String? = null,
)

@Serializable data class AiConversationContextMessage(
    val role: String,
    val content: String,
)

@Serializable data class SendAiConversationMessageRequest(
    val content: String,
    val clientMessageId: String,
    val boardId: Int? = null,
    val contextMessages: List<AiConversationContextMessage> = emptyList(),
)

@Serializable data class AiUsageQuoteWireRequest(
    val messages: List<AiConversationContextMessage>,
    val workspaceId: String,
    val boardId: String? = null,
    val allowDestructiveActions: Boolean = false,
)

@Serializable data class ExecuteAiConversationActionResponse(
    val action: AiConversationAction,
)

@Serializable data class BillingPortalRequest(
    val returnUrl: String,
)

@Serializable data class BillingPortalResponse(
    val portalUrl: String? = null,
    val provider: String? = null,
    val managementMode: String? = null,
    val message: String? = null,
)

@Serializable data class GooglePlayPurchaseVerifyRequest(
    val purchaseToken: String,
    val productId: String,
    val productType: String,
)

@Serializable data class GooglePlayCatalogWire(
    val packageName: String,
    val items: List<GooglePlayCatalogItemWire>,
)

@Serializable data class GooglePlayCatalogItemWire(
    val planCode: String,
    val productId: String,
    val productType: String,
    val basePlanId: String? = null,
    val creditAmount: Int? = null,
)

@Serializable data class GooglePlayPurchaseVerifyResponseWire(
    val provider: String,
    val productCode: String,
    val planCode: String,
    val productId: String,
    val basePlanId: String? = null,
    val status: String,
    val fulfilled: Boolean,
    val subscriptionEntitled: Boolean? = null,
    val purchaseId: Int? = null,
    val subscriptionId: String? = null,
    val finalizationStatus: String,
    val creditGrant: GooglePlayCreditGrantWire? = null,
)

@Serializable data class GooglePlayCreditGrantWire(
    val creditsGranted: Int,
    val creditsRemaining: Int,
)

@Serializable data class NotificationPushConfigWire(
    val webPushEnabled: Boolean,
    val webPushReady: Boolean,
    val webPushPublicKey: String,
    val serviceWorkerPath: String,
    val apnsEnabled: Boolean,
    val fcmEnabled: Boolean = false,
    val fcmReady: Boolean = false,
)

@Serializable data class NotificationPushEndpointWire(
    val id: Long,
    val provider: String,
    val deviceType: String,
    val deviceId: String,
    val status: String,
    val createdAt: InstantValue,
    val updatedAt: InstantValue,
    val lastDeliveryAt: InstantValue? = null,
    val lastFailureAt: InstantValue? = null,
)

@Serializable data class RegisterPushEndpointRequest(
    val provider: String,
    val deviceType: String,
    val deviceId: String,
    val token: String,
    val subscriptionJson: String = "",
    val userAgent: String,
    val metadata: Map<String, String> = emptyMap(),
)

@Serializable data class UnregisterPushEndpointRequest(
    val provider: String,
    val deviceId: String,
)

@Serializable data class NotificationPreferencesWire(
    val dueRemindersPushEnabled: Boolean,
    val updatedAt: InstantValue,
)

@Serializable data class UpdateNotificationPreferencesRequest(
    val dueRemindersPushEnabled: Boolean,
)

@Serializable data class FeedbackScreenshotConfigWire(
    val enabled: Boolean,
    val available: Boolean,
    val maxImages: Int,
    val maxImageSizeBytes: Long,
    val maxTotalSizeBytes: Long,
    val acceptedContentTypes: List<String> = emptyList(),
)

@Serializable data class FeedbackScreenshotDescriptorWire(
    val clientAttachmentId: String,
    val displayOrder: Int,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val sha256: String,
)

@Serializable data class CreateFeedbackSubmissionRequest(
    val clientSubmissionId: String,
    val screenshots: List<FeedbackScreenshotDescriptorWire> = emptyList(),
    val category: String,
    val message: String,
    val canContact: Boolean,
    val workspaceId: Int? = null,
    val clientKind: String,
    val appVersion: String? = null,
    val pageOrView: String? = null,
    val osOrBrowser: String? = null,
)

@Serializable data class FeedbackSubmissionWire(
    val feedbackId: Long,
    val clientSubmissionId: String,
    val submissionState: String,
    val uploads: List<FeedbackUploadTargetWire> = emptyList(),
)

@Serializable data class FeedbackUploadTargetWire(
    val attachmentId: Long,
    val clientAttachmentId: String,
    val displayOrder: Int,
    val fileName: String,
    val uploadUrl: String,
    val expiresAt: InstantValue,
    val requiredHeaders: Map<String, String> = emptyMap(),
)
