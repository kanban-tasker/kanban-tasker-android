package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.network.TagDisplayWire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class TagDisplayMapperTest {
    private val known = TagDisplayWire(7, "Exact", 3, "EXACT", "#123456")

    @Test
    fun resolvesPersistedColorsAndUnknownReferencesTogether() {
        val unknown = TagDisplayWire(7, "unknown", null, "unknown", null)
        val mapper = TagDisplayMapper(listOf(known, unknown))

        val result = requireNotNull(mapper.resolve(7, "Exact,unknown,Exact"))

        assertEquals(listOf("EXACT", "unknown"), result.map { it.name })
        assertEquals("#123456", result[0].colorHex)
        assertNull(result[1].tagId)
    }

    @Test
    fun missingAndEmptySidecarsHaveDifferentMeanings() {
        assertNull(TagDisplayMapper(null).resolve(7, "Exact"))
        assertEquals(emptyList<Any>(), TagDisplayMapper(emptyList()).resolve(7, " , "))
    }

    @Test
    fun sameNameInOtherWorkspaceCannotSupplyAColor() {
        val other = known.copy(workspaceId = 8, colorHex = "#abcdef")
        val mapper = TagDisplayMapper(listOf(known, other))

        assertEquals("#123456", mapper.resolve(7, "Exact")?.single()?.colorHex)
        assertEquals("#abcdef", mapper.resolve(8, "Exact")?.single()?.colorHex)
        assertThrows(IllegalArgumentException::class.java) { mapper.resolve(9, "Exact") }
    }

    @Test
    fun incompleteAndDuplicateSidecarsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { TagDisplayMapper(listOf(known, known)) }
        assertThrows(IllegalArgumentException::class.java) { TagDisplayMapper(listOf(known)).resolve(7, "Exact,missing") }
    }
}
