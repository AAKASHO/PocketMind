package com.akash.pocketmind.coredatabase

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun get(id: Long): DocumentEntity?

    @Query("SELECT * FROM documents WHERE sha256 = :sha256 LIMIT 1")
    suspend fun findBySha256(sha256: String): DocumentEntity?

    @Insert
    suspend fun insert(document: DocumentEntity): Long

    @Update
    suspend fun update(document: DocumentEntity)

    @Query("UPDATE documents SET status = :status, errorMessage = :error, updatedAt = :now WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, error: String?, now: Long)

    @Query("UPDATE documents SET indexedChunks = :indexed, chunkCount = :total, updatedAt = :now WHERE id = :id")
    suspend fun updateProgress(id: Long, indexed: Int, total: Int, now: Long)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT COUNT(*) FROM documents WHERE status = 'READY'")
    suspend fun readyCount(): Int
}

@Dao
interface ChunkDao {
    @Insert
    suspend fun insertAll(chunks: List<ChunkEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVectors(vectors: List<ChunkVectorEntity>)

    @Query(
        """SELECT c.* FROM chunks c LEFT JOIN chunk_vectors v ON v.chunkId = c.id AND v.modelId = :modelId
           WHERE c.documentId = :documentId AND v.chunkId IS NULL ORDER BY c.ordinal LIMIT :limit""",
    )
    suspend fun withoutVectors(documentId: Long, modelId: String, limit: Int): List<ChunkEntity>

    @Query("SELECT COUNT(*) FROM chunks WHERE documentId = :documentId")
    suspend fun count(documentId: Long): Int

    @Query("SELECT * FROM chunks WHERE documentId = :documentId ORDER BY ordinal")
    suspend fun forDocument(documentId: Long): List<ChunkEntity>

    @Query("SELECT COUNT(*) FROM chunks")
    suspend fun totalCount(): Int

    @Query(
        """SELECT v.* FROM chunk_vectors v JOIN chunks c ON c.id = v.chunkId
           JOIN documents d ON d.id = c.documentId
           WHERE v.modelId = :modelId AND d.status = 'READY'""",
    )
    suspend fun allVectors(modelId: String): List<ChunkVectorEntity>

    @Query(
        """SELECT v.* FROM chunk_vectors v JOIN chunks c ON c.id = v.chunkId
           JOIN documents d ON d.id = c.documentId
           WHERE v.modelId = :modelId AND c.documentId = :documentId AND d.status = 'READY'""",
    )
    suspend fun vectorsForDocument(modelId: String, documentId: Long): List<ChunkVectorEntity>

    /**
     * FTS4 has no bm25(); the length of offsets() (4 numbers per matched term occurrence) is a
     * simple "more matches first" rank, good enough as one input to reciprocal rank fusion.
     */
    @Query(
        """SELECT c.id FROM chunks_fts JOIN chunks c ON c.id = chunks_fts.rowid
           JOIN documents d ON d.id = c.documentId
           WHERE chunks_fts MATCH :query AND d.status = 'READY'
           ORDER BY length(offsets(chunks_fts)) DESC LIMIT :limit""",
    )
    suspend fun keywordSearch(query: String, limit: Int): List<Long>

    @Query(
        """SELECT c.id FROM chunks_fts JOIN chunks c ON c.id = chunks_fts.rowid
           JOIN documents d ON d.id = c.documentId
           WHERE chunks_fts MATCH :query AND c.documentId = :documentId AND d.status = 'READY'
           ORDER BY length(offsets(chunks_fts)) DESC LIMIT :limit""",
    )
    suspend fun keywordSearchInDocument(query: String, limit: Int, documentId: Long): List<Long>

    @Query(
        """SELECT c.id, c.documentId, c.ordinal, c.page, c.text, d.title FROM chunks c
           JOIN documents d ON d.id = c.documentId WHERE c.id IN (:ids)""",
    )
    suspend fun getWithTitles(ids: List<Long>): List<ChunkWithTitle>

    @Query("DELETE FROM chunks WHERE documentId = :documentId")
    suspend fun deleteForDocument(documentId: Long)
}

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt, id")
    fun observeMessages(conversationId: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM message_sources WHERE messageId IN (SELECT id FROM messages WHERE conversationId = :conversationId) ORDER BY messageId, rank")
    fun observeSources(conversationId: Long): Flow<List<MessageSourceEntity>>

    @Insert
    suspend fun insert(conversation: ConversationEntity): Long

    @Query("UPDATE conversations SET documentScopeId = :scope, updatedAt = :now WHERE id = :id")
    suspend fun setScope(id: Long, scope: Long?, now: Long)

    @Query("UPDATE conversations SET updatedAt = :now WHERE id = :id")
    suspend fun touch(id: Long, now: Long)

    @Insert
    suspend fun insertMessage(message: MessageEntity): Long

    @Update
    suspend fun updateMessage(message: MessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSources(sources: List<MessageSourceEntity>)

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt DESC, id DESC LIMIT :limit")
    suspend fun lastMessages(conversationId: Long, limit: Int): List<MessageEntity>

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface ModelDao {
    @Query("SELECT * FROM models")
    fun observeAll(): Flow<List<ModelEntity>>

    @Query("SELECT * FROM models WHERE id = :id")
    suspend fun get(id: String): ModelEntity?

    @Upsert
    suspend fun upsert(model: ModelEntity)

    @Query("UPDATE models SET downloadedBytes = :bytes, state = :state WHERE id = :id")
    suspend fun updateProgress(id: String, bytes: Long, state: String)
}

@Dao
interface BenchmarkDao {
    @Query("SELECT * FROM benchmark_runs ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BenchmarkRunEntity>>

    @Insert
    suspend fun insert(run: BenchmarkRunEntity): Long

    @Query("DELETE FROM benchmark_runs")
    suspend fun deleteAll()
}
