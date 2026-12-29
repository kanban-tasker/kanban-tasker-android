package com.johnsontech.kanbantasker.feature.account

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccountRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.FeedbackCategory
import com.johnsontech.kanbantasker.core.model.FeedbackDraft
import com.johnsontech.kanbantasker.core.model.FeedbackScreenshotConfig
import com.johnsontech.kanbantasker.core.model.FeedbackScreenshotSelection
import com.johnsontech.kanbantasker.core.model.FeedbackUploadProgress
import com.johnsontech.kanbantasker.core.model.KoraResponseReport
import com.johnsontech.kanbantasker.core.model.SessionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

data class FeedbackUiState(
    val accountId: Int? = null,
    val category: FeedbackCategory = FeedbackCategory.BUG,
    val message: String = "",
    val responseReportKey: String? = null,
    val canContact: Boolean = true,
    val screenshots: List<String> = emptyList(),
    val screenshotUploadConsent: Boolean = false,
    val config: FeedbackScreenshotConfig? = null,
    val loadingConfig: Boolean = false,
    val submitting: Boolean = false,
    val submitted: Boolean = false,
    val uploadProgress: FeedbackUploadProgress? = null,
    val error: AppError? = null,
    val failureStage: FeedbackFailureStage? = null,
    val operationMessage: String? = null,
    val appVersion: String = "",
) {
    val maxScreenshots: Int get() = minOf(config?.maxImages ?: MAX_SCREENSHOTS, MAX_SCREENSHOTS)
    val canChooseScreenshots: Boolean get() =
        accountId != null && config?.available == true && screenshots.size < maxScreenshots && !submitting
    val requiresScreenshotConsent: Boolean get() = screenshots.isNotEmpty()
    val hasScreenshotConsent: Boolean get() = !requiresScreenshotConsent || screenshotUploadConsent
    val canSubmit: Boolean get() =
        accountId != null &&
            message.isNotBlank() &&
            hasScreenshotConsent &&
            (!requiresScreenshotConsent || config?.available == true) &&
            !submitting

    companion object {
        private const val MAX_SCREENSHOTS = 3
    }
}

enum class FeedbackFailureStage {
    CONFIG,
    SUBMISSION,
}

sealed interface FeedbackAction {
    data class Open(
        val appVersion: String,
        val report: KoraResponseReport? = null,
    ) : FeedbackAction

    data class ChangeCategory(
        val value: FeedbackCategory,
    ) : FeedbackAction

    data class ChangeMessage(
        val value: String,
    ) : FeedbackAction

    data class ChangeCanContact(
        val value: Boolean,
    ) : FeedbackAction

    data class ChangeScreenshotUploadConsent(
        val value: Boolean,
    ) : FeedbackAction

    data class AddScreenshots(
        val contentUris: List<String>,
    ) : FeedbackAction

    data class RemoveScreenshot(
        val contentUri: String,
    ) : FeedbackAction

    data object Retry : FeedbackAction

    data object Submit : FeedbackAction

    data object CancelSubmission : FeedbackAction

    data object DismissError : FeedbackAction

    data object SubmittedHandled : FeedbackAction
}

