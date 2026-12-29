package com.johnsontech.kanbantasker.core.network

import retrofit2.HttpException

/** Keep the response readable for the normal error mapper if this failure is not retried. */
fun HttpException.workspaceBootstrapRetryDelay(): Long? {
    if (code() != 503) return null
    val response = response()
    val body = response?.errorBody() ?: return null
    val code =
        runCatching {
            body.source().peek().use { NetworkJson.decodeFromString<ProblemDetails>(it.readUtf8()).resolvedCode() }
        }.getOrNull()
    if (code != "billing_cache_authority_unavailable") return null
    body.close()
    return RetryAfterPolicy.delayMillis(response.headers()["Retry-After"] ?: "1")
}
