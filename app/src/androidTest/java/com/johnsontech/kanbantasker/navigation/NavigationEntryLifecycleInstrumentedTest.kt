package com.johnsontech.kanbantasker.navigation

import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.johnsontech.kanbantasker.feature.shell.AppRoute
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicInteger

class NavigationEntryLifecycleInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun resetTracking() {
        EntryScopedViewModel.reset()
    }

    @Test
    fun appDecoratorsScopeViewModelsToEntriesAndClearPoppedRoutes() {
        val renderedInstances = ConcurrentHashMap<NavKey, Int>()
        lateinit var navigateToAccount: () -> Unit
        lateinit var popAccount: () -> Unit

        compose.setContent {
            val backStack = rememberNavBackStack(AppRoute.More)
            navigateToAccount = { backStack.add(AppRoute.AccountSettings) }
            popAccount = { backStack.removeAt(backStack.lastIndex) }
            NavDisplay(
                backStack = backStack,
                entryDecorators = rememberAppNavigationEntryDecorators(),
                entryProvider = { route ->
                    NavEntry(route) {
                        val model = viewModel<EntryScopedViewModel>()
                        SideEffect { renderedInstances[route] = model.instanceId }
                        Text(route.toString())
                    }
                },
            )
        }

        compose.waitUntil(timeoutMillis = LIFECYCLE_TIMEOUT_MILLIS) {
            renderedInstances.containsKey(AppRoute.More)
        }
        val rootInstance = renderedInstances.getValue(AppRoute.More)

        compose.runOnIdle(navigateToAccount)
        compose.waitUntil(timeoutMillis = LIFECYCLE_TIMEOUT_MILLIS) {
            renderedInstances.containsKey(AppRoute.AccountSettings)
        }
        val firstAccountInstance = renderedInstances.getValue(AppRoute.AccountSettings)
        assertNotEquals(rootInstance, firstAccountInstance)

        compose.runOnIdle(popAccount)
        compose.waitUntil(timeoutMillis = LIFECYCLE_TIMEOUT_MILLIS) {
            firstAccountInstance in EntryScopedViewModel.clearedInstanceIds
        }
        assertFalse(rootInstance in EntryScopedViewModel.clearedInstanceIds)

        compose.runOnIdle(navigateToAccount)
        compose.waitUntil(timeoutMillis = LIFECYCLE_TIMEOUT_MILLIS) {
            renderedInstances[AppRoute.AccountSettings]?.let { it != firstAccountInstance } == true
        }
        val secondAccountInstance = renderedInstances.getValue(AppRoute.AccountSettings)

        assertNotEquals(firstAccountInstance, secondAccountInstance)
        assertTrue(firstAccountInstance in EntryScopedViewModel.clearedInstanceIds)
        assertFalse(rootInstance in EntryScopedViewModel.clearedInstanceIds)
    }

    class EntryScopedViewModel : ViewModel() {
        val instanceId: Int = nextInstanceId.incrementAndGet()

        override fun onCleared() {
            clearedInstanceIds += instanceId
        }

        companion object {
            private val nextInstanceId = AtomicInteger()
            val clearedInstanceIds = CopyOnWriteArraySet<Int>()

            fun reset() {
                nextInstanceId.set(0)
                clearedInstanceIds.clear()
            }
        }
    }

    private companion object {
        const val LIFECYCLE_TIMEOUT_MILLIS = 15_000L
    }
}
