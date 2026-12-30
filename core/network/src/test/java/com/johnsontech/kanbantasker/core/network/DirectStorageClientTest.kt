package com.johnsontech.kanbantasker.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectStorageClientTest {
    @Test
    fun `block plan covers every byte once with fixed width identifiers`() {
        val blocks =
            DirectStorageClient.buildBlocks(
                sizeBytes = 20L * 1024 * 1024 + 17,
                blockSizeBytes = 8 * 1024 * 1024,
            )

        assertEquals(3, blocks.size)
        assertEquals(0L, blocks.first().offset)
        assertEquals(8L * 1024 * 1024, blocks[1].offset)
        assertEquals(17L, blocks.last().length - 4L * 1024 * 1024)
        assertEquals(20L * 1024 * 1024 + 17, blocks.sumOf(StorageBlock::length))
        assertTrue(blocks.map { it.id.length }.distinct().size == 1)
    }

    @Test
    fun `block plans support large offsets and reject unrepresentable Azure requests before allocation`() {
        val chunk = 8 * 1024 * 1024
        val size = 3L * 1024 * 1024 * 1024 + 1
        val blocks = DirectStorageClient.buildBlocks(size, chunk)
        assertEquals(size - 1, blocks.last().offset)
        assertEquals(1L, blocks.last().length)
        assertEquals(size, blocks.sumOf(StorageBlock::length))
        assertThrows(IllegalArgumentException::class.java) { DirectStorageClient.buildBlocks(50_000L * chunk + 1, chunk) }
        assertThrows(IllegalArgumentException::class.java) { DirectStorageClient.buildBlocks(Long.MAX_VALUE, 1) }
        assertThrows(IllegalArgumentException::class.java) { DirectStorageClient.buildBlocks(1, 0) }
    }

    @Test
    fun `single transfer progress reports cumulative bytes and never exceeds total`() {
        val reported = mutableListOf<Long>()
        val progress = CumulativeTransferProgress(10) { transferred, _ -> reported += transferred }

        progress.add(3)
        progress.add(4)
        progress.add(8)

        assertEquals(listOf(3L, 7L, 10L), reported)
    }
}
