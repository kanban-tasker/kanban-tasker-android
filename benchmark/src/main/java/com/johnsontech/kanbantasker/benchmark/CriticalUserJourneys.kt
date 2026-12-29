package com.johnsontech.kanbantasker.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until

@Suppress("TooManyFunctions")
internal object CriticalUserJourneys {
    fun targetPackageName(): String =
        arguments()
            .getString(PACKAGE_ARGUMENT)
            ?.takeIf(String::isNotBlank)
            ?: PRODUCTION_PACKAGE

    fun authenticatedFixture(): AuthenticatedBenchmarkFixture {
        val arguments = arguments()
        check(arguments.getString(AUTHENTICATED_ARGUMENT).toBoolean()) {
            "Authenticated benchmarks are disabled. Supply -e $AUTHENTICATED_ARGUMENT true with a dedicated staging fixture."
        }
        return AuthenticatedBenchmarkFixture(
            packageName = targetPackageName(),
            boardName = arguments.required(BOARD_ARGUMENT),
            taskTitle = arguments.required(TASK_ARGUMENT),
            targetColumn = arguments.required(TARGET_COLUMN_ARGUMENT),
        )
    }

    fun MacrobenchmarkScope.startAndRequireSignedOut() {
        pressHome()
        startActivityAndWait()
        check(device.wait(Until.hasObject(By.text("Continue with Microsoft")), TIMEOUT_MILLIS)) {
            "Expected the deterministic signed-out startup surface, but Microsoft sign-in was not visible."
        }
        check(device.hasObject(By.text("Continue with Apple"))) {
            "Expected the deterministic signed-out startup surface, but Apple sign-in was not visible."
        }
    }

    fun MacrobenchmarkScope.startAndRequireAuthenticatedShell() {
        killProcess()
        pressHome()
        startActivityAndWait()
        requireObject(By.text("Today"), "authenticated Today shell")
    }

    fun MacrobenchmarkScope.openFixtureBoard(fixture: AuthenticatedBenchmarkFixture) {
        requireObject(By.text("Boards"), "Boards navigation destination").click()
        requireObject(By.text(fixture.boardName), "fixture board '${fixture.boardName}'").click()
        requireObject(By.text(fixture.taskTitle), "fixture task '${fixture.taskTitle}'")
    }

    fun MacrobenchmarkScope.scrollBoard() {
        requireScrollable("Kanban board").fling(Direction.DOWN)
        device.waitForIdle()
    }

    fun MacrobenchmarkScope.dragFixtureTask(fixture: AuthenticatedBenchmarkFixture) {
        val task = requireObject(By.text(fixture.taskTitle), "fixture task '${fixture.taskTitle}'")
        val target = requireObject(By.text(fixture.targetColumn), "target column '${fixture.targetColumn}'")
        task.drag(target.visibleCenter, DRAG_STEPS)
        device.waitForIdle()
    }

    fun MacrobenchmarkScope.expandCompactColumn() {
        requireObject(By.textContains("Show all"), "compact board Show all action").click()
        device.waitForIdle()
    }

    fun MacrobenchmarkScope.openFixtureTask(fixture: AuthenticatedBenchmarkFixture) {
        requireObject(By.text(fixture.taskTitle), "fixture task '${fixture.taskTitle}'").click()
        requireObject(By.text("Save task"), "task editor")
    }

    fun MacrobenchmarkScope.openAndScrollScheduler() {
        requireObject(By.text("Calendar"), "Calendar navigation destination").click()
        requireObject(By.text("Calendar"), "Calendar screen")
        requireScrollable("scheduler").fling(Direction.DOWN)
        device.waitForIdle()
    }

    private fun MacrobenchmarkScope.requireScrollable(label: String): UiObject2 =
        requireObject(By.scrollable(true), "$label scroll container")

    private fun MacrobenchmarkScope.requireObject(
        selector: BySelector,
        label: String,
    ): UiObject2 =
        device.wait(Until.findObject(selector), TIMEOUT_MILLIS)
            ?: error("Required $label was not found; the benchmark fixture or app state is invalid.")

    private fun arguments() = InstrumentationRegistry.getArguments()

    private fun android.os.Bundle.required(name: String): String =
        getString(name)
            ?.takeIf(String::isNotBlank)
            ?: error("Missing required authenticated benchmark argument: -e $name <value>.")

    private const val PRODUCTION_PACKAGE = "com.johnsontech.kanbantasker"
    private const val PACKAGE_ARGUMENT = "kanban.benchmark.packageName"
    private const val AUTHENTICATED_ARGUMENT = "kanban.benchmark.authenticatedFixture"
    private const val BOARD_ARGUMENT = "kanban.benchmark.boardName"
    private const val TASK_ARGUMENT = "kanban.benchmark.taskTitle"
    private const val TARGET_COLUMN_ARGUMENT = "kanban.benchmark.targetColumn"
    private const val TIMEOUT_MILLIS = 10_000L
    private const val DRAG_STEPS = 80
}

internal data class AuthenticatedBenchmarkFixture(
    val packageName: String,
    val boardName: String,
    val taskTitle: String,
    val targetColumn: String,
)
