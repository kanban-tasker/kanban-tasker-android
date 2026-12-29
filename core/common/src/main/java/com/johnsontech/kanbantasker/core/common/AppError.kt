package com.johnsontech.kanbantasker.core.common

sealed interface AppError {
    val message: String

    data class Network(
        override val message: String,
        val retryable: Boolean = true,
        val code: String? = null,
    ) : AppError

    data class RateLimited(
        val retryAfterMillis: Long,
        override val message: String = "Too many requests. Please wait a moment, then try again.",
    ) : AppError

    data class Authentication(
        override val message: String,
        val terminal: Boolean = false,
    ) : AppError

    data class Access(
        override val message: String,
        val code: String? = null,
    ) : AppError

    data class NotFound(
        override val message: String = "This item isn't available or you don't have access to it.",
    ) : AppError

    /**
     * An authenticated request that Billing rejected because a feature is not
     * currently available to the account. The feature and billing state remain
     * typed so presentation code can distinguish a plan limit from a temporary
     * entitlement-authority outage.
     */
    data class FeatureDenied(
        override val message: String,
        val feature: String? = null,
        val billingState: String? = null,
        val code: String? = null,
    ) : AppError

    data class Validation(
        override val message: String,
        val fields: Map<String, List<String>> = emptyMap(),
        val code: String? = null,
    ) : AppError

    data class Conflict(
        override val message: String,
        val code: String? = null,
    ) : AppError

    data class Storage(
        override val message: String,
    ) : AppError

    data class Unexpected(
        override val message: String,
    ) : AppError
}

sealed interface Outcome<out T> {
    data class Success<T>(
        val value: T,
    ) : Outcome<T>

    data class Failure(
        val error: AppError,
    ) : Outcome<Nothing>
}

inline fun <T, R> Outcome<T>.map(transform: (T) -> R): Outcome<R> =
    when (this) {
        is Outcome.Success -> Outcome.Success(transform(value))
        is Outcome.Failure -> this
    }
