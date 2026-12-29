package com.johnsontech.kanbantasker.navigation

import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.atomic.AtomicInteger

class AgendaClockObserverInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun resumeAfterMidnightRefreshesOnceAndPreservesTheObserverAcrossPause() {
        val lifecycleOwner = ClockTestLifecycleOwner()
        var now = ZonedDateTime.parse("2026-11-14T23:59:59-05:00[America/New_York]")
        val refreshes = AtomicInteger()
        compose.runOnIdle { lifecycleOwner.registry.currentState = Lifecycle.State.RESUMED }
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                AgendaClockObserver(onChanged = { refreshes.incrementAndGet() }, readClock = { now })
            }
        }
        compose.runOnIdle {
            assertEquals(0, refreshes.get())
            lifecycleOwner.registry.currentState = Lifecycle.State.CREATED
            now = now.plusDays(2)
            assertEquals(0, refreshes.get())
            lifecycleOwner.registry.currentState = Lifecycle.State.RESUMED
        }
        compose.runOnIdle {
            assertEquals(1, refreshes.get())
            lifecycleOwner.registry.currentState = Lifecycle.State.CREATED
            lifecycleOwner.registry.currentState = Lifecycle.State.RESUMED
        }
        compose.runOnIdle { assertEquals(1, refreshes.get()) }
    }

    @Test
    fun realEmulatorMidnightBroadcastRefreshesTheForegroundExactlyOnce() {
        // This acceptance test must never change a physical phone's clock.
        assumeTrue(InstrumentationRegistry.getArguments().getString("clockAcceptance") == "true")
        assumeTrue(Build.FINGERPRINT.contains("generic") || Build.MODEL.startsWith("sdk_gphone"))
        val originalAutoTime = shell("settings get global auto_time").trim()
        val originalTime = System.currentTimeMillis()
        val originalElapsed = SystemClock.elapsedRealtime()
        val date = LocalDate.now()
        val midnight =
            date
                .plusDays(1)
                .atStartOfDay(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        val refreshes = AtomicInteger()
        compose.setContent { AgendaClockObserver(onChanged = { refreshes.incrementAndGet() }) }
        compose.waitForIdle()
        try {
            shell("settings put global auto_time 0")
            shell("cmd alarm set-time ${midnight - 5_000}")
            assertTrue("The emulator must accept the test clock", System.currentTimeMillis() >= midnight - 5_000)
            assertTrue("The test starts before midnight", System.currentTimeMillis() < midnight)
            compose.waitUntil(timeoutMillis = 20_000) { refreshes.get() > 0 }
            compose.runOnIdle {
                assertEquals(date.plusDays(1), LocalDate.now())
                assertEquals(1, refreshes.get())
            }
        } finally {
            val restored = originalTime + SystemClock.elapsedRealtime() - originalElapsed
            shell("cmd alarm set-time $restored")
            if (originalAutoTime == "null") {
                shell("settings delete global auto_time")
            } else {
                shell("settings put global auto_time $originalAutoTime")
            }
        }
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor
            .AutoCloseInputStream(
                InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command),
            ).bufferedReader()
            .use { it.readText() }
}

private class ClockTestLifecycleOwner : LifecycleOwner {
    val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry
}
