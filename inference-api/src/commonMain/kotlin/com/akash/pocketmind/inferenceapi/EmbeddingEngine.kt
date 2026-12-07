package com.akash.pocketmind.inferenceapi

/** A small embedding model running on the device. Output vectors are L2-normalised. */
interface EmbeddingEngine {
    val dimensions: Int

    /** @throws ModelLoadException when the model cannot be loaded. */
    suspend fun load(model: LocalModel, config: LoadConfig)

    suspend fun unload()

    /** Embeds document chunks. */
    suspend fun embed(texts: List<String>): List<FloatArray>

    /** Embeds a search query, adding the model's query prefix if it needs one. */
    suspend fun embedQuery(text: String): FloatArray
}
