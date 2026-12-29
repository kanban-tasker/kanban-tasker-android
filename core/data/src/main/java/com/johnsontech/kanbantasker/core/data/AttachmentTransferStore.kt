package com.johnsontech.kanbantasker.core.data

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.OpenableColumns
import com.johnsontech.kanbantasker.core.model.AttachmentTransfer
import com.johnsontech.kanbantasker.core.model.AttachmentTransferPhase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AttachmentTransferStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val files = AttachmentTransferFiles(context)
        private val mutex = Mutex()
        private val mutableJobs = MutableStateFlow(files.loadAllJobs())
        val jobs: StateFlow<List<AttachmentTransferJob>> = mutableJobs.asStateFlow()

        suspend fun stage(
            environment: String,
            accountId: Int,
            workspaceId: Int,
            taskId: Int,
            contentUri: String,
        ): AttachmentTransferJob =
            withContext(Dispatchers.IO) {
                val uri = Uri.parse(contentUri)
                val metadata = context.contentResolver.readMetadata(uri)
                if (metadata.sizeBytes >= 0) requireAllowedAttachmentSize(metadata.sizeBytes)
                val clientUploadId = UUID.randomUUID().toString()
                val folder = transferAccountFolder(context, environment, accountId)
                folder.mkdirs()
                val stagedFile = File(folder, "$clientUploadId.bin")
                val copied = files.copyAndHash(uri, stagedFile)
                val job =
                    AttachmentTransferJob(
                        clientUploadId = clientUploadId,
                        environment = environment,
                        accountId = accountId,
                        workspaceId = workspaceId,
                        taskId = taskId,
                        attachmentId = null,
                        fileName = sanitizeFileName(metadata.fileName),
                        contentType = metadata.contentType,
                        sizeBytes = copied.sizeBytes,
                        sha256 = copied.sha256,
                        phase = AttachmentTransferPhase.QUEUED,
                        message = null,
                    )
                mutex.withLock {
                    files.save(job)
                    publish(job)
                }
                job
            }

        suspend fun find(clientUploadId: String): AttachmentTransferJob? =
            mutex.withLock {
                mutableJobs.value.firstOrNull { it.clientUploadId == clientUploadId }
            }

        suspend fun update(job: AttachmentTransferJob) =
            mutex.withLock {
                files.save(job)
                publish(job)
            }

        fun reportProgress(
            clientUploadId: String,
            bytesTransferred: Long,
        ) {
            mutableJobs.update { jobs ->
                jobs.map { job ->
                    if (job.clientUploadId == clientUploadId) {
                        job.copy(
                            bytesTransferred = maxOf(job.bytesTransferred, bytesTransferred.coerceAtMost(job.sizeBytes)),
                        )
                    } else {
                        job
                    }
                }
            }
        }

        suspend fun discardContent(clientUploadId: String) =
            withContext(Dispatchers.IO) {
                find(clientUploadId)?.let(files::deleteStagedFile)
            }

        suspend fun finish(job: AttachmentTransferJob) =
            withContext(Dispatchers.IO) {
                mutex.withLock {
                    files.deleteJobFiles(job)
                    publish(job)
                }
            }

        suspend fun clearAccount(
            environment: String,
            accountId: Int,
        ): List<String> =
            withContext(Dispatchers.IO) {
                mutex.withLock {
                    val removed =
                        mutableJobs.value
                            .filter { it.environment == environment && it.accountId == accountId }
                            .map(AttachmentTransferJob::clientUploadId)
                    files.deleteAccount(environment, accountId)
                    mutableJobs.value =
                        mutableJobs.value.filterNot {
                            it.environment == environment && it.accountId == accountId
                        }
                    removed
                }
            }

        suspend fun clearEnvironment(environment: String): List<String> =
            withContext(Dispatchers.IO) {
                mutex.withLock {
                    val removed =
                        mutableJobs.value
                            .filter { it.environment == environment }
                            .map(AttachmentTransferJob::clientUploadId)
                    files.deleteEnvironment(environment)
                    mutableJobs.value = mutableJobs.value.filterNot { it.environment == environment }
                    removed
                }
            }

        fun stagedFile(job: AttachmentTransferJob): File = files.stagedFile(job)

        fun downloadDestination(
            attachmentId: Int,
            fileName: String,
        ): File = files.downloadDestination(attachmentId, sanitizeFileName(fileName))

        private fun publish(updated: AttachmentTransferJob) {
            mutableJobs.update { jobs ->
                val existing = jobs.firstOrNull { it.clientUploadId == updated.clientUploadId }
                val merged =
                    updated.copy(
                        bytesTransferred = maxOf(updated.bytesTransferred, existing?.bytesTransferred ?: 0),
                    )
                (jobs.filterNot { it.clientUploadId == updated.clientUploadId } + merged)
                    .sortedByDescending(AttachmentTransferJob::clientUploadId)
            }
        }

        companion object {
            const val MAX_ATTACHMENT_SIZE_BYTES = 150L * 1024 * 1024

            internal fun sanitizeFileName(value: String): String {
                val leaf = value.substringAfterLast('/').substringAfterLast('\\').trim()
                val normalized = leaf.filterNot(Char::isISOControl)
                val safe = normalized.takeUnless { it.isBlank() || it == "." || it == ".." } ?: "attachment"
                return safe.take(180)
            }
        }
    }

