package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AttachmentFilePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

class AttachmentFilePolicyTest {
    @Test
    fun `managed and unknown builds retain the existing 150 MiB ceiling`() {
        val limit = 150L * 1024 * 1024
        for (environment in listOf("production", "staging", "development", "stagingPlayLocal", "", "Community")) {
            val policy = AttachmentFilePolicy(environment, Long.MAX_VALUE)
            policy.checkSize(limit)
            assertThrows(IllegalArgumentException::class.java) { policy.checkSize(limit + 1) }
        }
    }

    @Test
    fun `independent builds defer to the upload session and stream files larger than the managed limit`() {
        val size = 150L * 1024 * 1024 + 1
        var remaining = size
        val source =
            object : InputStream() {
                override fun read() = error("Expected bounded reads")

                override fun read(
                    buffer: ByteArray,
                    offset: Int,
                    length: Int,
                ): Int {
                    if (remaining == 0L) return -1
                    val count = minOf(remaining, length.toLong()).toInt()
                    remaining -= count
                    return count
                }
            }
        val digest = MessageDigest.getInstance("SHA-256")
        val policy = AttachmentFilePolicy("community", Long.MAX_VALUE)
        assertEquals(size, copyAttachmentBytes(source, OutputStream.nullOutputStream(), digest, policy))
        policy.checkSize(Int.MAX_VALUE.toLong() + 1)
    }

    @Test
    fun `invalid sizes and streams exceeding available disk space stop before writing`() {
        val digest = MessageDigest.getInstance("SHA-256")
        for (environment in listOf("community", "production")) {
            val policy = AttachmentFilePolicy(environment, 3L)
            assertThrows(IllegalArgumentException::class.java) { policy.checkSize(-1L) }
            val output = ByteArrayOutputStream()
            assertThrows(IllegalArgumentException::class.java) {
                copyAttachmentBytes("abcd".byteInputStream(), output, digest, policy)
            }
            assertEquals(0, output.size())
        }
    }
}
