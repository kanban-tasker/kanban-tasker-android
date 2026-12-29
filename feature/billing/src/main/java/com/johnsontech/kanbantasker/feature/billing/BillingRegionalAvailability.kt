package com.johnsontech.kanbantasker.feature.billing

import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.domain.AiAvailabilityRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Availability affects new pack offers, never purchase fulfillment or subscription access. */
class BillingRegionalAvailability internal constructor(
    private val repository: AiAvailabilityRepository,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<BillingUiState>,
) {
    private val generation = GenerationGuard()

    fun refresh() {
        val token = generation.advance()
        state.value = state.value.copy(regionalAvailability = null)
        scope.launch {
            val result = repository.check()
            if (generation.owns(token)) {
                state.value = state.value.copy(regionalAvailability = result)
            }
        }
    }
}
