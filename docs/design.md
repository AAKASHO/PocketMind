# PocketMind: design

Working name. A general offline AI assistant for **Android and iOS** (chat, summarise, rewrite, brainstorm) that can also answer from the user's own PDFs and notes. The language model and the embedding model both run on the phone. Nothing the user imports ever leaves the device.

Status: design v2 (Kotlin Multiplatform), 2026-12-07. Replaces the Android-only v1 of 2026-12-05. Plan: `docs/plan.md`. Study notes: `docs/concepts.md`.

---

## 1. Why this app

- **Owner's goal:** a flagship portfolio project for Android/mobile roles at startups and AI companies. It should show real on-device ML engineering (native code, memory, latency, streaming, cancellation) and real Kotlin Multiplatform, not a cloud API wrapper.
- **Why both platforms (owner's decision):** many Android phones are slow for this workload, while iPhones are generally faster (llama.cpp can use the GPU through Metal) and iOS users are more likely to pay. A future paid tier is aimed at iOS first. Android stays a first-class target.
- **Two stories in one app:**
  - Android: "runs on a budget phone." Built and measured on a Unisoc T7250 phone (~6 GB RAM, Android 15).
  - iOS: "fast on iPhone with GPU." Measured on the owner's iPhone.
  - Both platforms show their own measured numbers on a Benchmark screen.
- **The user story:** "I have a manual, a lecture PDF and some notes. I want to ask questions about them on the train with no signal, and I don't want them uploaded anywhere."

### Goals (v1)
1. Import PDFs (text-based) and plain-text/Markdown notes; type or paste a note in the app.
2. Ask anything; get an answer streamed token by token. When the user's documents contain relevant passages they are used and shown under the answer (document + page); otherwise it is a normal chat answer. Picking one document in the scope selector means "talk to this document". Follow-up questions work (the previous exchange is sent, setting on by default). *(Changed 2026-12-08 at the owner's request: the app was document-only before.)*
3. Stop button that halts generation at once and leaves the engine ready for the next question.
4. Model manager: pick a model, download it once (resumable, storage-checked, checksum-verified), delete it.
5. Benchmark screen: time to first token, prompt processing speed, generation speed, peak memory. Real measured numbers only, saved with device and settings.
6. Everything works in airplane mode after the models are downloaded.
7. **The same app on Android and iOS from one Kotlin codebase**: shared logic and shared Compose UI, with platform code only where the OS requires it.

### Non-goals (v1)
- No cloud fallback, accounts, sync, analytics, ads or billing (paid tier is future work, iOS first).
- No OCR for scanned PDFs (detected and reported instead).
- No multi-turn memory beyond the current question plus, at most, the previous exchange.
- No NPU backends; no Core ML conversion. Android: CPU only. iOS: Metal GPU via llama.cpp, CPU fallback.
- No models of 3B parameters or more in v1 (larger iPhone-only models are a possible later option, see §12).
- No image, voice, DOCX or EPUB.
- No SwiftUI screens (Compose Multiplatform draws the UI on both platforms).

### Anti-goals (failure even if it "works")
- Any user content sent over the network.
- Made-up performance numbers anywhere (app, README, store listings, resume). A number appears only if measured on a named device.
- Answers that hide where they came from. When documents are used, sources are always shown; answers without sources are plain model answers, and the chat says the small on-phone model can be wrong.
- Crashing or freezing when memory is tight on either platform. A model that does not fit is a clear message, not a native crash or an iOS memory kill.
- An iOS port that is a second-class citizen: every v1 feature works on both platforms (indexing may run differently, see §7).

---

## 2. Constraints

