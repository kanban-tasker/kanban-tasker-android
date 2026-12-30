package com.johnsontech.kanbantasker.core.network

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.File
import java.io.RandomAccessFile
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Transfers bytes only to short-lived storage links issued by the Kanban API. */
@Singleton
class DirectStorageClient
    @Inject
    constructor() {
        private val client =
            OkHttpClient
                .Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(2, TimeUnit.MINUTES)
                .writeTimeout(2, TimeUnit.MINUTES)
                .retryOnConnectionFailure(false)
                .build()

        suspend fun upload(
            request: StorageUploadRequest,
            onProgress: (Long, Long) -> Unit,
        ): String? =
            if (request.transferMode == BLOCK_TRANSFER_MODE) {
                uploadBlocks(request, onProgress)
            } else {
                uploadSingle(request, onProgress)
            }

        suspend fun download(
            downloadUrl: String,
            destination: File,
            expectedSizeBytes: Long,
            onProgress: (Long, Long) -> Unit,
        ) {
            val request =
                Request
                    .Builder()
                    .url(downloadUrl)
                    .get()
                    .build()
            client.newCall(request).downloadAuthorizedBytes(destination, expectedSizeBytes, onProgress)
        }

        private suspend fun uploadSingle(
            upload: StorageUploadRequest,
            onProgress: (Long, Long) -> Unit,
        ): String? {
            val file = upload.file
            val progress = CumulativeTransferProgress(file.length(), onProgress)
            val request =
                Request
                    .Builder()
                    .url(upload.uploadUrl)
                    .applyHeaders(upload.requiredHeaders)
                    .put(
                        FileRangeRequestBody(file, 0, file.length(), mediaType(upload.requiredHeaders)) { sent ->
                            progress.add(sent)
                        },
                    ).build()
            return client.newCall(request).awaitSuccessful().use { it.header("ETag") }
        }

        private suspend fun uploadBlocks(
            upload: StorageUploadRequest,
            onProgress: (Long, Long) -> Unit,
        ): String? =
            coroutineScope {
                val file = upload.file
                val size = file.length()
                val safeBlockSize = upload.blockSizeBytes.coerceAtLeast(MIN_BLOCK_SIZE_BYTES)
                val blocks = buildBlocks(size, safeBlockSize)
                val progress = CumulativeTransferProgress(size, onProgress)
                val next = AtomicInteger()
                val workers = minOf(blocks.size, upload.blockConcurrency.coerceIn(1, MAX_BLOCK_CONCURRENCY))
                List(workers) {
                    async {
                        while (true) {
                            val block = blocks.getOrNull(next.getAndIncrement()) ?: break
                            uploadBlock(file, upload.uploadUrl, upload.requiredHeaders, block, progress::add)
                        }
                    }
                }.awaitAll()
                commitBlockList(upload.uploadUrl, upload.requiredHeaders, blocks.map(StorageBlock::id))
            }

        private suspend fun uploadBlock(
            file: File,
            uploadUrl: String,
            requiredHeaders: Map<String, String>,
            block: StorageBlock,
            onProgressDelta: (Long) -> Unit,
        ) {
            val request =
                Request
                    .Builder()
                    .url(storageUrl(uploadUrl, "block", block.id))
                    .applyBlockHeaders(requiredHeaders, includeBlobContentType = false)
                    .put(
                        FileRangeRequestBody(
                            file,
                            block.offset,
                            block.length,
                            "application/octet-stream".toMediaType(),
                            onProgressDelta,
                        ),
                    ).build()
            client.newCall(request).awaitSuccessful().close()
        }

        private suspend fun commitBlockList(
            uploadUrl: String,
            requiredHeaders: Map<String, String>,
            blockIds: List<String>,
        ): String? {
            val xml =
                buildString {
                    append("<?xml version=\"1.0\" encoding=\"utf-8\"?><BlockList>")
                    blockIds.forEach { append("<Latest>").append(it).append("</Latest>") }
                    append("</BlockList>")
                }
            val request =
                Request
                    .Builder()
                    .url(storageUrl(uploadUrl, "blocklist"))
                    .applyBlockHeaders(requiredHeaders, includeBlobContentType = true)
                    .header("Content-Type", "application/xml")
                    .put(ByteArrayRequestBody(xml.toByteArray(), "application/xml".toMediaType()))
                    .build()
            return client.newCall(request).awaitSuccessful().use { it.header("ETag") }
        }

        private fun Request.Builder.applyHeaders(headers: Map<String, String>): Request.Builder =
            apply {
                headers.forEach { (name, value) -> header(name, value) }
            }

        private fun Request.Builder.applyBlockHeaders(
            headers: Map<String, String>,
            includeBlobContentType: Boolean,
        ): Request.Builder =
            apply {
                headers.forEach { (name, value) ->
                    if (!name.equals("x-ms-blob-type", ignoreCase = true) &&
                        !name.equals("content-type", ignoreCase = true)
                    ) {
                        header(name, value)
                    }
                }
                if (includeBlobContentType) {
                    headers.entries.firstOrNull { it.key.equals("content-type", ignoreCase = true) }?.value?.let {
                        header("x-ms-blob-content-type", it)
                    }
                }
            }

        private fun mediaType(headers: Map<String, String>) =
            headers.entries
                .firstOrNull { it.key.equals("content-type", ignoreCase = true) }
                ?.value
                ?.toMediaType()

        private fun storageUrl(
            url: String,
            operation: String,
            blockId: String? = null,
        ): okhttp3.HttpUrl {
            val builder = url.toHttpUrl().newBuilder().setQueryParameter("comp", operation)
            if (blockId != null) builder.setQueryParameter("blockid", blockId)
            return builder.build()
        }

        companion object {
            private const val BLOCK_TRANSFER_MODE = "block"
            private const val MIN_BLOCK_SIZE_BYTES = 256 * 1024
            private const val MAX_BLOCK_CONCURRENCY = 4
            private const val MAX_AZURE_BLOCKS = 50_000

            internal fun buildBlocks(
                sizeBytes: Long,
                blockSizeBytes: Int,
            ): List<StorageBlock> {
                // Only the Azure Put Block List protocol needs an in-memory block plan.
                require(blockSizeBytes > 0 && sizeBytes in 0..MAX_AZURE_BLOCKS * blockSizeBytes.toLong()) {
                    "The server must provide a valid Azure block size for this file."
                }
                if (sizeBytes == 0L) return listOf(StorageBlock(blockId(0), 0, 0))
                return generateSequence(0L) { offset ->
                    (offset + blockSizeBytes).takeIf { it < sizeBytes }
                }.mapIndexed { index, offset ->
                    StorageBlock(
                        id = blockId(index),
                        offset = offset,
                        length = minOf(blockSizeBytes.toLong(), sizeBytes - offset),
                    )
                }.toList()
            }

            private fun blockId(index: Int): String =
                Base64
                    .getEncoder()
                    .encodeToString(index.toString().padStart(8, '0').toByteArray())
        }
    }

