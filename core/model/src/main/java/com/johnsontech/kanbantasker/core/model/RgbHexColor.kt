package com.johnsontech.kanbantasker.core.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Platform-independent conversion policy for the API's canonical `#RRGGBB` color values. */
object RgbHexColor {
    fun normalize(value: String?): String? {
        val trimmed = value?.trim().orEmpty()
        val digits = trimmed.removePrefix("#")
        if (!digits.matches(HEX_DIGITS)) return null
        return "#${digits.uppercase()}"
    }

    fun parse(value: String?): RgbColor? {
        val normalized = normalize(value) ?: return null
        return RgbColor(
            red = normalized.substring(1, 3).toInt(16),
            green = normalized.substring(3, 5).toInt(16),
            blue = normalized.substring(5, 7).toInt(16),
        )
    }

    fun fromRgb(color: RgbColor): String = "#%02X%02X%02X".format(color.red, color.green, color.blue)

    fun toHsv(color: RgbColor): HsvColor {
        val red = color.red / CHANNEL_MAX
        val green = color.green / CHANNEL_MAX
        val blue = color.blue / CHANNEL_MAX
        val maximum = max(red, max(green, blue))
        val minimum = min(red, min(green, blue))
        val delta = maximum - minimum
        return HsvColor(
            hue = hueDegrees(red, green, blue, maximum, delta),
            saturation = if (maximum == 0f) 0f else delta / maximum,
            value = maximum,
        )
    }

    fun fromHsv(color: HsvColor): RgbColor {
        val hue = normalizeHue(color.hue)
        val saturation = color.saturation.coerceIn(0f, 1f)
        val value = color.value.coerceIn(0f, 1f)
        val chroma = value * saturation
        val hueSector = hue / HUE_SECTOR_DEGREES
        val secondary = chroma * (1f - abs(hueSector % 2f - 1f))
        val (red, green, blue) = sectorChannels(hueSector.toInt(), chroma, secondary)
        val match = value - chroma
        return RgbColor(
            red = ((red + match) * CHANNEL_MAX).roundToInt().coerceIn(0, 255),
            green = ((green + match) * CHANNEL_MAX).roundToInt().coerceIn(0, 255),
            blue = ((blue + match) * CHANNEL_MAX).roundToInt().coerceIn(0, 255),
        )
    }

    fun fromHsvHex(color: HsvColor): String = fromRgb(fromHsv(color))

    private fun hueDegrees(
        red: Float,
        green: Float,
        blue: Float,
        maximum: Float,
        delta: Float,
    ): Float {
        if (delta == 0f) return 0f
        val sector =
            when (maximum) {
                red -> (green - blue) / delta % 6f
                green -> (blue - red) / delta + 2f
                else -> (red - green) / delta + 4f
            }
        return normalizeHue(sector * HUE_SECTOR_DEGREES)
    }

    private fun sectorChannels(
        sector: Int,
        chroma: Float,
        secondary: Float,
    ): Triple<Float, Float, Float> =
        when (sector) {
            0 -> Triple(chroma, secondary, 0f)
            1 -> Triple(secondary, chroma, 0f)
            2 -> Triple(0f, chroma, secondary)
            3 -> Triple(0f, secondary, chroma)
            4 -> Triple(secondary, 0f, chroma)
            else -> Triple(chroma, 0f, secondary)
        }

    private fun normalizeHue(hue: Float): Float = ((hue % FULL_HUE) + FULL_HUE) % FULL_HUE

    private val HEX_DIGITS = Regex("^[0-9A-Fa-f]{6}$")
    private const val CHANNEL_MAX = 255f
    private const val HUE_SECTOR_DEGREES = 60f
    private const val FULL_HUE = 360f
}

data class RgbColor(
    val red: Int,
    val green: Int,
    val blue: Int,
) {
    init {
        require(red in 0..255 && green in 0..255 && blue in 0..255)
    }
}

data class HsvColor(
    val hue: Float,
    val saturation: Float,
    val value: Float,
)
