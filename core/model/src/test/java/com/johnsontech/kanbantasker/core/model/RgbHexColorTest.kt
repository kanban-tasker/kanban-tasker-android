package com.johnsontech.kanbantasker.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RgbHexColorTest {
    @Test
    fun `normalization accepts canonical values with an optional hash`() {
        assertEquals("#0C66E4", RgbHexColor.normalize(" 0c66e4 "))
        assertEquals("#EF4444", RgbHexColor.normalize("#ef4444"))
    }

    @Test
    fun `normalization rejects malformed blank shorthand and alpha values`() {
        listOf(null, "", "#123", "##123456", "#GGGGGG", "#FF000080").forEach { value ->
            assertNull(RgbHexColor.normalize(value))
        }
    }

    @Test
    fun `rgb parsing and formatting preserve an arbitrary color`() {
        val color = RgbHexColor.parse("#2A71C4")

        assertEquals(RgbColor(42, 113, 196), color)
        assertEquals("#2A71C4", RgbHexColor.fromRgb(requireNotNull(color)))
    }

    @Test
    fun `hsv conversion round trips representative colors`() {
        listOf("#EF4444", "#22C55E", "#0C66E4", "#64748B", "#FFFFFF", "#000000").forEach { value ->
            val rgb = requireNotNull(RgbHexColor.parse(value))

            assertEquals(value, RgbHexColor.fromHsvHex(RgbHexColor.toHsv(rgb)))
        }
    }

    @Test
    fun `hsv conversion wraps hue and clamps saturation and value`() {
        assertEquals("#FF0000", RgbHexColor.fromHsvHex(HsvColor(hue = 360f, saturation = 2f, value = 2f)))
        assertEquals("#00FFFF", RgbHexColor.fromHsvHex(HsvColor(hue = -180f, saturation = 1f, value = 1f)))
        assertEquals("#000000", RgbHexColor.fromHsvHex(HsvColor(hue = 45f, saturation = 1f, value = -1f)))
    }
}