data class StorageUploadRequest(
    val file: File,
    val uploadUrl: String,
    val requiredHeaders: Map<String, String>,
    val transferMode: String,
    val blockSizeBytes: Int,
    val blockConcurrency: Int,
)

internal data class StorageBlock(
    val id: String,
    val offset: Long,
    val length: Long,
)

class StorageLinkExpiredException : java.io.IOException("The direct-storage link expired.")

class DirectStorageException(
    val statusCode: Int,
) : java.io.IOException("Direct storage rejected the transfer with HTTP $statusCode.")

private suspend fun Call.awaitSuccessful(): Response =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(
                    call: Call,
                    e: java.io.IOException,
                ) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }

                override fun onResponse(
                    call: Call,
                    response: Response,
                ) {
                    if (!continuation.isActive) {
                        response.close()
                        return
                    }
                    if (!response.isSuccessful) {
                        val status = response.code
                        response.close()
                        val error =
                            if (status == 401 || status == 403) {
                                StorageLinkExpiredException()
                            } else {
                                DirectStorageException(status)
                            }
                        continuation.resumeWithException(error)
                    } else {
                        continuation.resume(response)
                    }
                }
            },
        )
    }

internal class CumulativeTransferProgress(
    private val totalBytes: Long,
    private val onProgress: (Long, Long) -> Unit,
) {
    private val transferredBytes = AtomicLong(0)

    fun add(deltaBytes: Long) {
        val transferred = transferredBytes.addAndGet(deltaBytes).coerceAtMost(totalBytes)
        onProgress(transferred, totalBytes)
    }
}

private class FileRangeRequestBody(
    private val file: File,
    private val offset: Long,
    private val length: Long,
    private val type: okhttp3.MediaType?,
    private val onProgressDelta: (Long) -> Unit,
) : RequestBody() {
    override fun contentType() = type

    override fun contentLength() = length

    override fun writeTo(sink: BufferedSink) {
        RandomAccessFile(file, "r").use { input ->
            input.seek(offset)
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var remaining = length
            while (remaining > 0) {
                val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read < 0) throw java.io.EOFException("The staged upload file ended unexpectedly.")
                sink.write(buffer, 0, read)
                remaining -= read
                onProgressDelta(read.toLong())
            }
        }
    }
}

private class ByteArrayRequestBody(
    private val bytes: ByteArray,
    private val type: okhttp3.MediaType,
) : RequestBody() {
    override fun contentType() = type

    override fun contentLength() = bytes.size.toLong()

    override fun writeTo(sink: BufferedSink) {
        sink.write(bytes)
    }
}
