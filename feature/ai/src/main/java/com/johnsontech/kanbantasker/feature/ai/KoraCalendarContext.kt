package com.johnsontech.kanbantasker.feature.ai

import java.time.Clock
import java.time.LocalDate

/** Captured with the quoted workspace snapshot, not recalculated during a send. */
internal object KoraCalendarContext {
    fun describe(clock: Clock): String {
        val date = LocalDate.now(clock)
        val zone = clock.zone
        val start = date.atStartOfDay(zone).toInstant()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant()
        return "Device calendar date for this request: $date. Time zone: ${zone.id}. " +
            "For timed deadlines, today covers UTC timestamps from $start (inclusive) to $end (exclusive). " +
            "Use this calendar context for today, tomorrow, and relative dates; " +
            "do not infer today's date from task due dates. " +
            "All-day deadlines retain their stated calendar date without time-zone shifting. " +
            "The snapshot may omit whether a deadline is timed or all-day: UTC midnight alone does not establish this. " +
            "State that uncertainty when it affects the answer instead of assuming a timed deadline."
    }
}
