package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import com.johnsontech.kanbantasker.core.network.accessReadRetryDelayMillis
import com.johnsontech.kanbantasker.core.network.isMissingStartupRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import retrofit2.HttpException
import javax.inject.Inject

/** Fetches fresh authority without publishing it; the repository checks account ownership first. */
class AccessOverviewFetcher
    @Inject
    constructor(
        private val api: KanbanApiService,
        private val errorMapper: NetworkErrorMapper,
        private val cooldown: AccessRefreshCooldown,
    ) {
        suspend fun fetch(
            accountId: Int,
            workspaceOnly: Boolean = false,
            ownsRequest: () -> Boolean,
        ): Outcome<AccessState.Granted> =
            try {
                cooldown.remaining(accountId)?.let { Outcome.Failure(it) }
                    ?: fetchWithNetworkRetry(accountId, workspaceOnly, ownsRequest)
            } catch (error: AccessCooldownStorageException) {
                Outcome.Failure(AppError.Storage(checkNotNull(error.message)))
            }

        private suspend fun fetchWithNetworkRetry(
            accountId: Int,
            workspaceOnly: Boolean,
            ownsRequest: () -> Boolean,
        ): Outcome<AccessState.Granted> {
            var failure: AppError? = null
            repeat(2) { attempt ->
                val response = runCatching { fetchOnce(workspaceOnly, ownsRequest) }
                response.getOrNull()?.let { return it }
                val error = checkNotNull(response.exceptionOrNull())
                if (error is CancellationException) throw error
                val mapped = errorMapper.map(error)
                // Only fresh HTTP responses establish pacing, never replayed remaining time.
                // The captured account keeps this deadline even after reauthentication.
                if (mapped is AppError.RateLimited) cooldown.recordFreshResponse(accountId, mapped)
                failure = mapped
                if (mapped !is AppError.Network || !mapped.retryable || attempt == 1) {
                    return Outcome.Failure(mapped)
                }
                waitForReadRetry(error, mapped, accountId, ownsRequest)?.let { return it }
            }
            return Outcome.Failure(checkNotNull(failure))
        }

        private suspend fun waitForReadRetry(
            error: Throwable,
            mapped: AppError.Network,
            accountId: Int,
            ownsRequest: () -> Boolean,
        ): Outcome.Failure? {
            val waitMillis = (error as? HttpException)?.accessReadRetryDelayMillis() ?: 0L
            if (waitMillis == 0L) return null
            if (waitMillis > MAX_INLINE_RETRY_MILLIS) return Outcome.Failure(mapped)
            delay(waitMillis)
            if (!ownsRequest()) return staleAccountFailure()
            return cooldown.remaining(accountId)?.let { Outcome.Failure(it) }
        }

        private suspend fun fetchOnce(
            workspaceOnly: Boolean,
            ownsRequest: () -> Boolean,
        ): Outcome<AccessState.Granted> {
            if (!ownsRequest()) return staleAccountFailure()
            if (workspaceOnly) {
                startupDecision()?.let { return it }
                if (!ownsRequest()) return staleAccountFailure()
            }
            val overview = api.billingOverview(refresh = true)
            val access = overview.entitlements?.features?.get("workspace_access") as? JsonPrimitive
            return if (overview.consistentBilling && access?.booleanOrNull == true) {
                Outcome.Success(AccessState.Granted(overview))
            } else {
                denied()
            }
        }

        /** A missing route or intentionally disabled Billing uses the previous full entitlement check. */
        private suspend fun startupDecision(): Outcome<AccessState.Granted>? =
            try {
                val access = api.startupAccess(refresh = true)
                when {
                    !access.workspaceAccess -> denied()
                    !access.billingEnabled -> null
                    else -> Outcome.Success(AccessState.Granted(null))
                }
            } catch (error: HttpException) {
                if (!error.isMissingStartupRoute()) throw error
                null
            }

        private fun denied() =
            Outcome.Failure(AppError.Access("Your account does not currently have cloud workspace access.", code = "subscription_required"))
    }

private const val MAX_INLINE_RETRY_MILLIS = 5_000L