@HiltViewModel
@Suppress("TooManyFunctions")
class FeedbackViewModel
    @Inject
    constructor(
        private val sessionRepository: SessionRepository,
        private val accountRepository: AccountRepository,
        savedStateHandle: SavedStateHandle,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(FeedbackUiState())
        val state: StateFlow<FeedbackUiState> = mutableState.asStateFlow()
        private val operationSequence = AtomicLong()
        private var configJob: Job? = null
        private var submissionJob: Job? = null
        private var activeSubmission: FeedbackOperationOwner? = null
        private val draftState = FeedbackDraftSavedState(savedStateHandle)

        init {
            observeSession()
        }

        fun onAction(action: FeedbackAction) {
            if (handleTextAction(action)) return
            if (handleScreenshotAction(action)) return
            handleOperationAction(action)
        }

        private fun handleTextAction(action: FeedbackAction): Boolean =
            when (action) {
                is FeedbackAction.ChangeCategory -> true.also { changeDraft { copy(category = action.value) } }
                is FeedbackAction.ChangeMessage -> true.also { changeDraft { copy(message = action.value) } }
                is FeedbackAction.ChangeCanContact -> true.also { changeDraft { copy(canContact = action.value) } }
                else -> false
            }

        private fun handleScreenshotAction(action: FeedbackAction): Boolean =
            when (action) {
                is FeedbackAction.ChangeScreenshotUploadConsent ->
                    true.also {
                        changeDraft { copy(screenshotUploadConsent = action.value) }
                    }
                is FeedbackAction.AddScreenshots -> true.also { addScreenshots(action.contentUris) }
                is FeedbackAction.RemoveScreenshot -> true.also { removeScreenshot(action.contentUri) }
                else -> false
            }

        private fun handleOperationAction(action: FeedbackAction) {
            when (action) {
                is FeedbackAction.Open -> open(action.appVersion, action.report)
                FeedbackAction.Retry -> retry()
                FeedbackAction.Submit -> submit()
                FeedbackAction.CancelSubmission -> cancelSubmission()
                FeedbackAction.DismissError -> clearFailure()
                FeedbackAction.SubmittedHandled -> resetAfterSubmission()
                else -> Unit
            }
        }

        private fun open(
            appVersion: String,
            report: KoraResponseReport?,
        ) {
            val context = authenticatedContext() ?: return
            activateAccount(context.accountId)
            val freshDraft = mutableState.value.responseReportKey == null && mutableState.value.message.isEmpty()
            if (report != null && report.accountId == context.accountId && freshDraft) {
                mutableState.update {
                    it.copy(category = FeedbackCategory.OTHER, message = report.feedbackMessage(), responseReportKey = report.key)
                }
            }
            val current = mutableState.value
            mutableState.update { it.copy(appVersion = appVersion) }
            draftState.save(mutableState.value)
            if (current.appVersion == appVersion && current.config != null) return
            loadConfig(context)
        }

        private fun loadConfig() {
            authenticatedContext()?.let(::loadConfig)
        }

        private fun loadConfig(context: FeedbackAccountContext) {
            configJob?.cancel()
            mutableState.update {
                it.copy(
                    loadingConfig = true,
                    error = null,
                    failureStage = null,
                    operationMessage = null,
                )
            }
            configJob =
                viewModelScope.launch {
                    when (val result = accountRepository.feedbackConfig()) {
                        is Outcome.Success ->
                            if (context.isCurrent()) {
                                mutableState.update {
                                    it.copy(config = result.value, loadingConfig = false)
                                }
                            }
                        is Outcome.Failure ->
                            if (context.isCurrent()) {
                                mutableState.update {
                                    it.copy(
                                        loadingConfig = false,
                                        error = result.error,
                                        failureStage = FeedbackFailureStage.CONFIG,
                                    )
                                }
                            }
                    }
                }
        }

        private fun addScreenshots(contentUris: List<String>) {
            changeDraft {
                copy(
                    screenshots = (screenshots + contentUris).distinct().take(maxScreenshots),
                    screenshotUploadConsent = if (screenshots.isEmpty()) false else screenshotUploadConsent,
                )
            }
        }

        private fun removeScreenshot(contentUri: String) {
            changeDraft {
                val remaining = screenshots - contentUri
                copy(
                    screenshots = remaining,
                    screenshotUploadConsent = remaining.isNotEmpty() && screenshotUploadConsent,
                )
            }
        }

        private fun retry() {
            when (mutableState.value.failureStage) {
                FeedbackFailureStage.CONFIG -> loadConfig()
                FeedbackFailureStage.SUBMISSION -> submit()
                null -> Unit
            }
        }

        private fun submit() {
            val context = authenticatedContext() ?: return
            val current = mutableState.value
            if (!current.canSubmit || submissionJob?.isActive == true) return
            val owner = FeedbackOperationOwner(context, operationSequence.incrementAndGet())
            activeSubmission = owner
            mutableState.update {
                it.copy(
                    submitting = true,
                    uploadProgress = null,
                    error = null,
                    failureStage = null,
                    operationMessage = null,
                )
            }
            submissionJob =
                viewModelScope.launch {
                    val result =
                        accountRepository.submitFeedback(
                            draft = current.toDraft(),
                            screenshots = current.screenshots.map(::FeedbackScreenshotSelection),
                            onUploadProgress = { progress -> applyProgress(owner, progress) },
                        )
                    applySubmissionResult(owner, result)
                }
        }

        private fun applyProgress(
            owner: FeedbackOperationOwner,
            progress: FeedbackUploadProgress,
        ) {
            if (!owner.isCurrentOperation()) return
            mutableState.update { current ->
                if (current.submitting) current.copy(uploadProgress = progress) else current
            }
        }

        private fun applySubmissionResult(
            owner: FeedbackOperationOwner,
            result: Outcome<*>,
        ) {
            if (!owner.isCurrentOperation()) return
            activeSubmission = null
            when (result) {
                is Outcome.Success -> {
                    mutableState.update {
                        it.copy(
                            submitting = false,
                            submitted = true,
                            uploadProgress = null,
                        )
                    }
                    draftState.save(mutableState.value)
                }
                is Outcome.Failure ->
                    mutableState.update {
                        it.copy(
                            submitting = false,
                            uploadProgress = null,
                            error = result.error,
                            failureStage = FeedbackFailureStage.SUBMISSION,
                        )
                    }
            }
        }

        private fun cancelSubmission() {
            if (submissionJob?.isActive != true) return
            activeSubmission = null
            submissionJob?.cancel()
            submissionJob = null
            mutableState.update {
                it.copy(
                    submitting = false,
                    uploadProgress = null,
                    operationMessage = "Sending canceled. Your feedback draft was kept.",
                )
            }
        }

        private fun resetAfterSubmission() {
            if (!mutableState.value.submitted && !draftState.hasConfirmedSubmission()) return
            val accountId = mutableState.value.accountId ?: return
            draftState.clear(accountId)
            mutableState.value =
                FeedbackUiState(
                    accountId = accountId,
                    config = mutableState.value.config,
                    appVersion = mutableState.value.appVersion,
                )
        }

        private fun clearFailure() {
            mutableState.update { it.copy(error = null, failureStage = null) }
        }

        private fun changeDraft(transform: FeedbackUiState.() -> FeedbackUiState) {
            if (mutableState.value.submitting || mutableState.value.accountId == null) return
            mutableState.update {
                it.transform().copy(error = null, failureStage = null, operationMessage = null)
            }
            draftState.save(mutableState.value)
        }

        private fun observeSession() {
            viewModelScope.launch {
                sessionRepository.state.collect { session ->
                    when (session) {
                        is SessionState.Authenticated -> activateAccount(session.user.id)
                        SessionState.Restoring -> Unit
                        is SessionState.Locked -> cancelOwnedOperations()
                        SessionState.SignedOut -> onSignedOut()
                    }
                }
            }
        }

        private fun activateAccount(accountId: Int) {
            if (mutableState.value.accountId == accountId) return
            cancelOwnedOperations()
            val restored = draftState.restore(accountId)
            mutableState.value =
                FeedbackUiState(
                    accountId = accountId,
                    category = restored.category,
                    message = restored.message,
                    responseReportKey = restored.responseReportKey,
                    canContact = restored.canContact,
                    screenshots = restored.screenshots,
                    screenshotUploadConsent = restored.screenshotUploadConsent,
                    submitted = restored.submitted,
                    appVersion = restored.appVersion,
                )
        }

        private fun onSignedOut() {
            cancelOwnedOperations()
            mutableState.value = FeedbackUiState()
        }

        private fun cancelOwnedOperations() {
            configJob?.cancel()
            submissionJob?.cancel()
            configJob = null
            submissionJob = null
            activeSubmission = null
            mutableState.update {
                it.copy(
                    loadingConfig = false,
                    submitting = false,
                    uploadProgress = null,
                )
            }
        }

        private fun authenticatedContext(): FeedbackAccountContext? {
            val session = sessionRepository.state.value as? SessionState.Authenticated ?: return null
            return FeedbackAccountContext(session.user.id, sessionRepository.generation)
        }

        private fun FeedbackAccountContext.isCurrent(): Boolean {
            val session = sessionRepository.state.value as? SessionState.Authenticated ?: return false
            return session.user.id == accountId && sessionRepository.generation == generation
        }

        private fun FeedbackOperationOwner.isCurrentOperation(): Boolean = activeSubmission == this && accountContext.isCurrent()

        private fun FeedbackUiState.toDraft() =
            FeedbackDraft(
                category = category.wireValue,
                message = message.trim(),
                canContact = canContact,
                clientKind = "android",
                appVersion = appVersion,
                pageOrView = if (responseReportKey == null) "android-feedback" else "android-kora-response-report",
            )

        private data class FeedbackAccountContext(
            val accountId: Int,
            val generation: Long,
        )

        private data class FeedbackOperationOwner(
            val accountContext: FeedbackAccountContext,
            val operationId: Long,
        )
    }
