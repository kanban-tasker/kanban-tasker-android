package com.johnsontech.kanbantasker.core.auth

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.DeletedAccountSessionCleaner
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.SessionSelectionReset
import com.johnsontech.kanbantasker.core.model.AuthSession
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.AuthLogoutRequest
import com.johnsontech.kanbantasker.core.network.AuthRefreshRequest
import com.johnsontech.kanbantasker.core.network.AuthSessionRequest
import com.johnsontech.kanbantasker.core.network.AuthTokenCoordinator
import com.johnsontech.kanbantasker.core.network.AuthenticatedSessionSnapshot
import com.johnsontech.kanbantasker.core.network.GoogleChallengeRequest
import com.johnsontech.kanbantasker.core.network.GoogleCredentialRequest
import com.johnsontech.kanbantasker.core.network.KanbanSessionApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import com.johnsontech.kanbantasker.core.network.SessionCodeExchangeRequest
import com.johnsontech.kanbantasker.core.network.SessionRefreshException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
@Suppress("TooManyFunctions") // This adapter intentionally implements both session and token-coordinator ports.
class DefaultSessionRepository
    @Inject
    constructor(
        private val api: KanbanSessionApiService,
        persistence: SessionPersistence,
        private val errorMapper: NetworkErrorMapper,
        private val deviceNameProvider: DeviceNameProvider,
        private val diagnostics: AuthDiagnostics,
        selectionReset: SessionSelectionReset,
    ) : SessionRepository,
        DeletedAccountSessionCleaner,
        AuthTokenCoordinator {
        private val refreshMutex = Mutex()
        private val restoreMutex = Mutex()
        private val browserLoginMutex = Mutex()
        private val store = persistence.store
        private val runtime = SessionRuntimeState(store, diagnostics, selectionReset)
        private val unauthorizedRefreshes = UnauthorizedRefreshTracker()
        private val refreshCooldown = persistence.cooldown

        override val state: StateFlow<SessionState> = runtime.state
        override val generation: Long get() = runtime.generation
        override val retiringGeneration: Long? get() = runtime.sessionGeneration.retiring

        override fun beginSignOut(expectedGeneration: Long) = runtime.sessionGeneration.beginSignOut(expectedGeneration)

        override suspend fun restore(expectedGeneration: Long) =
            restoreMutex.withLock {
                if (runtime.generation != expectedGeneration || runtime.state.value !is SessionState.Restoring) return@withLock
                val read = runCatching { store.read() }.onFailure { if (it is CancellationException) throw it }
                val stored = read.getOrNull()
                if (stored == null) {
                    runtime.finishEmptyRestore(expectedGeneration, confirmedEmpty = read.isSuccess)
                    return@withLock
                }
                if (!runtime.adoptRefreshToken(stored.refreshToken, expectedGeneration)) return@withLock
                val refreshed = refreshSession(force = true, expectedGeneration = expectedGeneration)
                if (runtime.generation != expectedGeneration) return@withLock
                applyRestorationResult(refreshed, expectedGeneration)
            }

        private suspend fun applyRestorationResult(
            refreshed: Outcome<AuthUser>,
            expectedGeneration: Long,
        ) {
            if (refreshed !is Outcome.Failure) return
            when (refreshed.error) {
                is AppError.Authentication, is AppError.Access -> runtime.clearIfCurrent(expectedGeneration)
                else -> runtime.lockIfCurrent(refreshed.error.message, expectedGeneration)
            }
        }

        override suspend fun exchangeMicrosoftToken(
            providerAccessToken: String,
            deviceName: String,
        ): Outcome<AuthUser> =
            executeSessionExchange("microsoft_exchange") {
                api.exchangeMicrosoft(
                    providerBearer = "Bearer $providerAccessToken",
                    request = AuthSessionRequest(clientKind = "android", deviceName = deviceName),
                )
            }

        override suspend fun googleLoginChallenge() =
            runCatching {
                api.googleLoginChallenge(
                    GoogleChallengeRequest(purpose = "login", clientKind = "android"),
                )
            }.fold(
                onSuccess = { Outcome.Success(it) },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    Outcome.Failure(errorMapper.map(error))
                },
            )

        override suspend fun exchangeGoogleCredential(
            challengeHandle: String,
            idToken: String,
            deviceName: String,
        ): Outcome<AuthUser> =
            executeSessionExchange("google_exchange") {
                api.exchangeGoogle(
                    GoogleCredentialRequest(
                        challengeHandle = challengeHandle,
                        idToken = idToken,
                        clientKind = "android",
                        deviceName = deviceName,
                    ),
                )
            }

        override suspend fun exchangeBrowserCode(
            code: String,
            deviceName: String,
        ): Outcome<AuthUser> {
            val receivedAt = runtime.loginGeneration ?: return staleSessionResult()
            return browserLoginMutex.withLock {
                // A browser redirect can recreate the process before the saved session has been read.
                restore(receivedAt)
                val expected = runtime.browserLoginGeneration(receivedAt) ?: return@withLock staleSessionResult()
                currentCoroutineContext().ensureActive()
                executeSessionExchange("browser_code_exchange", expected) {
                    api.exchangeSessionCode(SessionCodeExchangeRequest(code = code, clientKind = "android", deviceName = deviceName))
                }
            }
        }

        override suspend fun refresh(expectedGeneration: Long): Outcome<AuthUser> =
            refreshSession(force = false, expectedGeneration = expectedGeneration)

        override suspend fun replaceSession(session: AuthSession): Outcome<AuthUser> =
            runCatching { runtime.replace(session) }.fold(
                onSuccess = { if (it) Outcome.Success(session.user) else staleSessionResult() },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    Outcome.Failure(errorMapper.map(error))
                },
            )

        override suspend fun logout(expectedGeneration: Long) {
            // Once requested, local cleanup survives a destroyed Activity. Revocation is best effort,
            // uses only the retiring session and runs outside the state lock, even on storage failure.
            withContext(NonCancellable) {
                val token = runtime.logout(expectedGeneration) ?: return@withContext
                withTimeoutOrNull(LOGOUT_TIMEOUT_MILLIS) {
                    runCatching { api.logout(AuthLogoutRequest(token)) }
                }
            }
        }

        override suspend fun clearIfOwned(accountId: Int): Boolean = runtime.clearIfOwned(accountId)

        override fun currentAccessToken(): String? = runtime.accessToken

        override fun accessToken(): String? = runtime.accessToken

        override fun sessionSnapshot(): AuthenticatedSessionSnapshot? = runtime.snapshot

        override suspend fun refreshOwnedSession(session: AuthenticatedSessionSnapshot): Boolean {
            val observedAttemptVersion = unauthorizedRefreshes.observeVersion()
            val result =
                refreshSession(
                    force = true,
                    failedAccessToken = session.accessToken,
                    observedAttemptVersion = observedAttemptVersion,
                    expectedOwner = session,
                )
            if (!session.hasSameOwner(runtime.snapshot)) return false
            if (result is Outcome.Failure) {
                SessionRefreshException.throwIfTransient(result.error)
            }
            return result is Outcome.Success
        }

        override suspend fun refreshAfterUnauthorized(failedAccessToken: String?): Boolean {
            val observedAttemptVersion = unauthorizedRefreshes.observeVersion()
            return refreshSession(
                force = true,
                failedAccessToken = failedAccessToken,
                observedAttemptVersion = observedAttemptVersion,
            ) is Outcome.Success
        }

        override suspend fun onEnvironmentAccessDenied(session: AuthenticatedSessionSnapshot) {
            runtime.clearIfCurrent(session.generation)
        }

        private suspend fun refreshSession(
            force: Boolean,
            failedAccessToken: String? = null,
            observedAttemptVersion: Long? = null,
            expectedOwner: AuthenticatedSessionSnapshot? = null,
            expectedGeneration: Long = runtime.generation,
        ): Outcome<AuthUser> =
            refreshMutex.withLock {
                if (runtime.generation != expectedGeneration) return@withLock staleSessionResult()
                if (expectedOwner != null && !expectedOwner.hasSameOwner(runtime.snapshot)) return@withLock staleSessionResult()
                unauthorizedRefreshes.completed(failedAccessToken, observedAttemptVersion)?.let { return@withLock it }
                runtime.reusableSession(force, failedAccessToken)?.let { return@withLock it }
                val lease =
                    runtime.refreshLease(expectedOwner, expectedGeneration) ?: return@withLock Outcome.Failure(
                        AppError.Authentication("Your session has expired.", terminal = true),
                    )
                if (!lease.valid) {
                    runtime.clearIfCurrent(lease.generation)
                    return@withLock Outcome.Failure(AppError.Authentication("Your session has expired.", terminal = true))
                }
                val outcome = performRefreshWithCooldown(lease)
                unauthorizedRefreshes.record(failedAccessToken, observedAttemptVersion, outcome)
                outcome
            }

        private suspend fun performRefreshWithCooldown(lease: SessionRefreshLease): Outcome<AuthUser> =
            runCatching {
                performRefresh(lease)
            }.getOrElse { error ->
                if (error is CancellationException) throw error
                Outcome.Failure(AppError.Storage("Your session could not be read safely. Please try again."))
            }

        private suspend fun performRefresh(lease: SessionRefreshLease): Outcome<AuthUser> {
            val startingGeneration = lease.generation
            var refreshToken = lease.refreshToken
            var recoveredSupersededToken = false
            while (true) {
                val result =
                    runCatching {
                        requestRefresh(refreshToken, startingGeneration)
                    }
                val error = result.exceptionOrNull()
                if (error == null) {
                    val session = requireNotNull(result.getOrNull())
                    if (!runtime.persistIfCurrent(session, startingGeneration)) return staleSessionResult()
                    return Outcome.Success(session.user)
                }
                if (!refreshStillCurrent(error, startingGeneration)) return staleSessionResult()
                val failure = Outcome.Failure(errorMapper.map(error))
                val canRecover =
                    !recoveredSupersededToken &&
                        SessionFailurePolicy.shouldClear(failure.error) &&
                        recoverSupersededRefreshToken(refreshToken, startingGeneration)
                if (canRecover) {
                    recoveredSupersededToken = true
                    refreshToken = checkNotNull(runtime.refreshToken)
                    continue
                }
                return finishRefreshFailure(error, failure, startingGeneration, refreshToken)
            }
        }

        private suspend fun requestRefresh(
            refreshToken: String,
            expectedGeneration: Long,
        ): AuthSession {
            check(runtime.generation == expectedGeneration) { "The session changed before token refresh." }
            refreshCooldown.remaining(refreshToken)?.let { SessionRefreshException.throwIfTransient(it) }
            check(runtime.generation == expectedGeneration) { "The session changed before token refresh." }
            return api.refreshSession(AuthRefreshRequest(refreshToken, clientKind = "android", deviceName = deviceNameProvider.name))
        }

        private suspend fun finishRefreshFailure(
            error: Throwable,
            failure: Outcome.Failure,
            expectedGeneration: Long,
            refreshToken: String,
        ): Outcome.Failure {
            diagnostics.sessionFailure("refresh", error, failure.error)
            if (runtime.generation == expectedGeneration && error !is SessionRefreshException) {
                refreshCooldown.record(refreshToken, failure.error)
            }
            if (SessionFailurePolicy.shouldClear(failure.error)) runtime.clearIfCurrent(expectedGeneration)
            return failure
        }

        private fun refreshStillCurrent(
            error: Throwable,
            expectedGeneration: Long,
        ): Boolean {
            if (error is CancellationException) throw error
            return runtime.generation == expectedGeneration
        }

        private suspend fun recoverSupersededRefreshToken(
            failedRefreshToken: String,
            expectedGeneration: Long,
        ): Boolean {
            val stored =
                runCatching { store.read() }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
                    ?.refreshToken
            if (stored.isNullOrBlank() || stored == failedRefreshToken) return false
            return runtime.adoptRefreshToken(stored, expectedGeneration)
        }

        private suspend fun refreshFailure(
            error: Throwable,
            expectedGeneration: Long,
        ): Outcome.Failure {
            if (error is CancellationException) throw error
            val mapped = errorMapper.map(error)
            if (SessionFailurePolicy.shouldClear(mapped)) runtime.clearIfCurrent(expectedGeneration)
            return Outcome.Failure(mapped)
        }

        private suspend fun executeSessionExchange(
            stage: String,
            expectedGeneration: Long? = runtime.loginGeneration,
            block: suspend () -> AuthSession,
        ): Outcome<AuthUser> {
            if (expectedGeneration == null) return staleSessionResult()
            val session =
                runCatching { block() }.getOrElse { error ->
                    val failure = refreshFailure(error, expectedGeneration)
                    diagnostics.sessionFailure(stage, error, failure.error)
                    return failure
                }
            currentCoroutineContext().ensureActive()
            return try {
                if (runtime.persistIfCurrent(session, expectedGeneration, replacesSession = true)) {
                    Outcome.Success(session.user)
                } else {
                    staleSessionResult()
                }
            } catch (error: IOException) {
                sessionSaveFailure(stage, error)
            } catch (error: GeneralSecurityException) {
                sessionSaveFailure(stage, error)
            } catch (error: ProviderException) {
                sessionSaveFailure(stage, error)
            }
        }

        private fun sessionSaveFailure(
            stage: String,
            error: Exception,
        ): Outcome.Failure {
            val failure = AppError.Storage("Your session could not be saved securely. Please sign in again.")
            diagnostics.sessionFailure(stage, error, failure)
            return Outcome.Failure(failure)
        }

        private fun staleSessionResult() =
            Outcome.Failure(AppError.Authentication("The signed-in account changed while the request was running."))
    }

