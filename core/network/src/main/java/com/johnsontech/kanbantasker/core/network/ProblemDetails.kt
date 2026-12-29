package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.AiAvailability
import kotlinx.serialization.Serializable
import retrofit2.HttpException
import java.io.IOException

@Serializable
data class ProblemDetails(
    val type: String? = null,
    val title: String? = null,
    val status: Int? = null,
    val detail: String? = null,
    val message: String? = null,
    val error: String? = null,
    val instance: String? = null,
    val code: String? = null,
    val feature: String? = null,
    val featureKey: String? = null,
    val billingState: String? = null,
    val traceId: String? = null,
    val errors: Map<String, List<String>> = emptyMap(),
    val extensions: ProblemExtensions? = null,
) {
    fun resolvedMessage(statusCode: Int): String =
        knownProblemMessage(resolvedCode()) ?: sequenceOf(detail, message, error, title, errors.values.flatten().firstOrNull())
            .filterNotNull()
            .map(String::trim)
            .firstOrNull(String::isNotEmpty)
            ?: "Request failed ($statusCode)."

    fun resolvedFeature(): String? = feature ?: featureKey ?: extensions?.feature ?: extensions?.featureKey

    fun resolvedBillingState(): String? = billingState ?: extensions?.billingState

    fun resolvedCode(): String? = code ?: extensions?.code
}

private fun knownProblemMessage(code: String?): String? =
    code
        ?.trim()
        ?.lowercase()
        ?.let(KNOWN_PROBLEM_MESSAGES::get)

private val KNOWN_PROBLEM_MESSAGES =
    mapOf(
        "environment_access_denied" to "This environment is restricted to approved testers.",
        "google_credential_invalid" to
            "Google could not verify this sign-in. Choose the account again and retry.",
        "test_purchase_not_authorized" to
            "This Google Play test purchase is not enabled for the signed-in Kanban review account. " +
            "Use the supplied review account or contact support.",
        "google_play_purchase_quarantined" to
            "This Google Play purchase could not be safely delivered. Contact support before trying it again.",
        "google_play_purchase_voided" to
            "Google Play canceled this purchase. No credits were added.",
        "account_link_required" to
            "An account already uses this email. Sign in with Microsoft or Apple, then link Google in Account settings.",
        "identity_link_conflict" to
            "That sign-in method is already linked to another Kanban account. " +
            "Sign in with that account, or unlink it there before linking it here.",
        "last_identity" to "Link another sign-in method before removing this one.",
        "identity_reauthentication_required" to
            "Verify with another linked sign-in method before removing this one.",
        "identity_reauthentication_expired" to
            "Identity verification expired. Verify again before removing this sign-in method.",
        "identity_reauthentication_wrong_identity" to
            "Use a different linked sign-in method to verify this removal.",
        "identity_reauthentication_invalid" to
            "Identity verification could not be accepted. Refresh the account and try again.",
        "identity_unlink_conflict" to
            "Identity verification could not be accepted. Refresh the account and try again.",
    )

@Serializable
data class ProblemExtensions(
    val code: String? = null,
    val feature: String? = null,
    val featureKey: String? = null,
    val billingState: String? = null,
)

class NetworkErrorMapper {
    fun map(throwable: Throwable): AppError {
        if (throwable !is HttpException) {
            return mapTransportError(throwable)
        }

        // A missing resource is not an outage; its response details must not disclose inaccessible data.
        if (throwable.code() == 404) return AppError.NotFound()
        if (throwable.code() == 429) {
            throwable.response()?.errorBody()?.close()
            return AppError.RateLimited(
                retryAfterMillis = RetryAfterPolicy.delayMillis(throwable.response()?.headers()?.get("Retry-After")),
            )
        }
        val problem =
            throwable.response()?.errorBody()?.string()?.let { body ->
                runCatching { NetworkJson.decodeFromString<ProblemDetails>(body) }.getOrNull()
            }
        return mapHttpError(throwable.code(), problem)
    }

    private fun mapTransportError(error: Throwable): AppError =
        when (error) {
            is SessionRefreshException -> error.error
            is StaleAuthenticatedRequestException ->
                AppError.Authentication("The initiating session changed. Check the current account before trying again.")
            is IOException -> AppError.Network("Kanban Cloud could not be reached. Check your connection and try again.", retryable = true)
            else -> AppError.Unexpected("Something went wrong while contacting Kanban Cloud. Please try again.")
        }

    private fun mapHttpError(
        statusCode: Int,
        problem: ProblemDetails?,
    ): AppError {
        val message = problem?.resolvedMessage(statusCode) ?: "Request failed ($statusCode)."
        val regionalCode = problem?.resolvedCode()
        if (AiAvailability
                .isRegionalCode(regionalCode)
        ) {
            val expectedStatus = if (regionalCode == "ai_region_check_unavailable") 503 else 403
            if (statusCode != expectedStatus) {
                // A mismatched envelope does not prove that new work was rejected.
                return mapStatus(statusCode, null, "Request failed ($statusCode).")
            }
            return AppError.Access(
                AiAvailability(false, regionalCode, "unknown")
                    .message,
                regionalCode,
            )
        }
        return mapStatus(statusCode, problem, message)
    }

    private fun mapStatus(
        statusCode: Int,
        problem: ProblemDetails?,
        message: String,
    ): AppError =
        when (statusCode) {
            400, 422 -> AppError.Validation(message, problem?.errors.orEmpty(), problem?.resolvedCode())
            401 -> AppError.Authentication(message, terminal = true)
            402 ->
                AppError.FeatureDenied(
                    message = message,
                    feature = problem?.resolvedFeature(),
                    billingState = problem?.resolvedBillingState(),
                    code = problem?.resolvedCode(),
                )
            403 -> AppError.Access(message, problem?.resolvedCode())
            409, 428 -> AppError.Conflict(message, problem?.resolvedCode())
            in 500..599 ->
                AppError.Network(
                    message,
                    retryable = true,
                    code = problem?.resolvedCode()?.takeIf { statusCode == 503 && it == "google_play_operation_busy" },
                )
            else -> AppError.Unexpected(message)
        }
}
