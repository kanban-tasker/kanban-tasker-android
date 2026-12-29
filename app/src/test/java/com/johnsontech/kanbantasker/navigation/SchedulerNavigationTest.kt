package com.johnsontech.kanbantasker.navigation

import androidx.navigation3.runtime.NavKey
import com.johnsontech.kanbantasker.feature.shell.AppRoute
import com.johnsontech.kanbantasker.feature.shell.TopLevelDestination
import com.johnsontech.kanbantasker.feature.shell.navigationSelection
import com.johnsontech.kanbantasker.feature.shell.topLevelDestination
import com.johnsontech.kanbantasker.feature.shell.topLevelDestinations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SchedulerNavigationTest {
    @Test
    fun phoneKeepsFiveDestinationsAndIdentifiesSchedulerUnderMore() {
        assertEquals(5, topLevelDestinations(compact = true).size)
        assertFalse(TopLevelDestination.SCHEDULER in topLevelDestinations(compact = true))
        assertEquals(TopLevelDestination.MORE, TopLevelDestination.SCHEDULER.navigationSelection(compact = true))
    }

    @Test
    fun tabletExposesSchedulerDirectlyWithoutChangingItsRouteWhenResized() {
        assertEquals(6, topLevelDestinations(compact = false).size)
        assertTrue(TopLevelDestination.SCHEDULER in topLevelDestinations(compact = false))
        assertEquals(AppRoute.Scheduler, TopLevelDestination.SCHEDULER.route())
        assertEquals(TopLevelDestination.SCHEDULER, AppRoute.Scheduler.topLevelDestination())
        assertEquals(TopLevelDestination.SCHEDULER, TopLevelDestination.SCHEDULER.navigationSelection(compact = false))
    }

    @Test
    fun schedulerKeepsItsOriginAndTaskEditorBackReturnsToScheduler() {
        listOf(AppRoute.Calendar, AppRoute.More).forEach { origin ->
            val stack: MutableList<NavKey> = mutableListOf(origin)
            repeat(2) { stack.navigateToSingleDestination(AppRoute.Scheduler) }
            stack.add(AppRoute.TaskEditor(1, 2, 3))
            stack.popNavigationDestination()
            assertEquals(listOf(origin, AppRoute.Scheduler), stack)
            stack.popNavigationDestination()
            assertEquals(listOf(origin), stack)
        }
    }
}
