package com.johnsontech.kanbantasker.core.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.coroutines.resumeWithException

/** Keep the cancellable call alive until its body has been copied on OkHttp's IO thread. */
internal suspend fun Call.downloadAuthorizedBytes(
    destination: File,
    expectedSizeBytes: Long,
    onProgress: (Long, Long) -> Unit,
) = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(
        object : Callback {
            override fun onFailure(
                call: Call,
                e: IOException,
            ) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(
                call: Call,
                response: Response,
            ) {
                val result =
                    runCatching {
                        response.use {
                            copyStorageResponse(it, destination, expectedSizeBytes) { sent, total ->
                                if (!continuation.isActive) throw CancellationException("Download cancelled.")
                                onProgress(sent, total)
                            }
                        }
                    }
                if (result.isFailure || !continuation.isActive) destination.delete()
                if (continuation.isActive) {
                    result.fold(
                        onSuccess = { continuation.resume(Unit) { _, _, _ -> destination.delete() } },
                        onFailure = { continuation.resumeWithException(it) },
                    )
                }
            }
        },
    )
}

private fun copyStorageResponse(
    response: Response,
    destination: File,
    expectedSizeBytes: Long,
    onProgress: (Long, Long) -> Unit,
) {
    if (!response.isSuccessful) {
        if (response.code == 401 || response.code == 403) throw StorageLinkExpiredException()
        throw DirectStorageException(response.code)
    }
    require(expectedSizeBytes >= 0) { "Authorized attachment size must not be negative." }
    onProgress(0, expectedSizeBytes)
    val body = requireNotNull(response.body) { "Storage download returned no content." }
    destination.outputStream().buffered().use { output ->
        body.byteStream().use { input ->
            copyAuthorizedBytes(input, output, expectedSizeBytes, onProgress)
        }
    }
}

private fun copyAuthorizedBytes(
    input: InputStream,
    output: OutputStream,
    expectedSizeBytes: Long,
    onProgress: (Long, Long) -> Unit,
) {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var copied = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        copied += read
        if (copied > expectedSizeBytes) throw IOException("Storage returned more bytes than authorized.")
        output.write(buffer, 0, read)
        onProgress(copied, expectedSizeBytes)
    }
    if (copied != expectedSizeBytes) throw IOException("Downloaded attachment size did not match.")
}
