package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.model.AccountDeletionResult
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoSnapshot
import com.johnsontech.kanbantasker.core.model.SendAiMessageResult
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST

class NetworkContractTest {
    @Test fun `unauthorized request retains temporary refresh failure through authenticator and mapper`() {
        val coordinator = mockk<AuthTokenCoordinator>()
        val owner = AuthenticatedSessionSnapshot(7, 1, "stale")
        every { coordinator.sessionSnapshot() } returns owner
        val request =
            Request
                .Builder()
                .url("https://api.example.test/api/v1/workspaces")
                .tag(PinnedRequestAuthentication::class.java, PinnedRequestAuthentication(owner, null))
                .build()
        val response =
            Response
                .Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(401)
                .message("Unauthorized")
                .build()
        val errors =
            listOf(
                com.johnsontech.kanbantasker.core.common.AppError
                    .Network("Offline"),
                com.johnsontech.kanbantasker.core.common.AppError
                    .RateLimited(120_000),
            )
        for (error in errors) {
            coEvery { coordinator.refreshOwnedSession(owner) } answers {
                SessionRefreshException.throwIfTransient(error)
                false
            }
            val caught = runCatching { SessionAuthenticator(coordinator).authenticate(null, response) }.exceptionOrNull()
            assertEquals(error, NetworkErrorMapper().map(requireNotNull(caught)))
        }
        coEvery { coordinator.refreshOwnedSession(owner) } returns false
        assertNull(SessionAuthenticator(coordinator).authenticate(null, response))
    }

    @Test
    fun `exact task lookup uses authenticated workspace endpoint without list filtering`() {
        val method = KanbanApiService::class.java.declaredMethods.single { it.name == "task" }
        assertEquals("api/v1/workspaces/{workspaceId}/tasks/{taskId}", method.getAnnotation(GET::class.java)?.value)
        val paths =
            method.parameterAnnotations
                .flatten()
                .filterIsInstance<retrofit2.http.Path>()
                .map { it.value }
        assertEquals(listOf("workspaceId", "taskId"), paths)
        assertFalse(method.parameterAnnotations.flatten().any { it is retrofit2.http.Query })
    }

    @Test
    fun `session authenticator refreshes once for the bearer token that failed`() {
        val coordinator = mockk<AuthTokenCoordinator>()
        val owner = AuthenticatedSessionSnapshot(7, 1, "stale-access-token")
        val request =
            Request
                .Builder()
                .url("https://api.example.test/api/v1/workspaces")
                .header("Authorization", "Bearer stale-access-token")
                .tag(PinnedRequestAuthentication::class.java, PinnedRequestAuthentication(owner, null))
                .build()
        val response =
            Response
                .Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(401)
                .message("Unauthorized")
                .build()
        coEvery { coordinator.refreshOwnedSession(owner) } returns true
        every { coordinator.sessionSnapshot() } returns AuthenticatedSessionSnapshot(7, 1, "fresh-access-token")

        val retry = SessionAuthenticator(coordinator).authenticate(route = null, response = response)

        assertEquals("Bearer fresh-access-token", retry?.header("Authorization"))
        coVerify(exactly = 1) { coordinator.refreshOwnedSession(owner) }
    }

    @Test
    fun `session refresh uses an independent dispatcher from authenticated requests`() {
        val coordinator = mockk<AuthTokenCoordinator>(relaxed = true)
        val environment =
            EnvironmentConfig(
                name = "production",
                apiBaseUrl = "https://api.example.test/",
                webBaseUrl = "https://cloud.example.test/",
                applicationId = "com.example.app",
                versionName = "1.0.0",
                playBillingEnabled = false,
            )

        val transport = KanbanTransport()
        val authenticated = authenticatedHttpClient(environment, coordinator, transport = transport)
        val session = sessionHttpClient(environment, transport)

        assertTrue(authenticated.authenticator is SessionAuthenticator)
        assertFalse(session.authenticator is SessionAuthenticator)
        assertNotSame(authenticated.dispatcher, session.dispatcher)
        assertTrue(authenticated.connectionPool === session.connectionPool)
        assertTrue(authenticated.sslSocketFactory === session.sslSocketFactory)
        assertTrue(session.interceptors.none { it is BearerTokenInterceptor || it is EnvironmentAccessInterceptor })
        assertTrue(authenticated.interceptors.any { it is BearerTokenInterceptor })
        assertNotSame(authenticated.connectionPool, sessionHttpClient(environment, KanbanTransport()).connectionPool)
    }

