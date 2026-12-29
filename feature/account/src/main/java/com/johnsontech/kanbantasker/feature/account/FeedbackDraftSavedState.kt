package com.johnsontech.kanbantasker.feature.account

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.model.FeedbackCategory

internal class FeedbackDraftSavedState(
    private val savedState: SavedStateHandle,
) {
    fun restore(accountId: Int): FeedbackSavedDraft {
        if (savedState.get<Int>(ACCOUNT_ID_KEY) != accountId) {
            clear(accountId)
            return FeedbackSavedDraft()
        }
        return FeedbackSavedDraft(
            category =
                savedState
                    .get<String>(CATEGORY_KEY)
                    ?.let(::feedbackCategoryFromWireValue)
                    ?: FeedbackCategory.BUG,
            message = savedState[MESSAGE_KEY] ?: "",
            responseReportKey = savedState[REPORT_KEY],
            canContact = savedState[CAN_CONTACT_KEY] ?: true,
            screenshots =
                savedState
                    .get<ArrayList<String>>(SCREENSHOTS_KEY)
                    ?.distinct()
                    ?.take(MAX_SCREENSHOTS)
                    .orEmpty(),
            screenshotUploadConsent = savedState[SCREENSHOT_CONSENT_KEY] ?: false,
            submitted = savedState[SUBMITTED_KEY] ?: false,
            appVersion = savedState[APP_VERSION_KEY] ?: "",
        )
    }

    fun save(state: FeedbackUiState) {
        val accountId = state.accountId ?: return
        savedState[ACCOUNT_ID_KEY] = accountId
        savedState[CATEGORY_KEY] = state.category.wireValue
        savedState[MESSAGE_KEY] = state.message
        savedState[REPORT_KEY] = state.responseReportKey
        savedState[CAN_CONTACT_KEY] = state.canContact
        savedState[SCREENSHOTS_KEY] = ArrayList(state.screenshots)
        savedState[SCREENSHOT_CONSENT_KEY] = state.screenshotUploadConsent
        savedState[SUBMITTED_KEY] = state.submitted
        savedState[APP_VERSION_KEY] = state.appVersion
    }

    fun clear(accountId: Int) {
        savedState[ACCOUNT_ID_KEY] = accountId
        savedState[CATEGORY_KEY] = FeedbackCategory.BUG.wireValue
        savedState[MESSAGE_KEY] = ""
        savedState.remove<String>(REPORT_KEY)
        savedState[CAN_CONTACT_KEY] = true
        savedState[SCREENSHOTS_KEY] = arrayListOf<String>()
        savedState[SCREENSHOT_CONSENT_KEY] = false
        savedState[SUBMITTED_KEY] = false
        savedState[APP_VERSION_KEY] = ""
    }

    fun hasConfirmedSubmission(): Boolean = savedState.get<Boolean>(SUBMITTED_KEY) == true

    private companion object {
        const val ACCOUNT_ID_KEY = "feedback.account_id"
        const val CATEGORY_KEY = "feedback.category"
        const val MESSAGE_KEY = "feedback.message"
        const val REPORT_KEY = "feedback.response_report"
        const val CAN_CONTACT_KEY = "feedback.can_contact"
        const val SCREENSHOTS_KEY = "feedback.screenshots"
        const val SCREENSHOT_CONSENT_KEY = "feedback.screenshot_consent"
        const val SUBMITTED_KEY = "feedback.submitted"
        const val APP_VERSION_KEY = "feedback.app_version"
        const val MAX_SCREENSHOTS = 3
    }
}

internal data class FeedbackSavedDraft(
    val category: FeedbackCategory = FeedbackCategory.BUG,
    val message: String = "",
    val responseReportKey: String? = null,
    val canContact: Boolean = true,
    val screenshots: List<String> = emptyList(),
    val screenshotUploadConsent: Boolean = false,
    val submitted: Boolean = false,
    val appVersion: String = "",
)

private fun feedbackCategoryFromWireValue(value: String): FeedbackCategory? = FeedbackCategory.entries.firstOrNull { it.wireValue == value }
