package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.model.TagDisplay
import com.johnsontech.kanbantasker.core.model.TaskTag
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class TaskTagBadgePresentation(
    val name: String,
    val backgroundHex: String? = null,
    val foregroundHex: String? = null,
) {
    val usesNeutralColors: Boolean get() = backgroundHex == null || foregroundHex == null
}

data class TaskTagsPresentation(
    val badges: List<TaskTagBadgePresentation>,
    val overflowCount: Int,
    val allNames: List<String>,
)

object TaskTagPresentationResolver {
    fun resolve(
        rawTags: String?,
        catalog: List<TaskTag>,
        useCatalogColors: Boolean = true,
        maxVisibleTags: Int = DEFAULT_VISIBLE_TAG_COUNT,
        display: List<TagDisplay>? = null,
    ): TaskTagsPresentation {
        val names = parseTagNames(rawTags)
        val catalogByName = catalogNames(catalog)
        val presentations =
            names.map { name ->
                val color =
                    if (display != null) {
                        display.firstOrNull { it.rawName == name }?.colorHex
                    } else {
                        catalogByName[normalize(name)]?.colorHex.takeIf { useCatalogColors }
                    }
                badge(name, color)
            }
        val visibleCount = maxVisibleTags.coerceAtLeast(0)
        return TaskTagsPresentation(
            badges = presentations.take(visibleCount),
            overflowCount = (presentations.size - visibleCount).coerceAtLeast(0),
            allNames = names,
        )
    }

    fun parseTagNames(rawTags: String?): List<String> {
        val seen = mutableSetOf<String>()
        return rawTags
            .orEmpty()
            .split(',')
            .map(String::trim)
            .filter(String::isNotEmpty)
            .filter { seen.add(normalize(it)) }
    }

    private fun catalogNames(catalog: List<TaskTag>): Map<String, TaskTag> =
        buildMap {
            catalog.forEach { tag ->
                putIfAbsent(normalize(tag.name), tag)
                tag.normalizedName?.takeIf(String::isNotBlank)?.let { putIfAbsent(normalize(it), tag) }
            }
        }

    private fun badge(
        name: String,
        colorHex: String?,
    ): TaskTagBadgePresentation {
        val background = colorHex?.toCanonicalTagColor() ?: return TaskTagBadgePresentation(name)
        return TaskTagBadgePresentation(
            name = name,
            backgroundHex = background,
            foregroundHex = accessibleForeground(background),
        )
    }

    private fun accessibleForeground(backgroundHex: String): String {
        val rgb = backgroundHex.removePrefix("#").toInt(16)
        val luminance =
            relativeLuminance(
                red = rgb shr 16 and COLOR_CHANNEL_MASK,
                green = rgb shr 8 and COLOR_CHANNEL_MASK,
                blue = rgb and COLOR_CHANNEL_MASK,
            )
        val whiteContrast = (WHITE_LUMINANCE + CONTRAST_OFFSET) / (luminance + CONTRAST_OFFSET)
        val blackContrast = (luminance + CONTRAST_OFFSET) / CONTRAST_OFFSET
        return if (whiteContrast >= blackContrast) WHITE else BLACK
    }

    private fun relativeLuminance(
        red: Int,
        green: Int,
        blue: Int,
    ): Double =
        LUMINANCE_RED * linearize(red) +
            LUMINANCE_GREEN * linearize(green) +
            LUMINANCE_BLUE * linearize(blue)

    private fun linearize(channel: Int): Double {
        val normalized = min(COLOR_CHANNEL_MASK, max(0, channel)).toDouble() / COLOR_CHANNEL_MASK
        return if (normalized <= LINEAR_THRESHOLD) {
            normalized / LINEAR_DIVISOR
        } else {
            ((normalized + LINEAR_OFFSET) / LINEAR_SCALE).pow(LINEAR_EXPONENT)
        }
    }

    private fun String.toCanonicalTagColor(): String? = takeIf { matches(TAG_COLOR_PATTERN) }?.uppercase(Locale.ROOT)

    private fun normalize(value: String): String = value.trim().lowercase(Locale.ROOT)

    const val DEFAULT_VISIBLE_TAG_COUNT = 3
    private const val COLOR_CHANNEL_MASK = 255
    private const val WHITE_LUMINANCE = 1.0
    private const val CONTRAST_OFFSET = 0.05
    private const val LINEAR_THRESHOLD = 0.04045
    private const val LINEAR_DIVISOR = 12.92
    private const val LINEAR_OFFSET = 0.055
    private const val LINEAR_SCALE = 1.055
    private const val LINEAR_EXPONENT = 2.4
    private const val LUMINANCE_RED = 0.2126
    private const val LUMINANCE_GREEN = 0.7152
    private const val LUMINANCE_BLUE = 0.0722
    private const val WHITE = "#FFFFFF"
    private const val BLACK = "#000000"
    private val TAG_COLOR_PATTERN = Regex("^#[0-9A-Fa-f]{6}$")
}
