@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.account

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedbackScreen(
    state: FeedbackUiState,
    onBack: () -> Unit,
    onViewPlans: () -> Unit,
    onAction: (FeedbackAction) -> Unit,
) {
    if (state.submitted) {
        val finish = {
            onAction(FeedbackAction.SubmittedHandled)
            onBack()
        }
        AlertDialog(
            onDismissRequest = finish,
            title = { Text(if (state.responseReportKey == null) "Feedback sent" else "Report sent") },
            text = { Text("Thank you. Your report has been received by support.") },
            confirmButton = { TextButton(onClick = finish) { Text("Done") } },
        )
    }
    val picker =
        rememberLauncherForActivityResult(PickMultipleVisualMedia(3)) { values ->
            onAction(FeedbackAction.AddScreenshots(values.map { it.toString() }))
        }
    BackHandler(enabled = state.submitting) {
        onAction(FeedbackAction.CancelSubmission)
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (state.responseReportKey == null) "Send feedback" else "Report response") },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (state.submitting) {
                                onAction(FeedbackAction.CancelSubmission)
                            } else {
                                onBack()
                            }
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back")
                    }
                },
            )
        },
    ) { padding ->
        FeedbackForm(
            state = state,
            contentPadding = padding,
            actions =
                FeedbackFormActions(
                    pickScreenshots = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                    viewPlans = onViewPlans,
                    dispatch = onAction,
                ),
        )
    }
}
