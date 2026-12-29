package com.johnsontech.kanbantasker.feature.account

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccountRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.IdentityLinkResult
import com.johnsontech.kanbantasker.core.model.SessionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import javax.inject.Inject
import javax.inject.Singleton

enum class AccountIdentityProvider(
    val displayName: String,
) {
    APPLE("Apple"),
    GOOGLE("Google"),
    MICROSOFT("Microsoft"),
}

sealed interface AccountFlowResult {
    data class IdentityLinked(
        val provider: AccountIdentityProvider,
        val result: IdentityLinkResult,
    ) : AccountFlowResult

    data class IdentityLinkFailed(
        val provider: AccountIdentityProvider,
        val error: AppError,
    ) : AccountFlowResult

    data class IdentityLinkCanceled(
        val provider: AccountIdentityProvider,
    ) : AccountFlowResult

    data class DeletionReauthorizationFailed(
        val error: AppError,
    ) : AccountFlowResult

    data object IdentityUnlinked : AccountFlowResult

    data class IdentityUnlinkFailed(
        val error: AppError,
    ) : AccountFlowResult

    data object IdentityUnlinkCanceled : AccountFlowResult
}

internal data class AccountFlowEvent(
    val accountId: Int,
    val sessionGeneration: Long,
    val result: AccountFlowResult,
)

data class AccountNoticeEvent(
    val accountId: Int,
    val sessionGeneration: Long,
    val message: String,
)

/**
 * App-scoped handoff for provider work that starts outside an account screen.
 * It lets provider callbacks survive route creation without constructing a
 * screen ViewModel from MainActivity.
 */
