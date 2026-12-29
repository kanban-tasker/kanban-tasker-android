package com.johnsontech.kanbantasker.core.network

import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext

object AuthenticatedRequestOwnership {
    private val current = ThreadLocal<AuthenticatedRequestOwner?>()

    suspend fun <T> withOwner(
        owner: AuthenticatedRequestOwner,
        block: suspend () -> T,
    ): T = withContext(current.asContextElement(owner)) { block() }

    internal fun capture(): AuthenticatedRequestOwner? = current.get()
}