/** Invalidate old operations before clearing their selection and publishing the next session. */
private class SessionGeneration(
    private val selectionReset: SessionSelectionReset,
) {
    private val guard = GenerationGuard()
    val current: Long get() = guard.current()

    @Volatile
    var retiring: Long? = null
        private set

    @Synchronized
    fun beginSignOut(expectedGeneration: Long): Boolean {
        if (current != expectedGeneration || retiring != null) return false
        retiring = expectedGeneration
        return true
    }

    @Synchronized
    fun advanceIfReplacing(
        replacing: Boolean,
        resetSelection: Boolean,
    ): Boolean {
        if (!replacing) return true
        if (retiring == current) return false
        advance(resetSelection)
        return true
    }

    @Synchronized
    fun advance(resetSelection: Boolean = true): Long {
        val nextGeneration = guard.advance()
        retiring = null
        if (resetSelection) selectionReset.reset()
        return nextGeneration
    }
}

private class SessionRuntimeState(
    private val store: EncryptedSessionStore,
    private val diagnostics: AuthDiagnostics,
    selectionReset: SessionSelectionReset,
) {
    private val stateMutex = Mutex()
    private val mutableState = MutableStateFlow<SessionState>(SessionState.Restoring)
    val sessionGeneration = SessionGeneration(selectionReset)
    private var emptyRestoreTransition: Pair<Long, Long>? = null

    @Volatile private var clearingCredentials = false
    val state: StateFlow<SessionState> = mutableState.asStateFlow()
    val generation: Long get() = sessionGeneration.current
    val loginGeneration: Long?
        get() =
            generation.takeUnless {
                clearingCredentials ||
                    it == sessionGeneration.retiring ||
                    (mutableState.value as? SessionState.Locked)?.signOutPending == true
            }
    var accessToken: String? = null
        private set
    private var accessTokenExpiresAt: InstantValue? = null
    var refreshToken: String? = null
        private set
    private var refreshTokenExpiresAt: InstantValue? = null
    private var user: AuthUser? = null

    @Volatile private var publishedSession: AuthenticatedSessionSnapshot? = null

    val snapshot: AuthenticatedSessionSnapshot?
        get() {
            val session = publishedSession ?: return null
            val state = mutableState.value as? SessionState.Authenticated ?: return null
            return session.takeIf { it.generation == generation && it.generation == state.generation && it.accountId == state.user.id }
        }

    suspend fun finishEmptyRestore(
        expectedGeneration: Long,
        confirmedEmpty: Boolean,
    ) = stateMutex.withLock {
        if (generation == expectedGeneration && mutableState.value is SessionState.Restoring) {
            val signedOutGeneration = sessionGeneration.advance()
            if (confirmedEmpty) emptyRestoreTransition = expectedGeneration to signedOutGeneration
            mutableState.value = SessionState.SignedOut
        }
    }

    suspend fun browserLoginGeneration(receivedAt: Long): Long? =
        stateMutex.withLock {
            if (mutableState.value !is SessionState.SignedOut) return@withLock null
            // Only a confirmed empty read can bridge generations. Logout and rejected credentials also publish SignedOut.
            generation.takeIf { it == receivedAt || emptyRestoreTransition == (receivedAt to it) }
        }

    suspend fun adoptRefreshToken(
        token: String,
        expectedGeneration: Long,
    ): Boolean =
        stateMutex.withLock {
            if (generation != expectedGeneration) return@withLock false
            refreshToken = token
            refreshTokenExpiresAt = InstantValue(Instant.MAX)
            true
        }

    fun reusableSession(
        force: Boolean,
        failedAccessToken: String?,
    ): Outcome<AuthUser>? {
        val currentUser = user ?: return null
        val requestUsedOldToken =
            failedAccessToken != null && accessToken != null && accessToken != failedAccessToken
        if (force && requestUsedOldToken) return Outcome.Success(currentUser)
        val tokenFresh = accessTokenExpiresAt?.value?.isAfter(Instant.now().plusSeconds(60)) == true
        return if (!force && tokenFresh) Outcome.Success(currentUser) else null
    }

    suspend fun refreshLease(
        expectedOwner: AuthenticatedSessionSnapshot?,
        expectedGeneration: Long,
    ): SessionRefreshLease? =
        stateMutex.withLock {
            if (generation != expectedGeneration) return@withLock null
            if (expectedOwner != null && !expectedOwner.hasSameOwner(snapshot)) return@withLock null
            val token = refreshToken ?: return@withLock null
            SessionRefreshLease(token, generation, refreshTokenExpiresAt?.value?.isAfter(Instant.now().plusSeconds(60)) == true)
        }

    suspend fun persistIfCurrent(
        session: AuthSession,
        expectedGeneration: Long,
        replacesSession: Boolean = false,
    ): Boolean =
        stateMutex.withLock {
            if (generation != expectedGeneration) return@withLock false
            persistUnderLock(session, replacesSession)
        }

    suspend fun clearIfCurrent(expectedGeneration: Long) =
        stateMutex.withLock {
            if (generation != expectedGeneration) return@withLock
            sessionGeneration.advance()
            forgetCredentials()
            mutableState.value = SessionState.SignedOut
            // A rejected credential is unusable even if its on-disk envelope cannot be cleared.
            try {
                store.clear()
            } catch (error: IOException) {
                diagnostics.sessionFailure("rejected_session_cleanup", error, AppError.Storage("Could not clear the saved session."))
            }
        }

    private suspend fun persistUnderLock(
        session: AuthSession,
        replacesSession: Boolean = false,
        retainSameAccountSelection: Boolean = false,
    ): Boolean {
        // Restoration keeps the persisted session's fence; explicit sign-in/replacement advances it.
        val sameAccount = user?.id == session.user.id
        val replacing = replacesSession || (user != null && !sameAccount)
        if (replacing && sessionGeneration.retiring == generation) return false
        store.write(session.refreshToken)
        if (!sessionGeneration.advanceIfReplacing(replacing, resetSelection = !retainSameAccountSelection || !sameAccount)) {
            // Sign-out started during the write. Revoke a rotated credential without publishing a replacement.
            if (sameAccount) refreshToken = session.refreshToken
            return false
        }
        accessToken = session.accessToken
        accessTokenExpiresAt = session.accessTokenExpiresAt
        refreshToken = session.refreshToken
        refreshTokenExpiresAt = session.refreshTokenExpiresAt
        user = session.user
        publishedSession = AuthenticatedSessionSnapshot(session.user.id, generation, session.accessToken)
        mutableState.value = SessionState.Authenticated(session.user, generation)
        return true
    }

    suspend fun replace(
        session: AuthSession,
        expectedGeneration: Long? = loginGeneration,
    ): Boolean =
        stateMutex.withLock {
            // Unlinking a provider rotates credentials in place. Bootstrap still revalidates the selection.
            if (expectedGeneration != generation) return@withLock false
            // A confirmed empty startup can accept a replacement. Sign-out cannot accept a late unlink result.
            if (mutableState.value is SessionState.SignedOut && emptyRestoreTransition?.second != generation) return@withLock false
            persistUnderLock(session, replacesSession = true, retainSameAccountSelection = true)
        }

    suspend fun logout(expectedGeneration: Long): String? =
        stateMutex.withLock {
            if (expectedGeneration != generation) return@withLock null
            clearingCredentials = true
            try {
                val token = refreshToken
                sessionGeneration.advance()
                forgetCredentials()
                mutableState.value = store.removeSignedOutSession(diagnostics)
                token
            } finally {
                clearingCredentials = false
            }
        }

    suspend fun clearIfOwned(accountId: Int): Boolean =
        stateMutex.withLock {
            if (mutableState.value is SessionState.SignedOut) return@withLock true
            if (user?.id != accountId) return@withLock false
            // A callback received while storage is clearing must not inherit the post-logout generation.
            clearingCredentials = true
            try {
                sessionGeneration.advance()
                publishedSession = null
                store.clear()
                forgetCredentials()
                mutableState.value = SessionState.SignedOut
                true
            } finally {
                clearingCredentials = false
            }
        }

    private fun forgetCredentials() {
        publishedSession = null
        accessToken = null
        accessTokenExpiresAt = null
        refreshToken = null
        refreshTokenExpiresAt = null
        user = null
    }

    suspend fun lockIfCurrent(
        reason: String,
        expectedGeneration: Long,
    ) = stateMutex.withLock {
        if (generation == expectedGeneration) mutableState.value = SessionState.Locked(null, reason)
    }
}

