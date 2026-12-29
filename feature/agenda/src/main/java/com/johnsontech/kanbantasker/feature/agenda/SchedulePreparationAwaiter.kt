package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.SchedulePageRepository
import com.johnsontech.kanbantasker.core.model.SchedulePageQuery
import com.johnsontech.kanbantasker.core.model.SchedulePageRead
import com.johnsontech.kanbantasker.core.model.SchedulePreparation
import kotlinx.coroutines.delay

/** Observes one accepted projection. It never creates another projection while waiting. */
internal class SchedulePreparationAwaiter(
    private val repository: SchedulePageRepository,
) {
    suspend fun await(
        query: SchedulePageQuery,
        initial: SchedulePageRead.Preparing,
        progress: (SchedulePreparation) -> Unit,
    ): Outcome<SchedulePageRead> {
        var remainingDelay = MAX_WAIT_MILLIS
        var remainingPolls = MAX_POLLS
        var current = initial.preparation
        val interval = initial.retryAfterMillis.coerceAtLeast(MIN_INTERVAL_MILLIS)
        while (remainingPolls > 0) {
            remainingPolls--
            progress(current)
            if (interval > remainingDelay) break
            delay(interval)
            remainingDelay -= interval
            when (val status = repository.status(current.projectionId)) {
                is Outcome.Failure -> return status
                is Outcome.Success -> current = status.value
            }
            if (current.status == "ready") return repository.read(query, current.projectionId)
            if (current.status == "failed") return failed(current)
        }
        progress(current)
        return Outcome.Success(initial.copy(preparation = current))
    }

    private fun failed(value: SchedulePreparation): Outcome.Failure =
        Outcome.Failure(
            AppError.Validation(
                "Schedule preparation could not finish. Narrow the date window or filters, then refresh.",
                code = value.code,
            ),
        )

    private companion object {
        const val MIN_INTERVAL_MILLIS = 1_000L
        const val MAX_WAIT_MILLIS = 30_000L
        const val MAX_POLLS = 15
    }
}
