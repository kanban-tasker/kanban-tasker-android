package com.johnsontech.kanbantasker.session

import com.johnsontech.kanbantasker.core.auth.GoogleSignInClient
import com.johnsontech.kanbantasker.core.auth.MicrosoftSignInClient
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.notifications.PushRegistrationCoordinator
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

class SignOutCoordinator
    @Inject
    constructor(
        private val sessions: SessionRepository,
        private val push: PushRegistrationCoordinator,
        private val microsoft: MicrosoftSignInClient,
        private val google: GoogleSignInClient,
    ) {
        suspend fun signOut(expectedGeneration: Long) {
            withContext(NonCancellable) {
                if (!sessions.beginSignOut(expectedGeneration)) return@withContext
                // Unregister needs the outgoing credential. No provider can veto local sign-out.
                coroutineScope {
                    launch { bestEffort { push.unregisterBeforeLogout(expectedGeneration) } }
                    launch { bestEffort { microsoft.signOut() } }
                    launch { bestEffort { google.clearCredentialState() } }
                }
                if (sessions.generation == expectedGeneration) sessions.logout(expectedGeneration)
            }
        }

        private suspend fun bestEffort(cleanup: suspend () -> Unit) {
            runCatching { withTimeoutOrNull(PROVIDER_CLEANUP_TIMEOUT_MILLIS) { cleanup() } }
        }
    }

private const val PROVIDER_CLEANUP_TIMEOUT_MILLIS = 3_000L
