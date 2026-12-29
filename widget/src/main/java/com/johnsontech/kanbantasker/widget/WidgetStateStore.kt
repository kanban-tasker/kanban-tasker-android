package com.johnsontech.kanbantasker.widget

import android.content.Context
import android.content.SharedPreferences
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.Priority
import com.johnsontech.kanbantasker.core.model.QualifiedTaskIdentity
import com.johnsontech.kanbantasker.core.model.WidgetTaskSummary
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

interface WidgetStateWriter {
    fun signedOut()

    fun unavailable()

    fun available(
        dueToday: Int,
        overdue: Int,
        tasks: List<WidgetTaskSummary> = emptyList(),
    ): Long

    fun invalidateIfExpired(): WidgetExpiration
}

sealed interface WidgetExpiration {
    data object Invalidated : WidgetExpiration

    data object NotScheduled : WidgetExpiration

    data class Fresh(
        val deadlineMillis: Long,
    ) : WidgetExpiration
}

@Singleton
class WidgetStateStore internal constructor(
    private val persistence: WidgetStatePersistence,
    private val clock: Clock,
) : WidgetStateWriter {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(
        SharedPreferencesWidgetStatePersistence(context),
        Clock.systemUTC(),
    )

    override fun signedOut() {
        persistence.write(StoredWidgetState(STATE_SIGNED_OUT))
    }

    override fun unavailable() {
        persistence.write(StoredWidgetState(STATE_UNAVAILABLE))
    }

    override fun available(
        dueToday: Int,
        overdue: Int,
        tasks: List<WidgetTaskSummary>,
    ): Long {
        val validatedAt = clock.millis()
        persistence.write(
            StoredWidgetState(
                state = STATE_AVAILABLE,
                dueToday = dueToday.coerceAtLeast(0),
                overdue = overdue.coerceAtLeast(0),
                validatedAt = validatedAt,
                tasks =
                    tasks
                        .asSequence()
                        .mapNotNull(WidgetTaskSummary::toStoredOrNull)
                        .distinctBy { Triple(it.workspaceId, it.boardId, it.taskId) }
                        .take(MAX_WIDGET_TASKS)
                        .toList(),
            ),
        )
        return validatedAt + MAX_AGE_MILLIS
    }

    fun read(): WidgetState {
        val stored = persistence.read()
        if (stored.state == STATE_AVAILABLE && isExpired(stored)) {
            unavailable()
            return WidgetState.Unavailable
        }
        return stored.toWidgetState()
    }

    /** Glance keeps compositions alive across updateAll, so snapshots must remain observable. */
    fun observe(): Flow<WidgetState> =
        callbackFlow {
            // Queue invalidations only. A single downstream reader prevents an old initial
            // snapshot from overtaking a sign-out callback on another thread.
            val stop = persistence.observe { trySend(Unit) }
            trySend(Unit)
            awaitClose { stop() }
        }.conflate().map { read() }.distinctUntilChanged()

    override fun invalidateIfExpired(): WidgetExpiration {
        val stored = persistence.read()
        if (stored.state != STATE_AVAILABLE) return WidgetExpiration.NotScheduled
        val deadline = stored.validatedAt + MAX_AGE_MILLIS
        if (clock.millis() < deadline) return WidgetExpiration.Fresh(deadline)
        unavailable()
        return WidgetExpiration.Invalidated
    }

    private fun isExpired(stored: StoredWidgetState): Boolean =
        stored.validatedAt <= 0L || clock.millis() >= stored.validatedAt + MAX_AGE_MILLIS

    companion object {
        const val MAX_AGE_MILLIS = 15 * 60 * 1_000L
        private const val STATE_AVAILABLE = "available"
        private const val STATE_SIGNED_OUT = "signed_out"
        private const val STATE_UNAVAILABLE = "unavailable"
    }
}

internal data class StoredWidgetState(
    val state: String,
    val dueToday: Int = 0,
    val overdue: Int = 0,
    val validatedAt: Long = 0,
    val tasks: List<StoredWidgetTask> = emptyList(),
) {
    fun toWidgetState(): WidgetState =
        when (state) {
            "available" -> WidgetState.Available(dueToday, overdue, tasks.map(StoredWidgetTask::toModel))
            "unavailable" -> WidgetState.Unavailable
            else -> WidgetState.SignedOut
        }
}

internal data class StoredWidgetTask(
    val workspaceId: Int,
    val boardId: Int,
    val taskId: Int,
    val title: String,
    val dueAtEpochMillis: Long?,
    val priority: String,
    val completedChecklistCount: Int,
    val checklistCount: Int,
) {
    fun toModel(): WidgetTaskSummary =
        WidgetTaskSummary(
            identity = QualifiedTaskIdentity(workspaceId, boardId, taskId),
            title = title,
            dueAt = dueAtEpochMillis?.let { InstantValue(Instant.ofEpochMilli(it)) },
            priority = Priority.from(priority),
            completedChecklistCount = completedChecklistCount,
            checklistCount = checklistCount,
        )
}

