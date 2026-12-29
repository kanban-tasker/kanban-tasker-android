package com.johnsontech.kanbantasker.feature.billing

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BillingRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

internal class BillingPortalLauncher(
    private val repository: BillingRepository,
    private val returnUrl: String,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<BillingUiState>,
) {
    fun open() {
        state.value = state.value.copy(managementOpening = true)
        scope.launch {
            try {
                when (val result = repository.managementUrl(returnUrl)) {
                    is Outcome.Success -> {
                        val url = result.value?.takeIf(String::isNotBlank)
                        state.value =
                            state.value.copy(
                                managementUrl = url,
                                managementError = if (url == null) UNAVAILABLE_MESSAGE else null,
                            )
                    }
                    is Outcome.Failure -> state.value = state.value.copy(managementError = result.error.message)
                }
            } finally {
                state.value = state.value.copy(managementOpening = false)
            }
        }
    }

    private companion object {
        const val UNAVAILABLE_MESSAGE = "Billing management is unavailable. Refresh billing and try again."
    }
}
