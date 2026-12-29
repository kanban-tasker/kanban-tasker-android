package com.johnsontech.kanbantasker.core.model

data class AiAvailability(
    val available: Boolean,
    val reason: String?,
    val policyVersion: String,
) {
    val message: String
        get() =
            when (reason) {
                "ai_region_unsupported" -> "Kora isn't available in your current region. Your boards and existing credits are unchanged."
                "ai_region_unverified" -> "Kora couldn't verify your current region. Your boards and existing credits are unchanged."
                else -> "Kora's regional availability check is temporarily unavailable. Please try again later."
            }

    companion object {
        val Unavailable = AiAvailability(false, "ai_region_check_unavailable", "unknown")

        fun isRegionalCode(code: String?): Boolean =
            code in setOf("ai_region_unsupported", "ai_region_unverified", "ai_region_check_unavailable")
    }
}
