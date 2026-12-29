package com.johnsontech.kanbantasker.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.TodayPageRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.QualifiedTaskIdentity
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import com.johnsontech.kanbantasker.core.model.TodayPageOrder
import com.johnsontech.kanbantasker.core.model.TodayPageQuery
import com.johnsontech.kanbantasker.core.model.TodayPageRead
import com.johnsontech.kanbantasker.core.model.WidgetTaskSummary
import com.johnsontech.kanbantasker.session.WorkspaceBootstrapper
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

enum class TodayWidgetRefreshResult {
    UPDATED,
    SIGNED_OUT,
    LOCKED,
    RETRY,
}

interface TodayWidgetUpdater {
    suspend fun update()
}

@Singleton
class GlanceTodayWidgetUpdater
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : TodayWidgetUpdater {
        override suspend fun update() {
            TodayWidget().updateAll(context)
        }
    }

@Singleton
class TodayWidgetRefresher
    @Inject
    @Suppress("LongParameterList")
    constructor(
        private val session: SessionRepository,
        private val access: AccessRepository,
        private val workspaces: WorkspaceRepository,
        private val agenda: TodayPageRepository,
        private val stateWriter: WidgetStateWriter,
        private val updater: TodayWidgetUpdater,
        private val scheduler: TodayWidgetScheduler,
        private val bootstrapper: WorkspaceBootstrapper? = null,
    ) {
        suspend fun refresh(): TodayWidgetRefreshResult {
            session.restore()
            if (session.state.value is SessionState.Locked) session.refresh()
            return when (val sessionState = session.state.value) {
                SessionState.SignedOut -> publishSignedOut()
                is SessionState.Authenticated -> refreshAuthenticated(sessionState.user)
                is SessionState.Locked, SessionState.Restoring -> publishUnavailable(TodayWidgetRefreshResult.RETRY)
            }
        }

        private suspend fun refreshAuthenticated(user: AuthUser): TodayWidgetRefreshResult {
            val accessResult = access.refreshWorkspaceAccess()
            if (accessResult is Outcome.Failure) return handleAccessFailure()
            if (!ownsAccount(user.id) || access.state.value !is AccessState.Granted) {
                return publishUnavailable(TodayWidgetRefreshResult.RETRY)
            }
            val workspaceResult = bootstrapper?.prepare(allowCreate = false) ?: workspaces.refresh()
            return when (workspaceResult) {
                is Outcome.Failure -> handleDataFailure()
                is Outcome.Success -> refreshSelectedAgenda(user.id)
            }
        }

        private suspend fun refreshSelectedAgenda(accountId: Int): TodayWidgetRefreshResult {
            val workspaceId = workspaces.selectedWorkspaceId.value
            return if (workspaceId == null) {
                publishUnavailable(TodayWidgetRefreshResult.RETRY)
            } else {
                refreshAgenda(accountId, workspaceId)
            }
        }

        private suspend fun refreshAgenda(
            accountId: Int,
            workspaceId: Int,
        ): TodayWidgetRefreshResult {
            val sessionGeneration = session.generation
            val accessGeneration = access.generation
            val current = {
                ownsAuthority(accountId, workspaceId) && ownsGeneration(sessionGeneration, accessGeneration)
            }
            val query =
                TodayPageQuery(
                    AgendaScope.CURRENT,
                    workspaceId,
                    LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime(),
                    TodayPageOrder.WIDGET,
                )
            val first = agenda.read(query)
            if (!current()) return publishUnavailable(TodayWidgetRefreshResult.RETRY)
            val result = if (first is Outcome.Success && first.value == TodayPageRead.Changed) agenda.read(query) else first
            return when (result) {
                is Outcome.Failure -> handleDataFailure()
                is Outcome.Success -> {
                    val snapshot = widgetAgendaSnapshot(result.value, workspaceId)
                    if (!current() || snapshot == null) {
                        publishUnavailable(TodayWidgetRefreshResult.RETRY)
                    } else {
                        val deadline =
                            stateWriter.available(
                                dueToday = snapshot.dueToday,
                                overdue = snapshot.overdue,
                                tasks = snapshot.tasks,
                            )
                        scheduler.scheduleExpiration(deadline)
                        updater.update()
                        TodayWidgetRefreshResult.UPDATED
                    }
                }
            }
        }

        private suspend fun handleAccessFailure(): TodayWidgetRefreshResult =
            when {
                session.state.value is SessionState.SignedOut -> publishSignedOut()
                access.state.value is AccessState.Denied -> publishUnavailable(TodayWidgetRefreshResult.LOCKED)
                else -> publishUnavailable(TodayWidgetRefreshResult.RETRY)
            }

        private suspend fun handleDataFailure(): TodayWidgetRefreshResult =
            if (session.state.value is SessionState.SignedOut) {
                publishSignedOut()
            } else {
                publishUnavailable(TodayWidgetRefreshResult.RETRY)
            }

        private fun ownsAccount(accountId: Int): Boolean = (session.state.value as? SessionState.Authenticated)?.user?.id == accountId

        private fun ownsGeneration(
            sessionGeneration: Long,
            accessGeneration: Long,
        ): Boolean = session.generation == sessionGeneration && access.generation == accessGeneration

        private fun ownsAuthority(
            accountId: Int,
            workspaceId: Int?,
        ): Boolean =
            ownsAccount(accountId) &&
                access.state.value is AccessState.Granted &&
                workspaces.selectedWorkspaceId.value == workspaceId

        private suspend fun publishSignedOut(): TodayWidgetRefreshResult {
            stateWriter.signedOut()
            scheduler.cancelExpiration()
            updater.update()
            return TodayWidgetRefreshResult.SIGNED_OUT
        }

        private suspend fun publishUnavailable(result: TodayWidgetRefreshResult): TodayWidgetRefreshResult {
            // A read started before logout must not replace the sign-in state with
            // a retry prompt or schedule more authenticated work.
            if (session.state.value is SessionState.SignedOut) return publishSignedOut()
            stateWriter.unavailable()
            scheduler.cancelExpiration()
            updater.update()
            return result
        }
    }

