package com.akash.pocketmind.coremodel

import com.akash.pocketmind.inferenceapi.ModelKind

enum class ModelState { NOT_DOWNLOADED, DOWNLOADING, PAUSED, VERIFYING, READY, FAILED }

/**
 * A model from the catalog. Every file is pinned: Hugging Face repo + commit [revision] + exact
 * [sizeBytes] + [sha256], copied from the HF file page (design §8). Never typed from memory.
 */
data class CatalogEntry(
    val id: String,
    val displayName: String,
    val kind: ModelKind,
    val repo: String,
    val revision: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val licence: String,
    val quant: String,
    /** Phones with less RAM than this are not recommended this model. */
    val minRamMb: Int,
    /** Instruction prepended to search queries (embedding models only). */
    val queryPrefix: String = "",
    val description: String = "",
) {
    val url: String get() = "https://huggingface.co/$repo/resolve/$revision/$fileName"
}

/** Download/install state of one catalog model on this device. */
data class InstalledModel(
    val id: String,
    val kind: ModelKind,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val state: ModelState,
    val downloadedBytes: Long,
    val localPath: String?,
    val errorMessage: String? = null,
)
