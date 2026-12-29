package com.johnsontech.kanbantasker.core.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [CachedDocumentEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class KanbanDatabase : RoomDatabase() {
    abstract fun cachedDocumentDao(): CachedDocumentDao
}
