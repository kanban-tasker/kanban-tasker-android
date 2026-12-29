package com.johnsontech.kanbantasker.core.database

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.johnsontech.kanbantasker.core.model.Workspace
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkspaceDetailCacheTest {
    @Test
    fun exactDetailUpdatePreservesOtherRowsOrderAndAccountIsolation() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val database = Room.inMemoryDatabaseBuilder(context, KanbanDatabase::class.java).build()
            try {
                val cache = DocumentCache(database)
                val scope = CacheScope("test", "one", null)
                val other = CacheScope("test", "two", null)
                val before = listOf(Workspace(2, "Two"), Workspace(1, "One"))
                cache.replace(scope, CachedDocumentType.WORKSPACE, before, Workspace.serializer()) { it.id.toString() }
                cache.put(other, CachedDocumentType.WORKSPACE, Workspace(2, "Other account"), Workspace.serializer(), "2")
                cache.put(scope, CachedDocumentType.WORKSPACE, Workspace(2, "Updated"), Workspace.serializer(), "2")
                cache.put(scope, CachedDocumentType.WORKSPACE, Workspace(3, "Created"), Workspace.serializer(), "3")
                val values = cache.observe(scope, CachedDocumentType.WORKSPACE, Workspace.serializer()).first()
                assertEquals(listOf(2, 1, 3), values.map { it.id })
                assertEquals(listOf("Updated", "One", "Created"), values.map { it.name })
                assertEquals(
                    "Other account",
                    cache
                        .observe(other, CachedDocumentType.WORKSPACE, Workspace.serializer())
                        .first()
                        .single()
                        .name,
                )
            } finally {
                database.close()
            }
        }
}
