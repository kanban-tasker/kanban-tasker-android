package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.domain.AccountDeletionRecoverySignals
import okhttp3.Interceptor
import okhttp3.Response

class DeletionRecoveryInterceptor(
    private val signals: AccountDeletionRecoverySignals,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.code != CONFLICT) return response
        val problem =
            runCatching {
                NetworkJson.decodeFromString<ProblemDetails>(response.peekBody(MAX_PROBLEM_BYTES).string())
            }.getOrNull()
        if (problem?.resolvedCode() == "account_deletion_in_progress") signals.requestCheck()
        return response
    }

    private companion object {
        const val CONFLICT = 409
        const val MAX_PROBLEM_BYTES = 64L * 1024L
    }
}
