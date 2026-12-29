package com.johnsontech.kanbantasker.core.auth

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.SessionState

/** A failed clear may leave the original envelope intact. Make that envelope unreadable before allowing another sign-in. */
internal suspend fun EncryptedSessionStore.removeSignedOutSession(diagnostics: AuthDiagnostics): SessionState {
    val storage = AppError.Storage("Could not clear the saved session.")
    val result =
        runCatching { clear() }
            .recoverCatching { failure ->
                diagnostics.sessionFailure("sign_out_clear", failure, storage)
                invalidateSessionKey()
            }
    val failure = result.exceptionOrNull() ?: return SessionState.SignedOut
    diagnostics.sessionFailure("sign_out_invalidate_key", failure, storage)
    return SessionState.Locked(
        user = null,
        reason = "Sign-out is incomplete. Keep this device with you and tap Sign out again before closing the app.",
        signOutPending = true,
    )
}
