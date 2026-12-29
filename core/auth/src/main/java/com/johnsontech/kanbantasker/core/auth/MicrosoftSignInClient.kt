package com.johnsontech.kanbantasker.core.auth

import android.app.Activity

interface MicrosoftSignInClient {
    suspend fun acquireAccessToken(
        activity: Activity,
        selectAccount: Boolean = false,
    ): String

    suspend fun signOut()
}
