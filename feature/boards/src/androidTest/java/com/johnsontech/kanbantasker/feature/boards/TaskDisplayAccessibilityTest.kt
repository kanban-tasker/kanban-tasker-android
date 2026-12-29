package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.johnsontech.kanbantasker.core.model.AgendaDisplayPage
import com.johnsontech.kanbantasker.core.model.TaskDisplayPreferences
import com.johnsontech.kanbantasker.core.ui.AgendaDisplayMenu
import com.johnsontech.kanbantasker.core.ui.LocalTaskDisplayPreferences
import org.junit.Rule
import org.junit.Test

class TaskDisplayAccessibilityTest {
    @get:Rule val compose = createComposeRule()

    @Test fun agendaAnnouncesCurrentModeAndMarksTheSelectedMenuOption() {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalTaskDisplayPreferences provides TaskDisplayPreferences(detailedPages = setOf(AgendaDisplayPage.TODAY)),
                ) { AgendaDisplayMenu(AgendaDisplayPage.TODAY) }
            }
        }
        compose
            .onNodeWithContentDescription("Task display")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Detailed"))
            .performClick()
        compose.onNode(hasText("Detailed") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).assertIsSelected()
    }
}
