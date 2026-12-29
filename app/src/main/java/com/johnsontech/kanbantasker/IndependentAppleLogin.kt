package com.johnsontech.kanbantasker

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Base64
import androidx.lifecycle.ViewModel
import com.johnsontech.kanbantasker.navigation.MobileCallbackFlow
import java.security.SecureRandom

internal fun Context.canUseAppleSignIn(): Boolean =
    BuildConfig.ENVIRONMENT != "community" || (BuildConfig.APPLE_SIGN_IN_ENABLED && canUseMobileLinks())

internal fun Context.canUseMobileLinks(): Boolean {
    if (BuildConfig.ENVIRONMENT != "community") return true
    if (BuildConfig.SERVER_OIDC || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    val manager = getSystemService(DomainVerificationManager::class.java) ?: return false
    val state =
        try {
            manager.getDomainVerificationUserState(packageName) ?: return false
        } catch (_: PackageManager.NameNotFoundException) {
            return false
        }
    val host = Uri.parse(BuildConfig.WEB_BASE_URL).host ?: return false
    return state.isLinkHandlingAllowed && state.hostToStateMap[host] == DomainVerificationUserState.DOMAIN_STATE_VERIFIED
}

internal fun independentCallbackAllowed(
    flow: String?,
    verified: Boolean,
    appleEnabled: Boolean,
): Boolean =
    verified &&
        when (MobileCallbackFlow.fromWireValue(flow)) {
            MobileCallbackFlow.MicrosoftTodo -> true
            null -> false
            else -> appleEnabled
        }

/** Only an outstanding local browser flow may finish sign-in. Losing the process expires it. */
internal class IndependentAppleLogin : ViewModel() {
    private var pending: String? = null
    private var startedAt = 0L

    fun start(callback: String): String {
        val random = ByteArray(32).also(SecureRandom()::nextBytes)
        val state = Base64.encodeToString(random, Base64.NO_WRAP or Base64.NO_PADDING or Base64.URL_SAFE)
        pending = state
        startedAt = SystemClock.elapsedRealtime()
        return "$callback?state=$state"
    }

    fun clear() {
        pending = null
    }

    fun accept(uri: Uri, callback: String): Boolean {
        if (uri.fragment != null || uri.toString().substringBefore('?') != callback) return false
        val flow = uri.getQueryParameters("flow").singleOrNull() ?: return false
        // Linking and reauthorization are handled by the existing API session-bound grant flows.
        if (flow != "login") return true
        val expected = pending ?: return false
        if (uri.getQueryParameters("state").singleOrNull() != expected ||
            SystemClock.elapsedRealtime() - startedAt !in 0L..600000L
        ) return false
        val codes = uri.getQueryParameters("code")
        val errors = uri.getQueryParameters("appleAuthError")
        if ((codes + errors).singleOrNull().isNullOrBlank()) return false
        clear()
        return true
    }
}
