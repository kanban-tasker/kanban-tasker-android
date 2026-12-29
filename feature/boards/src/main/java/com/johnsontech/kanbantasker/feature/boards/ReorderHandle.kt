@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs

@Composable
@Suppress("LongParameterList")
internal fun ReorderHandle(
    label: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val threshold = with(LocalDensity.current) { 36.dp.toPx() }
    Box(
        modifier =
            modifier
                .size(48.dp)
                .semantics {
                    contentDescription = "Reorder $label"
                    customActions =
                        buildList {
                            if (canMoveUp) {
                                add(
                                    CustomAccessibilityAction("Move $label up") {
                                        onMoveUp()
                                        true
                                    },
                                )
                            }
                            if (canMoveDown) {
                                add(
                                    CustomAccessibilityAction("Move $label down") {
                                        onMoveDown()
                                        true
                                    },
                                )
                            }
                        }
                }.pointerInput(label, canMoveUp, canMoveDown) {
                    var distance = 0f
                    detectDragGesturesAfterLongPress(
                        onDragStart = { distance = 0f },
                        onDragCancel = { distance = 0f },
                        onDragEnd = { distance = 0f },
                        onDrag = { change, amount ->
                            change.consume()
                            distance += amount.y
                            if (abs(distance) < threshold) return@detectDragGesturesAfterLongPress
                            when {
                                distance < 0 && canMoveUp -> onMoveUp()
                                distance > 0 && canMoveDown -> onMoveDown()
                            }
                            distance = 0f
                        },
                    )
                },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Outlined.DragHandle, contentDescription = null)
    }
}
