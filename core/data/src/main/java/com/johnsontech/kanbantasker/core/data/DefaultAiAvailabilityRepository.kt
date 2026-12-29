package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.AiAvailabilityRepository
import com.johnsontech.kanbantasker.core.model.AiAvailability
import com.johnsontech.kanbantasker.core.network.AiAvailabilityApi
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

class DefaultAiAvailabilityRepository
    @Inject
    constructor(
        private val api: AiAvailabilityApi,
    ) : AiAvailabilityRepository {
        override suspend fun check(): AiAvailability =
            try {
                val response = api.check()
                val reasonValid = if (response.available) response.reason == null else !response.reason.isNullOrBlank()
                if (response.policyVersion.isBlank() || !reasonValid) {
                    AiAvailability.Unavailable
                } else {
                    AiAvailability(response.available, response.reason, response.policyVersion)
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                AiAvailability.Unavailable
            }
    }
