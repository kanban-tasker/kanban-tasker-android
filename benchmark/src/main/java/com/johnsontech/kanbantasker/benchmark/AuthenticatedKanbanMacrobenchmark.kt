package com.johnsontech.kanbantasker.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.johnsontech.kanbantasker.benchmark.CriticalUserJourneys.authenticatedFixture
import com.johnsontech.kanbantasker.benchmark.CriticalUserJourneys.dragFixtureTask
import com.johnsontech.kanbantasker.benchmark.CriticalUserJourneys.expandCompactColumn
import com.johnsontech.kanbantasker.benchmark.CriticalUserJourneys.openAndScrollScheduler
import com.johnsontech.kanbantasker.benchmark.CriticalUserJourneys.openFixtureBoard
import com.johnsontech.kanbantasker.benchmark.CriticalUserJourneys.openFixtureTask
import com.johnsontech.kanbantasker.benchmark.CriticalUserJourneys.scrollBoard
import com.johnsontech.kanbantasker.benchmark.CriticalUserJourneys.startAndRequireAuthenticatedShell
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AuthenticatedKanbanMacrobenchmark {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun boardLoadingAndScrolling() =
        authenticatedMeasure {
            openFixtureBoard(it)
            scrollBoard()
        }

    @Test
    fun crossColumnDrag() =
        authenticatedMeasure {
            openFixtureBoard(it)
            dragFixtureTask(it)
        }

    @Test
    fun compactColumnExpansion() =
        authenticatedMeasure {
            openFixtureBoard(it)
            expandCompactColumn()
        }

    @Test
    fun taskEditorOpening() =
        authenticatedMeasure {
            openFixtureBoard(it)
            openFixtureTask(it)
        }

    @Test
    fun schedulerScrolling() =
        authenticatedMeasure {
            openAndScrollScheduler()
        }

    private fun authenticatedMeasure(journey: androidx.benchmark.macro.MacrobenchmarkScope.(AuthenticatedBenchmarkFixture) -> Unit) {
        val fixture = authenticatedFixture()
        rule.measureRepeated(
            packageName = fixture.packageName,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            iterations = 5,
            setupBlock = { startAndRequireAuthenticatedShell() },
        ) {
            journey(fixture)
        }
    }
}
