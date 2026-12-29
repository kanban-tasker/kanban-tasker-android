package com.johnsontech.kanbantasker.core.notifications

import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.SessionState
import java.time.Instant

internal data class ReminderRequest(
    val accountId: Int,
    val workspaceId: Int,
    val taskId: Int,
    val reminderId: String,
    val expiresAt: Long,
    val environment: String?,
)

internal data class RawReminderRequest(
    val accountId: String?,
    val workspaceId: String?,
    val taskId: String?,
    val reminderId: String?,
    val expiresAt: String?,
    val environment: String?,
)

internal object ReminderDeliveryPolicy {
    private const val MAX_ATTEMPTS = 5

    fun canAttempt(attemptCount: Int): Boolean = attemptCount in 0 until MAX_ATTEMPTS

    fun parse(raw: RawReminderRequest): ReminderRequest? =
        runCatching {
            ReminderRequest(
                accountId = positiveInt(raw.accountId),
                workspaceId = positiveInt(raw.workspaceId),
                taskId = positiveInt(raw.taskId),
                reminderId = requireNotNull(raw.reminderId?.trim()?.takeIf(String::isNotEmpty)),
                expiresAt = requireNotNull(raw.expiresAt?.let(::parseExpiry)),
                environment = raw.environment?.trim()?.takeIf(String::isNotEmpty),
            )
        }.getOrNull()

    fun isEnvelopeEligible(
        reminder: ReminderRequest,
        environment: String,
        nowMillis: Long,
    ): Boolean = (reminder.environment == null || reminder.environment == environment) && reminder.expiresAt > nowMillis

    fun ownsAccount(
        reminder: ReminderRequest,
        session: SessionState,
    ): Boolean = (session as? SessionState.Authenticated)?.user?.id == reminder.accountId

    fun canNotify(
        reminder: ReminderRequest,
        session: SessionState,
        access: AccessState,
        task: KanbanTask,
        nowMillis: Long,
    ): Boolean =
        ownsAccount(reminder, session) &&
            access is AccessState.Granted &&
            reminder.expiresAt > nowMillis &&
            task.id == reminder.taskId &&
            (task.workspaceId == null || task.workspaceId == reminder.workspaceId) &&
            !task.isArchived &&
            task.archivedAt == null &&
            task.finishedAt == null

    private fun positiveInt(value: String?): Int = requireNotNull(value?.toIntOrNull()?.takeIf { it > 0 })

    private fun parseExpiry(value: String): Long? = value.toLongOrNull() ?: parseInstant(value)

    private fun parseInstant(value: String): Long? = runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()
}
