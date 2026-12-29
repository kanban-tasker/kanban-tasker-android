package com.johnsontech.kanbantasker.ui

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.Workspace
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskDeepLinkResolverTest {
    @Test
    fun rateLimitedTaskLinkShowsWaitInsteadOfConnectionFailure() {
        assertEquals(
            "Please wait a moment, then try opening this task link again.",
            taskLinkFailureMessage(AppError.RateLimited(60_000)),
        )
    }

    @Test
    fun staleWorkspaceCacheRefreshesBeforeResolvingTask() =
        runTest {
            var selected = false
            var refreshes = 0

            val result =
                resolveTaskDeepLink(
                    request = 7 to 9,
                    selectWorkspace = {
                        if (selected) Outcome.Success(Unit) else Outcome.Failure(AppError.Validation("not cached"))
                    },
                    refreshWorkspaces = {
                        refreshes += 1
                        selected = true
                        Outcome.Success(emptyList())
                    },
                    findTask = { workspaceId, taskId ->
                        Outcome.Success(
                            KanbanTask(
                                id = taskId,
                                boardId = 8,
                                title = "Reminder",
                                category = "Scheduled",
                                workspaceId = workspaceId,
                            ),
                        )
                    },
                )

            assertEquals(Outcome.Success(AppTaskDeepLink(workspaceId = 7, boardId = 8, taskId = 9)), result)
            assertEquals(1, refreshes)
        }

    @Test
    fun missingWorkspaceFailsClosedAfterAuthoritativeRefresh() =
        runTest {
            var taskLookups = 0

            val result =
                resolveTaskDeepLink(
                    request = 7 to 9,
                    selectWorkspace = { Outcome.Failure(AppError.Validation("not available")) },
                    refreshWorkspaces = { Outcome.Success(emptyList<Workspace>()) },
                    findTask = { _, _ ->
                        taskLookups += 1
                        Outcome.Failure(AppError.Validation("must not run"))
                    },
                )

            assertTrue(result is Outcome.Failure)
            assertEquals(
                "This task or its workspace is no longer available to this account.",
                taskLinkFailureMessage((result as Outcome.Failure).error),
            )
            assertEquals(0, taskLookups)
        }

    @Test
    fun taskLookupFailureDoesNotEmitNavigation() =
        runTest {
            val result =
                resolveTaskDeepLink(
                    request = 7 to 9,
                    selectWorkspace = { Outcome.Success(Unit) },
                    refreshWorkspaces = { Outcome.Success(emptyList()) },
                    findTask = { _, _ -> Outcome.Failure(AppError.Network("temporarily unavailable")) },
                )

            assertEquals(Outcome.Failure(AppError.Network("temporarily unavailable")), result)
        }

    @Test
    fun workspaceRefreshFailureDoesNotBecomeAnUnavailableTarget() =
        runTest {
            val failure = Outcome.Failure(AppError.Network("private provider details"))
            val result =
                resolveTaskDeepLink(
                    request = 7 to 9,
                    selectWorkspace = { Outcome.Failure(AppError.Validation("not cached")) },
                    refreshWorkspaces = { failure },
                    findTask = { _, _ -> error("No task lookup after failed workspace refresh") },
                )
            assertEquals(failure, result)
            assertEquals(
                "Couldn't open this task. Check your connection and try opening the link again.",
                taskLinkFailureMessage((result as Outcome.Failure).error),
            )
        }

    @Test
    fun unavailableTaskReturnsFailureWithoutNavigation() =
        runTest {
            val result =
                resolveTaskDeepLink(
                    request = 7 to 9,
                    selectWorkspace = { Outcome.Success(Unit) },
                    refreshWorkspaces = { error("Cached authorized workspace does not need refresh") },
                    findTask = { _, _ -> Outcome.Failure(AppError.Access("private task details")) },
                )
            assertTrue(result is Outcome.Failure)
            assertEquals(
                "This task or its workspace is no longer available to this account.",
                taskLinkFailureMessage((result as Outcome.Failure).error),
            )
        }

    @Test
    fun selectionFailureAfterRefreshPreservesItsType() =
        runTest {
            var selections = 0
            val failure = Outcome.Failure(AppError.Storage("private storage diagnostics"))
            val result =
                resolveTaskDeepLink(
                    request = 7 to 9,
                    selectWorkspace = {
                        selections += 1
                        if (selections == 1) Outcome.Failure(AppError.Validation("not cached")) else failure
                    },
                    refreshWorkspaces = { Outcome.Success(emptyList()) },
                    findTask = { _, _ -> error("No task lookup after workspace selection failure") },
                )
            assertEquals(failure, result)
            assertEquals(2, selections)
            assertEquals(
                "Couldn't open this task. Check your connection and try opening the link again.",
                taskLinkFailureMessage((result as Outcome.Failure).error),
            )
        }

    @Test
    fun expiredSessionFeedbackIsActionableAndSanitized() {
        assertEquals(
            "Sign in again, then reopen this task link.",
            taskLinkFailureMessage(AppError.Authentication("private token diagnostics")),
        )
    }

    @Test
    fun missingTaskIsNotReportedAsAConnectionFailure() {
        assertEquals(
            "This task or its workspace is no longer available to this account.",
            taskLinkFailureMessage(AppError.NotFound("private resource diagnostics")),
        )
    }

    @Test
    fun featureAndConflictErrorsDoNotClaimTheTaskIsMissing() {
        assertEquals(
            "This task can't be opened with your current access. Check Account and try again.",
            taskLinkFailureMessage(AppError.FeatureDenied("private entitlement diagnostics")),
        )
        assertEquals(
            "This task couldn't be opened because its state changed. Try opening the link again.",
            taskLinkFailureMessage(AppError.Conflict("private conflict diagnostics")),
        )
    }
}
