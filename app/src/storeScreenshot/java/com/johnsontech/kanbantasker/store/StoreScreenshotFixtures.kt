@file:Suppress("MagicNumber", "ktlint:standard:property-naming")

package com.johnsontech.kanbantasker.store

import com.johnsontech.kanbantasker.core.model.AiConversationDetail
import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.core.model.AttachmentStorageUsage
import com.johnsontech.kanbantasker.core.model.BillingAiCredits
import com.johnsontech.kanbantasker.core.model.BillingEntitlements
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.BillingPlan
import com.johnsontech.kanbantasker.core.model.BillingStatus
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardSnapshot
import com.johnsontech.kanbantasker.core.model.CalendarAgenda
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MyPlateAgenda
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import com.johnsontech.kanbantasker.core.model.Workspace
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant

internal object StoreScreenshotFixtures {
    val workspace =
        Workspace(
            id = 41,
            name = "Launch Studio",
            description = "A focused workspace for the mobile launch.",
            boardCount = 3,
            listCount = 3,
        )

    val columns =
        listOf(
            KanbanColumn(101, 71, "Backlog", 0, colorHex = "#5B8DEF"),
            KanbanColumn(102, 71, "In Progress", 1, maxTaskLimit = 4, colorHex = "#F59E0B"),
            KanbanColumn(103, 71, "Review", 2, maxTaskLimit = 3, colorHex = "#A855F7"),
            KanbanColumn(104, 71, "Done", 3, colorHex = "#22C55E", isCompleted = true),
        )

    val tasks =
        listOf(
            task(501, "Finalize launch checklist", "Review", "High", "Launch, Release", "2027-09-16T15:30:00Z", 2, 3),
            task(502, "Polish onboarding copy", "In Progress", "Medium", "UX, Copy", "2027-09-16T18:00:00Z", 1, 2),
            task(503, "Verify tablet layouts", "Review", "Critical", "Android, QA", "2027-09-17T16:00:00Z", 3, 4),
            task(504, "Prepare support playbook", "Backlog", "Medium", "Support, Launch", "2027-09-18T19:00:00Z"),
            task(505, "Record release notes", "In Progress", "High", "Release, Docs", "2027-09-17T20:00:00Z", 2, 2),
            task(506, "Confirm accessibility pass", "Backlog", "High", "Accessibility, QA", "2027-09-19T17:00:00Z"),
            task(507, "Ship notification polish", "Done", "Low", "Android, UX", "2027-09-15T13:00:00Z", 2, 2, finished = true),
            task(508, "Review store artwork", "Review", "Medium", "Brand, Store", "2027-09-18T14:00:00Z", 1, 3),
            task(509, "Schedule launch briefing", "Backlog", "Low", "Launch, Team", "2027-09-20T16:00:00Z"),
        )

    val tags =
        listOf(
            TaskTag(1, workspace.id, "Launch", colorHex = "#2563EB"),
            TaskTag(2, workspace.id, "Android", colorHex = "#22C55E"),
            TaskTag(3, workspace.id, "QA", colorHex = "#F59E0B"),
            TaskTag(4, workspace.id, "UX", colorHex = "#A855F7"),
            TaskTag(5, workspace.id, "Release", colorHex = "#EF4444"),
        )

    val board =
        Board(
            id = 71,
            workspaceId = workspace.id,
            workspaceName = workspace.name,
            name = "Mobile Launch",
            description = "Coordinate a confident Android release.",
            tasks = tasks,
        )
    val boardSnapshot = BoardSnapshot(board = board, columns = columns, tasks = tasks, tags = tags)

    val lists =
        listOf(
            TaskList(
                id = 81,
                workspaceId = workspace.id,
                name = "Launch essentials",
                notes = "Small details that make launch day calm.",
                colorHex = "#2563EB",
                items =
                    listOf(
                        listItem(801, 81, "Confirm support coverage", "Launch, Support", "2027-09-16T14:00:00Z"),
                        listItem(802, 81, "Share stakeholder update", "Launch, Team", "2027-09-16T17:00:00Z"),
                        listItem(803, 81, "Archive superseded assets", "Store", "2027-09-18T18:00:00Z", complete = true),
                    ),
            ),
            TaskList(
                id = 82,
                workspaceId = workspace.id,
                name = "Quality pass",
                colorHex = "#A855F7",
                items =
                    listOf(
                        listItem(804, 82, "Large-text walkthrough", "Accessibility, QA", "2027-09-17T15:00:00Z"),
                        listItem(805, 82, "Offline launch check", "Android, QA", "2027-09-17T19:00:00Z"),
                    ),
            ),
        )

    val todayAgenda =
        TodayAgenda(
            dueToday = tasks.filter { it.id in setOf(501, 502) },
            overdue = listOf(tasks.first { it.id == 507 }),
            upcoming = tasks.filter { it.id in setOf(503, 504, 508) },
            highPriority = tasks.filter { it.effectivePriority.isHighAttention },
            listItemsDueToday = lists.flatMap(TaskList::items).filter { it.id in setOf(801, 802) },
        )

    val myPlateAgenda = MyPlateAgenda(tasks = tasks.filterNot { it.finishedAt != null }, boards = listOf(board))
    val calendarAgenda = CalendarAgenda(tasks = tasks)

    val featuredTask = tasks.first { it.id == 501 }

