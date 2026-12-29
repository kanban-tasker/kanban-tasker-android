@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.HsvColor
import com.johnsontech.kanbantasker.core.model.RgbColor
import com.johnsontech.kanbantasker.core.model.RgbHexColor
import kotlin.math.roundToInt

/** User-facing color control shared by tags and list accents. */
@Composable
fun KanbanColorPickerField(
    label: String,
    colorHex: String,
    onColorSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var pickerVisible by rememberSaveable { mutableStateOf(false) }
    val normalized = RgbHexColor.normalize(colorHex)
    val previewColor = normalized ?: DEFAULT_COLOR
    OutlinedCard(
        onClick = { pickerVisible = true },
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KanbanColorSwatch(previewColor, Modifier.size(32.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
                Text(
                    normalized ?: "Choose a valid color",
                    style = MaterialTheme.typography.labelMedium,
                    color =
                        if (normalized == null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    fontFamily = FontFamily.Monospace,
                )
            }
            Text("Choose", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
    }
    if (pickerVisible) {
        KanbanColorPickerSheet(
            title = label,
            initialColor = previewColor,
            onDismissRequest = { pickerVisible = false },
            onColorSelected = {
                onColorSelected(it)
                pickerVisible = false
            },
        )
    }
}

@Composable
private fun KanbanColorPickerSheet(
    title: String,
    initialColor: String,
    onDismissRequest: () -> Unit,
    onColorSelected: (String) -> Unit,
) {
    var draft by rememberSaveable(initialColor) { mutableStateOf(initialColor) }
    var advancedVisible by rememberSaveable { mutableStateOf(false) }
    var advancedText by rememberSaveable(initialColor) { mutableStateOf(initialColor) }
    val advancedValid = !advancedVisible || RgbHexColor.normalize(advancedText) != null
    KanbanModalSheet(
        title = title,
        supportingText = "Choose a preset or create a custom color.",
        onDismissRequest = onDismissRequest,
        actions = {
            TextButton(onClick = onDismissRequest) { Text("Cancel") }
            TextButton(onClick = { onColorSelected(draft) }, enabled = advancedValid) { Text("Done") }
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            CurrentColorPreview(draft)
            PresetColorGrid(draft) { selected ->
                draft = selected
                advancedText = selected
            }
            CustomColorSliders(draft) { selected ->
                draft = selected
                advancedText = selected
            }
            TextButton(onClick = { advancedVisible = !advancedVisible }) {
                Icon(
                    if (advancedVisible) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                )
                Text("Advanced hex")
            }
            if (advancedVisible) {
                OutlinedTextField(
                    value = advancedText,
                    onValueChange = { value ->
                        advancedText = value
                        RgbHexColor.normalize(value)?.let { draft = it }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Hex color") },
                    supportingText = { Text("Use six hexadecimal digits, for example #0C66E4.") },
                    isError = !advancedValid,
                    singleLine = true,
                )
            }
        }
    }
}

@Composable
private fun CurrentColorPreview(colorHex: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KanbanColorSwatch(colorHex, Modifier.size(40.dp))
        Column {
            Text("Current color", style = MaterialTheme.typography.labelLarge)
            Text(
                colorHex,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

@Composable
private fun PresetColorGrid(
    selectedHex: String,
    onSelect: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Preset colors", style = MaterialTheme.typography.titleSmall)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KANBAN_COLOR_PRESETS.forEach { preset ->
                PresetColorSwatch(
                    preset = preset,
                    selected = selectedHex.equals(preset.hex, ignoreCase = true),
                    onSelect = { onSelect(preset.hex) },
                )
            }
        }
    }
}

@Composable
private fun PresetColorSwatch(
    preset: KanbanColorPreset,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val color = preset.hex.toComposeColor()
    Box(
        modifier =
            Modifier
                .size(48.dp)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
                .semantics {
                    contentDescription = "${preset.name} color"
                    this.selected = selected
                    stateDescription = if (selected) "Selected" else "Not selected"
                },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(color)
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    Icons.Outlined.Check,
                    contentDescription = null,
                    tint = readableContentColor(color),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun CustomColorSliders(
    colorHex: String,
    onColorChanged: (String) -> Unit,
) {
    val hsv = remember(colorHex) { colorHex.toHsv() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Custom color", style = MaterialTheme.typography.titleSmall)
        ColorSlider(
            label = "Hue",
            value = hsv.hue,
            range = 0f..359f,
            valueDescription = "${hsv.hue.roundToInt()} degrees",
        ) { onColorChanged(RgbHexColor.fromHsvHex(hsv.copy(hue = it))) }
        ColorSlider(
            label = "Saturation",
            value = hsv.saturation * PERCENT_MAX,
            range = 0f..PERCENT_MAX,
            valueDescription = "${(hsv.saturation * PERCENT_MAX).roundToInt()} percent",
        ) { onColorChanged(RgbHexColor.fromHsvHex(hsv.copy(saturation = it / PERCENT_MAX))) }
        ColorSlider(
            label = "Brightness",
            value = hsv.value * PERCENT_MAX,
            range = 0f..PERCENT_MAX,
            valueDescription = "${(hsv.value * PERCENT_MAX).roundToInt()} percent",
        ) { onColorChanged(RgbHexColor.fromHsvHex(hsv.copy(value = it / PERCENT_MAX))) }
    }
}

@Composable
private fun ColorSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueDescription: String,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(valueDescription, style = MaterialTheme.typography.labelMedium)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier =
                Modifier.semantics {
                    contentDescription = label
                    stateDescription = valueDescription
                },
        )
    }
}

@Composable
fun KanbanColorSwatch(
    colorHex: String,
    modifier: Modifier,
) {
    Box(
        modifier
            .clip(CircleShape)
            .background(colorHex.toComposeColor())
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
    )
}

private fun String.toHsv(): HsvColor = RgbHexColor.toHsv(RgbHexColor.parse(this) ?: RgbColor(12, 102, 228))

private fun String.toComposeColor(): Color {
    val rgb = RgbHexColor.parse(this) ?: RgbColor(12, 102, 228)
    return Color(rgb.red, rgb.green, rgb.blue)
}

private fun readableContentColor(background: Color): Color = if (background.luminance() > 0.45f) Color.Black else Color.White

private data class KanbanColorPreset(
    val name: String,
    val hex: String,
)

private val KANBAN_COLOR_PRESETS =
    listOf(
        KanbanColorPreset("Blue", "#0C66E4"),
        KanbanColorPreset("Green", "#22C55E"),
        KanbanColorPreset("Amber", "#F59E0B"),
        KanbanColorPreset("Red", "#EF4444"),
        KanbanColorPreset("Purple", "#A855F7"),
        KanbanColorPreset("Cyan", "#06B6D4"),
        KanbanColorPreset("Pink", "#EC4899"),
        KanbanColorPreset("Slate", "#64748B"),
    )

private const val DEFAULT_COLOR = "#0C66E4"
private const val PERCENT_MAX = 100f
