package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.SessionState
import javax.inject.Inject
import javax.inject.Singleton

/** Restores process-local authority before a persisted attachment job may contact the cloud. */
@Singleton
class AttachmentUploadReadiness
    @Inject
    constructor(
        private val environment: EnvironmentConfig,
        private val sessionRepository: SessionRepository,
        private val accessRepository: AccessRepository,
    ) {
        suspend fun prepare(job: AttachmentTransferJob): AttachmentReadinessResult {
            if (job.environment != environment.name) {
                return AttachmentReadinessResult.Reject("Upload belongs to a different environment.")
            }

            restoreSessionIfNeeded()
            validateSession(job)?.let { return it }

            accessRepository.refresh()
            validateRefreshedSession(job)?.let { return it }
            return accessResult()
        }

        private fun validateSession(job: AttachmentTransferJob): AttachmentReadinessResult? =
            when (val session = sessionRepository.state.value) {
                is SessionState.Authenticated ->
                    if (session.user.id == job.accountId) {
                        null
                    } else {
                        AttachmentReadinessResult.Reject("Upload belongs to a different account.")
                    }
                is SessionState.Locked -> AttachmentReadinessResult.Retry(session.reason)
                SessionState.Restoring -> AttachmentReadinessResult.Retry("Session restoration is still in progress.")
                SessionState.SignedOut -> AttachmentReadinessResult.Reject("The upload account is signed out.")
            }

        private fun validateRefreshedSession(job: AttachmentTransferJob): AttachmentReadinessResult? {
            val currentUser =
                (sessionRepository.state.value as? SessionState.Authenticated)?.user
                    ?: return AttachmentReadinessResult.Reject("The upload session is no longer valid.")
            return if (currentUser.id == job.accountId) {
                null
            } else {
                AttachmentReadinessResult.Reject("Upload belongs to a different account.")
            }
        }

        private fun accessResult(): AttachmentReadinessResult =
            when (val access = accessRepository.state.value) {
                is AccessState.Granted -> AttachmentReadinessResult.Ready
                is AccessState.Denied -> AttachmentReadinessResult.Reject(access.reason)
                is AccessState.Unavailable -> AttachmentReadinessResult.Retry(access.reason)
                AccessState.Loading -> AttachmentReadinessResult.Retry("Cloud access validation is still in progress.")
            }

        private suspend fun restoreSessionIfNeeded() {
            when (sessionRepository.state.value) {
                SessionState.Restoring -> sessionRepository.restore()
                is SessionState.Locked -> sessionRepository.refresh()
                else -> Unit
            }
        }
    }

sealed interface AttachmentReadinessResult {
    data object Ready : AttachmentReadinessResult

    data class Retry(
        val message: String,
    ) : AttachmentReadinessResult

    data class Reject(
        val message: String,
    ) : AttachmentReadinessResult
}
