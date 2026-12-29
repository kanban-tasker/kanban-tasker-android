package com.johnsontech.kanbantasker.attachment

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.johnsontech.kanbantasker.core.model.DownloadedAttachment
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class AttachmentSharePayload(
    val contentUri: Uri,
    val contentType: String,
    val displayName: String,
)

@Singleton
class AttachmentShareManager
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val mutex = Mutex()

        /**
         * Copies already-authorized bytes into a random, short-lived cache location. The provider
         * download URL is never retained or placed in the share Intent.
         */
        suspend fun prepare(download: DownloadedAttachment): AttachmentSharePayload =
            withContext(Dispatchers.IO) {
                mutex.withLock {
                    cleanupExpiredLocked(System.currentTimeMillis())
                    val source = validateDownloadedFile(download)
                    val shareFolder = File(shareRoot(), UUID.randomUUID().toString()).apply { mkdirs() }
                    val destination = File(shareFolder, AttachmentSharePolicy.safeFileName(download.fileName))
                    val temporary = File(shareFolder, "${destination.name}.part")
                    var completed = false
                    try {
                        source.inputStream().buffered().use { input ->
                            FileOutputStream(temporary).buffered().use(input::copyTo)
                        }
                        check(temporary.length() == download.sizeBytes) { "Attachment share copy was incomplete." }
                        check(temporary.renameTo(destination)) { "Attachment share copy could not be finalized." }
                        shareFolder.setLastModified(System.currentTimeMillis())
                        completed = true
                    } finally {
                        if (!completed) shareFolder.deleteRecursively()
                    }
                    AttachmentSharePayload(
                        contentUri =
                            FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.files",
                                destination,
                            ),
                        contentType = AttachmentSharePolicy.safeContentType(download.contentType),
                        displayName = destination.name,
                    )
                }
            }

        fun createSendIntent(payload: AttachmentSharePayload): Intent =
            Intent(Intent.ACTION_SEND).apply {
                type = payload.contentType
                putExtra(Intent.EXTRA_STREAM, payload.contentUri)
                clipData = ClipData.newUri(context.contentResolver, payload.displayName, payload.contentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

        suspend fun cleanupExpired(nowMillis: Long = System.currentTimeMillis()) =
            withContext(Dispatchers.IO) {
                mutex.withLock { cleanupExpiredLocked(nowMillis) }
            }

        private fun validateDownloadedFile(download: DownloadedAttachment): File {
            require(download.sizeBytes in 0..MAX_SHARED_ATTACHMENT_SIZE_BYTES) {
                "Attachments must be 150 MB or smaller."
            }
            val root = authorizedDownloadRoot().canonicalFile
            val source = File(download.localPath).canonicalFile
            require(source.toPath().startsWith(root.toPath()) && source.isFile) {
                "Only an authorized attachment download can be shared."
            }
            require(source.length() == download.sizeBytes) { "The authorized attachment download changed." }
            return source
        }

        private fun cleanupExpiredLocked(nowMillis: Long) {
            shareRoot().listFiles()?.forEach { folder ->
                if (AttachmentSharePolicy.isExpired(folder.lastModified(), nowMillis)) {
                    folder.deleteRecursively()
                }
            }
        }

        private fun authorizedDownloadRoot(): File = File(context.cacheDir, AUTHORIZED_DOWNLOAD_DIRECTORY)

        private fun shareRoot(): File = File(authorizedDownloadRoot(), SHARE_DIRECTORY).apply(File::mkdirs)

        private companion object {
            const val AUTHORIZED_DOWNLOAD_DIRECTORY = "authorized_downloads"
            const val SHARE_DIRECTORY = "shares"
            const val MAX_SHARED_ATTACHMENT_SIZE_BYTES = 150L * 1024 * 1024
        }
    }

internal object AttachmentSharePolicy {
    private const val SHARE_LIFETIME_MILLIS = 60L * 60 * 1000
    private val contentTypePattern = Regex("^[A-Za-z0-9!#$&^_.+-]+/[A-Za-z0-9!#$&^_.+-]+$")

    fun isExpired(
        lastModifiedMillis: Long,
        nowMillis: Long,
    ): Boolean = lastModifiedMillis <= 0L || nowMillis - lastModifiedMillis >= SHARE_LIFETIME_MILLIS

    fun safeFileName(value: String): String {
        val leaf = value.substringAfterLast('/').substringAfterLast('\\').trim()
        val normalized = leaf.filterNot(Char::isISOControl)
        return normalized.takeUnless { it.isBlank() || it == "." || it == ".." }?.take(180) ?: "attachment"
    }

    fun safeContentType(value: String): String = value.takeIf(contentTypePattern::matches) ?: "application/octet-stream"
}
