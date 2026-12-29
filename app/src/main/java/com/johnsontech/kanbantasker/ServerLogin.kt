package com.johnsontech.kanbantasker

import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import androidx.lifecycle.ViewModel
import java.security.MessageDigest
import java.security.SecureRandom

// Deliberately memory-only. After process death, start a fresh browser login.
class ServerLogin : ViewModel() {
    private data class Pending(val state: String, val verifier: String, val started: Long)

    private var pending: Pending? = null

    private fun encode(data: ByteArray) =
        Base64.encodeToString(data, Base64.NO_WRAP or Base64.NO_PADDING or Base64.URL_SAFE)

    fun start(): Uri {
        val random = SecureRandom()
        fun nonce() = encode(ByteArray(32).also(random::nextBytes))
        val request = Pending(nonce(), nonce(), SystemClock.elapsedRealtime())
        pending = request
        val challenge = encode(MessageDigest.getInstance("SHA-256").digest(request.verifier.toByteArray()))
        return Uri.parse(BuildConfig.API_BASE_URL + "signin/native").buildUpon()
            .appendQueryParameter("platform", "android")
            .appendQueryParameter("state", request.state)
            .appendQueryParameter("challenge", challenge)
            .build()
    }

    fun complete(uri: Uri): String? {
        val request = pending ?: return null
        if (uri.scheme != "boards-android" || uri.encodedAuthority != "auth" ||
            uri.encodedPath != "/callback" || uri.fragment != null ||
            uri.getQueryParameters("state").singleOrNull() != request.state ||
            SystemClock.elapsedRealtime() - request.started !in 0L..600000L
        ) return null
        val ticket = uri.getQueryParameters("ticket").singleOrNull() ?: return null
        if (!Regex("[A-Za-z0-9_-]{20,1900}").matches(ticket)) return null
        pending = null
        return "native.$ticket." + request.verifier
    }
}