    val koraConversation: AiConversationDetail =
        AiConversationDetail(
            id = 901,
            workspaceId = workspace.id,
            boardId = board.id,
            title = "Plan a focused launch day",
            createdAt = instant("2027-09-16T12:00:00Z"),
            updatedAt = instant("2027-09-16T12:04:00Z"),
            lastMessageAt = instant("2027-09-16T12:04:00Z"),
            messages =
                listOf(
                    AiConversationMessage(
                        911,
                        901,
                        "user",
                        "Help me sequence the highest-impact launch work for today.",
                        instant("2027-09-16T12:00:00Z"),
                    ),
                    AiConversationMessage(
                        912,
                        901,
                        "assistant",
                        "Start with the release checklist, then unblock tablet QA. I grouped the remaining work into a focused afternoon plan and left room for the support briefing.",
                        instant("2027-09-16T12:01:00Z"),
                        chargedCredits = 6,
                    ),
                    AiConversationMessage(
                        913,
                        901,
                        "user",
                        "Keep the store-art review after QA and before the briefing.",
                        instant("2027-09-16T12:03:00Z"),
                    ),
                    AiConversationMessage(
                        914,
                        901,
                        "assistant",
                        "Done. Store-art review now follows QA, with the launch briefing as the final scheduled block.",
                        instant("2027-09-16T12:04:00Z"),
                        chargedCredits = 4,
                    ),
                ),
        )

    val billingOverview =
        BillingOverview(
            plans =
                listOf(
                    BillingPlan("free", "Free Cloud", "A focused start for personal planning.", "none", features = freeFeatures()),
                    BillingPlan(
                        "personal",
                        "Personal",
                        "Cloud sync, attachments, Kora, and flexible planning.",
                        "month",
                        "USD",
                        599,
                        personalFeatures(),
                    ),
                ),
            status =
                BillingStatus(
                    productCode = "kanban_tasker",
                    accountId = "synthetic-store-preview",
                    planCode = "personal",
                    subscriptionStatus = "active",
                    currentPeriodStart = instant("2027-09-16T00:00:00Z"),
                    currentPeriodEnd = instant("2027-10-16T00:00:00Z"),
                    provider = "google_play",
                    accessSource = "provider_subscription",
                    accessExpiresAt = instant("2027-10-16T00:00:00Z"),
                    managementMode = "play_store",
                ),
            entitlements = BillingEntitlements("kanban_tasker", "synthetic-store-preview", "personal", "active", personalFeatures()),
            storageUsage =
                AttachmentStorageUsage(
                    limitBytes = 5_000_000_000,
                    availableBytes = 5_000_000_000,
                    attachmentsEnabled = true,
                    percentUsed = 0.0,
                ),
            aiCredits =
                BillingAiCredits(
                    aiEnabled = true,
                    monthlyIncludedAmount = 250,
                    monthlyIncludedRemaining = 250,
                    purchasedRemaining = 1_500,
                    totalRemaining = 2_500,
                    refreshesAt = instant("2027-10-16T00:00:00Z"),
                    currentPeriodIncludedGranted = 250,
                    rolledOverIncludedRemaining = 750,
                    totalIncludedRemaining = 1_000,
                    nextIncludedGrantAt = instant("2027-10-16T00:00:00Z"),
                    rolloverEnabled = true,
                ),
        )

    private fun freeFeatures() =
        mapOf(
            "workspace_access" to JsonPrimitive(true),
            "max_workspaces" to JsonPrimitive(1),
            "max_boards" to JsonPrimitive(3),
            "max_tasks" to JsonPrimitive(75),
            "attachments_enabled" to JsonPrimitive(false),
            "ai_enabled" to JsonPrimitive(false),
        )

    private fun personalFeatures() =
        mapOf(
            "workspace_access" to JsonPrimitive(true),
            "max_workspaces" to JsonPrimitive(-1),
            "max_boards" to JsonPrimitive(-1),
            "max_tasks" to JsonPrimitive(-1),
            "max_lists" to JsonPrimitive(-1),
            "max_list_items" to JsonPrimitive(-1),
            "attachments_enabled" to JsonPrimitive(true),
            "storage.attachment_bytes" to JsonPrimitive(5_000_000_000),
            "ai_enabled" to JsonPrimitive(true),
            "usage.ai_credits.monthly" to JsonPrimitive(250),
            "usage.ai_credits.rollover" to JsonPrimitive(true),
            "integrations.microsoft_todo" to JsonPrimitive(true),
        )

    private fun task(
        id: Int,
        title: String,
        column: String,
        priority: String,
        taskTags: String,
        dueAt: String,
        completeSteps: Int = 0,
        stepCount: Int = 0,
        finished: Boolean = false,
    ) = KanbanTask(
        id = id,
        boardId = boardId,
        title = title,
        description = "Keep the Mobile Launch moving with clear ownership and a confident next step.",
        category = column,
        positionKey = id.toLong(),
        priority = priority,
        colorKey = priority,
        tags = taskTags,
        dueAt = instant(dueAt),
        finishedAt = instant(dueAt).takeIf { finished },
        reminderOffsetMinutes = 30,
        steps =
            (1..stepCount).map { index ->
                TaskStep(index, id, checklistTitle(index), index <= completeSteps, index - 1)
            },
        workspaceId = workspace.id,
        workspaceName = workspace.name,
        boardName = "Mobile Launch",
        columnName = column,
    )

    private fun listItem(
        id: Int,
        listId: Int,
        title: String,
        itemTags: String,
        dueAt: String,
        complete: Boolean = false,
    ) = TaskListItem(
        id = id,
        listId = listId,
        title = title,
        tags = itemTags,
        isCompleted = complete,
        dueAt = instant(dueAt),
        workspaceId = workspace.id,
        workspaceName = workspace.name,
        listName = if (listId == 81) "Launch essentials" else "Quality pass",
    )

    private fun checklistTitle(index: Int): String =
        when (index) {
            1 -> "Confirm owner and acceptance criteria"
            2 -> "Review the latest build"
            3 -> "Capture final approval"
            else -> "Share the completed update"
        }

    private fun instant(value: String) = InstantValue(Instant.parse(value))

    private const val boardId = 71
}
