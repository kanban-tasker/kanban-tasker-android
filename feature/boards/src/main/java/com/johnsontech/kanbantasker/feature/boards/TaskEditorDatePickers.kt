package com.johnsontech.kanbantasker.feature.boards

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import com.johnsontech.kanbantasker.core.model.InstantValue
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

internal fun showDateOnlyPicker(
    context: Context,
    selected: LocalDate,
    onChange: (LocalDate?) -> Unit,
) {
    DatePickerDialog(
        context,
        { _, year, month, day -> onChange(LocalDate.of(year, month + 1, day)) },
        selected.year,
        selected.monthValue - 1,
        selected.dayOfMonth,
    ).show()
}

internal fun showDateTimePicker(
    context: Context,
    current: LocalDateTime?,
    onChange: (InstantValue?) -> Unit,
) {
    val initial = current ?: LocalDateTime.now().withSecond(0).withNano(0)
    DatePickerDialog(
        context,
        { _, year, month, day ->
            showTimePicker(context, initial.withYear(year).withMonth(month + 1).withDayOfMonth(day), onChange)
        },
        initial.year,
        initial.monthValue - 1,
        initial.dayOfMonth,
    ).show()
}

private fun showTimePicker(
    context: Context,
    selectedDate: LocalDateTime,
    onChange: (InstantValue?) -> Unit,
) {
    TimePickerDialog(
        context,
        { _, hour, minute -> onChange(selectedDate.toInstantValue(hour, minute)) },
        selectedDate.hour,
        selectedDate.minute,
        false,
    ).show()
}

private fun LocalDateTime.toInstantValue(
    hour: Int,
    minute: Int,
): InstantValue =
    InstantValue(
        withHour(hour)
            .withMinute(minute)
            .withSecond(0)
            .withNano(0)
            .atZone(ZoneId.systemDefault())
            .toInstant(),
    )
