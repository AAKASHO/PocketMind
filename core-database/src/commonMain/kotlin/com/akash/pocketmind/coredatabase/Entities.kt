package com.akash.pocketmind.coredatabase

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

// Tables exactly as design §6 (+ documents.indexedChunks for "Indexing x/y", + models.errorMessage).

@Entity(tableName = "documents", indices = [Index(value = ["sha256"], unique = true)])
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val kind: String,
    val localPath: String,
    val sha256: String,
    val sizeBytes: Long,
    val pageCount: Int,
    val status: String,
    val errorMessage: String?,
    val embeddingModelId: String?,
    val chunkCount: Int,
    val indexedChunks: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "chunks",
    foreignKeys = [ForeignKey(DocumentEntity::class, ["id"], ["documentId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("documentId")],
)
data class ChunkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentId: Long,
    val ordinal: Int,
    val page: Int?,
    val text: String,
    val charCount: Int,
)

/** Keyword index over chunks.text; Room keeps it in sync with triggers. rowid = chunk id. */
@Fts4(contentEntity = ChunkEntity::class)
@Entity(tableName = "chunks_fts")
data class ChunkFtsEntity(
    @ColumnInfo(name = "text") val text: String,
)

@Entity(
    tableName = "chunk_vectors",
    foreignKeys = [ForeignKey(ChunkEntity::class, ["id"], ["chunkId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("modelId")],
)
data class ChunkVectorEntity(
    @PrimaryKey val chunkId: Long,
    val modelId: String,
    val dims: Int,
    /** float32 little-endian, L2-normalised. */
    val vector: ByteArray,
)

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val documentScopeId: Long?,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "messages",
    foreignKeys = [ForeignKey(ConversationEntity::class, ["id"], ["conversationId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("conversationId")],
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    val role: String,
    val text: String,
    val createdAt: Long,
    val finishReason: String?,
    val modelId: String?,
    val promptTokens: Int?,
    val generatedTokens: Int?,
    val ttftMs: Long?,
    val decodeMs: Long?,
)

@Entity(
    tableName = "message_sources",
    primaryKeys = ["messageId", "rank"],
    foreignKeys = [
        ForeignKey(MessageEntity::class, ["id"], ["messageId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(ChunkEntity::class, ["id"], ["chunkId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("chunkId")],
)
data class MessageSourceEntity(
    val messageId: Long,
    val chunkId: Long?,
    val rank: Int,
    val score: Float,
)

@Entity(tableName = "models")
data class ModelEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val state: String,
    val downloadedBytes: Long,
    val localPath: String?,
    val errorMessage: String?,
)

@Entity(tableName = "benchmark_runs")
data class BenchmarkRunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long,
    val platform: String,
    val appVersion: String,
    val llamaCppCommit: String,
    val deviceModel: String,
    val chip: String,
    val osVersion: String,
    val totalRamMb: Int,
    val modelId: String,
    val quant: String,
    val threads: Int,
    val gpuLayers: Int,
    val contextSize: Int,
    val promptTokens: Int,
    val genTokens: Int,
    val loadMs: Long,
    val ttftMs: Long,
    val prefillTokPerSec: Double,
    val genTokPerSec: Double,
    val peakMemoryMb: Int,
    val memoryMetric: String,
    val retrievalMs: Double?,
    val chunkCount: Int?,
    val thermalNote: String,
    val notes: String,
)

/** Row of a chunk joined with its document title. */
data class ChunkWithTitle(
    val id: Long,
    val documentId: Long,
    val ordinal: Int,
    val page: Int?,
    val text: String,
    val title: String,
)
