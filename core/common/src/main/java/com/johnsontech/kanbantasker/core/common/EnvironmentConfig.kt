package com.johnsontech.kanbantasker.core.common

data class EnvironmentConfig(
    val name: String,
    val apiBaseUrl: String,
    val webBaseUrl: String,
    val applicationId: String,
    val versionName: String,
    val playBillingEnabled: Boolean,
    val entraClientId: String = "",
    val entraRedirectUri: String = "",
    val entraScopes: List<String> = emptyList(),
    val googleSignInEnabled: Boolean = false,
    val googleServerClientId: String = "",
    val playPurchaseDeliveryTestEnabled: Boolean = false,
    val entraTenantId: String = "",
) {
    val billingPortalReturnUrl: String
        get() = "${webBaseUrl.trimEnd('/')}/account?billing_portal=return"

    val mobileCallbackUrl: String
        get() =
            if (name == "development") {
                "kanbantasker-debug://mobile/callback"
            } else {
                "${webBaseUrl.trimEnd('/')}/mobile/callback"
            }
}
