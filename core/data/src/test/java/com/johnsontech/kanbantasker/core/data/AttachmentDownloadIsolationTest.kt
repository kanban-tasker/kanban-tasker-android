package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.network.AttachmentDownloadLinkWire
import com.johnsontech.kanbantasker.core.network.DirectStorageClient
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AttachmentDownloadIsolationTest {
    @Test
    fun `late cancelled callback cannot remove a replacement download file`() =
        runTest {
            val folder = Files.createTempDirectory("download-isolation-").toFile()
            val destination = File(folder, "attachment.txt")
            val api = mockk<KanbanApiService>()
            val store = mockk<AttachmentTransferStore>()
            val storage = mockk<DirectStorageClient>()
            val link = mockk<AttachmentDownloadLinkWire>()
            every { link.downloadUrl } returns "https://storage.invalid/attachment"
            every { link.fileName } returns destination.name
            every { link.contentType } returns "text/plain"
            every { link.sizeBytes } returns 3
            coEvery { api.attachmentDownloadLink(1, 2, 3) } returns link
            every { store.downloadDestination(3, destination.name) } returns destination
            val executor = AttachmentTransferExecutor(mockk(), mockk(), mockk(), api, storage, store)
            val started = CompletableDeferred<Unit>()
            val attempts = mutableListOf<File>()
            coEvery { storage.download(any(), any(), any(), any()) } coAnswers {
                val temporary = secondArg<File>()
                attempts.add(temporary)
                temporary.writeText("new")
                if (attempts.size == 1) {
                    started.complete(Unit)
                    suspendCancellableCoroutine<Unit> { }
                } else {
                    // OkHttp may finish cancellation cleanup after the caller has restarted.
                    attempts.first().delete()
                }
            }
            val cancelled = launch { executor.download(1, 2, 3) }
            try {
                started.await()
                cancelled.cancelAndJoin()
                val result = executor.download(1, 2, 3)
                assertNotEquals(attempts[0], attempts[1])
                assertEquals(destination.absolutePath, result.localPath)
                assertEquals("new", destination.readText())
                assertEquals(listOf(destination), folder.listFiles()?.toList())
            } finally {
                cancelled.cancelAndJoin()
                folder.listFiles()?.forEach { it.delete() }
                folder.delete()
            }
        }
}