private class AttachmentTransferFiles(
    private val context: Context,
) {
    fun copyAndHash(
        uri: Uri,
        destination: File,
    ): CopiedFile {
        val digest = MessageDigest.getInstance("SHA-256")
        val temporary = File(destination.parentFile, "${destination.name}.tmp")
        val result =
            runCatching {
                val copied = copyBytes(uri, temporary, digest)
                moveIntoPlace(temporary, destination)
                CopiedFile(copied, digest.digest().toHex())
            }
        if (result.isFailure) {
            temporary.delete()
            destination.delete()
        }
        return result.getOrThrow()
    }

    fun save(job: AttachmentTransferJob) {
        val metadata = transferMetadataFile(context, job.environment, job.accountId, job.clientUploadId)
        metadata.parentFile?.mkdirs()
        val temporary = File(metadata.parentFile, "${metadata.name}.tmp")
        FileOutputStream(temporary).use { output -> job.toProperties().store(output, null) }
        moveIntoPlace(temporary, metadata)
    }

    fun loadAllJobs(): List<AttachmentTransferJob> =
        transferRoot(context)
            .walkTopDown()
            .filter { it.isFile && it.extension == METADATA_EXTENSION }
            .mapNotNull(::loadJob)
            .toList()

    fun stagedFile(job: AttachmentTransferJob): File =
        File(transferAccountFolder(context, job.environment, job.accountId), "${job.clientUploadId}.bin")

    fun downloadDestination(
        attachmentId: Int,
        fileName: String,
    ): File {
        val folder = File(context.cacheDir, "authorized_downloads/$attachmentId")
        folder.mkdirs()
        return File(folder, fileName)
    }

    fun deleteStagedFile(job: AttachmentTransferJob) {
        stagedFile(job).delete()
    }

    fun deleteJobFiles(job: AttachmentTransferJob) {
        deleteStagedFile(job)
        transferMetadataFile(context, job.environment, job.accountId, job.clientUploadId).delete()
    }

    fun deleteAccount(
        environment: String,
        accountId: Int,
    ) {
        transferAccountFolder(context, environment, accountId).deleteRecursively()
        deleteAuthorizedDownloads()
    }

    fun deleteEnvironment(environment: String) {
        File(transferRoot(context), safeTransferSegment(environment)).deleteRecursively()
        deleteAuthorizedDownloads()
    }

    private fun copyBytes(
        uri: Uri,
        destination: File,
        digest: MessageDigest,
    ): Long {
        var copied = 0L
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "The selected file is no longer available." }
            FileOutputStream(destination).buffered().use { output ->
                copied = copyAttachmentBytes(input, output, digest)
            }
        }
        return copied
    }

    private fun moveIntoPlace(
        source: File,
        destination: File,
    ) {
        try {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun loadJob(file: File): AttachmentTransferJob? =
        runCatching {
            Properties().apply { file.inputStream().use(::load) }.toJob()
        }.getOrNull()

    private fun deleteAuthorizedDownloads() {
        File(context.cacheDir, "authorized_downloads").deleteRecursively()
    }
}

private const val TRANSFER_DIRECTORY = "attachment_uploads"
private const val METADATA_EXTENSION = "properties"

private fun transferRoot(context: Context): File = File(context.noBackupFilesDir, TRANSFER_DIRECTORY)

private fun transferAccountFolder(
    context: Context,
    environment: String,
    accountId: Int,
): File = File(transferRoot(context), "${safeTransferSegment(environment)}/$accountId")

private fun transferMetadataFile(
    context: Context,
    environment: String,
    accountId: Int,
    clientUploadId: String,
): File = File(transferAccountFolder(context, environment, accountId), "$clientUploadId.$METADATA_EXTENSION")

private fun checkedAttachmentTotal(
    current: Long,
    read: Int,
): Long {
    val total = current + read
    requireAllowedAttachmentSize(total)
    return total
}

private fun copyAttachmentBytes(
    input: InputStream,
    output: OutputStream,
    digest: MessageDigest,
): Long {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var copied = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        copied = checkedAttachmentTotal(copied, read)
        digest.update(buffer, 0, read)
        output.write(buffer, 0, read)
    }
    return copied
}

