package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompleteCollectionReaderTest {
    @Test
    fun `anchored suffix cannot be published as a complete catalog`() =
        runTest {
            val error =
                runCatching {
                    readCompleteCollection(ensureCurrent = {}) {
                        CollectionPageWire(listOf(1), null, "1", isAnchoredWindow = true)
                    }
                }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
        }

    @Test
    fun `all continuation items are retained in order`() =
        runTest {
            var calls = 0
            val values =
                readCompleteCollection(ensureCurrent = {}) { cursor ->
                    calls++
                    assertEquals(if (calls == 1) null else "next", cursor)
                    CollectionPageWire(listOf(calls), if (calls == 1) "next" else null, "1")
                }
            assertEquals(listOf(1, 2), values)
            assertEquals(2, calls)
        }

    @Test
    fun `invalid continuation never publishes a partial catalog`() =
        runTest {
            for ((revision, cursor) in listOf("2" to null, "1" to "next", "" to null)) {
                var calls = 0
                val error =
                    runCatching {
                        readCompleteCollection(ensureCurrent = {}) {
                            calls++
                            CollectionPageWire(listOf(calls), if (calls == 1) "next" else cursor, if (calls == 1) "1" else revision)
                        }
                    }.exceptionOrNull()
                assertTrue(error is IllegalArgumentException)
                assertEquals(2, calls)
            }
        }

    @Test
    fun `owner change cancels before continuation dispatch`() =
        runTest {
            var checks = 0
            var calls = 0
            val error =
                runCatching {
                    readCompleteCollection(ensureCurrent = { if (++checks == 3) throw CancellationException("Owner changed") }) {
                        calls++
                        CollectionPageWire(listOf(calls), "next", "1")
                    }
                }.exceptionOrNull()
            assertTrue(error is CancellationException)
            assertEquals(1, calls)
        }

    @Test
    fun `oversized response is rejected rather than silently truncated`() =
        runTest {
            val error =
                runCatching {
                    readCompleteCollection(ensureCurrent = {}) { CollectionPageWire((1..101).toList(), null, "1") }
                }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
        }
}
