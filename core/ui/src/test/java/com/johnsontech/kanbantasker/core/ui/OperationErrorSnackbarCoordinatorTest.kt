package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class OperationErrorSnackbarCoordinatorTest {
    @Test
    fun `cancellation consumes the captured error without performing its action`() =
        runTest {
            val error = AppError.Network("Offline")
            val showing = CompletableDeferred<Unit>()
            val consumed = mutableListOf<AppError>()
            val actions = mutableListOf<OperationErrorAction>()
            val job =
                launch {
                    coordinateOperationErrorSnackbar(
                        error = error,
                        showSnackbar = {
                            showing.complete(Unit)
                            awaitCancellation()
                        },
                        performAction = actions::add,
                        onConsumed = consumed::add,
                    )
                }

            showing.await()
            job.cancelAndJoin()

            assertEquals(listOf(error), consumed)
            assertEquals(emptyList<OperationErrorAction>(), actions)
        }

    @Test
    fun `action result dispatches only the action belonging to the captured error`() =
        runTest {
            val error = AppError.FeatureDenied("Upgrade", "max_boards", "limited")
            val consumed = mutableListOf<AppError>()
            val actions = mutableListOf<OperationErrorAction>()

            coordinateOperationErrorSnackbar(
                error = error,
                showSnackbar = { true },
                performAction = actions::add,
                onConsumed = consumed::add,
            )

            assertEquals(listOf(OperationErrorAction.VIEW_PLANS), actions)
            assertEquals(listOf(error), consumed)
        }
}