    @Test
    fun `refresh endpoint belongs only to the independent session service`() {
        val refresh = KanbanSessionApiService::class.java.declaredMethods.single { it.name == "refreshSession" }

        assertEquals("api/v1/auth/session/refresh", refresh.getAnnotation(POST::class.java)?.value)
        assertFalse(KanbanApiService::class.java.declaredMethods.any { it.name == "refreshSession" })
    }

    @Test
    fun `step updates use the backend save-step route and verb`() {
        val method = KanbanApiService::class.java.declaredMethods.single { it.name == "updateStep" }

        assertEquals(
            "api/v1/workspaces/{workspaceId}/tasks/{taskId}/steps",
            method.getAnnotation(POST::class.java)?.value,
        )
        assertNull(method.getAnnotation(PATCH::class.java))
    }

    @Test
    fun `column reorder body is a raw id array`() {
        val encoded = NetworkJson.encodeToString(ListSerializer(Int.serializer()), listOf(4, 7, 9))

        assertEquals("[4,7,9]", encoded)
    }

    @Test
    fun `checklist reorder uses canonical workspace route and object body`() {
        val method = KanbanApiService::class.java.declaredMethods.single { it.name == "reorderTaskSteps" }
        val encoded = NetworkJson.encodeToString(ReorderTaskStepsRequest.serializer(), ReorderTaskStepsRequest(listOf(12, 18, 25)))

        assertEquals(
            "api/v1/workspaces/{workspaceId}/tasks/{taskId}/steps/reorder",
            method.getAnnotation(POST::class.java)?.value,
        )
        assertEquals("{\"orderedStepIds\":[12,18,25]}", encoded)
    }

    @Test
    fun `secondary cloud mutations use the exact backend routes and verbs`() {
        val unlink = KanbanApiService::class.java.declaredMethods.single { it.name == "unlinkIdentity" }
        val updateActivity = KanbanApiService::class.java.declaredMethods.single { it.name == "updateTaskActivity" }
        val deleteActivity = KanbanApiService::class.java.declaredMethods.single { it.name == "deleteTaskActivity" }
        val importOne = KanbanApiService::class.java.declaredMethods.single { it.name == "microsoftTodoImportOne" }

        assertEquals("api/v1/auth/identities/{identityId}/unlink", unlink.getAnnotation(POST::class.java)?.value)
        assertEquals(
            "api/v1/workspaces/{workspaceId}/tasks/{taskId}/activity/{activityId}",
            updateActivity.getAnnotation(PATCH::class.java)?.value,
        )
        assertEquals(
            "api/v1/workspaces/{workspaceId}/tasks/{taskId}/activity/{activityId}",
            deleteActivity.getAnnotation(DELETE::class.java)?.value,
        )
        assertEquals(
            "api/v1/microsoft-todo/tasks/{listId}/{taskId}/import",
            importOne.getAnnotation(POST::class.java)?.value,
        )
    }

    @Test
    fun `Kora usage quote uses the Kanban proxy contract and preserves nullable board context`() {
        val method = KanbanApiService::class.java.declaredMethods.single { it.name == "quoteAiUsage" }
        val request =
            AiUsageQuoteWireRequest(
                messages =
                    listOf(
                        AiConversationContextMessage("system", "Workspace snapshot"),
                        AiConversationContextMessage("user", "Plan the launch"),
                    ),
                workspaceId = "42",
                boardId = null,
            )
        val json = NetworkJson.parseToJsonElement(NetworkJson.encodeToString(request)).jsonObject

        assertEquals("api/v1/billing/usage/ai-chat/quote", method.getAnnotation(POST::class.java)?.value)
        assertEquals("42", json.getValue("workspaceId").jsonPrimitive.content)
        assertFalse(json.containsKey("boardId"))
        assertEquals(2, json.getValue("messages").jsonArray.size)
        assertFalse(json.containsKey("allowDestructiveActions"))
    }

