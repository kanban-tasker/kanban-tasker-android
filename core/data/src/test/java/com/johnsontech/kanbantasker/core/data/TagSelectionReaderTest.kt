package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.SelectedTagWire
import com.johnsontech.kanbantasker.core.network.TagSelectionRequestWire
import com.johnsontech.kanbantasker.core.network.TagSelectionWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagSelectionReaderTest {
    private val api = mockk<KanbanApiService>()
    private val reader = TagSelectionReader(api)
    private val names = linkedSetOf("Custom", "legacy")
    private val response =
        TagSelectionWire(
            "100",
            listOf(
                SelectedTagWire("Custom", TaskTag(7, 1, "Custom", colorHex = "#336699")),
                SelectedTagWire("legacy", null),
            ),
        )

    @Test fun `exact names preserve custom color and unknown legacy values without catalog reads`() =
        runTest {
            coEvery { api.tagSelection(1, TagSelectionRequestWire("Custom,legacy")) } returns response
            val selection = reader.read(1, names)
            assertEquals("100", selection.collectionVersion)
            assertEquals(
                "#336699",
                selection.items
                    .first()
                    .selected
                    ?.colorHex,
            )
            assertNull(selection.items.last().selected)
            coVerify(exactly = 0) { api.tags(any(), any(), any()) }
        }

    @Test fun `invalid or oversized input never reaches the network`() =
        runTest {
            val invalid = listOf(emptySet(), setOf(" "), setOf(" spaced"), setOf("one,two"), setOf("x".repeat(2001)))
            invalid.forEach { assertTrue(runCatching { reader.read(1, it) }.isFailure) }
            assertTrue(runCatching { reader.read(0, names) }.isFailure)
            coVerify(exactly = 0) { api.tagSelection(any(), any()) }
        }

    @Test fun `partial duplicate or foreign response cannot masquerade as complete selection`() =
        runTest {
            val invalid =
                listOf(
                    response.copy(collectionVersion = ""),
                    response.copy(items = response.items.take(1)),
                    response.copy(items = listOf(response.items.first(), response.items.first())),
                    response.copy(
                        items =
                            listOf(
                                response.items.first().copy(selected = TaskTag(7, 2, "Custom", colorHex = "#336699")),
                                response.items.last(),
                            ),
                    ),
                )
            invalid.forEach { value ->
                coEvery { api.tagSelection(1, any()) } returns value
                assertTrue(runCatching { reader.read(1, names) }.isFailure)
            }
        }
}