| Constraint | Consequence |
|---|---|
| Android test phone: Unisoc T7250 (2x Cortex-A75 + 6x Cortex-A55), 5.9 GB RAM, Android 15. CPU features checked: `asimddp` (dot product) and `fphp` present, no `i8mm` | CPU inference, small Q4 models, prefill is the slow part. Native build targets `armv8.2-a+dotprod+fp16`. |
| iOS test phone: owner's iPhone 15 (A16 Bionic, 6 GB RAM) | Metal GPU inference. Default model chosen by the phone's RAM. iOS kills apps that use too much memory (jetsam), so memory is checked before load and on memory warnings. |
| Dev machine: M1 MacBook, 8 GB RAM, ~23 GB free disk | Low Gradle memory (as in Renewly). Do not run Xcode, Android Studio and Gradle at full load together. **Xcode (full app) is not installed yet** and needs roughly 15–20 GB with the iOS platform; free disk first. |
| Network only for model downloads | Android: `INTERNET` permission used only by the model manager. iOS: only the background `NSURLSession`. Privacy policy, Play Data Safety and Apple privacy labels say so. |
| Owner prefers no needless dependencies | One native runtime (llama.cpp) for chat and embeddings on both platforms. Room KMP for vectors. New dependencies only where KMP requires them (Koin instead of Hilt, Compose Multiplatform, Room KMP's bundled SQLite). |
| Owner is an Android developer, new to KMP and iOS | Android-first in each phase; iOS code is written against Apple frameworks from Kotlin (`iosMain`), with Swift kept to a thin app entry. `docs/concepts.md` explains each new concept where it is first used. |
| "No invented metrics" | Benchmark numbers come only from saved Benchmark runs, per device. |

---

## 3. Approaches considered

### 3.1 Cross-platform approach (new in v2)

| Option | Trade-off |
|---|---|
| **A. Kotlin Multiplatform + Compose Multiplatform UI (chosen)** | Logic and screens written once in Kotlin/Compose, which the owner already knows. Native performance for llama.cpp on both sides (JNI on Android, cinterop on iOS). iOS look slightly less native than SwiftUI; acceptable for v1. |
| B. KMP logic + SwiftUI screens | More native iOS feel, but every screen written twice and SwiftUI to learn. About one extra week. Possible later for one screen as a learning step. |
| C. Android only now, KMP later | Fastest first demo, but a larger rework later and a weaker story. Rejected now that iOS is the paid target. |
| React Native / Flutter | Would throw away the owner's Kotlin/Compose skills and put a JS/Dart layer between the UI and native inference. Rejected. |

### 3.2 Inference runtime

| Option | Trade-off |
|---|---|
| **llama.cpp (chosen)** | Widest GGUF model choice; tuned ARM CPU kernels (dot-product paths) on Android; **Metal GPU backend on iOS**; runs chat and embedding models; ships its own iOS XCFramework build script. We own the native glue (JNI on Android, cinterop on iOS): that is also the resume value. |
| MediaPipe LLM Inference / LiteRT-LM | Easy APIs, but narrower model list, less control, less to show. Possible second `InferenceEngine` later. |
| Core ML (iOS) / ONNX Runtime | Platform-specific model conversion or heavier toolchains. Not worth it in v1. |

**Decision:** llama.cpp pinned to release tag **b13151** (git submodule; b13013 until 2026-12-12), behind the Kotlin `InferenceEngine` interface in common code. Two implementations: `androidMain` (JNI + CMake + NDK) and `iosMain` (cinterop to `llama.h` + XCFramework with Metal).

### 3.3 Chat model

| Option | Licence | Notes |
|---|---|---|
| **Qwen2.5-1.5B-Instruct, Q4 GGUF** | Apache 2.0, official GGUF repo, not gated | Default on iPhone; default on Android only if the week-1 benchmark says the wait is acceptable. |
| **Qwen2.5-0.5B-Instruct, Q4 GGUF** | Apache 2.0 | Fast option; likely default on the T7250. |
| Gemma 3 1B IT | Gemma Terms of Use; gated on Hugging Face | Excluded from v1 until terms are reviewed. |

Catalog is data (one Kotlin list in common code). Context window: 2048 tokens on both platforms in v1. Q4_0 vs Q4_K_M chosen by measurement per platform (Q4_0 can be repacked for ARM dot-product on Android; Metal may favour a different quant).

### 3.4 Embeddings and search
Unchanged from v1, now in common code:
- Small embedding model in GGUF (`bge-small-en-v1.5`, MIT, or `all-MiniLM-L6-v2`, Apache 2.0; 384 dims) run by the same llama.cpp.
- **Brute-force cosine over vectors stored in Room; no vector database.** 5,000 chunks x 384 dims x 4 bytes ≈ 7.7 MB; ~2 million multiply-adds per query, far less than one LLM token. Vectors L2-normalised so cosine = dot product; all loaded into one flat `FloatArray`. An approximate index (HNSW) only pays off at hundreds of thousands of vectors; the `VectorIndex` interface allows swapping one in.
- **Hybrid retrieval:** FTS4 keyword ranking merged with vector ranking by reciprocal rank fusion. **To verify in week 1:** that Room KMP's `@Fts4` entities work on iOS with the bundled SQLite driver. Fallback: create the FTS table with raw SQL in a Room callback and query with `@RawQuery`; last resort, vector-only search on iOS (documented).

### 3.5 PDF text extraction
- **Android: PdfBox-Android** (`com.tom-roush:pdfbox-android`, Apache 2.0). `PdfRenderer` cannot extract text before API 35.
- **iOS: Apple PDFKit** (built in, free): `PDFDocument(url:)`, `page(at:).string`.
- Both behind a common `TextExtractor` interface; cleaning, chunking and the "No text found (scanned PDF?)" rule are shared.
- Rejected: MuPDF (AGPL), commercial SDKs, pdfium.

---

## 4. Features and screens (shared Compose UI)

1. **Library**: documents and notes with status (Importing, Indexing x/y, Ready, No text found, Failed). Import with the system file picker (Android: Storage Access Framework; iOS: `UIDocumentPickerViewController`). "New note" editor. Delete removes document, chunks, vectors and FTS rows.
2. **Chat**: answer streams in; Stop replaces Send while working; source chips ("Manual.pdf, p. 12") open the passage; scope selector (all documents or one); status line "Searching…", "Reading sources…" (prefill progress), then tokens. History browsable; only the current question (optionally the last exchange) goes into the prompt.
3. **Models**: catalog with size, licence, "recommended for this phone" (by total RAM), download/pause/resume/delete, progress, active model. Embedding model downloads with the first chat model.
4. **Benchmark**: fixed versioned test; load time, time to first token, prefill tokens/sec, generation tokens/sec, peak memory, retrieval time. Saved with device, chip, OS version, app version, llama.cpp commit, model, quant, threads/GPU layers, context. History and CSV export (Android share sheet / iOS `UIActivityViewController`).
5. **Settings**: threads (Android), GPU on/off (iOS), temperature, Wi-Fi-only downloads, answer length, open-source licences, privacy statement.
6. **First run**: "Everything stays on your phone. The only thing PocketMind downloads is the AI model." Free-space check, recommended model, Download.

---

## 5. Architecture and modules

Kotlin Multiplatform. Targets: `androidTarget()`, `iosArm64()` (iPhone), `iosSimulatorArm64()` (simulator on the M1). No x86 targets.

```
androidApp/              Android application: MainActivity, Application, Koin start, manifest
iosApp/                  Xcode project: iOSApp.swift (thin), Info.plist, PrivacyInfo.xcprivacy
shared-app/              KMP + Compose Multiplatform: App() root, navigation, Koin modules wiring.
                         Builds the iOS framework "PocketMindKit" that iosApp links.
core-common/             KMP: dispatchers, Clock, Result helpers, logging
core-model/              KMP: domain models (Document, Chunk, ModelSpec, BenchmarkRun ...)
core-database/           KMP: Room KMP (entities, DAOs, FTS), BundledSQLiteDriver; builder is expect/actual
core-designsystem/       Compose Multiplatform theme and components
inference-api/           KMP common only: InferenceEngine, EmbeddingEngine, types, Utf8StreamDecoder
inference-testing/       KMP common only: FakeInferenceEngine, FakeEmbeddingEngine (test dependency)
inference-llamacpp/      KMP: commonMain = LlamaInferenceEngine/LlamaEmbeddingEngine over LlamaBackend;
                         androidMain = JNI + CMake (NDK); iosMain = cinterop + llama XCFramework (Metal)
rag/                     KMP common only: Chunker, VectorIndex, RankFusion, PromptBuilder, AskQuestionUseCase
ingest/                  KMP: common pipeline + TextCleaner; androidMain PdfBox + WorkManager worker;
                         iosMain PDFKit + BGProcessingTask hook
modelmanager/            KMP: common catalog, state, installer, StorageChecker contract;
                         androidMain WorkManager + HttpURLConnection; iosMain NSURLSession background session
platform/                KMP: small expect/actual services (memory, device info, connectivity, thermal, files)
feature-library/ feature-chat/ feature-models/ feature-benchmark/ feature-settings/
                         KMP + Compose Multiplatform, commonMain only (plus tiny platform bits if unavoidable)
```

Rules:
- Features depend on `inference-api`, `rag`, `core-*`, `platform`; never on `inference-llamacpp`. Only the app entry points (`shared-app`) wire implementations, through **Koin** (Hilt is Android-only).
- `commonMain` uses no `java.*` or `android.*` APIs. Files via kotlinx-io/Okio-style APIs or `expect`/`actual`.
- iOS-specific code is Kotlin in `iosMain` calling Apple frameworks through Kotlin/Native's platform bindings (`platform.Foundation`, `platform.UIKit`, `platform.PDFKit`, ...). Swift is limited to the app entry point and anything Kotlin cannot express.
- `inference-llamacpp` uses the classic `com.android.library` plugin together with `kotlin("multiplatform")`, because native CMake builds are proven with it. (Whether the newer `com.android.kotlin.multiplatform.library` plugin supports `externalNativeBuild` was not confirmed; don't depend on it.)

### 5.1 Runtime interface (`inference-api`, commonMain)

```kotlin
interface InferenceEngine {
    val state: StateFlow<EngineState>          // Unloaded, Loading, Ready(model), Busy, Failed(reason)
    suspend fun load(model: LocalModel, config: LoadConfig)   // throws ModelLoadException
    suspend fun unload()
    /** Tokens as they are produced. Cancelling the collector stops native generation (also mid-prefill). */
    fun generate(request: ChatRequest, params: SamplingParams): Flow<GenerationEvent>
    suspend fun countTokens(text: String): Int
}

data class LoadConfig(val contextSize: Int = 2048, val threads: Int, val batchSize: Int = 256,
                      val gpuLayers: Int = 0)        // gpuLayers: iOS Metal offload; 0 on Android
data class SamplingParams(val temperature: Float, val topP: Float, val maxTokens: Int, val seed: Int? = null,
                          val ignoreEos: Boolean = false)   // ignoreEos: benchmarks only

sealed interface GenerationEvent {
    data class PrefillProgress(val done: Int, val total: Int) : GenerationEvent
    data class Token(val text: String) : GenerationEvent
    data class Finished(val reason: FinishReason, val stats: GenerationStats) : GenerationEvent
}
enum class FinishReason { EndOfText, MaxTokens, Cancelled, ContextFull }
data class GenerationStats(val promptTokens: Int, val generatedTokens: Int,
                           val prefillMs: Long, val timeToFirstTokenMs: Long, val decodeMs: Long)

interface EmbeddingEngine {
    val dimensions: Int
    suspend fun load(model: LocalModel, config: LoadConfig)
    suspend fun unload()
    suspend fun embed(texts: List<String>): List<FloatArray>   // L2-normalised
    suspend fun embedQuery(text: String): FloatArray           // adds the model's query prefix, if any
}
class ModelLoadException(message: String) : Exception(message)  // message shown to the user
```

`FakeInferenceEngine` / `FakeEmbeddingEngine` live in a small KMP module `inference-testing` (commonMain), added as a `commonTest` dependency elsewhere, so ViewModels, RAG and the stop button are tested on JVM and iOS without native code. (The Java `java-test-fixtures` plugin used in the Android-only version does not work for KMP.)

`Utf8StreamDecoder` is pure Kotlin (no `java.nio`), so it works on both platforms: it holds incomplete UTF-8 bytes between tokens.

### 5.2 Native layer: Android (`inference-llamacpp/androidMain`)
- llama.cpp built by CMake via the NDK (r29 `29.0.14206865`, CMake 3.31.6), `arm64-v8a` only, `-march=armv8.2-a+dotprod+fp16`, `GGML_OPENMP=OFF`, `GGML_NATIVE=OFF`.
- One thin C++ file (`pocketmind_jni.cpp`) with a handle-based API matching `LlamaBackend`: load, free, tokenize, apply chat template, decode one prefill batch, next token (returns raw bytes), clear KV cache, embed, last error. The batch loop and stop checks stay in shared Kotlin.
- Error codes, never exceptions across JNI, never `abort()` on bad input.

### 5.3 Native layer: iOS (`inference-llamacpp/iosMain`)
- llama.cpp built with its own `build-xcframework.sh` (static `llama.xcframework`, Metal on, iOS min version 16.4 in the script) for device and simulator slices.
- **cinterop**: a `llama.def` file points Kotlin/Native at `llama.h`; Kotlin calls `llama_model_load_from_file`, `llama_decode`, samplers etc. directly. **No JNI and no C++ glue file on iOS**; the same thin logic as `pocketmind_jni.cpp` is written in Kotlin with `memScoped`/`nativeHeap` for C memory.
- **Metal**: `gpuLayers` > 0 offloads layers to the GPU on a real iPhone. The simulator runs CPU-only (Metal behaviour there is not representative); iOS numbers come only from the device.
- Stop: the prefill batch loop runs in shared Kotlin (§5.4) on both platforms, so cancellation is checked between batches and between tokens; no native stop flag is needed.
- Memory: before load, check `os_proc_available_memory()`; on `UIApplicationDidReceiveMemoryWarningNotification`, stop and unload the chat model. The `com.apple.developer.kernel.increased-memory-limit` entitlement is an option if limits bite; evaluate only with measurements.

### 5.4 Shared streaming and stop (both platforms)
- The streaming loop is written **once** in `inference-llamacpp/commonMain` as `LlamaInferenceEngine(backend: LlamaBackend)`. `LlamaBackend` is a small low-level interface (load, tokenize, applyChatTemplate, prefillBatch, nextTokenBytes, clearKv, embed, free) implemented by `AndroidLlamaBackend` (JNI) and `IosLlamaBackend` (cinterop). Stop, streaming, context-full and UTF-8 behaviour are therefore tested once in `commonTest` with a `FakeLlamaBackend`, then smoke-tested per platform.
- Each engine owns one single-thread dispatcher (`newSingleThreadContext` / limited parallelism) for all native calls; llama contexts are not thread-safe.
- `generate` = `flow {}` on that dispatcher: prefill in batches of `batchSize` tokens (emit `PrefillProgress`), then decode loop (emit `Token`), `ensureActive()` between every batch and token, so a stop lands within one batch or one token. After a stop the KV cache is cleared; the model stays loaded.
- UTF-8: tokens come out as bytes and go through `Utf8StreamDecoder`.
- Chat template: llama.cpp's built-in template from the GGUF.

### 5.5 RAG pipeline (common code)
**Ingest** (Android: WorkManager worker; iOS: foreground with progress, plus `BGProcessingTask` to finish leftovers): copy picked file into app storage, SHA-256 (skip duplicates), extract text per page (`TextExtractor` actual), clean (whitespace, hyphenation, repeated headers/footers), chunk (~250 tokens est. as chars/4, ~15% overlap, never across pages), embed in batches, store vectors, insert FTS, mark Ready. Checks the document still exists between batches.

**Answer** (`AskQuestionUseCase`): if nothing is indexed, skip search (only the chat model is needed). Otherwise embed question; vector top-20 + FTS top-20; RRF (k = 60); top k = 4. Passages are added as numbered sources when one document is selected (always), or in all-documents scope when the best vector score ≥ 0.5 (provisional) or a keyword matched; otherwise the question goes to the model as a plain chat message. General system prompt: help with anything, use and cite sources when relevant, say when the sources don't cover it, say when unsure. Build prompt within budget using exact `countTokens`; stream; save message with source chunk IDs. *(Before 2026-12-08 the app refused with a fixed "I couldn't find this in your documents." reply; the 0.5B model copied that refusal from the previous exchange, see BUILD-NOTES.)*

**Token budget (2048):** system ~120, chunks 4 x ~250 ≈ 1000, previous exchange 0–200, question 50–100, answer reserve 400–512.

---

## 6. Data model (Room KMP, `core-database`)

Same tables as v1:

```
documents        id, title, kind (PDF|TEXT|NOTE), localPath, sha256 UNIQUE, sizeBytes, pageCount,
                 status (IMPORTING|INDEXING|READY|NO_TEXT|FAILED), errorMessage, embeddingModelId,
                 chunkCount, createdAt, updatedAt
chunks           id, documentId FK CASCADE, ordinal, page (nullable), text, charCount, INDEX(documentId)
chunk_vectors    chunkId PK FK CASCADE, modelId, dims, vector BLOB (float32 LE, L2-normalised)
chunks_fts       FTS4, contentEntity = chunks (text)       -- verify on iOS (§3.4)
conversations    id, title, documentScopeId (nullable), createdAt, updatedAt
messages         id, conversationId FK CASCADE, role, text, createdAt, finishReason, modelId,
                 promptTokens, generatedTokens, ttftMs, decodeMs
message_sources  messageId FK CASCADE, chunkId FK SET NULL, rank, score, PK(messageId, rank)
models           id (catalog id), kind (CHAT|EMBEDDING), fileName, sizeBytes, sha256,
                 state (NOT_DOWNLOADED|DOWNLOADING|PAUSED|VERIFYING|READY|FAILED), downloadedBytes, localPath
benchmark_runs   id, createdAt, platform (ANDROID|IOS), appVersion, llamaCppCommit, deviceModel, chip,
                 osVersion, totalRamMb, modelId, quant, threads, gpuLayers, contextSize, promptTokens,
                 genTokens, loadMs, ttftMs, prefillTokPerSec, genTokPerSec, peakMemoryMb, memoryMetric,
                 retrievalMs, chunkCount, thermalNote, notes
```

- Database builder is `expect`/`actual` (Android: `Context.getDatabasePath`; iOS: Application Support path via `NSFileManager`), always with `BundledSQLiteDriver` so SQLite (and FTS) is the same on both platforms.
- Vector BLOB conversion in common code (manual little-endian packing, no `java.nio`).
- Settings: DataStore (KMP) Preferences.
- Model catalog (URLs, sizes, SHA-256, licences) lives in code, not the database.

---

## 7. Platform services (the parts that differ)

The rule: **what to do lives in common code; how the OS triggers or runs it is platform code behind an interface**, bound by Koin.

| Need | Common interface | Android (`androidMain`) | iOS (`iosMain`, Apple frameworks) |
|---|---|---|---|
| Model download | `ModelDownloadScheduler`, `ModelInstaller` (verify, rename, update DB) | WorkManager `CoroutineWorker`, foreground `dataSync`, `HttpURLConnection` with `Range` resume | `NSURLSession` **background** configuration; resume data on failure; delegate hands file to `ModelInstaller` |
| Document indexing | `IngestScheduler` → `IngestPipeline` | WorkManager worker | Runs while app is open (progress shown); `BGProcessingTask` (BackgroundTasks) finishes leftovers when iOS allows |
| PDF text | `TextExtractor` | PdfBox-Android | PDFKit |
| File picker | `DocumentPicker` | `ActivityResultContracts.OpenDocument` (SAF) | `UIDocumentPickerViewController` |
| App files | `AppPaths` | `filesDir` | Application Support via `NSFileManager`; model files marked `NSURLIsExcludedFromBackupKey` |
| Free space | `StorageInfo` | `StatFs` | `volumeAvailableCapacityForImportantUsageKey` |
| SHA-256 | `Sha256` | `MessageDigest` | CommonCrypto `CC_SHA256` |
| Memory | `MemoryInfo`, `MemoryPressureMonitor: Flow<Unit>` | `ActivityManager.MemoryInfo`, `onTrimMemory` | `os_proc_available_memory()`, memory-warning notification |
| Peak memory (benchmark) | `MemorySampler` | `/proc/self/status` `VmRSS` | `task_info` `phys_footprint` |
| Connectivity (Wi-Fi only) | `ConnectivityMonitor: Flow<Boolean>` | `ConnectivityManager.NetworkCallback` | Network framework `NWPathMonitor` |
| Device info | `DeviceInfo` | `Build.MODEL`, `Build.SOC_MODEL` | `sysctlbyname("hw.machine")`, `UIDevice` |
| Thermal | `ThermalInfo` | battery temperature (`BatteryManager`) | `NSProcessInfo.thermalState` |
| Share CSV | `Sharer` | `Intent.ACTION_SEND` | `UIActivityViewController` |

Generation (answering) runs only while the app is in the foreground on both platforms. iOS would suspend it anyway; Android follows the same rule for consistency. On process death or suspension the partial answer is saved as `Cancelled`.

**Network is used only by `ModelDownloadScheduler` implementations.** A JVM test scans sources and fails if `java.net`, `HttpURLConnection`, `NSURLSession` or similar appear outside `modelmanager`.

---

## 8. Model download details (`modelmanager`)

- Catalog entries pin: Hugging Face repo, **commit revision**, file name, exact size, SHA-256 (copied from the HF file page during implementation, never typed from memory), licence, `minRamMb`, `queryPrefix` for embedding models.
- Storage check before start/resume: free ≥ remaining bytes + 500 MB.
- Android: `.part` file + `Range: bytes=n-`; `206` resumes, `200` restarts; unmetered constraint when Wi-Fi-only is on (default).
- iOS: background `NSURLSession`; on interruption keep `resumeData` and resume; `allowsCellularAccess = false` when Wi-Fi-only; the OS may finish the download while the app is suspended and relaunch it to deliver the file (`handleEventsForBackgroundURLSession`).
- Both: stream SHA-256 over the finished file (state VERIFYING); mismatch deletes it; atomic move to the final name; state READY.

---

## 9. Benchmark method

Fixed and shown next to results:
- Fixed prompt `bench-prompt-v1` (~512 tokens), 128 generated tokens, greedy, fixed seed, ignore end-of-text.
- Load time; time to first token; prefill tokens/sec; generation tokens/sec; retrieval time (median of 20 searches, chunk count recorded).
- Peak memory: Android = sampled `VmRSS` max ("peak RSS, sampled"); iOS = sampled `phys_footprint` max ("peak footprint, sampled"). Different metrics, labelled as such; never compared as if identical.
- 3 runs per config, median plus raw values. Android thread sweep (1, 2, 4, 6, 8). iOS GPU on/off comparison.
- Recorded: platform, device, chip, OS, app version, llama.cpp commit, model, quant, threads, GPU layers, context, battery/thermal state.
- README and store text use only numbers from committed CSV exports, with device and date.

---

## 10. Risks

| Risk | Impact | Mitigation |
|---|---|---|
| Prefill too slow on the T7250 | High | Week-1 measurement gate; 0.5B default, Q4_0 repack, smaller k, prefill progress UI. Honest README. |
| **iOS memory kills (jetsam)** with a 1 GB model | High | Check `os_proc_available_memory()` before load; unload on memory warning; recommend model by RAM; evaluate the increased-memory-limit entitlement only with measurements. |
| **Room `@Fts4` not working on iOS** | Medium | Verify in week 1; fallback raw-SQL FTS table; last resort vector-only on iOS (documented). |
| **cinterop / XCFramework / Metal setup issues** | Medium | Use llama.cpp's own `build-xcframework.sh`; spike in week 2 before building iOS features; simulator CPU-only, device for Metal. |
| **Xcode not installed; 23 GB free disk on the Mac** | Blocks iOS | Owner frees ~15 GB and installs Xcode before week 2. Android work continues meanwhile. |
| **8 GB RAM Mac** running Gradle + Xcode + emulator/simulator | Medium | One heavy tool at a time; real devices instead of emulator/simulator where possible; low Gradle heap. |
| iOS background limits (downloads/indexing) | Medium | Background `NSURLSession` for downloads; indexing in foreground with progress + `BGProcessingTask`; UX says "keep the app open while indexing" on iOS. |
| Native crash takes down the app | High | Thin native layer, error codes, memory check before load, corrupt-file tests on both platforms. |
| Stop button slow during prefill | Medium | Cancellation checked between prefill batches in shared Kotlin; tested on both platforms. |
| Garbled text from split UTF-8 tokens | Medium | Pure-Kotlin streaming decoder + tests (done in common code). |
| Small model invents answers | Medium | Documents used as sources when relevant (always shown); in-chat note that the on-phone model can be wrong; 20-question eval set per platform; no public accuracy claims. |
| Model licences | High if wrong | Apache 2.0 defaults; licence in Models screen; Gemma excluded. |
| Hugging Face file changes | Medium | Pinned revision + SHA-256. |
| KMP library maturity (Compose Multiplatform on iOS, Room KMP, DataStore KMP) | Medium | Use stable releases only; record versions; keep platform escape hatches (`expect`/`actual`). |
| Store policies: Play generative-AI rules + Data Safety; Apple App Review + privacy labels + privacy manifest | Certain before release | "Report this answer" (user-confirmed email draft); no data collected; `PrivacyInfo.xcprivacy`; re-check current policy text at release. |
| Apple signing | Low for dev | Free Apple ID for running on the owner's iPhone (7-day profiles); paid Developer Program only when TestFlight/App Store is needed. |
| Thermal throttling skews benchmarks | Low | Record thermal state; 3 runs; median. |

---

## 11. Testing approach

- **commonTest (runs on JVM and iOS simulator):** chunker, vector index vs naive, RRF, prompt budget, UTF-8 decoder, vector BLOB packing, use case with fakes, ViewModels (Turbine), download state machine with fake transport, deep-link-free navigation logic.
- **androidUnitTest / androidInstrumentedTest (on the T7250):** Room DAOs + FTS, PdfBox extraction, JNI smoke tests (load, generate, cancel mid-prefill, corrupt file), WorkManager download with a local test server or fake.
- **iosTest (simulator) + manual device checks:** Room + FTS on iOS, PDFKit extraction, cinterop smoke tests (CPU on simulator), memory-warning handling; Metal and benchmark numbers on the real iPhone only.
- **Manual eval set:** 20 questions over 3 public-domain PDFs, both platforms, results in `docs/eval.md`.
- **Release checks:** airplane mode on both phones; `lintDebug`; network-isolation test; Xcode archive builds.

---

## 12. Left to the builder (calls made in this design)

- Exact chunk size, overlap, k, similarity threshold: tuned with the eval set.
- Q4_0 vs Q4_K_M per platform; default threads (Android) and GPU layers (iOS): by measurement.
- Embedding model: whichever loads correctly via llama.cpp on both platforms and scores better.
- Koin vs manual DI: Koin chosen (common in KMP, Hilt is Android-only).
- Versions of Kotlin, Compose Multiplatform, Room KMP, Koin, DataStore: latest stable at the KMP conversion task, recorded in `BUILD-NOTES.md` (Renewly's versions are too old for Room KMP).
- iOS test phone is an iPhone 15 (A16 Bionic, 6 GB RAM): Qwen2.5-1.5B Q4 is the expected default, confirmed by the iOS benchmark gate.
- Swift kept to the app entry point; if a Kotlin call into an Apple API is awkward, a small Swift helper exposed to Kotlin is acceptable and noted.

## 13. Later (not v1)
- Paid tier (iOS first): e.g. larger models on capable iPhones, multiple libraries, export. Needs App Store in-app purchase design; out of scope now.
- Prefix KV-cache reuse for the system prompt.
- MediaPipe/LiteRT or Core ML as another `InferenceEngine`.
- OCR (ML Kit on Android, Vision framework on iOS).
- One SwiftUI screen as an iOS learning step.
- DOCX/EPUB import; share-to-PocketMind on both platforms.
- Desktop target (Compose Multiplatform runs on desktop JVM) as a demo.
