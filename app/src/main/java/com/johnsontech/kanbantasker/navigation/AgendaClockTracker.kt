package com.johnsontech.kanbantasker.navigation

import java.time.ZonedDateTime

/** Minute broadcasts detect rollover without issuing a network refresh every minute. */
internal class AgendaClockTracker(
    initial: ZonedDateTime,
) {
    private var date = initial.toLocalDate()
    private var zone = initial.zone

    fun update(now: ZonedDateTime): Boolean {
        val changed = date != now.toLocalDate() || zone != now.zone
        date = now.toLocalDate()
        zone = now.zone
        return changed
    }
}
