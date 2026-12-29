package com.johnsontech.kanbantasker.feature.billing

import com.johnsontech.kanbantasker.core.billing.PlayPurchaseRecoveryResult
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BillingRepository
import com.johnsontech.kanbantasker.core.model.BillingOverview

internal fun BillingUiState.canDeferOverview(
    startup: Boolean,
    waitingForFirstVisit: Boolean,
    recovery: PlayPurchaseRecoveryResult,
    purchaseConfirmationPending: Boolean,
): Boolean {
    val idle = purchaseProgress == null && !purchaseConfirmationPending && recovery == PlayPurchaseRecoveryResult()
    return startup && waitingForFirstVisit && overview == null && idle
}

internal suspend fun BillingRepository.refreshWithoutPlay(
    retainedOverview: BillingOverview?,
    onOverview: (BillingOverview) -> Unit,
) {
    if (retainedOverview != null) return
    val result = refresh()
    // A repeated snapshot may not emit through StateFlow. Never restore one already replaced or revoked.
    if (result is Outcome.Success && overview.value == result.value) onOverview(result.value)
}
