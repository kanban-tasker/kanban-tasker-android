package com.johnsontech.kanbantasker.core.auth

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import javax.inject.Inject

class BrowserAuthLauncher
    @Inject
    constructor(
        private val environment: EnvironmentConfig,
    ) {
        fun launchAppleSignIn(
            context: Context,
            returnUrl: String = environment.mobileCallbackUrl,
        ) {
            val uri =
                Uri
                    .parse(environment.apiBaseUrl)
                    .buildUpon()
                    .appendEncodedPath("api/v1/auth/apple/authorize")
                    .appendQueryParameter("returnUrl", returnUrl)
                    .appendQueryParameter("clientKind", "android")
                    .build()
            CustomTabsIntent.Builder().build().launchUrl(context, uri)
        }

        fun openWorkspaceExport(
            context: Context,
            downloadUrl: String,
        ) {
            val uri = Uri.parse(downloadUrl)
            val localFixture =
                uri.scheme == "http" &&
                    uri.host == "127.0.0.1" &&
                    (environment.name == "development" || environment.isCommunityExportTransfer(downloadUrl))
            runCatching {
                require((uri.scheme == "https" && !uri.host.isNullOrBlank()) || localFixture)
                CustomTabsIntent.Builder().build().launchUrl(context, uri)
            }.onFailure {
                Toast.makeText(context, "Could not open the download. Check your browser and try again.", Toast.LENGTH_LONG).show()
            }
        }

        fun launch(
            context: Context,
            authorizeUrl: String,
        ) {
            val uri = Uri.parse(authorizeUrl)
            require(uri.scheme == "https") { "Provider authorization must use HTTPS." }
            CustomTabsIntent.Builder().build().launchUrl(context, uri)
        }
    }

// The loopback installation serves signed ZIPs on the same API origin as its tasks.
internal fun EnvironmentConfig.isCommunityExportTransfer(downloadUrl: String): Boolean {
    if (name != "community") return false
    val origin = apiBaseUrl.trimEnd('/')
    if (!origin.matches(Regex("""http://127\.0\.0\.1(:[0-9]+)?"""))) return false
    val prefix = "$origin/transfers?grant="
    return downloadUrl.startsWith(prefix) && downloadUrl.substring(prefix.length).matches(Regex("[A-Za-z0-9_-]+"))
}
