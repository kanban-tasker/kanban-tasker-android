@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.TaskStep

private val LocalInlineChecklists = staticCompositionLocalOf<InlineChecklistBindings?> { null }

/** Read-only visual capture; unlike InlineChecklist it acquires no lease or network work. */
@Composable
internal fun inlineChecklistSnapshotReader(): (InlineChecklistKey) -> InlineChecklistState? {
    val states = LocalInlineChecklists.current?.state
    return { key -> states?.get(key) }
}

private class InlineChecklistBindings(
    val state: Map<InlineChecklistKey, InlineChecklistState>,
    val dispatch: (InlineChecklistAction) -> Unit,
)

@Composable
fun InlineChecklistHost(
    state: Map<InlineChecklistKey, InlineChecklistState>,
    dispatch: (InlineChecklistAction) -> Unit,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalInlineChecklists provides InlineChecklistBindings(state, dispatch), content = content)
}

@Composable
fun InlineChecklist(
    key: InlineChecklistKey,
    openTask: () -> Unit,
    revision: Any? = null,
) {
    val bindings = LocalInlineChecklists.current ?: return
    val dispatch = bindings.dispatch
    val lease = remember(key) { Any() }
    var lastRevision by remember(key) { mutableStateOf(revision) }
    DisposableEffect(key, lease) {
        dispatch(InlineChecklistAction.Attach(key, lease))
        onDispose { dispatch(InlineChecklistAction.Detach(key, lease)) }
    }
    LaunchedEffect(key, revision) {
        if (lastRevision != revision) {
            lastRevision = revision
            dispatch(InlineChecklistAction.Refresh(key))
        }
    }
    InlineChecklistContent(bindings.state[key] ?: InlineChecklistState(), key, dispatch, openTask)
}

@Composable
fun InlineChecklistContent(
    state: InlineChecklistState,
    key: InlineChecklistKey,
    dispatch: (InlineChecklistAction) -> Unit,
    openTask: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(state.summary, style = MaterialTheme.typography.labelMedium)
        if (state.loading && state.total == null && state.steps.isEmpty()) {
            Text("Loading checklist…", style = MaterialTheme.typography.bodySmall)
        }
        state.visibleSteps.forEach { step ->
            ChecklistStepRow(step, state.canToggle) {
                dispatch(InlineChecklistAction.Toggle(key, step, state.publication))
            }
        }
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { dispatch(InlineChecklistAction.Refresh(key)) }, enabled = !state.loading && !state.saving) {
                RecoveryActionLabel("Refresh checklist")
            }
        }
        ChecklistExpansion(state, key, dispatch, openTask)
    }
}

@Composable
private fun ChecklistStepRow(
    step: TaskStep,
    enabled: Boolean,
    toggle: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(value = step.isComplete, enabled = enabled, role = Role.Checkbox, onValueChange = { toggle() })
                .padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(checked = step.isComplete, onCheckedChange = null, enabled = enabled)
        Text(
            step.title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ChecklistExpansion(
    state: InlineChecklistState,
    key: InlineChecklistKey,
    dispatch: (InlineChecklistAction) -> Unit,
    openTask: () -> Unit,
) {
    if (state.canExpand) {
        TextButton(onClick = { dispatch(InlineChecklistAction.Expand(key)) }) {
            Text("Show ${minOf(5, state.steps.size - state.visibleCount, InlineChecklistState.MAX_INLINE_STEPS - state.visibleCount)} more")
        }
    }
    if (state.visibleCount > 3) {
        TextButton(onClick = { dispatch(InlineChecklistAction.Collapse(key)) }) { Text("Show fewer steps") }
    }
    if ((state.total ?: 0) > InlineChecklistState.MAX_INLINE_STEPS) {
        TextButton(onClick = openTask) { Text("Open full checklist (${state.total})") }
    }
}
