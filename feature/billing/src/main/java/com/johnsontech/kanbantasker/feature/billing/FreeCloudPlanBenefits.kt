package com.johnsontech.kanbantasker.feature.billing

import com.johnsontech.kanbantasker.core.model.BillingPlan
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.text.NumberFormat
import java.util.Locale

internal fun BillingPlan.planBenefits(
    rows: List<BillingFeaturePresentation>,
    locale: Locale,
): List<String> {
    if (planCode.trim().lowercase() != "free") return rows.map { "${it.label}: ${it.value}" }
    val boards = (features["max_boards"] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }
    val tasks = (features["max_tasks"] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }
    val limits =
        if (boards != null && tasks != null) {
            val number = NumberFormat.getIntegerInstance(locale)
            val boardText = "${number.format(boards)} ${if (boards == 1L) "board" else "boards"}"
            val taskText = "${number.format(tasks)} ${if (tasks == 1L) "task" else "tasks"} total"
            listOf("$boardText · $taskText") +
                rows.filterNot { it.key == "max_boards" || it.key == "max_tasks" }.map { "${it.label}: ${it.value}" }
        } else {
            rows.map { "${it.label}: ${it.value}" }
        }
    return limits + listOf("Limits are shared across your account", "Completed tasks count until archived")
}
