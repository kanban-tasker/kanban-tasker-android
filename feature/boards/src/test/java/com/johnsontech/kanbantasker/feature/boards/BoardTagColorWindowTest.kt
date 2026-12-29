package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TagSelectionRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.SelectedTag
import com.johnsontech.kanbantasker.core.model.TagSelection
import com.johnsontech.kanbantasker.core.model.TaskTag
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BoardTagColorWindowTest {
    private val key = BoardTagColorKey(CollectionOwner("development", 7, 2, 3), 1, 10, 1)

    @Test fun `rapid visibility changes coalesce and retain only latest custom colors`() =
        runTest {
            val source = Source()
            val window = BoardTagColorWindow(source, backgroundScope)
            repeat(100) { window.update(key, setOf("tag-$it")) }
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            assertEquals(listOf(setOf("tag-99")), source.reads)
            assertEquals(
                listOf("tag-99"),
                window.state.value.tags
                    .map { it.name },
            )
            assertEquals(
                "#336699",
                window.state.value.tags
                    .single()
                    .colorHex,
            )
            window.update(key, setOf("tag-99"))
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            assertEquals(1, source.reads.size)
        }

    @Test fun `unknown legacy names are negatively cached and scrolling prunes old colors`() =
        runTest {
            val source = Source().apply { absent = setOf("legacy") }
            val window = BoardTagColorWindow(source, backgroundScope)
            window.update(key, setOf("custom", "legacy"))
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            repeat(100) { window.update(key, setOf("custom", "legacy")) }
            assertEquals(1, source.reads.size)
            window.update(key, setOf("new"))
            assertTrue(
                window.state.value.tags
                    .isEmpty(),
            )
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            assertEquals(
                listOf("new"),
                window.state.value.tags
                    .map { it.name },
            )
            window.update(key, emptySet())
            assertTrue(
                window.state.value.tags
                    .isEmpty(),
            )
        }

    @Test fun `late uncancellable old-owner selection cannot publish or prune replacement colors`() =
        runTest {
            val held = CompletableDeferred<Outcome<TagSelection>>()
            val source =
                Source().apply {
                    answer = { names -> if ("old" in names) withContext(NonCancellable) { held.await() } else selected(names) }
                }
            val window = BoardTagColorWindow(source, backgroundScope)
            window.update(key, setOf("old"))
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            val replacement = key.copy(owner = key.owner.copy(accountId = 8), readGeneration = 2)
            window.update(replacement, setOf("new"))
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            held.complete(source.selected(setOf("old")))
            runCurrent()
            assertEquals(replacement, window.state.value.key)
            assertEquals(
                listOf("new"),
                window.state.value.tags
                    .map { it.name },
            )
        }

    @Test fun `rate-limit cooldown blocks retry and visibility churn without losing loaded colors`() =
        runTest {
            var clock = 1000L
            val source = Source()
            val window = BoardTagColorWindow(source, backgroundScope) { clock }
            window.update(key, setOf("known"))
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            source.answer = { Outcome.Failure(AppError.RateLimited(5000)) }
            window.update(key, setOf("known", "new"))
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            repeat(100) {
                window.retry()
                window.update(key, setOf("known", "latest"))
            }
            runCurrent()
            advanceTimeBy(1000)
            runCurrent()
            assertEquals(2, source.reads.size)
            assertEquals(
                listOf("known"),
                window.state.value.tags
                    .map { it.name },
            )
            clock = 6000
            source.answer = null
            window.retry()
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            assertEquals(setOf("latest"), source.reads.last())
            assertNull(window.state.value.error)
        }

    @Test fun `all requested names are hydrated through character-bounded batches`() =
        runTest {
            val source = Source()
            val window = BoardTagColorWindow(source, backgroundScope)
            val names = (1..1000).map { "custom-tag-$it" }.toSet()
            window.update(key, names)
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            assertTrue(source.reads.size > 1)
            assertTrue(source.reads.all { it.joinToString(",").length <= 2000 })
            assertEquals(names, source.reads.flatten().toSet())
            assertEquals(
                names,
                window.state.value.tags
                    .map { it.name }
                    .toSet(),
            )
            assertTrue(runCatching { window.update(key, (1..BoardTagColorWindow.MAX_NAMES + 1).map { "t$it" }.toSet()) }.isFailure)
        }

    @Test fun `incomplete selection stops without an infinite request loop`() =
        runTest {
            val source = Source().apply { answer = { Outcome.Success(TagSelection("100", emptyList())) } }
            val window = BoardTagColorWindow(source, backgroundScope)
            window.update(key, setOf("missing"))
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            assertEquals(1, source.reads.size)
            assertTrue(window.state.value.error is AppError.Unexpected)
        }

    @Test fun `reverse scroll reuses retained colors and eviction removes that cache`() =
        runTest {
            val source = Source()
            val window = BoardTagColorWindow(source, backgroundScope)
            val retained = setOf("first", "last")
            window.update(key, setOf("first"), retained)
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            window.update(key, setOf("last"), retained)
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            repeat(100) {
                window.update(key, setOf("first"), retained)
                window.update(key, setOf("last"), retained)
            }
            assertEquals(2, source.reads.size)
            assertEquals(
                listOf("last"),
                window.state.value.tags
                    .map { it.name },
            )
            window.update(key, setOf("last"))
            window.update(key, setOf("first"), retained)
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            assertEquals(3, source.reads.size)
            assertTrue(
                runCatching {
                    window.update(key, setOf("first"), (1..BoardTagColorWindow.MAX_NAMES + 1).map { "t$it" }.toSet() + "first")
                }.isFailure,
            )
        }

    @Test fun `in-flight offscreen result is reused only while its task window stays retained`() =
        runTest {
            val held = CompletableDeferred<Outcome<TagSelection>>()
            val source = Source().apply { answer = { names -> if ("first" in names) held.await() else selected(names) } }
            val window = BoardTagColorWindow(source, backgroundScope)
            val retained = setOf("first", "last")
            window.update(key, setOf("first"), retained)
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            window.update(key, setOf("last"), retained)
            held.complete(source.selected(setOf("first")))
            runCurrent()
            assertEquals(
                listOf("last"),
                window.state.value.tags
                    .map { it.name },
            )
            window.update(key, setOf("first"), retained)
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            assertEquals(2, source.reads.size)
            assertEquals(
                listOf("first"),
                window.state.value.tags
                    .map { it.name },
            )
        }

    private class Source : TagSelectionRepository {
        val reads = mutableListOf<Set<String>>()
        private val tagIds = mutableMapOf<String, Int>()
        var absent = emptySet<String>()
        var answer: (suspend (Set<String>) -> Outcome<TagSelection>)? = null

        override suspend fun selection(
            workspaceId: Int,
            names: Set<String>,
            expectedOwner: CollectionOwner,
        ): Outcome<TagSelection> {
            check(workspaceId == 1 && expectedOwner.accountId in setOf(7, 8))
            reads += names.toSet()
            return answer?.invoke(names) ?: selected(names)
        }

        fun selected(names: Set<String>): Outcome<TagSelection> =
            Outcome.Success(
                TagSelection(
                    "100",
                    names.map { name ->
                        SelectedTag(
                            name,
                            if (name in
                                absent
                            ) {
                                null
                            } else {
                                TaskTag(tagIds.getOrPut(name) { tagIds.size + 1 }, 1, name, colorHex = "#336699")
                            },
                        )
                    },
                ),
            )
    }
}
