@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import com.johnsontech.kanbantasker.core.designsystem.LocalHostedCatalog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.common.AppError

// Lets an enclosing overlay yield to recovery actions while any of them are on screen.
val LocalOperationErrorPresence = staticCompositionLocalOf<((Boolean) -> Unit)?> { null }

private class RecoveryVisibility(
    private val report: (Boolean) -> Unit,
) {
    private var visible = false

    fun update(value: Boolean) {
        if (value != visible) {
            visible = value
            report(value)
        }
    }
}

@Composable
fun RecoveryActionLabel(text: String) {
    val report = LocalOperationErrorPresence.current
    val modifier =
        if (report == null) {
            Modifier
        } else {
            val visibility = remember(report) { RecoveryVisibility(report) }
            DisposableEffect(visibility) { onDispose { visibility.update(false) } }
            Modifier.onGloballyPositioned { visibility.update(!it.boundsInWindow().isEmpty) }
        }
    Text(text, modifier = modifier)
}

data class OperationErrorActions(
    val retry: () -> Unit,
    val viewPlans: () -> Unit,
)

@Composable
fun OperationErrorBanner(
    error: AppError,
    actions: OperationErrorActions,
    modifier: Modifier = Modifier,
) {
    val planNotice = OperationErrorPresentationPolicy.present(error).action == OperationErrorAction.VIEW_PLANS
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = if (planNotice) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
        contentColor = if (planNotice) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        OperationErrorContent(error, actions, Modifier.padding(16.dp))
    }
}

@Composable
fun OperationErrorMessage(
    error: AppError,
    actions: OperationErrorActions,
    modifier: Modifier = Modifier,
) {
    OperationErrorContent(error, actions, modifier)
}

@Composable
private fun OperationErrorContent(
    error: AppError,
    actions: OperationErrorActions,
    modifier: Modifier,
) {
    val presentation = OperationErrorPresentationPolicy.present(error, LocalHostedCatalog.current)
    if (!LocalCommerceVisible.current && presentation.action == OperationErrorAction.VIEW_PLANS) {
        Text("This feature is unavailable on this server.", modifier = modifier)
        return
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            if (presentation.action == OperationErrorAction.VIEW_PLANS) Icons.Outlined.Info else Icons.Outlined.ErrorOutline,
            contentDescription = null,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(presentation.title, style = MaterialTheme.typography.titleMedium)
            Text(presentation.message, style = MaterialTheme.typography.bodyMedium)
            TextButton(
                onClick = {
                    when (presentation.action) {
                        OperationErrorAction.RETRY -> actions.retry()
                        OperationErrorAction.VIEW_PLANS -> actions.viewPlans()
                    }
                },
            ) { RecoveryActionLabel(presentation.actionLabel) }
        }
    }
}
