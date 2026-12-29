package com.johnsontech.kanbantasker.core.auth

import android.app.Activity

interface GoogleSignInClient {
    suspend fun acquireIdToken(
        activity: Activity,
        nonce: String,
    ): String

    suspend fun clearCredentialState()
}

class GoogleSignInCanceledException(
    cause: Throwable? = null,
) : RuntimeException("Google sign-in was canceled.", cause)

class GoogleSignInUnavailableException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
