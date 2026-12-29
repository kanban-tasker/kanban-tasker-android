package com.johnsontech.kanbantasker.attachment

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.johnsontech.kanbantasker.core.data.AttachmentTransferStore
import com.johnsontech.kanbantasker.core.model.DownloadedAttachment
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException

@RunWith(AndroidJUnit4::class)
class AttachmentShareManagerInstrumentedTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val downloadRoot = File(context.cacheDir, "authorized_downloads")

    @After
    fun cleanUp() {
        downloadRoot.deleteRecursively()
    }

    @Test
    fun authorizedDownloadIsCopiedAndSharedReadOnly() =
        runTest {
            val source =
                File(downloadRoot, "91/report.pdf").apply {
                    parentFile?.mkdirs()
                    writeText("authorized bytes")
                }
            val manager = AttachmentShareManager(context)

            val payload =
                manager.prepare(
                    DownloadedAttachment(
                        localPath = source.absolutePath,
                        fileName = "report.pdf",
                        contentType = "application/pdf",
                        sizeBytes = source.length(),
                    ),
                )
            val sendIntent = manager.createSendIntent(payload)

            assertNotEquals(source.absolutePath, payload.contentUri.path)
            assertEquals(Intent.ACTION_SEND, sendIntent.action)
            assertEquals("application/pdf", sendIntent.type)
            assertTrue(sendIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertTrue(sendIntent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION == 0)
            assertEquals(payload.contentUri, sendIntent.clipData?.getItemAt(0)?.uri)
            @Suppress("DEPRECATION")
            val streamUri = sendIntent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
            assertEquals(payload.contentUri, streamUri)
        }

    @Test
    fun clearingAccountRevokesCachedShareUriAndRejectsOldDownload() =
        runTest {
            val source =
                File(downloadRoot, "privacy-fixture/report.txt").apply {
                    parentFile?.mkdirs()
                    writeText("disposable privacy fixture")
                }
            val download = DownloadedAttachment(source.absolutePath, source.name, "text/plain", source.length())
            val manager = AttachmentShareManager(context)
            val payload = manager.prepare(download)
            assertEquals(
                "disposable privacy fixture",
                context.contentResolver.openInputStream(payload.contentUri)?.bufferedReader()?.use {
                    it.readText()
                },
            )

            AttachmentTransferStore(context).clearAccount("readiness-privacy-fixture", -77)

            assertTrue(!source.exists())
            assertThrows(FileNotFoundException::class.java) {
                context.contentResolver.openInputStream(payload.contentUri)?.close()
            }
            val rejected = runCatching { manager.prepare(download) }.exceptionOrNull()
            assertTrue(rejected is IllegalArgumentException)
        }

    @Test(expected = IllegalArgumentException::class)
    fun fileOutsideAuthorizedDownloadCacheIsRejected() =
        runTest {
            val source = File(context.cacheDir, "not-authorized.txt").apply { writeText("private") }
            try {
                AttachmentShareManager(context).prepare(
                    DownloadedAttachment(source.absolutePath, source.name, "text/plain", source.length()),
                )
            } finally {
                source.delete()
            }
        }

    @Test
    fun expiredShareCopiesAreRemoved() =
        runTest {
            val now = 20_000_000L
            val oldFolder = File(downloadRoot, "shares/old").apply { mkdirs() }
            File(oldFolder, "old.txt").writeText("old")
            oldFolder.setLastModified(now - 3_600_000L)

            AttachmentShareManager(context).cleanupExpired(now)

            assertTrue(!oldFolder.exists())
        }
}
