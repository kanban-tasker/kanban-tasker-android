package com.johnsontech.kanbantasker.navigation

import com.johnsontech.kanbantasker.feature.agenda.CalendarViewModel
import com.johnsontech.kanbantasker.feature.agenda.MyPlateViewModel
import com.johnsontech.kanbantasker.feature.boards.BoardsViewModel
import com.johnsontech.kanbantasker.feature.integrations.MicrosoftTodoViewModel
import com.johnsontech.kanbantasker.feature.lists.ListsViewModel
import com.johnsontech.kanbantasker.feature.workspaces.WorkspacesViewModel
import com.johnsontech.kanbantasker.ui.AppViewModel
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNavigationModelsTest {
    @Test
    fun `opening Today leaves other agenda observers dormant until accessed and reuses each model`() {
        val myPlate = lazy { mockk<MyPlateViewModel>() }
        val calendar = lazy { mockk<CalendarViewModel>() }
        val workspaces = lazy { mockk<WorkspacesViewModel>() }
        val boards = lazy { mockk<BoardsViewModel>() }
        val lists = lazy { mockk<ListsViewModel>() }
        val todo = lazy { mockk<MicrosoftTodoViewModel>() }
        var observing = false
        val app = mockk<AppViewModel>()
        every { app.observeTodoConnect } answers { observing }
        every { app.observeTodoConnect = any() } answers { observing = firstArg() }
        val models =
            AppNavigationModels(
                app = app,
                workspacesModel = workspaces,
                boardsModel = boards,
                board = mockk(),
                taskEditor = mockk(),
                tags = mockk(),
                today = mockk(),
                myPlateModel = myPlate,
                calendarModel = calendar,
                scheduler = mockk(),
                listsModel = lists,
                todoModel = todo,
                billing = mockk(),
                announcements = mockk(),
                accountFlows = mockk(),
            )
        assertFalse(myPlate.isInitialized())
        assertFalse(calendar.isInitialized())
        assertSame(models.myPlate, models.myPlate)
        assertTrue(myPlate.isInitialized())
        assertFalse(calendar.isInitialized())
        assertSame(models.calendar, models.calendar)
        assertTrue(calendar.isInitialized())
        assertTrue(models.activeTodo(false) == null)
        assertFalse(todo.isInitialized())
        assertSame(models.activeTodo(true), models.activeTodo(false))
        val retained = models.todo
        val rotated = models.copy(todoModel = lazy { retained })
        assertSame(retained, rotated.activeTodo(false))
        assertFalse(lists.isInitialized())
        assertSame(models.lists, models.lists)
        assertFalse(boards.isInitialized())
        assertSame(models.boards, models.boards)
        assertFalse(workspaces.isInitialized())
        assertSame(models.workspaces, models.workspaces)
    }
}