private class SessionRefreshLease(
    val refreshToken: String,
    val generation: Long,
    val valid: Boolean,
)

private class UnauthorizedRefreshTracker {
    private val attemptVersion = AtomicLong()
    private var lastToken: String? = null
    private var lastOutcome: Outcome<AuthUser>? = null

    fun observeVersion(): Long = attemptVersion.get()

    fun completed(
        failedAccessToken: String?,
        observedAttemptVersion: Long?,
    ): Outcome<AuthUser>? {
        if (observedAttemptVersion == null) return null
        val attemptAdvanced = attemptVersion.get() != observedAttemptVersion
        if (!attemptAdvanced || lastToken != failedAccessToken) return null
        return lastOutcome ?: Outcome.Failure(
            AppError.Authentication("Your session could not be refreshed.", terminal = false),
        )
    }

    fun record(
        failedAccessToken: String?,
        observedAttemptVersion: Long?,
        outcome: Outcome<AuthUser>,
    ) {
        if (observedAttemptVersion == null) return
        lastToken = failedAccessToken
        lastOutcome = outcome
        attemptVersion.incrementAndGet()
    }
}

private object SessionFailurePolicy {
    fun shouldClear(error: AppError): Boolean =
        when (error) {
            is AppError.Authentication -> error.terminal
            is AppError.Access -> error.code == "environment_access_denied"
            else -> false
        }
}

private const val LOGOUT_TIMEOUT_MILLIS = 5_000L
