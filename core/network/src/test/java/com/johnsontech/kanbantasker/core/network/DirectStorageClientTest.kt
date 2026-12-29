package com.johnsontech.kanbantasker.core.network

import org.junit.Assert.assertEquals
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
    fun `single transfer progress reports cumulative bytes and never exceeds total`() {
        val reported = mutableListOf<Long>()
        val progress = CumulativeTransferProgress(10) { transferred, _ -> reported += transferred }

        progress.add(3)
        progress.add(4)
        progress.add(8)

        assertEquals(listOf(3L, 7L, 10L), reported)
    }
}
