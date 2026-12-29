@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import com.johnsontech.kanbantasker.core.model.FeedbackCategory
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorBanner

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FeedbackForm(
    state: FeedbackUiState,
    contentPadding: PaddingValues,
    actions: FeedbackFormActions,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .consumeWindowInsets(contentPadding)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.responseReportKey != null) {
            Text(
                "Review the response excerpt below and explain your concern. " +
                    "Only this form and any screenshots you choose will be sent to support.",
            )
        }
        FeedbackCategoryPicker(state, actions.dispatch)
        OutlinedTextField(
            value = state.message,
            onValueChange = { actions.dispatch(FeedbackAction.ChangeMessage(it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("What can we help with?") },
            minLines = 7,
            enabled = !state.submitting,
        )
        ContactPermission(state, actions.dispatch)
        FeedbackScreenshots(state, actions.pickScreenshots, actions.dispatch)
        ScreenshotUploadConsent(state, actions.dispatch)
        SubmissionProgress(state)
        state.operationMessage?.let { message ->
            Text(message, style = MaterialTheme.typography.bodyMedium)
        }
        state.error?.let { error ->
            OperationErrorBanner(
                error = error,
                actions =
                    OperationErrorActions(
                        retry = { actions.dispatch(FeedbackAction.Retry) },
                        viewPlans = actions.viewPlans,
                    ),
            )
        }
        FeedbackSubmitButton(state, actions.dispatch)
    }
}

internal data class FeedbackFormActions(
    val pickScreenshots: () -> Unit,
    val viewPlans: () -> Unit,
    val dispatch: (FeedbackAction) -> Unit,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeedbackCategoryPicker(
    state: FeedbackUiState,
    onAction: (FeedbackAction) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FeedbackCategory.entries.forEach { value ->
            FilterChip(
                selected = state.category == value,
                onClick = { onAction(FeedbackAction.ChangeCategory(value)) },
                label = { Text(value.label(LocalCommerceVisible.current)) },
                enabled = !state.submitting,
            )
        }
    }
}

@Composable
private fun ContactPermission(
    state: FeedbackUiState,
    onAction: (FeedbackAction) -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                value = state.canContact,
                enabled = !state.submitting,
                role = Role.Checkbox,
                onValueChange = { onAction(FeedbackAction.ChangeCanContact(it)) },
            ),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = state.canContact,
            onCheckedChange = null,
            enabled = !state.submitting,
        )
        Text("You may contact me about this feedback")
    }
}

@Composable
private fun ScreenshotUploadConsent(
    state: FeedbackUiState,
    onAction: (FeedbackAction) -> Unit,
) {
    if (!state.requiresScreenshotConsent) return
    Row(
        modifier =
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                value = state.screenshotUploadConsent,
                enabled = !state.submitting,
                role = Role.Checkbox,
                onValueChange = { onAction(FeedbackAction.ChangeScreenshotUploadConsent(it)) },
            ),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = state.screenshotUploadConsent,
            onCheckedChange = null,
            enabled = !state.submitting,
        )
        Text(
            "I consent to securely upload these screenshots with my feedback.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun SubmissionProgress(state: FeedbackUiState) {
    if (!state.submitting) return
    val progress = state.uploadProgress
    if (progress == null) {
        Text(
            if (state.screenshots.isEmpty()) "Sending feedback..." else "Preparing screenshots securely...",
            style = MaterialTheme.typography.bodySmall,
        )
        return
    }
    LinearProgressIndicator(
        progress = { progress.fraction },
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        "Uploading screenshots ${(progress.fraction * 100).toInt()}% " +
            "(${progress.completedImages}/${progress.totalImages} complete)",
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun FeedbackSubmitButton(
    state: FeedbackUiState,
    onAction: (FeedbackAction) -> Unit,
) {
    if (state.submitting) {
        OutlinedButton(
            onClick = { onAction(FeedbackAction.CancelSubmission) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
            )
            Text("Cancel sending", Modifier.padding(start = 8.dp))
        }
        return
    }
    Button(
        onClick = { onAction(FeedbackAction.Submit) },
        enabled = state.canSubmit,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(if (state.responseReportKey == null) "Send feedback" else "Send report")
    }
}
