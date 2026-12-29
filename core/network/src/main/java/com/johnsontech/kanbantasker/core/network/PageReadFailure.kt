package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.common.AppError
import okhttp3.ResponseBody
import retrofit2.HttpException
import java.io.IOException

/** A missing collection may be a non-disclosing permission denial. */
fun Throwable.endsPageAccess(): Boolean = this is StaleAuthenticatedRequestException || (this is HttpException && code() in 401..404)

/** Compare concurrent failures without consuming the response body needed by NetworkErrorMapper. */
fun Throwable.pageRetryDelayMillis(): Long =
    when {
        this is HttpException && code() == 429 -> RetryAfterPolicy.delayMillis(response()?.headers()?.get("Retry-After"))
        this is SessionRefreshException && error is AppError.RateLimited -> error.retryAfterMillis
        else -> 0L
    }

private const val MAX_PROBLEM_BYTES = 64L * 1024L
private const val VERIFICATION_SETTLE_MILLIS = 3_000L
private const val MAX_INLINE_WAIT_MILLIS = 5_000L

/** Only discard an error body if this agenda summary will actually be retried. */
fun HttpException.agendaSummaryRetryDelayMillis(): Long? {
    if (code() != 503) return null
    val waitMillis = accessReadRetryDelayMillis()
    if (waitMillis > MAX_INLINE_WAIT_MILLIS) return null
    val body = response()?.errorBody()?.takeIf { it.isAccessRefreshRequired() } ?: return null
    body.close()
    // Verification invalidates access at both start and completion. A one-second
    // retry can race the second change. Always respect a longer server delay.
    return waitMillis.coerceAtLeast(VERIFICATION_SETTLE_MILLIS)
}

private fun ResponseBody.isAccessRefreshRequired(): Boolean {
    val problem =
        try {
            source().peek().use { source ->
                if (source.request(MAX_PROBLEM_BYTES + 1)) return false
                NetworkJson.decodeFromString<ProblemDetails>(source.readUtf8())
            }
        } catch (_: IOException) {
            return false
        } catch (_: IllegalArgumentException) {
            return false
        }
    return (problem.status == null || problem.status == 503) && problem.resolvedCode() == "billing_access_refresh_required"
}
