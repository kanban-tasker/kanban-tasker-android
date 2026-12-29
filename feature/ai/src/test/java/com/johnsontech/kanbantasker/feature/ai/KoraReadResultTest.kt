package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.model.AiConversationAction
import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.core.model.InstantValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KoraReadResultTest {
    private val result = "Found 1 task.\n\n- [Check results](/boards?workspaceId=42&taskId=61&boardId=7) — Release · Open"
    private val now = InstantValue(java.time.Instant.parse("2026-09-07T00:00:00Z"))

    @Test
    fun `only exact successful search action in its owning assistant message authorizes navigation`() {
        val uri = "/boards?workspaceId=42&taskId=61&boardId=7"
        val action =
            AiConversationAction(
                1,
                2,
                "search_tasks",
                "Search",
                status = "applied",
                success = true,
                resultContent = result,
                createdAt = now,
            )
        val message = AiConversationMessage(2, 3, "assistant", result, now, actions = listOf(action))
        assertTrue(message.authorizesTaskLink(uri))
        assertFalse(message.copy(role = "user").authorizesTaskLink(uri))
        assertFalse(message.copy(actions = emptyList()).authorizesTaskLink(uri))
        assertFalse(message.authorizesTaskLink(uri.replace("61", "62")))
        listOf(
            action.copy(status = "pending"),
            action.copy(status = "failed"),
            action.copy(success = false),
            action.copy(success = null),
            action.copy(name = "create_task"),
            action.copy(conversationMessageId = 99),
        ).forEach { assertFalse(message.copy(actions = listOf(it)).authorizesTaskLink(uri)) }
    }

    @Test
    fun `server result must match exact task and workspace but may have moved board`() {
        val target = KoraTaskLink(42, 61, 7)
        val task =
            com.johnsontech.kanbantasker.core.model.KanbanTask(
                id = 61,
                boardId = 8,
                title = "Moved",
                category = "Open",
                workspaceId = 42,
            )
        assertTrue(target.matches(task))
        assertTrue(target.matches(task.copy(workspaceId = null)))
        assertFalse(target.matches(task.copy(id = 62)))
        assertFalse(target.matches(task.copy(workspaceId = 43)))
        assertFalse(target.matches(task.copy(boardId = 0)))
    }

    @Test
    fun `initial and reopened results are shown once without placeholder or metadata loss`() {
        val action = AiConversationAction(1, 2, "search_tasks", "Search", status = "applied", resultContent = result, createdAt = now)
        val message = AiConversationMessage(2, 3, "assistant", "I will look.", now, chargedCredits = 9, actions = listOf(action))
        assertEquals(result, message.displayContent())
        assertEquals(result, message.copy(actions = listOf(action.copy(status = "APPLIED"))).displayContent())
        assertEquals(result, message.copy().displayContent())
        assertEquals(9, message.chargedCredits)
        assertEquals("I will look.", message.copy(role = "user").displayContent())
        assertEquals("I will look.", message.copy(actions = listOf(action.copy(status = "pending"))).displayContent())
        val mutation = action.copy(name = "create_task", resultContent = "Created task.")
        assertEquals("$result\n\nCreated task.", message.copy(actions = listOf(action, mutation)).displayContent())
    }

    @Test
    fun `only completed read results replace action buttons`() {
        val action = AiConversationAction(1, 2, "search_tasks", "Search", status = "applied", resultContent = result, createdAt = now)
        assertTrue(action.hasDisplayableReadResult())
        assertTrue(action.copy(status = "APPLIED").hasDisplayableReadResult())
        assertTrue(action.copy(status = "Failed").hasDisplayableReadResult())
        assertTrue(action.copy(name = "list_boards", status = "failed").hasDisplayableReadResult())
        assertFalse(action.copy(status = "pending").hasDisplayableReadResult())
        assertFalse(action.copy(name = "create_task").hasDisplayableReadResult())
        assertFalse(action.copy(resultContent = " ").hasDisplayableReadResult())
    }

    @Test
    fun `markdown exposes only the exact bounded internal task link`() {
        val target = "/boards?workspaceId=42&taskId=61&boardId=7"
        assertEquals(KoraTaskLink(42, 61, 7), KoraTaskLink.parse(target))
        assertEquals(listOf(target), safeMarkdownLinks(result))
        assertTrue(KoraLinkPolicy.isSafe(target))
        listOf(
            "$target\n",
            "$target&taskId=2",
            "//evil$target",
            "/other",
            target.replace("42", "0"),
            target.replace("61", "999999999999"),
        ).forEach {
            assertEquals(null, KoraTaskLink.parse(it))
            assertFalse(KoraLinkPolicy.isSafe(it))
        }
    }
}
