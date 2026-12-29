package com.johnsontech.kanbantasker.core.network

import okhttp3.Call
import okhttp3.Request
import java.io.IOException

class AccountPinnedCallFactory(
    private val delegate: Call.Factory,
    private val coordinator: AuthTokenCoordinator,
) : Call.Factory {
    override fun newCall(request: Request): Call {
        if (request.isDeletionReceiptStatus() || request.hasPinnedDeletionAuthorization()) return delegate.newCall(request)
        val authority = AuthenticatedRequestOwnership.capture()
        authority?.ensureCurrent()
        val session = coordinator.sessionSnapshot()
        if (authority != null && (session?.accountId != authority.accountId || session.generation != authority.generation)) {
            throw StaleAuthenticatedRequestException()
        }
        authority?.ensureCurrent()
        val pinned = PinnedRequestAuthentication(session, authority)
        pinned.ensureCurrent(coordinator)
        return delegate.newCall(request.newBuilder().tag(PinnedRequestAuthentication::class.java, pinned).build())
    }
}

internal fun Request.isDeletionReceiptStatus(): Boolean = url.encodedPath == "/api/v1/account/deletion/operations/status"

internal fun Request.hasPinnedDeletionAuthorization(): Boolean =
    (url.encodedPath == "/api/v1/account/deletion" || url.encodedPath.startsWith("/api/v1/account/deletion/")) &&
        header("Authorization") != null

internal class StaleAuthenticatedRequestException : IOException("The initiating session is no longer current.")
