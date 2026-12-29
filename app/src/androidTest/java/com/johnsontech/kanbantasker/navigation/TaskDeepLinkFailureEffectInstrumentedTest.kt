package com.johnsontech.kanbantasker.navigation

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.ui.IncomingTaskLinkCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class TaskDeepLinkFailureEffectInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun cancelledHostRetainsNoticeUntilReplacementHostDismissesIt() {
        val coordinator = IncomingTaskLinkCoordinator()
        coordinator.request(7, 9)
        coordinator.publish(requireNotNull(coordinator.begin()), Outcome.Failure(AppError.Access("private")), true)
        val original = requireNotNull(coordinator.failure.value)
        val mounted = mutableStateOf(true)
        val snackbar = SnackbarHostState()
        compose.setContent {
            val failure by coordinator.failure.collectAsState()
            if (mounted.value) TaskDeepLinkFailureEffect(failure, snackbar, coordinator::consumeFailure)
        }
        compose.waitUntil { snackbar.currentSnackbarData != null }
        compose.runOnIdle {
            assertEquals(original.message, snackbar.currentSnackbarData?.visuals?.message)
            mounted.value = false
        }
        compose.waitUntil { snackbar.currentSnackbarData == null }
        compose.runOnIdle {
            assertEquals(original, coordinator.failure.value)
            mounted.value = true
        }
        compose.waitUntil { snackbar.currentSnackbarData != null }
        compose.runOnIdle {
            assertNotNull(coordinator.failure.value)
            assertEquals(original.message, snackbar.currentSnackbarData?.visuals?.message)
            snackbar.currentSnackbarData?.dismiss()
        }
        compose.waitUntil { coordinator.failure.value == null }
        compose.runOnIdle { assertNull(snackbar.currentSnackbarData) }
    }
}