private fun WidgetTaskSummary.toStoredOrNull(): StoredWidgetTask? {
    val safeTitle = title.trim().take(MAX_WIDGET_TITLE_LENGTH)
    if (!hasValidIdentity(identity.workspaceId, identity.boardId, identity.taskId) || safeTitle.isBlank()) return null
    val safeChecklistCount = checklistCount.coerceAtLeast(0)
    return StoredWidgetTask(
        workspaceId = identity.workspaceId,
        boardId = identity.boardId,
        taskId = identity.taskId,
        title = safeTitle,
        dueAtEpochMillis = dueAt?.value?.toEpochMilli(),
        priority = priority.wireValue,
        completedChecklistCount = completedChecklistCount.coerceIn(0, safeChecklistCount),
        checklistCount = safeChecklistCount,
    )
}

internal interface WidgetStatePersistence {
    fun read(): StoredWidgetState

    fun write(state: StoredWidgetState)

    fun observe(changed: () -> Unit): () -> Unit
}

private class SharedPreferencesWidgetStatePersistence(
    context: Context,
) : WidgetStatePersistence {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    override fun observe(changed: () -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> changed() }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        return { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    override fun read(): StoredWidgetState =
        StoredWidgetState(
            state = preferences.getString(STATE, null) ?: "signed_out",
            dueToday = preferences.getInt(DUE, 0),
            overdue = preferences.getInt(OVERDUE, 0),
            validatedAt = preferences.getLong(VALIDATED_AT, 0),
            tasks = readTasks(),
        )

    override fun write(state: StoredWidgetState) {
        val editor =
            preferences
                .edit()
                .clear()
                .putString(STATE, state.state)
                .putInt(DUE, state.dueToday)
                .putInt(OVERDUE, state.overdue)
                .putLong(VALIDATED_AT, state.validatedAt)
        state.tasks.take(MAX_WIDGET_TASKS).forEachIndexed { index, task ->
            editor
                .putInt(taskKey(index, "workspace"), task.workspaceId)
                .putInt(taskKey(index, "board"), task.boardId)
                .putInt(taskKey(index, "task"), task.taskId)
                .putString(taskKey(index, "title"), task.title)
                .putString(taskKey(index, "priority"), task.priority)
                .putInt(taskKey(index, "checklist_complete"), task.completedChecklistCount)
                .putInt(taskKey(index, "checklist_total"), task.checklistCount)
            task.dueAtEpochMillis?.let { editor.putLong(taskKey(index, "due"), it) }
        }
        editor.putInt(TASK_COUNT, state.tasks.take(MAX_WIDGET_TASKS).size).commit()
    }

    private fun readTasks(): List<StoredWidgetTask> =
        (0 until preferences.getInt(TASK_COUNT, 0).coerceIn(0, MAX_WIDGET_TASKS)).mapNotNull { index ->
            val workspaceId = preferences.getInt(taskKey(index, "workspace"), 0)
            val boardId = preferences.getInt(taskKey(index, "board"), 0)
            val taskId = preferences.getInt(taskKey(index, "task"), 0)
            val title = preferences.getString(taskKey(index, "title"), null)
            if (!hasValidIdentity(workspaceId, boardId, taskId) || title.isNullOrBlank()) return@mapNotNull null
            StoredWidgetTask(
                workspaceId = workspaceId,
                boardId = boardId,
                taskId = taskId,
                title = title,
                dueAtEpochMillis =
                    preferences
                        .getLong(taskKey(index, "due"), Long.MIN_VALUE)
                        .takeUnless { it == Long.MIN_VALUE },
                priority = preferences.getString(taskKey(index, "priority"), Priority.NONE.wireValue) ?: Priority.NONE.wireValue,
                completedChecklistCount = preferences.getInt(taskKey(index, "checklist_complete"), 0),
                checklistCount = preferences.getInt(taskKey(index, "checklist_total"), 0),
            )
        }

    private fun taskKey(
        index: Int,
        field: String,
    ): String = "task_${index}_$field"

    private companion object {
        const val PREFERENCES = "today_widget_state"
        const val STATE = "state"
        const val DUE = "due_today"
        const val OVERDUE = "overdue"
        const val VALIDATED_AT = "validated_at"
        const val TASK_COUNT = "task_count"
    }
}

sealed interface WidgetState {
    data object SignedOut : WidgetState

    data object Unavailable : WidgetState

    data class Available(
        val dueToday: Int,
        val overdue: Int,
        val tasks: List<WidgetTaskSummary> = emptyList(),
    ) : WidgetState
}

private const val MAX_WIDGET_TASKS = 5
private const val MAX_WIDGET_TITLE_LENGTH = 200

private fun hasValidIdentity(
    workspaceId: Int,
    boardId: Int,
    taskId: Int,
): Boolean = workspaceId > 0 && boardId > 0 && taskId > 0
