package com.akash.pocketmind.modelmanager

import com.akash.pocketmind.coremodel.CatalogEntry
import com.akash.pocketmind.coremodel.Platform
import com.akash.pocketmind.inferenceapi.ModelKind

/**
 * The models PocketMind can download. Data, not database (design §6).
 * Revision, size and SHA-256 were copied from the Hugging Face API / file pages on 2026-12-07
 * (`/api/models/<repo>` for the commit, `/api/models/<repo>/tree/<commit>` for size and LFS sha256).
 * Never edit these by hand without re-copying all three values.
 */
object ModelCatalog {
    const val BGE_SMALL = "bge-small-en-v1.5-q8_0"

    val entries: List<CatalogEntry> = listOf(
        CatalogEntry(
            id = "qwen2.5-0.5b-instruct-q4_0",
            displayName = "Qwen2.5 0.5B Instruct (Q4_0)",
            kind = ModelKind.Chat,
            repo = "Qwen/Qwen2.5-0.5B-Instruct-GGUF",
            revision = "9217f5db79a29953eb74d5343926648285ec7e67",
            fileName = "qwen2.5-0.5b-instruct-q4_0.gguf",
            sizeBytes = 428_730_208,
            sha256 = "7671c0c304e6ce5a7fc577bcb12aba01e2c155cc2efd29b2213c95b18edaf6ed",
            licence = "Apache 2.0",
            quant = "Q4_0",
            minRamMb = 3_000,
            description = "Fastest. Good for short factual answers on budget phones.",
        ),
        CatalogEntry(
            id = "qwen2.5-0.5b-instruct-q4_k_m",
            displayName = "Qwen2.5 0.5B Instruct (Q4_K_M)",
            kind = ModelKind.Chat,
            repo = "Qwen/Qwen2.5-0.5B-Instruct-GGUF",
            revision = "9217f5db79a29953eb74d5343926648285ec7e67",
            fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            sizeBytes = 491_400_032,
            sha256 = "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db",
            licence = "Apache 2.0",
            quant = "Q4_K_M",
            minRamMb = 3_000,
            description = "Same model, slightly better quality quantisation.",
        ),
        CatalogEntry(
            id = "qwen2.5-1.5b-instruct-q4_0",
            displayName = "Qwen2.5 1.5B Instruct (Q4_0)",
            kind = ModelKind.Chat,
            repo = "Qwen/Qwen2.5-1.5B-Instruct-GGUF",
            revision = "91cad51170dc346986eccefdc2dd33a9da36ead9",
            fileName = "qwen2.5-1.5b-instruct-q4_0.gguf",
            sizeBytes = 1_066_227_232,
            sha256 = "dcd819ff094852c38faba6873d8ff0c9d51eadb2844539e52042ae5d647bbfdb",
            licence = "Apache 2.0",
            quant = "Q4_0",
            minRamMb = 5_500,
            description = "Better answers, slower. Recommended on iPhones and phones with 6 GB+ RAM.",
        ),
        CatalogEntry(
            id = "qwen2.5-1.5b-instruct-q4_k_m",
            displayName = "Qwen2.5 1.5B Instruct (Q4_K_M)",
            kind = ModelKind.Chat,
            repo = "Qwen/Qwen2.5-1.5B-Instruct-GGUF",
            revision = "91cad51170dc346986eccefdc2dd33a9da36ead9",
            fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
            sizeBytes = 1_117_320_736,
            sha256 = "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e",
            licence = "Apache 2.0",
            quant = "Q4_K_M",
            minRamMb = 5_500,
            description = "Better answers, slower; higher quality quantisation.",
        ),
        CatalogEntry(
            id = BGE_SMALL,
            displayName = "BGE small en v1.5 (search)",
            kind = ModelKind.Embedding,
            repo = "CompendiumLabs/bge-small-en-v1.5-gguf",
            revision = "d32f8c040ea3b516330eeb75b72bcc2d3a780ab7",
            fileName = "bge-small-en-v1.5-q8_0.gguf",
            sizeBytes = 36_806_944,
            sha256 = "ec38e8da142596baa913124ae50550de284b6916bf59577ef2f0cb9660c2f514",
            licence = "MIT",
            quant = "Q8_0",
            minRamMb = 0,
            queryPrefix = "Represent this sentence for searching relevant passages: ",
            description = "Finds the passages that match your question. Downloaded with the first chat model.",
        ),
    )

    val chatModels: List<CatalogEntry> get() = entries.filter { it.kind == ModelKind.Chat }

    fun get(id: String): CatalogEntry? = entries.firstOrNull { it.id == id }

    fun queryPrefix(id: String): String = get(id)?.queryPrefix ?: ""

    /**
     * iOS: the biggest Q4_0 model the RAM allows (Metal makes 1.5B comfortable).
     * Android: 0.5B unless the phone has 8 GB+, because CPU prefill of 1.5B is slow on budget
     * chips; revisit with the week-1 benchmark (design §3.3, plan T5).
     */
    fun recommendedChatModel(totalRamMb: Int, platform: Platform): CatalogEntry {
        val effectiveRam = if (platform == Platform.ANDROID && totalRamMb < ANDROID_LARGE_MODEL_RAM_MB) minOf(totalRamMb, 5_000) else totalRamMb
        return chatModels.filter { it.quant == "Q4_0" && effectiveRam >= it.minRamMb }.maxByOrNull { it.sizeBytes }
            ?: chatModels.first()
    }

    private const val ANDROID_LARGE_MODEL_RAM_MB = 8_000
}
