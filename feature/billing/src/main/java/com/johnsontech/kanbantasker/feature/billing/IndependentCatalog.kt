package com.johnsontech.kanbantasker.feature.billing

import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.BillingPlan
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

private val serverCountLimits = setOf("max_workspaces", "max_boards", "max_tasks", "max_lists", "max_list_items")

// Only an explicit null quantity is unlimited. Never turn a negative amount into a benefit.
internal fun JsonElement.serverLimitLabel(key: String): String? {
    val number = (this as? JsonPrimitive)?.longOrNull
    return when {
        number != null && number < 0 -> "Unavailable"
        key !in serverCountLimits -> null
        this is JsonNull -> "Unlimited"
        this is JsonPrimitive && !isString && number != null -> number.toString()
        else -> "Unavailable"
    }
}

internal val BillingOverview.currentServerPlanCode: String?
    get() = entitlements?.planCode?.takeIf(String::isNotBlank) ?: status?.planCode

internal val BillingPlan.serverFeatures: Map<String, JsonElement>
    get() = features.ifEmpty { entitlements.orEmpty() }

// An operator can use their own codes. One-off items and credit refills are never tiers.
internal fun BillingPlan.isServerTier(): Boolean {
    val topUp = (serverFeatures["usage.ai_credits.topup"] as? JsonPrimitive)?.longOrNull ?: 0
    val legacyFree = planCode == "free" && billingInterval == "none"
    return planCode.isNotBlank() && topUp <= 0 && (legacyFree || billingInterval in setOf("free", "month", "year", "usage"))
}