    @Test
    fun `workspace export status and signed link are separate authorized calls`() {
        val status = KanbanApiService::class.java.declaredMethods.single { it.name == "workspaceExport" }
        val link = KanbanApiService::class.java.declaredMethods.single { it.name == "workspaceExportDownloadLink" }
        val cancel = KanbanApiService::class.java.declaredMethods.single { it.name == "cancelWorkspaceExport" }

        assertEquals("api/v1/workspace-exports/{exportId}", status.getAnnotation(GET::class.java)?.value)
        assertEquals(
            "api/v1/workspace-exports/{exportId}/download-link",
            link.getAnnotation(POST::class.java)?.value,
        )
        assertEquals("api/v1/workspace-exports/{exportId}", cancel.getAnnotation(DELETE::class.java)?.value)
    }

    @Test
    fun `tag writes contain only user editable fields`() {
        val json =
            NetworkJson
                .parseToJsonElement(
                    NetworkJson.encodeToString(TaskTagWriteRequest("Release", "#2563EB")),
                ).jsonObject

        assertEquals(setOf("name", "colorHex"), json.keys)
    }

    @Test
    fun `required Android auth and push discriminators are serialized`() {
        val auth =
            NetworkJson
                .parseToJsonElement(
                    NetworkJson.encodeToString(AuthSessionRequest("android", "Pixel")),
                ).jsonObject
        val push =
            NetworkJson
                .parseToJsonElement(
                    NetworkJson.encodeToString(
                        RegisterPushEndpointRequest(
                            provider = "fcm",
                            deviceType = "android",
                            deviceId = "installation-id",
                            token = "registration-token",
                            userAgent = "Pixel",
                        ),
                    ),
                ).jsonObject

        assertEquals("android", auth.getValue("clientKind").jsonPrimitive.content)
        assertEquals("fcm", push.getValue("provider").jsonPrimitive.content)
        assertEquals("android", push.getValue("deviceType").jsonPrimitive.content)
    }

    @Test
    fun `account deletion warning codes decode while older responses remain compatible`() {
        val oldResult =
            NetworkJson.decodeFromString<AccountDeletionResult>(
                """{"deleted":true,"message":"Account deleted.","warnings":[]}""",
            )
        val warnedResult =
            NetworkJson.decodeFromString<AccountDeletionResult>(
                """{"deleted":true,"warnings":[],"warningCodes":["apple_revoke_failed"]}""",
            )

        assertEquals(emptyList<String>(), oldResult.warningCodes)
        assertEquals(listOf("apple_revoke_failed"), warnedResult.warningCodes)
    }

    @Test
    fun `Microsoft identity link response decodes its server envelope`() {
        val response =
            NetworkJson.decodeFromString<IdentityLinkResponseWire>(
                """
                {
                  "user": {
                    "id": 23,
                    "displayName": "Android User",
                    "email": "android@example.com",
                    "billingEmail": "android@example.com",
                    "billingDisplayName": "Android User",
                    "identities": [
                      {
                        "id": 91,
                        "provider": "microsoft",
                        "issuer": "https://login.microsoftonline.com/tenant/v2.0",
                        "subject": "subject",
                        "tenantId": "tenant",
                        "email": "android@example.com",
                        "emailVerified": true,
                        "displayName": "Android User",
                        "createdAt": "2026-08-01T12:00:00Z",
                        "lastUsedAt": "2026-08-01T12:00:00Z"
                      }
                    ]
                  },
                  "result": "linked"
                }
                """.trimIndent(),
            )

        assertEquals("linked", response.result)
        assertEquals(
            91,
            response.user.identities
                .single()
                .id,
        )
    }

    @Test
    fun `attachment session matches the direct-storage contract`() {
        val session =
            NetworkJson.decodeFromString<AttachmentUploadSessionWire>(
                """
                {
                  "attachment": {
                    "id": 11,
                    "workspaceId": 2,
                    "taskId": 7,
                    "fileName": "stored-name.png",
                    "originalFileName": "screenshot.png",
                    "contentType": "image/png",
                    "sizeBytes": 4096,
                    "isCloudAttachment": true,
                    "uploadStatus": "Pending",
                    "createdAt": "2026-08-01T12:00:00Z",
                    "completedAt": null
                  },
                  "uploadUrl": "https://storage.example/upload",
                  "expiresAt": "2026-08-01T12:15:00Z",
                  "requiredHeaders": { "x-ms-blob-type": "BlockBlob" },
                  "transferMode": "single",
                  "singleUploadThresholdBytes": 8388608,
                  "blockSizeBytes": 4194304,
                  "blockUploadConcurrency": 3,
                  "maxFileSizeBytes": 157286400
                }
                """.trimIndent(),
            )

        assertEquals("screenshot.png", session.attachment.originalFileName)
        assertEquals("single", session.transferMode)
        assertEquals(157286400L, session.maxFileSizeBytes)

        val unbounded = 9_007_199_254_740_991L
        val direct = session.copy(singleUploadThresholdBytes = unbounded, maxFileSizeBytes = unbounded)
        val wire = NetworkJson.encodeToString(AttachmentUploadSessionWire.serializer(), direct)
        assertEquals(direct, NetworkJson.decodeFromString<AttachmentUploadSessionWire>(wire))
    }

