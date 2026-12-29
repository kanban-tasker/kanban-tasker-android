package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import javax.inject.Inject
import javax.inject.Singleton

/** Play purchase context and verification share one API quota. Never cache proof or entitlement results. */
@Singleton
class PlayCheckoutRequests internal constructor(
    private val support: RepositorySupport,
    private val cooldown: AccessRefreshCooldown,
) {
    @Inject
    constructor(support: RepositorySupport, store: PreferencesAccessCooldownStore) :
        this(support, AccessRefreshCooldown(store.forPlayCheckout(), System::currentTimeMillis))

    private val mutex = Mutex()

    internal suspend fun <T> call(request: suspend () -> T): Outcome<T> {
        // Capture the initiating session before queuing a proof behind another request.
        val result =
            support.call { operation ->
                mutex.withLock {
                    operation.ensureCurrent()
                    val limited = cooldown.remaining(operation.accountId)
                    if (limited != null) return@withLock Outcome.Failure(limited)
                    operation.ensureCurrent()
                    execute(operation.accountId, request)
                }
            }
        return when (result) {
            is Outcome.Failure -> result
            is Outcome.Success -> result.value
        }
    }

    private suspend fun <T> execute(
        accountId: Int,
        request: suspend () -> T,
    ): Outcome<T> =
        try {
            Outcome.Success(request())
        } catch (error: HttpException) {
            if (error.code() != 429) throw error
            val failure = support.operationFailure(error)
            val limit = failure.error as? AppError.RateLimited
            if (limit != null) {
                // Finish recording a received Retry-After even if the screen is closed.
                withContext(NonCancellable) { cooldown.recordFreshResponse(accountId, limit) }
            }
            failure
        }
}
