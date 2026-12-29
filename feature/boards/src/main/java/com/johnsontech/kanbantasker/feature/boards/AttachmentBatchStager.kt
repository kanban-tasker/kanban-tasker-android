package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AttachmentTransferRepository
import com.johnsontech.kanbantasker.core.model.LocalContentSelection

internal const val MAX_ATTACHMENTS_PER_BATCH = 20

internal data class AttachmentStageFailure(
    val contentUri: String,
    val error: AppError,
)

internal data class AttachmentBatchStageResult(
    val clientUploadIds: List<String>,
    val failures: List<AttachmentStageFailure>,
    val skippedCount: Int,
) {
    val queuedCount: Int = clientUploadIds.size
    val failedCount: Int = failures.size

    fun userMessage(): String? {
        if (failedCount > 0 && queuedCount == 0) {
            return "No attachments were added. ${failures.first().error.message}"
        }
        val details =
            buildList {
                if (queuedCount > 1 || failedCount > 0 || skippedCount > 0) add("$queuedCount attachment(s) queued")
                if (failedCount > 0) add("$failedCount could not be added")
                if (skippedCount > 0) add("$skippedCount extra selection(s) were skipped")
            }
        return details.takeIf { it.isNotEmpty() }?.joinToString(separator = "; ", postfix = ".")
    }
}

/** Stages every accepted selection independently so one invalid file cannot discard its siblings. */
internal class AttachmentBatchStager(
    private val repository: AttachmentTransferRepository,
) {
    suspend fun stage(
        workspaceId: Int,
        taskId: Int,
        contentUris: List<String>,
    ): AttachmentBatchStageResult {
        val distinctUris = contentUris.distinct()
        val acceptedUris = distinctUris.take(MAX_ATTACHMENTS_PER_BATCH)
        val clientUploadIds = mutableListOf<String>()
        val failures = mutableListOf<AttachmentStageFailure>()
        acceptedUris.forEach { contentUri ->
            when (
                val result =
                    repository.stageAndSchedule(
                        workspaceId,
                        taskId,
                        LocalContentSelection(contentUri),
                    )
            ) {
                is Outcome.Success -> clientUploadIds += result.value
                is Outcome.Failure -> failures += AttachmentStageFailure(contentUri, result.error)
            }
        }
        return AttachmentBatchStageResult(
            clientUploadIds = clientUploadIds,
            failures = failures,
            skippedCount = (distinctUris.size - acceptedUris.size).coerceAtLeast(0),
        )
    }
}