    @Test
    fun `feedback submission request is flat and uses screenshot descriptors`() {
        val request =
            CreateFeedbackSubmissionRequest(
                clientSubmissionId = "764b1faa-765a-4e56-89f2-e459c2560717",
                screenshots =
                    listOf(
                        FeedbackScreenshotDescriptorWire(
                            clientAttachmentId = "c07deee5-97aa-4ed0-b3a6-5d1afe750ad7",
                            displayOrder = 0,
                            fileName = "screen.png",
                            contentType = "image/png",
                            sizeBytes = 1024,
                            sha256 = "abcd",
                        ),
                    ),
                category = "bug",
                message = "Something failed",
                canContact = true,
                clientKind = "android",
            )
        val json = NetworkJson.parseToJsonElement(NetworkJson.encodeToString(request)).jsonObject

        assertFalse(json.containsKey("feedback"))
        assertFalse(json.containsKey("attachments"))
        assertEquals("android", json.getValue("clientKind").jsonPrimitive.content)
        assertEquals(
            0,
            json
                .getValue("screenshots")
                .jsonArray
                .single()
                .jsonObject
                .getValue("displayOrder")
                .jsonPrimitive.content
                .toInt(),
        )
    }

    @Test
    fun `Google Play catalog and verification response match the proxy contract`() {
        val catalog =
            NetworkJson.decodeFromString<GooglePlayCatalogWire>(
                """
                {
                  "packageName": "com.johnsontech.kanbantasker",
                  "items": [
                    {
                      "planCode": "personal_monthly",
                      "productId": "personal_monthly",
                      "productType": "subscription",
                      "basePlanId": "monthly",
                      "creditAmount": null
                    },
                    {
                      "planCode": "ai_credits_500",
                      "productId": "ai_credits_500",
                      "productType": "one_time",
                      "basePlanId": null,
                      "creditAmount": 500
                    }
                  ]
                }
                """.trimIndent(),
            )
        val verification =
            NetworkJson.decodeFromString<GooglePlayPurchaseVerifyResponseWire>(
                """
                {
                  "provider": "google_play",
                  "productCode": "kanban_tasker",
                  "planCode": "ai_credits_500",
                  "productId": "ai_credits_500",
                  "basePlanId": null,
                  "status": "fulfilled",
                  "fulfilled": true,
                  "subscriptionEntitled": null,
                  "purchaseId": 12,
                  "subscriptionId": null,
                  "finalizationStatus": "consumed",
                  "creditGrant": {
                    "id": 44,
                    "productCode": "kanban_tasker",
                    "planCode": "ai_credits_500",
                    "meterCode": "ai_credits",
                    "grantType": "purchase",
                    "creditsGranted": 500,
                    "creditsRemaining": 500,
                    "createdAt": "2026-08-01T12:00:00Z"
                  }
                }
                """.trimIndent(),
            )

        assertEquals("monthly", catalog.items.first().basePlanId)
        assertEquals(500, catalog.items.last().creditAmount)
        assertNotNull(verification.creditGrant)
        assertEquals(500, verification.creditGrant?.creditsGranted)
    }

