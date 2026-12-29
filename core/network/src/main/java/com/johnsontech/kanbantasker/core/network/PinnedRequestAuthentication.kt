package com.johnsontech.kanbantasker.core.network

internal class PinnedRequestAuthentication(
    val session: AuthenticatedSessionSnapshot?,
    private val authority: AuthenticatedRequestOwner?,
) {
    fun ensureCurrent(coordinator: AuthTokenCoordinator) {
        authority?.ensureCurrent()
        val current = coordinator.sessionSnapshot()
        if (session == null && current == null) return
        if (session?.hasSameOwner(current) != true) throw StaleAuthenticatedRequestException()
    }
}
