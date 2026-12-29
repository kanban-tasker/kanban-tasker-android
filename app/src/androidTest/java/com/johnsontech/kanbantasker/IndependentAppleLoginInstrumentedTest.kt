package com.johnsontech.kanbantasker

import android.net.Uri
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IndependentAppleLoginInstrumentedTest {
    private val url = "https://boards.example.invalid/mobile/callback"
    private val login = IndependentAppleLogin()

    @Test
    fun onlyOutstandingLoginCanCompleteOnceAtExactOrigin() {
        val stale = login.start(url)
        val current = login.start(url)
        val success = "$current&flow=login&code=test"
        assertTrue(current.substringAfter("state=").matches(Regex("[A-Za-z0-9_-]{43}")))
        listOf(
            "$stale&flow=login&code=test",
            "$url?flow=login&code=test",
            "$success&state=another",
            "$success&code=another",
            "$success&appleAuthError=cancelled",
            "$success#fragment",
            success.replace("https:", "http:"),
            success.replace("boards.", "user@boards."),
            success.replace("boards.", "other."),
            success.replace("callback", "callback/"),
        ).forEach { assertFalse(login.accept(Uri.parse(it), url)) }
        assertTrue(login.accept(Uri.parse(success), url))
        assertFalse(login.accept(Uri.parse(success), url))
    }

    @Test
    fun cancellationAndProcessLossDoNotReusePendingSignIn() {
        val start = login.start(url)
        assertFalse(IndependentAppleLogin().accept(Uri.parse("$start&flow=login&code=test"), url))
        assertTrue(login.accept(Uri.parse("$start&flow=login&appleAuthError=cancelled"), url))
        assertFalse(login.accept(Uri.parse("$start&flow=login&code=test"), url))
    }
}
