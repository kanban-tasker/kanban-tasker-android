package com.johnsontech.kanbantasker.core.network

interface AuthTokenCoordinator {
    fun accessToken(): String?

    fun sessionSnapshot(): AuthenticatedSessionSnapshot?

    suspend fun refreshAfterUnauthorized(failedAccessToken: String?): Boolean

    /** Returns false for terminal/stale ownership; throws [SessionRefreshException] for a temporary refresh failure. */
    suspend fun refreshOwnedSession(session: AuthenticatedSessionSnapshot): Boolean

    suspend fun onEnvironmentAccessDenied(session: AuthenticatedSessionSnapshot)
}
