package com.johnsontech.kanbantasker

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.data.LocalTaskDisplayPreferences
import com.johnsontech.kanbantasker.core.model.AgendaDisplayPage
import com.johnsontech.kanbantasker.core.model.BoardLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoardLayoutPreferencesInstrumentedTest {
    @Test fun layoutPersistsIndependentlyAndInvalidValuesKeepTheAdaptiveDefault() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val environment = EnvironmentConfig("board_layout_test", "", "", "test", "test", false)
        val storage = context.getSharedPreferences("task_display_${environment.name}", Context.MODE_PRIVATE)
        storage.edit().clear().commit()
        try {
            val preferences = LocalTaskDisplayPreferences(context, environment)
            assertNull(preferences.preferences.value.boardLayout)
            preferences.setDetailed(AgendaDisplayPage.TODAY, true)
            preferences.setBoardDetailed(false)
            BoardLayout.entries.forEach { layout ->
                preferences.setBoardLayout(layout)
                val restored = LocalTaskDisplayPreferences(context, environment).preferences.value
                assertEquals(layout, restored.boardLayout)
                assertEquals(false, restored.boardDetailed)
                assertEquals(setOf(AgendaDisplayPage.TODAY), restored.detailedPages)
            }
            storage.edit().putString("board_layout", "unsupported-future-value").commit()
            assertNull(LocalTaskDisplayPreferences(context, environment).preferences.value.boardLayout)
            storage.edit().putInt("board_layout", 99).commit()
            assertNull(LocalTaskDisplayPreferences(context, environment).preferences.value.boardLayout)
        } finally {
            storage.edit().clear().commit()
        }
    }
}
