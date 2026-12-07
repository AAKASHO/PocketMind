package com.akash.pocketmind.coredatabase

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.akash.pocketmind.corecommon.AppClock
import com.akash.pocketmind.coremodel.Document
import com.akash.pocketmind.coremodel.DocumentKind
import com.akash.pocketmind.coremodel.DocumentStatus
import com.akash.pocketmind.coremodel.NewChunk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Room + FTS4 with the bundled SQLite on the real phone (plan T9). */
@RunWith(AndroidJUnit4::class)
class DatabaseDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder<PocketMindDatabase>(context).configure()
    private val docs = RoomDocumentRepository(db, AppClock { 1 })
    private val chunks = RoomChunkRepository(db)

    @After
    fun close() = db.close()

    private suspend fun readyDoc(): Long {
        val id = docs.insert(Document(0, "Manual", DocumentKind.PDF, "/p", "sha", 1, 2, DocumentStatus.READY, null, "emb", 0, 0, 1, 1))
        return id
    }

    @Test
    fun ftsMatch_findsChunk_andRanksMoreMatchesFirst() = runBlocking {
        val id = readyDoc()
        val ids = chunks.insertChunks(id, listOf(
            NewChunk(0, 1, "The router can be reset with the pin."),
            NewChunk(1, 2, "Reset the router: hold the reset pin, then reset again."),
            NewChunk(2, 2, "Warranty lasts two years."),
        ))
        val hits = chunks.keywordSearch("how to reset the router?", 10)
        assertEquals(ids[1], hits.first())
        assertTrue(ids[2] !in hits)
    }

    @Test
    fun deleteDocument_removesChunksVectorsAndFts() = runBlocking {
        val id = readyDoc()
        val ids = chunks.insertChunks(id, listOf(NewChunk(0, 1, "unique zebra text")))
        chunks.insertVectors("emb", mapOf(ids[0] to floatArrayOf(1f, 0f)))
        docs.delete(id)
        assertEquals(0, chunks.totalChunkCount())
        assertTrue(chunks.loadVectors("emb").isEmpty())
        assertTrue(chunks.keywordSearch("zebra", 5).isEmpty())
    }

    @Test
    fun vectors_roundTripThroughBlob() = runBlocking {
        val id = readyDoc()
        val ids = chunks.insertChunks(id, listOf(NewChunk(0, null, "a")))
        val v = floatArrayOf(0.6f, -0.8f)
        chunks.insertVectors("emb", mapOf(ids[0] to v))
        assertTrue(chunks.loadVectors("emb").single().second.contentEquals(v))
    }
}
