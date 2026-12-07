package com.akash.pocketmind.inferencetesting

import com.akash.pocketmind.inferenceapi.*

import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Deterministic embeddings for tests. Texts in [vectors] get that vector as given;
 * any other text gets a normalised pseudo-random vector seeded by its hash.
 */
class FakeEmbeddingEngine(
    override val dimensions: Int,
    private val vectors: Map<String, FloatArray> = emptyMap(),
) : EmbeddingEngine {

    override suspend fun load(model: LocalModel, config: LoadConfig) = Unit

    override suspend fun unload() = Unit

    override suspend fun embed(texts: List<String>): List<FloatArray> = texts.map(::vectorFor)

    override suspend fun embedQuery(text: String): FloatArray = vectorFor(text)

    private fun vectorFor(text: String): FloatArray {
        vectors[text]?.let { return it }
        val random = Random(text.hashCode())
        val v = FloatArray(dimensions) { random.nextFloat() * 2f - 1f }
        val norm = sqrt(v.sumOf { (it * it).toDouble() }).toFloat()
        for (i in v.indices) v[i] /= norm
        return v
    }
}
