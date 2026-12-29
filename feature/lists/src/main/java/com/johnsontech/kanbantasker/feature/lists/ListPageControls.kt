@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.lists

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorMessage

@Composable
internal fun ListPageControls(
    status: ListPageControlState,
    command: (ListPageCommand) -> Unit,
    viewPlans: () -> Unit,
) {
    Column {
        if (status.loading) LinearProgressIndicator()
        status.error?.let {
            OperationErrorMessage(it, OperationErrorActions(retry = { command(ListPageCommand.REFRESH) }, viewPlans = viewPlans))
        }
    }
}
