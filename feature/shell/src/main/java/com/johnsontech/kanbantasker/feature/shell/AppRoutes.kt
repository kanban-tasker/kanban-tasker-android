package com.johnsontech.kanbantasker.feature.shell

import androidx.navigation3.runtime.NavKey
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KoraResponseReport
import kotlinx.serialization.Serializable

@Serializable
sealed interface AppRoute : NavKey {
    @Serializable data object Today : AppRoute

    @Serializable data object Boards : AppRoute

    @Serializable data object MyPlate : AppRoute

    @Serializable data object Calendar : AppRoute

    @Serializable data object Scheduler : AppRoute

    @Serializable data object More : AppRoute

    @Serializable data object Workspaces : AppRoute

    @Serializable data object Lists : AppRoute

    @Serializable data object Integrations : AppRoute

    @Serializable data object Kora : AppRoute

    @Serializable data object KoraNew : AppRoute

    @Serializable data class KoraConversation(
        val conversationId: Long,
    ) : AppRoute

    @Serializable data object Billing : AppRoute

    @Serializable data object AccountSettings : AppRoute

    @Serializable data object Feedback : AppRoute

    @Serializable data class ReportKoraResponse(
        val report: KoraResponseReport,
    ) : AppRoute

    @Serializable data object DeleteAccount : AppRoute

    @Serializable data class Board(
        val workspaceId: Int,
        val boardId: Int,
    ) : AppRoute

    @Serializable data class Tags(
        val workspaceId: Int,
        val boardId: Int,
    ) : AppRoute

    @Serializable data class TaskEditor(
        val workspaceId: Int,
        val boardId: Int,
        val taskId: Int? = null,
        val category: String? = null,
        val initialStartAt: InstantValue? = null,
        val initialEndAt: InstantValue? = null,
    ) : AppRoute
}

enum class TopLevelDestination(
    val label: String,
) {
    TODAY("Today"),
    BOARDS("Boards"),
    MY_PLATE("My Plate"),
    CALENDAR("Calendar"),
    SCHEDULER("Scheduler"),
    MORE("More"),
    ;

    fun route(): AppRoute =
        when (this) {
            TODAY -> AppRoute.Today
            BOARDS -> AppRoute.Boards
            MY_PLATE -> AppRoute.MyPlate
            CALENDAR -> AppRoute.Calendar
            SCHEDULER -> AppRoute.Scheduler
            MORE -> AppRoute.More
        }
}

fun AppRoute.topLevelDestination(): TopLevelDestination? =
    when (this) {
        AppRoute.Today -> TopLevelDestination.TODAY
        AppRoute.Boards -> TopLevelDestination.BOARDS
        AppRoute.MyPlate -> TopLevelDestination.MY_PLATE
        AppRoute.Calendar -> TopLevelDestination.CALENDAR
        AppRoute.Scheduler -> TopLevelDestination.SCHEDULER
        AppRoute.More -> TopLevelDestination.MORE
        else -> null
    }

fun topLevelDestinations(compact: Boolean): List<TopLevelDestination> =
    TopLevelDestination.entries.filter { !compact || it != TopLevelDestination.SCHEDULER }

fun TopLevelDestination.navigationSelection(compact: Boolean): TopLevelDestination =
    if (compact && this == TopLevelDestination.SCHEDULER) TopLevelDestination.MORE else this
