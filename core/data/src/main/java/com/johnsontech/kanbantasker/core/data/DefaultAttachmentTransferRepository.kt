package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.AttachmentTransferRepository
import com.johnsontech.kanbantasker.core.domain.AttachmentWorkScheduler
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AttachmentTransfer
import com.johnsontech.kanbantasker.core.model.AttachmentTransferPhase
import com.johnsontech.kanbantasker.core.model.DownloadedAttachment
import com.johnsontech.kanbantasker.core.model.LocalContentSelection
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultAttachmentTransferRepository
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val environment: EnvironmentConfig,
        private val session: SessionRepository,
        private val access: AccessRepository,
        private val support: RepositorySupport,
        private val api: KanbanApiService,
        private val store: AttachmentTransferStore,
        private val executor: AttachmentTransferExecutor,
        private val scheduler: AttachmentWorkScheduler,
        @ApplicationScope applicationScope: CoroutineScope,
    ) : AttachmentTransferRepository {
        override val transfers: StateFlow<List<AttachmentTransfer>> =
            combine(
                store.jobs,
                session.state,
            ) { jobs, sessionState ->
                val accountId = (sessionState as? SessionState.Authenticated)?.user?.id
                jobs
                    .filter { it.environment == environment.name && it.accountId == accountId }
                    .map(AttachmentTransferJob::toDomain)
            }.stateIn(applicationScope, SharingStarted.Eagerly, emptyList())

        override suspend fun stageAndSchedule(
            workspaceId: Int,
            taskId: Int,
            source: LocalContentSelection,
        ): Outcome<String> {
            val accountId =
                support.currentUser()?.id
                    ?: return Outcome.Failure(AppError.Authentication("Sign in to upload attachments.", terminal = true))
            if (access.state.value !is AccessState.Granted) {
                return Outcome.Failure(AppError.Access("Cloud access must be validated before uploading attachments."))
            }
            return runCatching {
                val job = store.stage(environment.name, accountId, workspaceId, taskId, source.contentUri)
                scheduler.enqueue(job.clientUploadId)
                job.clientUploadId
            }.fold(
                onSuccess = { Outcome.Success(it) },
                onFailure = { error -> stageFailure(error) },
            )
        }

        override suspend fun retry(clientUploadId: String): Outcome<Unit> =
            support.call {
                val job = requireNotNull(store.find(clientUploadId)) { "Upload not found." }
                check(store.stagedFile(job).isFile) { "The selected file is no longer available." }
                store.update(job.copy(phase = AttachmentTransferPhase.QUEUED, message = null))
                scheduler.enqueue(clientUploadId)
            }

        override suspend fun cancel(clientUploadId: String): Outcome<Unit> =
            support.call(requireAccess = false) {
                scheduler.cancel(clientUploadId)
                val job = store.find(clientUploadId) ?: return@call
                job.attachmentId?.let { attachmentId ->
                    runCatching { api.cancelAttachmentUpload(job.workspaceId, job.taskId, attachmentId) }
                }
                store.finish(job.copy(phase = AttachmentTransferPhase.CANCELED, message = null))
            }

        override suspend fun delete(
            workspaceId: Int,
            taskId: Int,
            attachmentId: Int,
        ): Outcome<Unit> =
            support.call {
                api.deleteAttachment(workspaceId, taskId, attachmentId)
            }

        override suspend fun download(
            workspaceId: Int,
            taskId: Int,
            attachmentId: Int,
        ): Outcome<DownloadedAttachment> =
            support.call {
                executor.download(workspaceId, taskId, attachmentId)
            }

        private fun stageFailure(error: Throwable): Outcome.Failure {
            if (error is CancellationException) throw error
            return if (error is IllegalArgumentException) {
                Outcome.Failure(AppError.Validation(error.message ?: "The selected attachment is invalid."))
            } else {
                Outcome.Failure(AppError.Storage(error.message ?: "The selected attachment could not be staged."))
            }
        }
    }
