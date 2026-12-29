package com.johnsontech.kanbantasker.core.auth

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig

internal data class MicrosoftSignInAuthority(
    val audienceType: String,
    val tenantId: String,
) {
    companion object {
        private val tenantIdPattern = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

        fun from(environment: EnvironmentConfig): MicrosoftSignInAuthority {
            val tenantId = environment.entraTenantId
            // Staging is single-tenant; never silently broaden its authority to common.
            check(environment.name != "staging" || tenantId.isNotBlank()) {
                "Microsoft staging sign-in requires a tenant ID."
            }
            if (tenantId.isBlank()) {
                return MicrosoftSignInAuthority("AzureADandPersonalMicrosoftAccount", "common")
            }
            check(tenantIdPattern.matches(tenantId)) { "Microsoft sign-in tenant ID is invalid." }
            return MicrosoftSignInAuthority("AzureADMyOrg", tenantId)
        }
    }
}
