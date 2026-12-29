package com.johnsontech.kanbantasker.widget

import com.johnsontech.kanbantasker.core.model.Priority
import com.johnsontech.kanbantasker.core.model.QualifiedTaskIdentity
import com.johnsontech.kanbantasker.core.model.WidgetTaskSummary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class WidgetStateStoreTest {
    private val persistence = InMemoryWidgetStatePersistence()
    private val clock = MutableClock(Instant.parse("2026-08-01T12:00:00Z"))
    private val store = WidgetStateStore(persistence, clock)

    @Test
    fun `sign out during the initial read cannot leave an older available snapshot last`() =
        runTest {
            store.available(1, 0)
            persistence.afterRead = { WidgetStateStore(persistence, clock).signedOut() }
            val states = mutableListOf<WidgetState>()
            backgroundScope.launch { store.observe().collect { states.add(it) } }
            runCurrent()
            assertSame(WidgetState.SignedOut, states.last())
            assertEquals("signed_out", persistence.value.state)
        }

    @Test
    fun `active observer clears private content when another store signs out`() =
        runTest {
            val states = mutableListOf<WidgetState>()
            val collection = backgroundScope.launch { store.observe().collect { states.add(it) } }
            runCurrent()
            val writer = WidgetStateStore(persistence, clock)
            val task = WidgetTaskSummary(QualifiedTaskIdentity(1, 2, 3), "Private task", null, Priority.NONE, 0, 1)
            writer.available(1, 0, listOf(task))
            runCurrent()
            assertEquals(WidgetState.Available(1, 0, listOf(task)), states.last())

            writer.signedOut()
            runCurrent()

            assertSame(WidgetState.SignedOut, states.last())
            assertEquals(emptyList<StoredWidgetTask>(), persistence.value.tasks)
            assertEquals(1, persistence.listenerCount)
            collection.cancel()
            runCurrent()
            assertEquals(0, persistence.listenerCount)
        }

    @Test
    fun `active observer hides content when freshness expires`() =
        runTest {
            val deadline = store.available(2, 1)
            val states = mutableListOf<WidgetState>()
            backgroundScope.launch { store.observe().collect { states.add(it) } }
            runCurrent()
            assertEquals(WidgetState.Available(2, 1), states.single())

            clock.instantValue = Instant.ofEpochMilli(deadline)
            WidgetStateStore(persistence, clock).invalidateIfExpired()
            runCurrent()

            assertEquals(listOf(WidgetState.Available(2, 1), WidgetState.Unavailable), states)
        }

    @Test
    fun `available state becomes unavailable at its exact freshness deadline`() {
        val deadline = store.available(dueToday = 3, overdue = 1)
        assertEquals(WidgetState.Available(3, 1), store.read())

        clock.instantValue = Instant.ofEpochMilli(deadline)

        assertSame(WidgetState.Unavailable, store.read())
        assertEquals("unavailable", persistence.value.state)
    }

    @Test
    fun `expiry check returns the current deadline before invalidating`() {
        val deadline = store.available(dueToday = 2, overdue = 0)

        assertEquals(WidgetExpiration.Fresh(deadline), store.invalidateIfExpired())
        clock.instantValue = Instant.ofEpochMilli(deadline + 1)
        assertSame(WidgetExpiration.Invalidated, store.invalidateIfExpired())
        assertSame(WidgetExpiration.NotScheduled, store.invalidateIfExpired())
    }

    @Test
    fun `signed out clears all previously authorized counts`() {
        store.available(dueToday = 4, overdue = 2)

        store.signedOut()

        assertSame(WidgetState.SignedOut, store.read())
        assertEquals(0, persistence.value.dueToday)
        assertEquals(0, persistence.value.overdue)
        assertEquals(0L, persistence.value.validatedAt)
        assertEquals(emptyList<StoredWidgetTask>(), persistence.value.tasks)
    }

    @Test
    fun `available state persists at most five privacy bounded task summaries`() {
        val tasks =
            (1..7).map { id ->
                WidgetTaskSummary(
                    identity = QualifiedTaskIdentity(2, 3, id),
                    title = "Task $id",
                    dueAt = null,
                    priority = Priority.CRITICAL,
                    completedChecklistCount = 1,
                    checklistCount = 2,
                )
            }

        store.available(dueToday = 7, overdue = 0, tasks = tasks)

        val state = store.read() as WidgetState.Available
        assertEquals(5, state.tasks.size)
        assertEquals(QualifiedTaskIdentity(2, 3, 1), state.tasks.first().identity)
        assertEquals(Priority.CRITICAL, state.tasks.first().priority)
    }

    @Test
    fun `available state drops invalid identities and bounds persisted customer content`() {
        store.available(
            dueToday = 2,
            overdue = 0,
            tasks =
                listOf(
                    WidgetTaskSummary(
                        identity = QualifiedTaskIdentity(0, 3, 1),
                        title = "Invalid",
                        dueAt = null,
                        priority = Priority.NONE,
                        completedChecklistCount = 0,
                        checklistCount = 0,
                    ),
                    WidgetTaskSummary(
                        identity = QualifiedTaskIdentity(2, 3, 2),
                        title = " " + "A".repeat(240) + " ",
                        dueAt = null,
                        priority = Priority.HIGH,
                        completedChecklistCount = 9,
                        checklistCount = 2,
                    ),
                ),
        )

        val task = (store.read() as WidgetState.Available).tasks.single()
        assertEquals(200, task.title.length)
        assertEquals(2, task.completedChecklistCount)
        assertEquals(2, task.checklistCount)
    }
}

private class InMemoryWidgetStatePersistence : WidgetStatePersistence {
    var afterRead: (() -> Unit)? = null
    var value = StoredWidgetState("signed_out")
    private val listeners = mutableSetOf<() -> Unit>()
    val listenerCount: Int get() = listeners.size

    override fun read(): StoredWidgetState {
        val snapshot = value
        val hook = afterRead
        afterRead = null
        hook?.invoke()
        return snapshot
    }

    override fun write(state: StoredWidgetState) {
        value = state
        listeners.toList().forEach { it() }
    }

    override fun observe(changed: () -> Unit): () -> Unit {
        listeners.add(changed)
        return { listeners.remove(changed) }
    }
}

private class MutableClock(
    var instantValue: Instant,
) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this

    override fun instant(): Instant = instantValue
}