internal data class WidgetAgendaSnapshot(
    val dueToday: Int,
    val overdue: Int,
    val tasks: List<WidgetTaskSummary>,
)

internal fun widgetAgendaSnapshot(
    read: TodayPageRead,
    selectedWorkspaceId: Int,
): WidgetAgendaSnapshot? =
    when (read) {
        is TodayPageRead.Paged ->
            WidgetAgendaSnapshot(
                read.summary.dueTodayCount,
                read.summary.overdueCount,
                widgetTaskSummaries(read.overdue.items + read.due.items, selectedWorkspaceId),
            )
        TodayPageRead.Changed -> null
    }

internal fun widgetAgendaSnapshot(
    agenda: TodayAgenda,
    selectedWorkspaceId: Int,
): WidgetAgendaSnapshot {
    val overdue = agenda.overdue.filter { it.id > 0 }.distinctBy { it.widgetIdentity(selectedWorkspaceId) }
    val overdueIdentities = overdue.mapTo(mutableSetOf()) { it.widgetIdentity(selectedWorkspaceId) }
    val dueToday =
        agenda.dueToday
            .filter { it.id > 0 }
            .distinctBy { it.widgetIdentity(selectedWorkspaceId) }
            .filterNot { it.widgetIdentity(selectedWorkspaceId) in overdueIdentities }
    val tasks = widgetTaskSummaries(overdue.sortedWith(WIDGET_TASK_ORDER) + dueToday.sortedWith(WIDGET_TASK_ORDER), selectedWorkspaceId)
    return WidgetAgendaSnapshot(dueToday = dueToday.size, overdue = overdue.size, tasks = tasks)
}

private fun widgetTaskSummaries(
    tasks: List<com.johnsontech.kanbantasker.core.model.KanbanTask>,
    selectedWorkspaceId: Int,
): List<WidgetTaskSummary> =
    tasks
        .asSequence()
        .filter { it.id > 0 && it.boardId > 0 }
        .distinctBy { it.widgetIdentity(selectedWorkspaceId) }
        .take(5)
        .map { task ->
            WidgetTaskSummary(
                identity =
                    QualifiedTaskIdentity(
                        workspaceId = task.workspaceId ?: selectedWorkspaceId,
                        boardId = task.boardId,
                        taskId = task.id,
                    ),
                title = task.title,
                dueAt = task.dueAt,
                priority = task.effectivePriority,
                completedChecklistCount = task.effectiveCompletedChecklistCount,
                checklistCount = task.effectiveChecklistCount,
            )
        }.toList()

private fun com.johnsontech.kanbantasker.core.model.KanbanTask.widgetIdentity(selectedWorkspaceId: Int): Pair<Int, Int> =
    (workspaceId ?: selectedWorkspaceId) to id

private val WIDGET_TASK_ORDER =
    compareBy<com.johnsontech.kanbantasker.core.model.KanbanTask> { it.dueAt }
        .thenBy { it.effectivePriority.rank }
        .thenBy { it.title.lowercase() }
