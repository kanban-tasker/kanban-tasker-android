package com.johnsontech.kanbantasker.core.network

import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

class BearerTokenInterceptor(
    private val coordinator: AuthTokenCoordinator,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        if (original.isDeletionReceiptStatus()) {
            return chain.proceed(original.newBuilder().removeHeader("Authorization").build())
        }
        if (original.hasPinnedDeletionAuthorization()) {
            return chain.proceed(original)
        }
        val pinned = original.tag(PinnedRequestAuthentication::class.java)
        pinned?.ensureCurrent(coordinator)
        if (pinned == null) throw StaleAuthenticatedRequestException()
        val token = pinned.session?.accessToken ?: return chain.proceed(original.newBuilder().removeHeader("Authorization").build())
        return chain.proceed(original.newBuilder().header("Authorization", "Bearer $token").build())
    }
}

class SessionAuthenticator(
    private val coordinator: AuthTokenCoordinator,
) : Authenticator {
    override fun authenticate(
        route: Route?,
        response: Response,
    ): Request? {
        if (response.request.url.encodedPath
                .startsWith("/api/v1/account/deletion") ||
            response.retryCount() >= 1
        ) {
            return null
        }
        val pinned = response.request.tag(PinnedRequestAuthentication::class.java) ?: return null
        val owner = pinned.session ?: return null
        return refreshedRequest(response.request, pinned, owner)
    }

    private fun refreshedRequest(
        request: Request,
        pinned: PinnedRequestAuthentication,
        owner: AuthenticatedSessionSnapshot,
    ): Request? {
        if (runCatching { pinned.ensureCurrent(coordinator) }.isFailure) return null
        val refreshed = runBlocking { coordinator.refreshOwnedSession(owner) }
        if (runCatching { pinned.ensureCurrent(coordinator) }.isFailure) return null
        val current = coordinator.sessionSnapshot()
        return if (refreshed && owner.hasSameOwner(current)) {
            request
                .newBuilder()
                .header("Authorization", "Bearer ${requireNotNull(current).accessToken}")
                .build()
        } else {
            null
        }
    }
}

private fun Response.retryCount(): Int {
    var count = 0
    var current: Response? = priorResponse
    while (current != null) {
        count += 1
        current = current.priorResponse
    }
    return count
}

class EnvironmentAccessInterceptor(
    private val coordinator: AuthTokenCoordinator,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.code != 403) return response
        val peek = response.peekBody(MAX_PROBLEM_BYTES).string()
        val problem = runCatching { NetworkJson.decodeFromString<ProblemDetails>(peek) }.getOrNull()
        val owner = response.request.tag(PinnedRequestAuthentication::class.java)?.session
        if (problem?.code == "environment_access_denied" && owner != null) {
            runBlocking { coordinator.onEnvironmentAccessDenied(owner) }
        }
        return response
    }

    companion object {
        private const val MAX_PROBLEM_BYTES = 64L * 1024L
    }
}
