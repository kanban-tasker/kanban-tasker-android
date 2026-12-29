import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64

/** Public registration data only. Managed credentials and signing are separate. */
data class IndependentAuth(
    val applicationId: String,
    val providers: Boolean,
    val microsoftClient: String = "",
    val microsoftTenant: String = "",
    val microsoftRedirect: String = "",
    val microsoftScope: String = "",
    val googleClient: String = "",
    val mobileCallbackHost: String = "",
    val appleEnabled: Boolean = false,
) {
    companion object {
        private const val GUID = "[a-fA-F0-9]{8}(-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}"

        private fun suffix(api: String) =
            MessageDigest.getInstance("SHA-256").digest(api.toByteArray()).take(12).joinToString("") { "%02x".format(it) }

        fun providerApplicationId(api: String) = "org.example.boards.providers.h" + suffix(api)

        fun resolve(
            api: String,
            web: String,
            setting: (String) -> String,
        ): IndependentAuth {
            val mode = setting("BOARDS_AUTH_MODE").ifBlank { "oidc" }
            require(mode in setOf("providers", "oidc")) { "BOARDS_AUTH_MODE must be providers or oidc" }
            if (mode == "oidc") {
                val local = api == "http://127.0.0.1:51470"
                val packageName = "org.example.boards.community" + if (local) "" else ".h" + suffix(api)
                return IndependentAuth(packageName, providers = false)
            }

            val applicationId = providerApplicationId(api)
            val client = setting("BOARDS_ENTRA_CLIENT_ID")
            val tenant = setting("BOARDS_ENTRA_TENANT_ID")
            val signature = setting("BOARDS_ENTRA_SIGNATURE_HASH")
            val scope = setting("BOARDS_ENTRA_SCOPE")
            val google = setting("BOARDS_GOOGLE_SERVER_CLIENT_ID")
            val apple = setting("BOARDS_APPLE_ENABLED").ifBlank { "false" }
            require(apple == "true" || apple == "false") { "BOARDS_APPLE_ENABLED must be true or false" }
            if (listOf(client, tenant, signature, scope).any { it.isNotEmpty() }) {
                require(client.matches(Regex(GUID))) { "Set BOARDS_ENTRA_CLIENT_ID to your Android registration's application ID" }
                require(tenant == "common" || tenant.matches(Regex(GUID))) { "Specify BOARDS_ENTRA_TENANT_ID as a tenant ID or common" }
                require(scope.matches(Regex("api://$GUID/[a-zA-Z0-9_][a-zA-Z0-9_.-]*"))) {
                    "BOARDS_ENTRA_SCOPE must be your API's delegated api://<application-ID>/<scope>"
                }
                val bytes = runCatching { Base64.getDecoder().decode(signature) }.getOrNull()
                require(bytes?.size == 20 && Base64.getEncoder().encodeToString(bytes) == signature) {
                    "BOARDS_ENTRA_SIGNATURE_HASH must be your signing certificate's standard Base64 SHA-1 fingerprint"
                }
            }
            if (google.isNotEmpty()) {
                ReleaseEnvironmentPolicy.verifyGoogleConfiguration(true, google, "community")
            }
            require(client.isNotEmpty() || google.isNotEmpty() || apple == "true") {
                "Provider mode requires at least one operator-owned registration"
            }
            val callbackHost = URI(web).host?.takeIf { host ->
                api.startsWith("https://") && web == "https://" + host.lowercase() &&
                    host.contains('.') && !host.endsWith('.') && !host.last().isDigit()
            }.orEmpty()
            require(apple != "true" || callbackHost.isNotEmpty()) {
                "Apple requires an HTTPS BOARDS_API and a lowercase HTTPS BOARDS_WEB domain without a port"
            }
            val redirect = if (client.isEmpty()) "" else "msauth://$applicationId/" + URLEncoder.encode(signature, "UTF-8")
            return IndependentAuth(
                applicationId = applicationId,
                providers = true,
                microsoftClient = client,
                microsoftTenant = tenant.takeUnless { it == "common" }.orEmpty(),
                microsoftRedirect = redirect,
                microsoftScope = scope,
                googleClient = google,
                mobileCallbackHost = callbackHost,
                appleEnabled = apple == "true",
            )
        }
    }
}
