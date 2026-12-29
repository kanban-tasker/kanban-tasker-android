package com.johnsontech.kanbantasker.core.notifications

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.AuthenticatedRequestOwner
import com.johnsontech.kanbantasker.core.network.AuthenticatedRequestOwnership
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import retrofit2.HttpException
import java.io.IOException
import java.time.Clock

/**
 * Delivers an account-owned reminder, not a session-owned mutation. Each retry establishes fresh
 * authority and reads the current task. A new attempt may use a new session of the same account;
 * replacement within an attempt must stop it. Never reuse the prior attempt's data or authority.
 */
internal class ReminderDeliveryCoordinator(
    private val session: SessionRepository,
    private val access: AccessRepository,
    private val api: KanbanApiService,
    private val environment: String,
    private val clock: Clock,
) {
    private val gate = PushRegistrationAccessGate(session, access)

    suspend fun deliver(
        reminder: ReminderRequest,
        attemptCount: Int,
        generation: Long = session.generation,
        publish: (KanbanTask, () -> Boolean) -> Unit,
    ): ReminderDeliveryOutcome {
        if (!ReminderDeliveryPolicy.canAttempt(attemptCount)) return ReminderDeliveryOutcome.Complete
        if (!ReminderDeliveryPolicy.isEnvelopeEligible(reminder, environment, clock.millis())) return ReminderDeliveryOutcome.Complete
        if (!gate.isActiveGeneration(generation)) return ReminderDeliveryOutcome.Complete
        val result =
            withTimeoutOrNull(MAX_RUNTIME_MILLIS) { prepareSafely(reminder, generation) }
                ?: Outcome.Failure(AppError.Network("Reminder validation timed out."))
        return when (result) {
            is Outcome.Failure ->
                if (gate.isActiveGeneration(generation)) {
                    failureOutcome(reminder, attemptCount, result.error)
                } else {
                    ReminderDeliveryOutcome.Complete
                }
            is Outcome.Success -> {
                val delivery = result.value
                if (canPublish(reminder, delivery)) publish(delivery.task) { canPublish(reminder, delivery) }
                ReminderDeliveryOutcome.Complete
            }
        }
    }

    private suspend fun prepareSafely(
        reminder: ReminderRequest,
        generation: Long,
    ): Outcome<EligibleReminder> =
        try {
            prepare(reminder, generation)
        } catch (failure: IOException) {
            Outcome.Failure(NetworkErrorMapper().map(failure))
        } catch (failure: HttpException) {
            Outcome.Failure(NetworkErrorMapper().map(failure))
        }

    private suspend fun prepare(
        reminder: ReminderRequest,
        generation: Long,
    ): Outcome<EligibleReminder> {
        val restored = restoreSession(reminder, generation)
        if (restored is Outcome.Failure) return restored
        val refreshed = access.refreshForSession(reminder.accountId, generation)
        if (refreshed is Outcome.Failure) return refreshed
        if (!ownsSession(reminder, generation)) return ineligible()
        return readTask(reminder, generation)
    }

    private suspend fun restoreSession(
        reminder: ReminderRequest,
        generation: Long,
    ): Outcome<Unit> {
        if (session.state.value is SessionState.Restoring) session.restore(generation)
        if (!gate.isActiveGeneration(generation)) return ineligible()
        if (session.state.value is SessionState.Locked && recoverableSession(reminder)) {
            val refreshedSession = session.refresh(generation)
            if (refreshedSession is Outcome.Failure) return refreshedSession
        }
        return if (ownsSession(reminder, generation)) Outcome.Success(Unit) else ineligible()
    }

    private suspend fun readTask(
        reminder: ReminderRequest,
        generation: Long,
    ): Outcome<EligibleReminder> {
        val authority = gate.capture() ?: return ineligible()
        val owner =
            AuthenticatedRequestOwner(reminder.accountId, generation) {
                if (!ownsSession(reminder, generation)) throw CancellationException("Reminder session changed.")
            }
        return AuthenticatedRequestOwnership.withOwner(owner) {
            owner.ensureCurrent()
            Outcome.Success(EligibleReminder(api.task(reminder.workspaceId, reminder.taskId), authority))
        }
    }

    private fun ownsSession(
        reminder: ReminderRequest,
        generation: Long,
    ): Boolean = gate.isActiveGeneration(generation) && ReminderDeliveryPolicy.ownsAccount(reminder, session.state.value)

    private fun canPublish(
        reminder: ReminderRequest,
        delivery: EligibleReminder,
    ): Boolean =
        gate.owns(delivery.authority) &&
            ReminderDeliveryPolicy.canNotify(
                reminder,
                session.state.value,
                access.state.value,
                delivery.task,
                clock.millis(),
            )

    private fun failureOutcome(
        reminder: ReminderRequest,
        attemptCount: Int,
        error: AppError,
    ): ReminderDeliveryOutcome {
        val transient = error is AppError.RateLimited || error is AppError.Network && error.retryable
        val mayRetry =
            transient &&
                recoverableSession(reminder) &&
                access.state.value !is AccessState.Denied &&
                ReminderDeliveryPolicy.canAttempt(attemptCount + 1) &&
                reminder.expiresAt > clock.millis()
        if (!mayRetry) return ReminderDeliveryOutcome.Complete
        return if (error is AppError.RateLimited) {
            ReminderDeliveryOutcome.RateLimited(error.retryAfterMillis.coerceAtLeast(0))
        } else {
            ReminderDeliveryOutcome.Retry
        }
    }

    private fun recoverableSession(reminder: ReminderRequest): Boolean =
        when (val current = session.state.value) {
            is SessionState.Restoring -> true
            is SessionState.Locked -> !current.signOutPending && (current.user?.id ?: reminder.accountId) == reminder.accountId
            else -> ReminderDeliveryPolicy.ownsAccount(reminder, current)
        }

    private fun ineligible() = Outcome.Failure(AppError.Access("Reminder is no longer eligible."))

    private data class EligibleReminder(
        val task: KanbanTask,
        val authority: PushRegistrationAuthority,
    )

    private companion object {
        const val MAX_RUNTIME_MILLIS = 90_000L
    }
}

internal sealed interface ReminderDeliveryOutcome {
    data object Complete : ReminderDeliveryOutcome

    data object Retry : ReminderDeliveryOutcome

    data class RateLimited(
        val retryAfterMillis: Long,
    ) : ReminderDeliveryOutcome
}
