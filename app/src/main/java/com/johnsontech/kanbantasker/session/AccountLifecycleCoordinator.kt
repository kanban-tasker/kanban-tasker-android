package com.johnsontech.kanbantasker.session

import android.content.Context
import androidx.core.content.edit
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.domain.AccountDataCleaner
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.SessionState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AccountLifecycleCoordinator
    @Inject
    constructor(
        @ApplicationContext context: Context,
        private val sessionRepository: SessionRepository,
        private val cleaner: AccountDataCleaner,
        environment: EnvironmentConfig,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val started = AtomicBoolean()
        private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        private val accountKey = "last_account_${environment.name}"

        fun start() {
            if (!started.compareAndSet(false, true)) return
            scope.launch {
                var trackedAccount = preferences.getInt(accountKey, NO_ACCOUNT).takeIf { it != NO_ACCOUNT }
                sessionRepository.state.collect { state ->
                    val decision = accountLifecycleDecision(trackedAccount, state)
                    decision.accountToClear?.let { cleaner.clear(it) }
                    if (decision.clearEnvironment) cleaner.clearEnvironment()
                    if (decision.nextTrackedAccount != trackedAccount) {
                        trackedAccount = decision.nextTrackedAccount
                        preferences.edit {
                            trackedAccount?.let { putInt(accountKey, it) } ?: remove(accountKey)
                        }
                    }
                }
            }
        }

        private companion object {
            const val PREFERENCES_NAME = "account_scope_tracker"
            const val NO_ACCOUNT = -1
        }
    }

internal data class AccountLifecycleDecision(
    val nextTrackedAccount: Int?,
    val accountToClear: Int? = null,
    val clearEnvironment: Boolean = false,
)

internal fun accountLifecycleDecision(
    trackedAccount: Int?,
    state: SessionState,
): AccountLifecycleDecision =
    when (state) {
        is SessionState.Authenticated ->
            AccountLifecycleDecision(
                nextTrackedAccount = state.user.id,
                accountToClear = trackedAccount?.takeIf { it != state.user.id },
            )
        SessionState.SignedOut ->
            AccountLifecycleDecision(
                nextTrackedAccount = null,
                accountToClear = trackedAccount,
                clearEnvironment = trackedAccount == null,
            )
        is SessionState.Locked, SessionState.Restoring -> AccountLifecycleDecision(trackedAccount)
    }
