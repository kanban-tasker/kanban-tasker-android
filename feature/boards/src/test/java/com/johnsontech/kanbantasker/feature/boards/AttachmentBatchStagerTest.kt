package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AttachmentTransferRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class AttachmentBatchStagerTest {
    private val repository = mockk<AttachmentTransferRepository>()

    @Test
    fun `stages every accepted file and retains partial failures`() =
        runTest {
            coEvery { repository.stageAndSchedule(9, 12, any()) } answers {
                val uri = thirdArg<com.johnsontech.kanbantasker.core.model.LocalContentSelection>().contentUri
                if (uri.endsWith("bad")) {
                    Outcome.Failure(AppError.Validation("Attachments must be 150 MB or smaller."))
                } else {
                    Outcome.Success("upload-${uri.substringAfterLast('/')}")
                }
            }

            val result =
                AttachmentBatchStager(repository).stage(
                    workspaceId = 9,
                    taskId = 12,
                    contentUris = listOf("content://files/one", "content://files/bad", "content://files/two"),
                )

            assertEquals(listOf("upload-one", "upload-two"), result.clientUploadIds)
            assertEquals(listOf("content://files/bad"), result.failures.map { it.contentUri })
            assertEquals("2 attachment(s) queued; 1 could not be added.", result.userMessage())
            coVerify(exactly = 3) { repository.stageAndSchedule(9, 12, any()) }
        }

    @Test
    fun `defense in depth rejects selections after twenty`() =
        runTest {
            coEvery { repository.stageAndSchedule(any(), any(), any()) } returns Outcome.Success("upload")

            val result =
                AttachmentBatchStager(repository).stage(
                    workspaceId = 1,
                    taskId = 2,
                    contentUris = (1..23).map { "content://files/$it" },
                )

            assertEquals(20, result.queuedCount)
            assertEquals(3, result.skippedCount)
            coVerify(exactly = 20) { repository.stageAndSchedule(1, 2, any()) }
        }
}