private fun requireAllowedAttachmentSize(sizeBytes: Long) {
    require(sizeBytes in 0..AttachmentTransferStore.MAX_ATTACHMENT_SIZE_BYTES) {
        "Attachments must be 150 MB or smaller."
    }
}

private fun safeTransferSegment(value: String): String = value.filter { it.isLetterOrDigit() || it in "-_" }

data class AttachmentTransferJob(
    val clientUploadId: String,
    val environment: String,
    val accountId: Int,
    val workspaceId: Int,
    val taskId: Int,
    val attachmentId: Int?,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val sha256: String,
    val phase: AttachmentTransferPhase,
    val message: String?,
    val bytesTransferred: Long = 0,
) {
    fun toDomain() =
        AttachmentTransfer(
            clientUploadId = clientUploadId,
            workspaceId = workspaceId,
            taskId = taskId,
            attachmentId = attachmentId,
            fileName = fileName,
            sizeBytes = sizeBytes,
            bytesTransferred = bytesTransferred,
            phase = phase,
            message = message,
        )
}

private data class ContentMetadata(
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
)

private data class CopiedFile(
    val sizeBytes: Long,
    val sha256: String,
)

private fun ContentResolver.readMetadata(uri: Uri): ContentMetadata {
    val cursor = query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
    val name =
        cursor.use { it.stringValue(OpenableColumns.DISPLAY_NAME) }
            ?: uri.lastPathSegment
            ?: "attachment"
    val size =
        query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            .use { it.longValue(OpenableColumns.SIZE) }
            ?: -1
    return ContentMetadata(name, getType(uri) ?: "application/octet-stream", size)
}

private fun Cursor?.stringValue(column: String): String? {
    if (this == null || !moveToFirst()) return null
    val index = getColumnIndex(column)
    return index.takeIf { it >= 0 }?.let(::getString)
}

private fun Cursor?.longValue(column: String): Long? {
    if (this == null || !moveToFirst()) return null
    val index = getColumnIndex(column)
    return index.takeIf { it >= 0 && !isNull(it) }?.let(::getLong)
}

private fun ByteArray.toHex(): String = joinToString("") { byte -> "%02x".format(byte) }

private fun AttachmentTransferJob.toProperties() =
    Properties().apply {
        setProperty("clientUploadId", clientUploadId)
        setProperty("environment", environment)
        setProperty("accountId", accountId.toString())
        setProperty("workspaceId", workspaceId.toString())
        setProperty("taskId", taskId.toString())
        attachmentId?.let { setProperty("attachmentId", it.toString()) }
        setProperty("fileName", fileName)
        setProperty("contentType", contentType)
        setProperty("sizeBytes", sizeBytes.toString())
        setProperty("sha256", sha256)
        setProperty("phase", phase.name)
        message?.let { setProperty("message", it) }
    }

private fun Properties.toJob() =
    AttachmentTransferJob(
        clientUploadId = requireNotNull(getProperty("clientUploadId")),
        environment = requireNotNull(getProperty("environment")),
        accountId = requireNotNull(getProperty("accountId")).toInt(),
        workspaceId = requireNotNull(getProperty("workspaceId")).toInt(),
        taskId = requireNotNull(getProperty("taskId")).toInt(),
        attachmentId = getProperty("attachmentId")?.toInt(),
        fileName = requireNotNull(getProperty("fileName")),
        contentType = requireNotNull(getProperty("contentType")),
        sizeBytes = requireNotNull(getProperty("sizeBytes")).toLong(),
        sha256 = requireNotNull(getProperty("sha256")),
        phase = AttachmentTransferPhase.valueOf(requireNotNull(getProperty("phase"))),
        message = getProperty("message"),
    )
