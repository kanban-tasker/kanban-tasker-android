package com.johnsontech.kanbantasker.core.network

class AuthenticatedRequestOwner(
    val accountId: Int,
    val generation: Long,
    private val validate: () -> Unit,
) {
    fun ensureCurrent() {
        runCatching(validate).getOrElse { error ->
            throw StaleAuthenticatedRequestException().apply { initCause(error) }
        }
    }
}
