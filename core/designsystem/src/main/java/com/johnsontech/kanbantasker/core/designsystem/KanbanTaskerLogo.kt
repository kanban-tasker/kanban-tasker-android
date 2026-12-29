@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.core.designsystem

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

const val KANBAN_TASKER_LOGO_TEST_TAG = "kanban_tasker_logo"

@Composable
fun KanbanTaskerLogo(
    modifier: Modifier = Modifier.size(80.dp),
    contentDescription: String? = null,
) {
    Image(
        painter = painterResource(R.drawable.kanban_tasker_logo),
        contentDescription = contentDescription,
        modifier = modifier.testTag(KANBAN_TASKER_LOGO_TEST_TAG),
        contentScale = ContentScale.Fit,
    )
}
