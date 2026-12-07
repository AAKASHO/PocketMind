package com.akash.pocketmind.coredatabase

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

@Database(
    entities = [
        DocumentEntity::class, ChunkEntity::class, ChunkFtsEntity::class, ChunkVectorEntity::class,
        ConversationEntity::class, MessageEntity::class, MessageSourceEntity::class,
        ModelEntity::class, BenchmarkRunEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@ConstructedBy(PocketMindDatabaseConstructor::class)
abstract class PocketMindDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao
    abstract fun chunkDao(): ChunkDao
    abstract fun conversationDao(): ConversationDao
    abstract fun modelDao(): ModelDao
    abstract fun benchmarkDao(): BenchmarkDao
}

// Room generates the actual implementations for each platform.
@Suppress("NO_ACTUAL_FOR_EXPECT", "KotlinNoActualForExpect")
expect object PocketMindDatabaseConstructor : RoomDatabaseConstructor<PocketMindDatabase> {
    override fun initialize(): PocketMindDatabase
}

/**
 * Same SQLite (with FTS4) on both platforms: the bundled driver, not the OS copy (design §6).
 * Foreign keys are switched on so deleting a document removes its chunks, vectors and FTS rows.
 */
fun RoomDatabase.Builder<PocketMindDatabase>.configure(): PocketMindDatabase =
    setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .addCallback(object : RoomDatabase.Callback() {
            override fun onOpen(connection: SQLiteConnection) {
                connection.execSQL("PRAGMA foreign_keys = ON")
            }
        })
        .build()