    @Test
    fun `agenda response accepts the backend enriched task and list item shapes`() {
        val agenda =
            NetworkJson.decodeFromString<TodayAgenda>(
                """
                {
                  "dueToday": [
                    {
                      "workspaceId": 3,
                      "workspaceName": "Cloud",
                      "boardName": "Product",
                      "columnName": "Doing",
                      "checklistCount": 2,
                      "completedChecklistCount": 1,
                      "id": 14,
                      "boardId": 8,
                      "title": "Ship Android",
                      "description": "Finish parity",
                      "category": "Doing",
                      "positionKey": 1024,
                      "colorKey": "High",
                      "tags": "mobile,release",
                      "isArchived": false,
                      "steps": [],
                      "attachments": [],
                      "activityEntries": []
                    }
                  ],
                  "overdue": [],
                  "upcoming": [],
                  "highPriority": [],
                  "listItemsDueToday": [
                    {
                      "workspaceId": 3,
                      "workspaceName": "Cloud",
                      "listName": "Launch",
                      "id": 31,
                      "listId": 6,
                      "title": "Run device matrix",
                      "isCompleted": false,
                      "sortOrder": 0,
                      "createdAt": "2026-08-01T12:00:00Z"
                    }
                  ]
                }
                """.trimIndent(),
            )

        assertEquals("Cloud", agenda.dueToday.single().workspaceName)
        assertEquals(2, agenda.dueToday.single().checklistCount)
        assertEquals("Launch", agenda.listItemsDueToday.single().listName)
    }

    @Test
    fun `Microsoft To Do refresh accepts cached snapshot and server summary`() {
        val snapshot =
            NetworkJson.decodeFromString<MicrosoftTodoSnapshot>(
                """
                {
                  "accountName": "android@example.com",
                  "lists": [
                    {
                      "id": 1,
                      "userProfileId": 23,
                      "accountName": "android@example.com",
                      "externalListId": "list-1",
                      "displayName": "Tasks",
                      "isSelected": true,
                      "lastRefreshedAt": "2026-08-01T12:00:00Z"
                    }
                  ],
                  "tasks": [
                    {
                      "id": 2,
                      "userProfileId": 23,
                      "accountName": "android@example.com",
                      "externalListId": "list-1",
                      "externalListName": "Tasks",
                      "externalTaskId": "task-1",
                      "eTag": "etag",
                      "title": "Imported task",
                      "body": "Details",
                      "importance": "normal",
                      "status": "notStarted",
                      "categories": "",
                      "isReminderOn": false,
                      "checklistCount": 0,
                      "completedChecklistCount": 0,
                      "lastRefreshedAt": "2026-08-01T12:00:00Z"
                    }
                  ],
                  "summary": {
                    "accountName": "android@example.com",
                    "lastRefreshAt": "2026-08-01T12:00:00Z",
                    "cachedTaskCount": 1
                  }
                }
                """.trimIndent(),
            )

        assertEquals("Tasks", snapshot.lists.single().displayName)
        assertEquals("task-1", snapshot.tasks.single().externalTaskId)
    }

    @Test
    fun `AI message response accepts persisted conversation and action fields`() {
        val response =
            NetworkJson.decodeFromString<SendAiMessageResult>(
                """
                {
                  "conversation": {
                    "id": 101,
                    "workspaceId": 3,
                    "boardId": 8,
                    "title": "Launch help",
                    "createdAt": "2026-08-01T12:00:00Z",
                    "updatedAt": "2026-08-01T12:01:00Z",
                    "lastMessageAt": "2026-08-01T12:01:00Z",
                    "messages": []
                  },
                  "userMessage": {
                    "id": 201,
                    "conversationId": 101,
                    "role": "user",
                    "content": "Move the launch task",
                    "createdAt": "2026-08-01T12:00:30Z",
                    "clientMessageId": "5ef80aa2-505d-4fb8-a810-4ca3b47bb5b0",
                    "actions": []
                  },
                  "assistantMessage": {
                    "id": 202,
                    "conversationId": 101,
                    "role": "assistant",
                    "content": "I prepared the move.",
                    "createdAt": "2026-08-01T12:01:00Z",
                    "provider": "openai",
                    "model": "model",
                    "billingReservationId": "reservation",
                    "billingUsageEventId": "usage",
                    "actions": [
                      {
                        "id": 301,
                        "conversationMessageId": 202,
                        "name": "move_task",
                        "description": "Move a task",
                        "arguments": { "taskId": 14 },
                        "status": "pending",
                        "resultContent": "",
                        "success": null,
                        "isAutoApplied": false,
                        "createdAt": "2026-08-01T12:01:00Z",
                        "executionStartedAt": null,
                        "appliedAt": null
                      }
                    ]
                  }
                }
                """.trimIndent(),
            )

        assertPersistedAiResponse(response)
    }

    private fun assertPersistedAiResponse(response: SendAiMessageResult) {
        assertEquals(101L, response.conversation.id)
        assertEquals(
            "move_task",
            response.assistantMessage.actions
                .single()
                .name,
        )
    }
}