@Singleton
@Suppress("TooManyFunctions") // Provider callbacks intentionally converge on this app-scoped state machine.
class AccountFlowCoordinator
    @Inject
    constructor(
        private val accountRepository: AccountRepository,
        private val sessionRepository: SessionRepository,
    ) {
        private val microsoftLinkMutex = Mutex()
        private val googleLinkMutex = Mutex()
        private val identityUnlinkMutex = Mutex()
        private val mutableResult = MutableStateFlow<AccountFlowEvent?>(null)
        internal val result: StateFlow<AccountFlowEvent?> = mutableResult.asStateFlow()
        private val mutableNotice = MutableStateFlow<AccountNoticeEvent?>(null)
        val notice: StateFlow<AccountNoticeEvent?> = mutableNotice.asStateFlow()

        suspend fun linkMicrosoft(accessToken: String) {
            val owner = currentOwner() ?: return
            if (!microsoftLinkMutex.tryLock()) return
            try {
                linkMicrosoft(owner, accessToken)
            } finally {
                microsoftLinkMutex.unlock()
            }
        }

        suspend fun linkGoogle(
            challengeHandle: String,
            idToken: String,
        ) {
            val owner = currentOwner() ?: return
            if (!googleLinkMutex.tryLock()) return
            try {
                val result =
                    when (val outcome = accountRepository.linkGoogle(challengeHandle, idToken)) {
                        is Outcome.Success ->
                            AccountFlowResult.IdentityLinked(AccountIdentityProvider.GOOGLE, outcome.value.result)
                        is Outcome.Failure ->
                            AccountFlowResult.IdentityLinkFailed(AccountIdentityProvider.GOOGLE, outcome.error)
                    }
                publish(owner, result)
            } finally {
                googleLinkMutex.unlock()
            }
        }

        suspend fun googleLinkChallenge() = accountRepository.googleLinkChallenge()

        suspend fun googleIdentityUnlinkChallenge(targetIdentityId: Int) =
            accountRepository.googleIdentityUnlinkReauthorizationChallenge(targetIdentityId)

        suspend fun unlinkWithGoogle(
            targetIdentityId: Int,
            challengeHandle: String,
            idToken: String,
        ) {
            val owner = currentOwner() ?: return
            if (!identityUnlinkMutex.tryLock()) return
            try {
                val grant =
                    accountRepository.reauthorizeIdentityUnlinkWithGoogle(
                        targetIdentityId,
                        challengeHandle,
                        idToken,
                    )
                val handle = (grant as? Outcome.Success)?.value?.reauthorizationGrant
                if (handle == null) {
                    publish(owner, AccountFlowResult.IdentityUnlinkFailed((grant as Outcome.Failure).error))
                    return
                }
                completeIdentityUnlink(owner, targetIdentityId, handle)
            } finally {
                identityUnlinkMutex.unlock()
            }
        }

        suspend fun unlinkWithMicrosoft(
            targetIdentityId: Int,
            accessToken: String,
        ) {
            val owner = currentOwner() ?: return
            if (!identityUnlinkMutex.tryLock()) return
            try {
                if (accessToken.isBlank()) {
                    publish(owner, AccountFlowResult.IdentityUnlinkFailed(AppError.Unexpected(REAUTHENTICATION_FAILED)))
                    return
                }
                val grant = accountRepository.reauthorizeIdentityUnlinkWithMicrosoft(targetIdentityId, accessToken)
                val handle = (grant as? Outcome.Success)?.value?.reauthorizationGrant
                if (handle == null) {
                    publish(owner, AccountFlowResult.IdentityUnlinkFailed((grant as Outcome.Failure).error))
                    return
                }
                completeIdentityUnlink(owner, targetIdentityId, handle)
            } finally {
                identityUnlinkMutex.unlock()
            }
        }

        suspend fun appleIdentityUnlinkUrl(
            targetIdentityId: Int,
            returnUrl: String,
        ): Outcome<String> = accountRepository.appleIdentityUnlinkReauthorizationUrl(targetIdentityId, returnUrl)

        suspend fun completeAppleIdentityUnlink(
            targetIdentityId: Int,
            reauthorizationGrant: String,
        ) {
            val owner = currentOwner() ?: return
            if (!identityUnlinkMutex.tryLock()) return
            try {
                completeIdentityUnlink(owner, targetIdentityId, reauthorizationGrant)
            } finally {
                identityUnlinkMutex.unlock()
            }
        }

        private suspend fun completeIdentityUnlink(
            owner: AccountFlowOwner,
            targetIdentityId: Int,
            reauthorizationGrant: String,
        ) {
            if (!owner.isCurrent()) return
            val unlinked = accountRepository.unlinkIdentity(targetIdentityId, reauthorizationGrant)
            if (!owner.isCurrent()) return
            when (unlinked) {
                is Outcome.Failure -> publish(owner, AccountFlowResult.IdentityUnlinkFailed(unlinked.error))
                is Outcome.Success ->
                    when (val replaced = sessionRepository.replaceSession(unlinked.value)) {
                        is Outcome.Failure -> publish(owner, AccountFlowResult.IdentityUnlinkFailed(replaced.error))
                        is Outcome.Success ->
                            currentOwner()?.let { rotatedOwner ->
                                publish(rotatedOwner, AccountFlowResult.IdentityUnlinked)
                                publishNotice(rotatedOwner, IDENTITY_UNLINKED_NOTICE)
                            }
                    }
            }
        }

        private suspend fun linkMicrosoft(
            owner: AccountFlowOwner,
            accessToken: String,
        ) {
            if (accessToken.isBlank()) {
                publish(
                    owner,
                    identityLinkFailure(
                        AccountIdentityProvider.MICROSOFT,
                        "Microsoft identity linking could not be completed. Please try again.",
                    ),
                )
                return
            }
            val result =
                when (val outcome = accountRepository.linkMicrosoft(accessToken)) {
                    is Outcome.Success ->
                        AccountFlowResult.IdentityLinked(
                            AccountIdentityProvider.MICROSOFT,
                            outcome.value.result,
                        )
                    is Outcome.Failure ->
                        AccountFlowResult.IdentityLinkFailed(
                            provider = AccountIdentityProvider.MICROSOFT,
                            error = outcome.error,
                        )
                }
            publish(owner, result)
        }

        fun reportIdentityLinked(
            provider: AccountIdentityProvider,
            result: IdentityLinkResult = IdentityLinkResult.LINKED,
        ) {
            currentOwner()?.let { owner ->
                publish(owner, AccountFlowResult.IdentityLinked(provider, result))
            }
        }

        fun reportIdentityLinkFailure(
            provider: AccountIdentityProvider,
            message: String,
        ) {
            currentOwner()?.let { owner -> publish(owner, identityLinkFailure(provider, message)) }
        }

        fun reportIdentityLinkCanceled(provider: AccountIdentityProvider) {
            currentOwner()?.let { owner -> publish(owner, AccountFlowResult.IdentityLinkCanceled(provider)) }
        }

        fun reportDeletionReauthorizationFailure(message: String) {
            currentOwner()?.let { owner ->
                publish(
                    owner,
                    AccountFlowResult.DeletionReauthorizationFailed(AppError.Unexpected(message)),
                )
            }
        }

        fun reportIdentityUnlinkCanceled() {
            currentOwner()?.let { publish(it, AccountFlowResult.IdentityUnlinkCanceled) }
        }

        fun reportIdentityUnlinkFailure(message: String) {
            currentOwner()?.let {
                publish(it, AccountFlowResult.IdentityUnlinkFailed(AppError.Unexpected(message)))
            }
        }

        internal fun consume(expected: AccountFlowEvent) {
            if (mutableResult.value == expected) mutableResult.value = null
        }

        fun consumeNotice(expected: AccountNoticeEvent) {
            if (mutableNotice.value == expected) mutableNotice.value = null
        }

        fun isCurrent(expected: AccountNoticeEvent): Boolean =
            currentOwner()?.let { owner ->
                owner.accountId == expected.accountId && owner.sessionGeneration == expected.sessionGeneration
            } == true

        fun clear() {
            mutableResult.value = null
            mutableNotice.value = null
        }

        private fun publish(
            owner: AccountFlowOwner,
            result: AccountFlowResult,
        ) {
            if (!owner.isCurrent()) return
            mutableResult.value = AccountFlowEvent(owner.accountId, owner.sessionGeneration, result)
        }

        private fun publishNotice(
            owner: AccountFlowOwner,
            message: String,
        ) {
            if (!owner.isCurrent()) return
            mutableNotice.value = AccountNoticeEvent(owner.accountId, owner.sessionGeneration, message)
        }

        private fun identityLinkFailure(
            provider: AccountIdentityProvider,
            message: String,
        ): AccountFlowResult.IdentityLinkFailed =
            AccountFlowResult.IdentityLinkFailed(
                provider = provider,
                error = AppError.Unexpected(message),
            )

        private fun currentOwner(): AccountFlowOwner? {
            val session = sessionRepository.state.value as? SessionState.Authenticated ?: return null
            return AccountFlowOwner(session.user.id, sessionRepository.generation)
        }

        private fun AccountFlowOwner.isCurrent(): Boolean {
            val session = sessionRepository.state.value as? SessionState.Authenticated ?: return false
            return session.user.id == accountId && sessionRepository.generation == sessionGeneration
        }

        private data class AccountFlowOwner(
            val accountId: Int,
            val sessionGeneration: Long,
        )

        private companion object {
            const val REAUTHENTICATION_FAILED = "Identity verification could not be completed. Please try again."
            const val IDENTITY_UNLINKED_NOTICE = "Sign-in method removed."
        }
    }
