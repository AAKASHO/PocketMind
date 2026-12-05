# PocketMind Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build PocketMind v1: an offline Android app that answers questions over the user's PDFs and notes with a llama.cpp model running on the phone, plus a Benchmark screen that records real measured numbers.

**Architecture:** Multi-module Kotlin/Compose app. A thin JNI layer over llama.cpp sits behind the pure-Kotlin `InferenceEngine` / `EmbeddingEngine` interfaces. Retrieval is brute-force cosine over vectors in Room, fused with FTS4 keyword ranking. Models download once through a resumable WorkManager job; nothing else touches the network.

**Tech Stack:** Kotlin 2.0.21, AGP 8.7.3, Gradle 8.9, Compose (BOM 2024.10.01), Hilt 2.52, Room 2.6.1 (with FTS4), WorkManager 2.9.1, DataStore 1.1.1, coroutines 1.9.0, JUnit 4, MockK, Turbine; NDK + CMake; llama.cpp (git submodule, pinned tag); PdfBox-Android (Apache 2.0). Versions copied from Renewly's known-good `gradle/libs.versions.toml`.

**Spec:** `docs/design.md` (read it first; section numbers below refer to it).

**Schedule:** 3 weeks, 15 working days. Week 1 proves the runtime on the real phone before any product UI is built. Week 2 builds the RAG pipeline. Week 3 builds the product screens and hardens. Day estimates are guides; the week-1 gate (Task 5) is not optional.

## Global Constraints

- Network is used **only** by `:modelmanager` for model downloads. No analytics, ads, accounts, crash reporters, or cloud calls.
- No invented numbers. Performance figures appear only from saved Benchmark runs, always with device + settings. No accuracy percentages anywhere public.
- Chat models: Qwen2.5-1.5B-Instruct (default) and Qwen2.5-0.5B-Instruct, Q4 GGUF, Apache 2.0. No 3B+ models. Gemma excluded from v1.
- Context size 2048 tokens. `arm64-v8a` only. CPU only.
- Model files pinned by Hugging Face commit revision + exact size + SHA-256 copied from the HF file page. Never typed from memory.
- Vectors stored L2-normalised, float32 little-endian, tagged with `modelId`; never mix vectors from two embedding models.
- Add a dependency only when a task names it. Allowed new ones beyond Renewly's set: PdfBox-Android, WorkManager (already in set), Room FTS (part of Room).
- Gradle on the 8 GB Mac: copy Renewly's `gradle.properties` memory settings (`-Xmx1g`, `workers.max=2`). Test on the phone (`adb`), not the emulator.
- Native code never throws across JNI and never calls `abort()` on bad input; it returns error codes.
- Module names are flat, Renewly style: `core-common`, `inference-api`, `feature-chat`, etc.
- Commit after every green task. Commit messages end with the project's attribution line if one is configured.

## Review Focus

1. **Stop pressed during a long prefill** (1,000+ prompt tokens on the T7250): generation must end within one prefill batch, `FinishReason.Cancelled`, and the next question must work without reloading the model. → test in Task 4.
2. **Multi-byte characters split across tokens** (emoji, Devanagari, CJK in a user's notes): streamed text must equal the final text with no replacement characters. → test in Task 2 (decoder) and Task 4 (end-to-end on device).
3. **Download interrupted** (Wi-Fi drops, app killed, phone reboots) and **server ignores Range** (replies 200): resume or restart cleanly, never a corrupt "READY" model. → tests in Task 7.
4. **Question with no relevant content** (library empty, or nothing above threshold): answer "I couldn't find this in your documents." without calling the LLM. → test in Task 10.
5. **Document deleted while it is cited** by an old answer, or while it is still indexing: old messages still render (chip shows "source removed"), the worker stops without crashing. → tests in Task 6 (FK `SET NULL`) and Task 9 (worker checks document still exists between batches).

---

## File map

```
settings.gradle.kts, build.gradle.kts, gradle.properties, gradle/libs.versions.toml
app/                         PocketMindApp.kt, MainActivity.kt, nav/AppNavHost.kt, di/EngineModule.kt
core-common/                 Dispatchers.kt (@IoDispatcher, @DefaultDispatcher), Clock.kt
core-model/                  Document.kt, Chunk.kt, ModelSpec.kt, LocalModel.kt, BenchmarkRun.kt
core-database/               PocketMindDatabase.kt, entity/*.kt, dao/*.kt, Converters.kt
core-designsystem/           Theme.kt, components/*.kt
inference-api/               InferenceEngine.kt, EmbeddingEngine.kt, Types.kt, Utf8StreamDecoder.kt
                             src/testFixtures/: FakeInferenceEngine.kt, FakeEmbeddingEngine.kt
inference-llamacpp/          src/main/cpp/CMakeLists.txt, src/main/cpp/pocketmind_jni.cpp,
                             LlamaNative.kt (external funs), LlamaInferenceEngine.kt, LlamaEmbeddingEngine.kt
                             third_party/llama.cpp (git submodule)
rag/                         Chunker.kt, VectorIndex.kt, RankFusion.kt, PromptBuilder.kt, ChunkStore.kt,
                             AskQuestionUseCase.kt, AnswerEvent.kt
ingest/                      TextExtractor.kt, PdfTextExtractor.kt, PlainTextExtractor.kt, TextCleaner.kt,
                             IngestPipeline.kt, IngestWorker.kt, RoomChunkStore.kt, DocumentRepository.kt
modelmanager/                ModelCatalog.kt, ModelDownloader.kt, HttpSource.kt, StorageChecker.kt,
                             Sha256.kt, DownloadWorker.kt, ModelRepository.kt
feature-library/ feature-chat/ feature-models/ feature-benchmark/ feature-settings/
docs/                        design.md, plan.md, BUILD-NOTES.md, benchmarks.md, eval.md
```

---

## Week 1 — prove the runtime on the phone

### Task 1: Project skeleton, toolchain and device check (day 1)

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, `.gitignore`, all module `build.gradle.kts` files (empty modules for now), `app/` with an empty Compose `MainActivity`, `docs/BUILD-NOTES.md`
- Create: `.gitmodules` with `inference-llamacpp/third_party/llama.cpp`

**Interfaces:**
- Produces: the module list in the File map; `app` namespace `com.akash.pocketmind` (matches Renewly's `com.akash.*`); `minSdk = 28`, `compileSdk = targetSdk = 35`, `abiFilters += "arm64-v8a"`.

- [ ] **Step 1:** Install via Android Studio SDK Manager: NDK (Side by side, latest stable r27-series or newer) and CMake 3.22.1+. Record exact versions in `docs/BUILD-NOTES.md`. Install platform-tools so `adb` is on PATH.
- [ ] **Step 2:** Device check. Run `adb shell cat /proc/cpuinfo | grep -m1 Features` and `adb shell getprop ro.soc.model`. Expected: `Features` includes `asimddp` and `fphp`. Paste the output into `BUILD-NOTES.md`. If `asimddp` is missing, set the CMake arch flag in Task 3 to `armv8-a` instead of `armv8.2-a+dotprod+fp16`.
- [ ] **Step 3:** Create the Gradle files. Copy versions and `gradle.properties` memory settings from Renewly (read-only; do not edit Renewly). Generate the wrapper with `gradle wrapper --gradle-version 8.9`.
- [ ] **Step 4:** `git submodule add https://github.com/ggml-org/llama.cpp inference-llamacpp/third_party/llama.cpp`, then check out the latest release tag (`bNNNN`) and record the tag and commit hash in `BUILD-NOTES.md`.
- [ ] **Step 5:** Run `./gradlew assembleDebug`. Expected: BUILD SUCCESSFUL; `adb install` shows an empty screen titled PocketMind.
- [ ] **Step 6:** Commit: `chore: project skeleton, toolchain notes, llama.cpp submodule`.

### Task 2: Inference API, fakes and UTF-8 stream decoder (day 1–2)

**Files:**
- Create: `inference-api/src/main/kotlin/.../InferenceEngine.kt`, `EmbeddingEngine.kt`, `Types.kt`, `Utf8StreamDecoder.kt`
- Create: `inference-api/src/testFixtures/kotlin/.../FakeInferenceEngine.kt`, `FakeEmbeddingEngine.kt`
- Test: `inference-api/src/test/kotlin/.../Utf8StreamDecoderTest.kt`, `FakeInferenceEngineTest.kt`

**Interfaces:**
- Produces: exactly the types in design §5.1 (`InferenceEngine`, `EmbeddingEngine`, `ChatRequest`, `ChatMessage(role: Role, content: String)`, `Role { System, User, Assistant }`, `SamplingParams`, `GenerationEvent`, `FinishReason`, `GenerationStats`, `EngineState`, `LoadConfig(contextSize: Int = 2048, threads: Int, batchSize: Int = 256)`, `LocalModel(id: String, path: String, kind: ModelKind)`).
- Produces: `class Utf8StreamDecoder { fun feed(bytes: ByteArray): String; fun flush(): String }`.
- Produces: `FakeInferenceEngine(tokens: List<String>, delayPerTokenMs: Long = 0)`; emits `PrefillProgress(total, total)`, each `Token`, then `Finished(EndOfText, stats)`; honours cancellation with `Finished(Cancelled, …)` not emitted (flow simply cancels). `FakeEmbeddingEngine(dimensions: Int, vectors: Map<String, FloatArray>)` returns a deterministic normalised vector for unknown text (hash-seeded).
- `inference-api` is a `java-library` + `java-test-fixtures` module (no Android).

- [ ] **Step 1: Failing tests**

```kotlin
@Test fun `emoji split across three feeds decodes once`() {
    val bytes = "a😀b".toByteArray()            // 😀 is 4 bytes
    val d = Utf8StreamDecoder()
    val out = d.feed(bytes.copyOfRange(0, 2)) + d.feed(bytes.copyOfRange(2, 4)) + d.feed(bytes.copyOfRange(4, bytes.size)) + d.flush()
    assertEquals("a😀b", out)
    assertFalse(out.contains('�'))
}
@Test fun `devanagari split mid character`()   // "नमस्ते" fed one byte at a time == "नमस्ते"
@Test fun `invalid byte becomes one replacement char on flush`()  // feed(0xFF) + flush() == "�"
@Test fun `fake engine streams tokens then finishes`() = runTest {
    val events = FakeInferenceEngine(listOf("Hel", "lo")).generate(req, params).toList()
    assertEquals(listOf("Hel", "lo"), events.filterIsInstance<GenerationEvent.Token>().map { it.text })
    assertEquals(FinishReason.EndOfText, (events.last() as GenerationEvent.Finished).reason)
}
```

- [ ] **Step 2:** Run `./gradlew :inference-api:test`. Expected: FAIL (unresolved references).
- [ ] **Step 3:** Implement the types and `Utf8StreamDecoder` with a `CharsetDecoder` (`CodingErrorAction.REPLACE`) that keeps unconsumed bytes in a `ByteBuffer` between `feed` calls.
- [ ] **Step 4:** Run `./gradlew :inference-api:test`. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(inference-api): engine interfaces, fakes, streaming UTF-8 decoder`.

### Task 3: Native build and JNI bridge (day 2–3)

**Files:**
- Create: `inference-llamacpp/src/main/cpp/CMakeLists.txt`, `pocketmind_jni.cpp`
- Create: `inference-llamacpp/src/main/kotlin/.../LlamaNative.kt`
- Modify: `inference-llamacpp/build.gradle.kts` (`externalNativeBuild { cmake { path = "src/main/cpp/CMakeLists.txt" } }`, `ndkVersion` from Task 1)
- Test: `inference-llamacpp/src/androidTest/kotlin/.../LlamaNativeSmokeTest.kt`

**Interfaces:**
- Produces (`internal object LlamaNative`, all return `Long` handles or `Int` error codes ≥0 = ok, <0 = error):

```kotlin
external fun loadModel(path: String, nCtx: Int, nThreads: Int, nBatch: Int, embeddings: Boolean): Long  // 0 = failed
external fun free(handle: Long)
external fun tokenize(handle: Long, text: String, addSpecial: Boolean): IntArray
external fun applyChatTemplate(handle: Long, roles: Array<String>, contents: Array<String>): String
external fun prefill(handle: Long, tokens: IntArray, progress: PrefillCallback): Int   // checks stop flag between batches
external fun nextToken(handle: Long, temperature: Float, topP: Float, seed: Int): ByteArray?  // null = end of text
external fun requestStop(handle: Long)           // safe from any thread; sets std::atomic<bool>
external fun resetStop(handle: Long)
external fun clearKvCache(handle: Long)
external fun embed(handle: Long, text: String, out: FloatArray): Int
external fun lastError(handle: Long): String
fun interface PrefillCallback { fun onProgress(done: Int, total: Int) }
```

- CMake: `add_subdirectory(third_party/llama.cpp)` with `LLAMA_BUILD_TESTS/EXAMPLES/SERVER OFF`, `GGML_OPENMP OFF`, `GGML_NATIVE OFF`, `-march=armv8.2-a+dotprod+fp16` (or `armv8-a` per Task 1 Step 2), `-O3`; link `llama`, `ggml`, `log`, `android`.

- [ ] **Step 1:** Write `LlamaNativeSmokeTest` (instrumented). It reads `/data/local/tmp/pm/qwen2.5-0.5b-instruct-q4_0.gguf`; `assumeTrue(file.exists())`. Assertions: `loadModel(...) != 0L`; `tokenize(h, "Hello", true).isNotEmpty()`; `applyChatTemplate` result contains `"Hello"`; `prefill` returns ≥0; 8 calls to `nextToken` return non-null; `free(h)` does not crash; `loadModel` on a 1 KB file of zeros returns `0L` and `lastError(0L)` is non-empty (no crash).
- [ ] **Step 2:** Download the 0.5B Q4_0 GGUF from the official `Qwen/Qwen2.5-0.5B-Instruct-GGUF` repo on the Mac, check its SHA-256 against the HF file page, and `adb push` it to `/data/local/tmp/pm/`. Note the revision and hash in `BUILD-NOTES.md`.
- [ ] **Step 3:** Run `./gradlew :inference-llamacpp:connectedDebugAndroidTest`. Expected: FAIL (no native lib / unresolved).
- [ ] **Step 4:** Implement `CMakeLists.txt` and `pocketmind_jni.cpp`. Handle = pointer to a struct holding `llama_model*`, `llama_context*`, `llama_sampler*`, `std::atomic<bool> stop`, `std::string lastError`. `loadModel` uses `llama_model_load_from_file` with mmap on; on any failure, frees partial state and returns 0. `nextToken` returns the token piece as raw bytes (never `NewStringUTF`). If the native build fails on memory, set `-j2` via `cmake { arguments += "-DCMAKE_JOB_POOLS=..." }` or `org.gradle.workers.max=1` and note it.
- [ ] **Step 5:** Run the instrumented test. Expected: PASS on the phone.
- [ ] **Step 6:** Commit: `feat(llamacpp): CMake build of llama.cpp and minimal JNI bridge`.

### Task 4: LlamaInferenceEngine with streaming and clean stop (day 3–4)

**Files:**
- Create: `inference-llamacpp/src/main/kotlin/.../LlamaInferenceEngine.kt`
- Test: `inference-llamacpp/src/androidTest/kotlin/.../LlamaInferenceEngineTest.kt`

**Interfaces:**
- Consumes: `LlamaNative` (Task 3), types + `Utf8StreamDecoder` (Task 2).
- Produces: `class LlamaInferenceEngine(private val memoryInfo: () -> ActivityManager.MemoryInfo) : InferenceEngine`. One `Executors.newSingleThreadExecutor().asCoroutineDispatcher()` per instance; every native call runs on it. `load` throws `ModelLoadException(message)` (defined in `inference-api`) when `availMem < fileSize * 1.3 + 300 MB` or native load returns 0.

- [ ] **Step 1: Failing instrumented tests** (same `assumeTrue` model file):

```kotlin
@Test fun streamsAndFinishes()          // collect generate(…, maxTokens = 16): ≥1 Token, last is Finished(EndOfText|MaxTokens), stats.generatedTokens in 1..16
@Test fun cancelDuringPrefillStopsFast() // prompt of ~1500 tokens (repeat a paragraph); launch collect, cancel when first PrefillProgress arrives;
                                         // job completes within the time of 2 prefill batches (measure and log; assert < 10 s as a hang guard);
                                         // then a second short generate() succeeds without reload
@Test fun cancelDuringDecode()          // cancel after 3 tokens; state returns to Ready; next generate works
@Test fun unicodeRoundTrip()            // ask the model to repeat "नमस्ते 😀"; concatenated Token texts contain no '�'
@Test fun stateTransitions()            // Unloaded → Loading → Ready → Busy → Ready → (unload) Unloaded
```

- [ ] **Step 2:** Run `./gradlew :inference-llamacpp:connectedDebugAndroidTest`. Expected: FAIL.
- [ ] **Step 3:** Implement. `generate` = `flow { … }.flowOn(nativeDispatcher)`: `resetStop`, `clearKvCache`, apply template, tokenize, check `prompt + maxTokens <= contextSize` (else emit `Finished(ContextFull)`), `prefill` with progress callback forwarding to a `Channel`/emit, then loop `nextToken` → decoder → emit `Token`, calling `ensureActive()` each iteration. Wrap with `onCompletion { cause -> if (cause is CancellationException) LlamaNative.requestStop(handle) }` — but `requestStop` must also be callable while `prefill` blocks the native thread, so register `currentCoroutineContext()[Job]!!.invokeOnCompletion { requestStop(handle) }` before calling `prefill`. Timings from `System.nanoTime()` around prefill and decode.
- [ ] **Step 4:** Run tests. Expected: PASS. Log the measured cancel latency in `BUILD-NOTES.md`.
- [ ] **Step 5:** Commit: `feat(llamacpp): streaming generation with cancellable prefill and decode`.

### Task 5: Minimal benchmark runner and the week-1 gate (day 4–5)

**Files:**
- Create: `feature-benchmark/src/main/kotlin/.../BenchmarkRunner.kt`, `RssSampler.kt`, `BenchmarkScreen.kt` (bare: model picker from files in `/data/local/tmp/pm` or app files dir, threads field, Run button, results text)
- Create: `feature-benchmark/src/main/assets/bench-prompt-v1.txt` (fixed public-domain text, ~512 tokens)
- Create: `docs/benchmarks.md`
- Test: `feature-benchmark/src/test/kotlin/.../BenchmarkRunnerTest.kt` (with `FakeInferenceEngine`), `RssSamplerTest.kt`

**Interfaces:**
- Produces: `class BenchmarkRunner(engine: InferenceEngine, rss: RssSampler, clock: Clock)` with `suspend fun run(model: LocalModel, threads: Int, repeats: Int = 3): BenchmarkResult`; `data class BenchmarkResult(val runs: List<BenchmarkSample>)` with `median(): BenchmarkSample`; `BenchmarkSample(loadMs, ttftMs, promptTokens, prefillTokPerSec, genTokens, genTokPerSec, peakRssMb)`.
- Produces: `class RssSampler(readStatus: () -> String = { File("/proc/self/status").readText() })` with `fun start(scope: CoroutineScope, periodMs: Long = 100)` and `fun stopAndGetPeakMb(): Long` (parses `VmRSS:` kB line).
- Method fixed by design §8: 128 generated tokens, greedy (`temperature = 0f`), fixed seed, end-of-text ignored (runner passes `maxTokens = 128` and a flag `ignoreEos = true` → add `ignoreEos: Boolean = false` to `SamplingParams` in Task 2's file).

- [ ] **Step 1: Failing JVM tests**

```kotlin
@Test fun `median of three samples`()  // samples with genTokPerSec 5.0, 7.0, 6.0 → median().genTokPerSec == 6.0
@Test fun `tok per sec from stats`()    // GenerationStats(promptTokens=512, prefillMs=4000, generatedTokens=128, decodeMs=16000) → prefill 128.0, gen 8.0
@Test fun `rss sampler keeps max`()     // readStatus returns VmRSS 1000 kB then 3000 kB then 2000 kB → peak 2 MB (3000/1024 rounded down)
```
(These are synthetic test inputs, not claims about the phone.)

- [ ] **Step 2:** `./gradlew :feature-benchmark:testDebugUnitTest` → FAIL. **Step 3:** implement. **Step 4:** → PASS.
- [ ] **Step 5 (the gate):** Push Q4_0 and Q4_K_M files of both Qwen2.5-0.5B and 1.5B to the phone. On the phone, unplugged, screen on, run each with threads 2, 4, 6, 8. Write every median and its three raw values into `docs/benchmarks.md` with device, SoC, Android version, llama.cpp tag, battery temperature.
- [ ] **Step 6:** Decide and write in `docs/BUILD-NOTES.md`: default model, default quant, default threads. Rule: default to 1.5B only if its time-to-first-token for a ~1,200-token prompt is something the owner is willing to wait for in a demo; otherwise 0.5B is default and 1.5B is "better answers, slower". If even 0.5B is unusable, stop and revisit design §3.2 before Week 2.
- [ ] **Step 7:** Commit: `feat(benchmark): runner, RSS sampler, first real measurements`.

---

## Week 2 — the RAG pipeline

### Task 6: Database (day 6)

**Files:**
- Create: `core-model/.../*.kt` (domain models mirroring design §6), `core-database/.../PocketMindDatabase.kt`, `entity/*.kt`, `dao/DocumentDao.kt`, `ChunkDao.kt`, `ConversationDao.kt`, `ModelDao.kt`, `BenchmarkDao.kt`, `Converters.kt`
- Test: `core-database/src/androidTest/kotlin/.../ChunkDaoTest.kt`, `DocumentDaoTest.kt`, `MessageSourceTest.kt`

**Interfaces:**
- Produces: tables exactly as design §6. `ChunkFtsEntity` with `@Fts4(contentEntity = ChunkEntity::class)`. Vector BLOB helpers `fun FloatArray.toLeBytes(): ByteArray`, `fun ByteArray.toFloatArrayLe(): FloatArray` in `Converters.kt`.
- DAO methods later tasks use:
  - `ChunkDao.insertChunksWithVectors(chunks: List<ChunkEntity>, vectors: List<ChunkVectorEntity>)` (`@Transaction`, returns ids)
  - `ChunkDao.allVectors(modelId: String): List<ChunkVectorRow>` (`chunkId`, `documentId`, `vector`)
  - `ChunkDao.ftsSearch(query: String, limit: Int): List<Long>` (chunk ids, ordered by `matchinfo`-based rank computed in Kotlin or by `rowid` order; simplest correct: return ids + `matchinfo(chunks_fts)` blob and rank in `:rag`)
  - `ChunkDao.byIds(ids: List<Long>): List<ChunkWithDocTitle>`
  - `DocumentDao.observeAll(): Flow<List<DocumentEntity>>`, `insert`, `updateStatus(id, status, error, chunkCount)`, `delete(id)`, `findBySha(sha)`, `exists(id): Boolean`
  - `ConversationDao.insertMessage(...)`, `insertSources(...)`, `observeMessages(conversationId): Flow<List<MessageWithSources>>`
  - `BenchmarkDao.insert`, `observeAll`
- `exportSchema = true`, schema dir `core-database/schemas`.

- [ ] **Step 1: Failing instrumented tests** (in-memory DB):

```kotlin
@Test fun deletingDocumentCascadesChunksVectorsAndFts()   // insert doc + 3 chunks + vectors; delete doc; allVectors("m").isEmpty(); ftsSearch("alpha", 10).isEmpty()
@Test fun ftsFindsWordInChunk()                          // chunk text "the torque spec is 45 Nm"; ftsSearch("torque", 5) == [thatId]
@Test fun vectorBlobRoundTrip()                          // floatArrayOf(0.1f, -2f, 3.5f).toLeBytes().toFloatArrayLe() contentEquals original
@Test fun citedChunkDeletedLeavesSourceRowWithNullChunk() // Review Focus 5: message_sources row survives with chunkId == null
@Test fun duplicateShaRejected()                          // second insert with same sha256 throws SQLiteConstraintException
```

- [ ] **Step 2:** `./gradlew :core-database:connectedDebugAndroidTest` → FAIL. **Step 3:** implement. **Step 4:** → PASS.
- [ ] **Step 5:** Commit: `feat(database): Room schema with FTS4, vectors and cascades`.

### Task 7: Model catalog and resumable download (day 6–7)

**Files:**
- Create: `modelmanager/.../ModelCatalog.kt`, `ModelDownloader.kt`, `HttpSource.kt`, `StorageChecker.kt`, `Sha256.kt`, `DownloadWorker.kt`, `ModelRepository.kt`
- Modify: `app/src/main/AndroidManifest.xml` (`INTERNET`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`; WorkManager `SystemForegroundService` with `foregroundServiceType="dataSync"`)
- Test: `modelmanager/src/test/kotlin/.../ModelDownloaderTest.kt`, `Sha256Test.kt`, `StorageCheckerTest.kt`

**Interfaces:**
- Produces: `data class CatalogEntry(id: String, displayName: String, kind: ModelKind, repo: String, revision: String, fileName: String, sizeBytes: Long, sha256: String, licenseName: String, licenseUrl: String, minRamMb: Int)`; `object ModelCatalog { val entries: List<CatalogEntry> }` with the chat models chosen in Task 5 and the embedding model chosen in Task 8. URL = `https://huggingface.co/$repo/resolve/$revision/$fileName`.
- Produces: `interface HttpSource { fun open(url: String, fromByte: Long): HttpResponse }`, `HttpResponse(code: Int, contentLength: Long, body: InputStream)`; real impl on `HttpURLConnection`.
- Produces: `class ModelDownloader(http: HttpSource, storage: StorageChecker, dir: File)` with `suspend fun download(entry: CatalogEntry, onProgress: (Long) -> Unit): DownloadResult`; `sealed DownloadResult { Ok(file: File); NotEnoughSpace(neededBytes: Long); ChecksumMismatch; HttpError(code: Int); Io(message: String) }`.
- `StorageChecker(freeBytes: () -> Long)`, rule: `free >= (entry.sizeBytes - partBytes) + 500 MB`.
- `DownloadWorker` maps `DownloadResult` to `Result.success/retry/failure` (retry only for `Io` and 5xx) and updates `ModelDao`.

- [ ] **Step 1: Failing JVM tests** with a fake `HttpSource` serving a 10 KB byte array:

```kotlin
@Test fun `fresh download verifies and renames`()          // Ok, file named entry.fileName, no .part left
@Test fun `resume sends Range from part size`()             // pre-create .part with 4 KB; fake records fromByte == 4096; serves 206; Ok, final bytes == source
@Test fun `server ignores Range with 200 restarts from zero`() // Review Focus 3: .part 4 KB, fake answers 200 with full body; final file == source (not 14 KB)
@Test fun `checksum mismatch deletes file`()                // ChecksumMismatch; neither .part nor final exists
@Test fun `not enough space`()                              // freeBytes = 100 → NotEnoughSpace(10 KB + 500 MB)
@Test fun `stream cut mid-body keeps part for retry`()      // body throws IOException after 6 KB → Io; .part length == 6 KB
@Test fun `sha256 of known string`()                        // Sha256.of("abc".byteInputStream()) == "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
```

- [ ] **Step 2:** `./gradlew :modelmanager:testDebugUnitTest` → FAIL. **Step 3:** implement. **Step 4:** → PASS.
- [ ] **Step 5:** Fill `ModelCatalog` with real values: for each file, open its Hugging Face page at the pinned commit, copy size and SHA-256 from the LFS details. Then on the phone, download the 0.5B model through a temporary debug button, toggle airplane mode mid-download, turn it off, confirm it resumes and ends READY. Note in `BUILD-NOTES.md`.
- [ ] **Step 6:** Add `NetworkIsolationTest` (JVM, in `app/src/test`): walks `*/src/main/**/*.kt` and fails if `java.net.`, `HttpURLConnection`, `okhttp` or `URL(` appears outside `modelmanager/`.
- [ ] **Step 7:** Commit: `feat(modelmanager): pinned catalog, resumable verified downloads`.

### Task 8: Embeddings, chunker, vector index and fusion (day 7–8)

**Files:**
- Create: `inference-llamacpp/.../LlamaEmbeddingEngine.kt`
- Create: `rag/.../Chunker.kt`, `VectorIndex.kt`, `RankFusion.kt`
- Test: `rag/src/test/kotlin/.../ChunkerTest.kt`, `VectorIndexTest.kt`, `RankFusionTest.kt`; `inference-llamacpp/src/androidTest/.../LlamaEmbeddingEngineTest.kt`

**Interfaces:**
- Produces: `class Chunker(targetTokens: Int = 250, overlapRatio: Double = 0.15)`, `fun chunk(pages: List<PageText>): List<ChunkDraft>`; `PageText(page: Int?, text: String)`; `ChunkDraft(ordinal: Int, page: Int?, text: String)`. Token estimate = `chars / 4`.
- Produces: `class VectorIndex(dims: Int)` with `fun rebuild(rows: List<IndexedVector>)`, `fun search(query: FloatArray, k: Int, filterDocumentId: Long? = null): List<ScoredChunk>`; vectors packed in one `FloatArray`; `IndexedVector(chunkId: Long, documentId: Long, vector: FloatArray)`, `ScoredChunk(chunkId: Long, score: Float)`.
- Produces: `object RankFusion { fun rrf(lists: List<List<Long>>, k: Int = 60): List<Pair<Long, Double>> }`.
- Produces: `LlamaEmbeddingEngine : EmbeddingEngine` using `loadModel(…, embeddings = true)` and `LlamaNative.embed`, L2-normalising the output. Query prefix: `CatalogEntry` gets `queryPrefix: String = ""` (bge-small-en-v1.5 uses `"Represent this sentence for searching relevant passages: "`; MiniLM uses none). `EmbeddingEngine` gains `suspend fun embedQuery(text: String): FloatArray`.

- [ ] **Step 1: Failing JVM tests**

```kotlin
@Test fun `chunks never cross pages`()            // two pages of 3000 chars → every chunk has a single page and text from that page only
@Test fun `chunk size near target with overlap`() // 10_000 chars one page → each chunk 800..1200 chars; consecutive chunks share ≥100 chars
@Test fun `splits on paragraph before sentence`() // text "A.\n\nB." with tiny target → chunk boundaries at "\n\n"
@Test fun `empty and whitespace pages produce no chunks`()
@Test fun `index matches naive cosine`()          // 500 random normalised 384-d vectors; top-10 ids == naive sort by dot product
@Test fun `index filters by document`()
@Test fun `rrf rewards items in both lists`()     // rrf([[1,2,3],[3,4]]) first == 3
```

- [ ] **Step 2:** `./gradlew :rag:test` → FAIL. **Step 3:** implement. **Step 4:** → PASS.
- [ ] **Step 5:** Embedding model choice. Get GGUF files for `bge-small-en-v1.5` (MIT) and `all-MiniLM-L6-v2` (Apache 2.0) — convert with llama.cpp's `convert_hf_to_gguf.py` on the Mac if no trustworthy GGUF exists; record source, licence and SHA-256. Instrumented test on the phone: `embed(["the cat sat", "a cat was sitting", "quarterly tax filing"])` → `dot(v0, v1) > dot(v0, v2)`; vectors have norm 1 ± 1e-3; dims == 384. Pick the one that passes and is faster; add it to `ModelCatalog`; note in `BUILD-NOTES.md`.
- [ ] **Step 6:** Commit: `feat(rag): chunker, brute-force vector index, RRF; llama.cpp embeddings`.

### Task 9: Text extraction, ingest pipeline and Library screen (day 8–9)

**Files:**
- Create: `ingest/.../TextExtractor.kt` (`interface TextExtractor { suspend fun extract(file: File): ExtractResult }`), `PdfTextExtractor.kt`, `PlainTextExtractor.kt`, `TextCleaner.kt`, `IngestPipeline.kt`, `IngestWorker.kt`, `DocumentRepository.kt`, `RoomChunkStore.kt`
- Create: `feature-library/.../LibraryScreen.kt`, `LibraryViewModel.kt`, `NoteEditorScreen.kt`
- Modify: `gradle/libs.versions.toml` (add `pdfbox-android = "com.tom-roush:pdfbox-android:<latest 2.x>"`; confirm Apache-2.0 on its repo and record)
- Test: `ingest/src/test/.../TextCleanerTest.kt`, `IngestPipelineTest.kt`; `ingest/src/androidTest/.../PdfTextExtractorTest.kt` with assets `sample-text.pdf` (2 pages, public domain) and `sample-scanned.pdf` (image only)

**Interfaces:**
- Consumes: `Chunker`, `EmbeddingEngine`, DAOs from Task 6.
- Produces: `ExtractResult(pages: List<PageText>)`; `ExtractResult.isNearlyEmpty` = fewer than 50 non-whitespace chars per page on average.
- Produces: `class IngestPipeline(extractor: (DocumentKind) -> TextExtractor, cleaner: TextCleaner, chunker: Chunker, embedder: EmbeddingEngine, docs: DocumentDao, chunks: ChunkDao, batchSize: Int = 16)` with `suspend fun ingest(documentId: Long, onProgress: (done: Int, total: Int) -> Unit)`. Between batches it checks `docs.exists(documentId)` and returns quietly if deleted (Review Focus 5). Sets status `NO_TEXT` when `isNearlyEmpty`, `FAILED` with message on exception, `READY` at end. Page cap: 500 pages → `FAILED("PDF has N pages; v1 limit is 500")`.
- Produces: `DocumentRepository.import(uri: Uri): Long` (copies into `filesDir/docs/<sha>.<ext>`, dedup by SHA, enqueues `IngestWorker` unique by document id), `createNote(title, body): Long`, `delete(id)` (cancels worker, deletes file and rows, triggers index rebuild).
- Produces: `class RoomChunkStore : ChunkStore` (interface in `:rag`: `suspend fun vectors(modelId: String): List<IndexedVector>`, `suspend fun keywordSearch(query: String, limit: Int): List<Long>`, `suspend fun chunks(ids: List<Long>): List<RetrievedChunk>`, `val changes: Flow<Unit>`). `RetrievedChunk(chunkId, documentId, documentTitle, page: Int?, text)`.
- FTS query: escape user text into quoted terms joined by `OR` so punctuation cannot break the `MATCH` syntax.

- [ ] **Step 1: Failing tests**

```kotlin
// JVM
@Test fun `joins hyphenated line breaks`()            // "manu-\nfacturer" → "manufacturer"
@Test fun `drops header repeated on most pages`()     // "ACME Manual" first line on 5/5 pages → removed
@Test fun `pipeline marks scanned doc NO_TEXT`()      // fake extractor returns blank pages → status NO_TEXT, no chunks
@Test fun `pipeline stops if document deleted mid-run`() // exists() returns false after first batch → no further inserts, no exception
@Test fun `fts query escaping`()                      // toFtsQuery("what's \"AND\" -x?") == "\"what's\" OR \"AND\" OR \"x\""
// Instrumented
@Test fun extractsTwoPagesWithPageNumbers()          // sample-text.pdf → pages [1,2], page 2 contains a known sentence
@Test fun scannedPdfIsNearlyEmpty()
```

- [ ] **Step 2:** Run `./gradlew :ingest:testDebugUnitTest :ingest:connectedDebugAndroidTest` → FAIL. **Step 3:** implement (`PDFBoxResourceLoader.init(context)` once in `PocketMindApp`; `PDFTextStripper` per page). **Step 4:** → PASS.
- [ ] **Step 5:** Library screen: list with status text from design §4.1, import button (`ActivityResultContracts.OpenDocument` with `application/pdf`, `text/plain`, `text/markdown`), New note, swipe or menu Delete with confirm dialog. ViewModel test with fakes: delete calls repository; statuses map to strings.
- [ ] **Step 6:** On the phone: import a 100+ page text PDF; record extraction and indexing time in `BUILD-NOTES.md` (measured, with page and chunk count).
- [ ] **Step 7:** Commit: `feat(ingest): PDF/text extraction, indexing worker, Library screen`.

### Task 10: Prompt builder and AskQuestionUseCase (day 10)

**Files:**
- Create: `rag/.../PromptBuilder.kt`, `AskQuestionUseCase.kt`, `AnswerEvent.kt`
- Test: `rag/src/test/kotlin/.../PromptBuilderTest.kt`, `AskQuestionUseCaseTest.kt`

**Interfaces:**
- Consumes: `ChunkStore`, `VectorIndex`, `RankFusion`, `EmbeddingEngine`, `InferenceEngine` (fakes in tests).
- Produces: `class PromptBuilder(countTokens: suspend (String) -> Int, contextSize: Int = 2048, answerReserve: Int = 512)` with `suspend fun build(question: String, chunks: List<RetrievedChunk>, previous: Pair<String, String>?): BuiltPrompt`; `BuiltPrompt(request: ChatRequest, usedChunks: List<RetrievedChunk>)`. Drops lowest-ranked chunks first, then the previous exchange, until `tokens(prompt) + answerReserve <= contextSize`. Sources are numbered `[1]..[n]` with `title, p. N`.
- System prompt (exact copy, versioned `system-v1`):
  > You answer questions using only the numbered sources below. Cite sources like [1]. If the sources do not contain the answer, say "I couldn't find this in your documents." Keep answers short.
- Produces: `class AskQuestionUseCase(...)` with `operator fun invoke(question: String, scopeDocumentId: Long?, previous: Pair<String, String>?, params: SamplingParams): Flow<AnswerEvent>`; `sealed AnswerEvent { Searching; Sources(chunks: List<RetrievedChunk>); Prefill(done: Int, total: Int); Token(text: String); Done(reason: FinishReason, stats: GenerationStats?); NotFound }`. Constants: vector top 20, FTS top 20, final k = 4, `minVectorScore = 0.35f` (starting value; tuned in Task 14).
- Exact not-found copy: `"I couldn't find this in your documents."`

- [ ] **Step 1: Failing JVM tests**

```kotlin
@Test fun `empty library returns NotFound without calling LLM`()       // Review Focus 4: fake engine records 0 generate calls; events == [Searching, NotFound]
@Test fun `low score and no keyword hit returns NotFound`()
@Test fun `keyword hit alone still answers`()                          // vector scores 0.1 but FTS finds chunk → Sources then Tokens
@Test fun `scope filters to one document`()
@Test fun `builder drops lowest ranked chunk to fit`()                // countTokens = chars/4, 6 chunks of 1200 chars → usedChunks.size < 6, total ≤ 2048-512
@Test fun `builder drops previous exchange before top chunk`()
@Test fun `sources numbered with title and page`()                     // user message contains "[1] Manual.pdf, p. 12"
```

- [ ] **Step 2:** `./gradlew :rag:test` → FAIL. **Step 3:** implement. **Step 4:** → PASS.
- [ ] **Step 5:** Commit: `feat(rag): prompt builder with token budget and AskQuestionUseCase`.

---

## Week 3 — product screens and hardening

### Task 11: Chat screen (day 11–12)

**Files:**
- Create: `feature-chat/.../ChatScreen.kt`, `ChatViewModel.kt`, `ChatUiState.kt`, `SourceSheet.kt`, `ConversationListScreen.kt`
- Test: `feature-chat/src/test/.../ChatViewModelTest.kt`

**Interfaces:**
- Consumes: `AskQuestionUseCase`, `ConversationDao`, `InferenceEngine.state`.
- Produces: `ChatUiState(messages: List<UiMessage>, input: String, phase: Phase, scope: DocumentScope)`; `Phase { Idle, Searching, Reading(progress: Float), Answering, ModelNotReady }`. Send disabled when `ModelNotReady` or input blank; Stop shown in `Searching/Reading/Answering`.
- On `Done`/cancel: persist the assistant message with `finishReason`, stats and `message_sources` (rank, score). On `onCleared` while answering: persist partial text with `Cancelled` (design §9 process-death row).
- Engine loading: `ChatViewModel` asks a `EngineController` (in `app`, singleton) to `ensureLoaded(activeModel)`; failures show the `ModelLoadException` message with a link to the Models screen.

- [ ] **Step 1: Failing tests** (Turbine + `FakeInferenceEngine(delayPerTokenMs = 50)` + `StandardTestDispatcher`):

```kotlin
@Test fun `tokens append to the last assistant message`()
@Test fun `stop cancels and saves partial answer as Cancelled`()   // send, advance 120 ms, stop() → saved message text == first 2 tokens, finishReason Cancelled, phase Idle
@Test fun `send twice quickly ignores second while busy`()
@Test fun `not found shows exact copy and no sources`()
@Test fun `sources saved with ranks`()
@Test fun `deleted source chip shows source removed`()             // Review Focus 5: MessageWithSources with chunkId null → chip label "Source removed"
```

- [ ] **Step 2:** `./gradlew :feature-chat:testDebugUnitTest` → FAIL. **Step 3:** implement screen + ViewModel. **Step 4:** → PASS.
- [ ] **Step 5:** On the phone, with the Task 9 PDF: ask 3 questions; press Stop during "Reading sources…"; confirm the next question works. Write down what happened in `BUILD-NOTES.md`.
- [ ] **Step 6:** Commit: `feat(chat): streaming chat with stop, sources and history`.

### Task 12: Models screen, first run and Settings (day 12–13)

**Files:**
- Create: `feature-models/.../ModelsScreen.kt`, `ModelsViewModel.kt`; `app/.../onboarding/FirstRunScreen.kt`; `feature-settings/.../SettingsScreen.kt`, `SettingsViewModel.kt`, `LicencesScreen.kt`, `SettingsRepository.kt` (DataStore)
- Create: `feature-settings/src/main/assets/licences/` (llama.cpp MIT, PdfBox-Android Apache-2.0 + NOTICE, Qwen2.5 Apache-2.0, embedding model licence, AndroidX Apache-2.0)
- Test: `feature-models/src/test/.../ModelsViewModelTest.kt`, `feature-settings/src/test/.../SettingsRepositoryTest.kt`

**Interfaces:**
- Consumes: `ModelCatalog`, `ModelRepository` (Task 7), `ActivityManager.MemoryInfo.totalMem`.
- Produces: `fun recommendedModelId(totalRamMb: Long): String` in `modelmanager` — returns the default chosen in Task 5; returns the 0.5B id when `totalRamMb < 4096`.
- Settings keys: `threads` (0 = auto → Task 5 default), `temperature` (default 0.3), `maxAnswerTokens` (default 400), `topK` (default 4), `wifiOnly` (default true), `includePreviousExchange` (default false), `activeChatModelId`.
- First run (shown while no chat model is READY): privacy line "Everything stays on your phone. The only thing PocketMind downloads is the AI model.", free-space line, recommended model with size, Download button. Embedding model downloads in the same action.

- [ ] **Step 1: Failing tests**

```kotlin
@Test fun `recommends small model under 4 GB`()      // recommendedModelId(3500) == QWEN_0_5B_ID
@Test fun `download pause resume delete map to repository`()
@Test fun `cannot activate model that is not READY`()
@Test fun `settings defaults`()                       // fresh DataStore → threads 0, temperature 0.3f, maxAnswerTokens 400, topK 4, wifiOnly true
```

- [ ] **Step 2:** run → FAIL. **Step 3:** implement. **Step 4:** → PASS.
- [ ] **Step 5:** Fresh install on the phone: first run → download on Wi-Fi → chat works in airplane mode. Note result.
- [ ] **Step 6:** Commit: `feat: models screen, first-run flow, settings and licences`.

### Task 13: Benchmark screen, history and export (day 13)

**Files:**
- Modify: `feature-benchmark/.../BenchmarkScreen.kt`, `BenchmarkRunner.kt`
- Create: `feature-benchmark/.../BenchmarkViewModel.kt`, `CsvExporter.kt`
- Test: `feature-benchmark/src/test/.../CsvExporterTest.kt`, `BenchmarkViewModelTest.kt`

**Interfaces:**
- Consumes: `BenchmarkDao`, `VectorIndex`, `RoomChunkStore`, `BatteryManager` temperature, `Build.SOC_MODEL`, `BuildConfig.LLAMA_CPP_COMMIT` (set in `inference-llamacpp/build.gradle.kts` from `git -C third_party/llama.cpp rev-parse --short HEAD`).
- Adds retrieval time: median of 20 `VectorIndex.search` calls over the current library; stores `chunkCount`.
- Thread sweep button: runs threads 1, 2, 4, 6, 8 (one repeat each, labelled "sweep").
- Screen shows the method text from design §8 above the results, and every saved run with all fields. Export: `CsvExporter.toCsv(runs: List<BenchmarkRun>): String`, shared via `Intent.ACTION_SEND` (no network).

- [ ] **Step 1: Failing tests**: `csv has header and one row per run`; `csv escapes commas in notes`; `run saves row with device fields filled` (fake engine, fake device info).
- [ ] **Step 2:** run → FAIL. **Step 3:** implement. **Step 4:** → PASS.
- [ ] **Step 5:** On the phone: full runs for the default and fast models; export CSV to `docs/benchmarks/2026-12-XX-<device>.csv`; update `docs/benchmarks.md` from that file only.
- [ ] **Step 6:** Commit: `feat(benchmark): full screen with history, thread sweep and CSV export`.

### Task 14: Evaluation set and tuning (day 14)

**Files:**
- Create: `docs/eval.md`, `eval/` (3 public-domain PDFs or links to them, `questions.md` with 20 questions + expected document and page)
- Modify: `rag/.../AskQuestionUseCase.kt` constants, `Chunker` defaults (only if eval shows a clear gain)

- [ ] **Step 1:** Pick 3 public-domain PDFs (e.g. a government manual, a textbook chapter, a short story) and write 20 questions, including 3 whose answers are not in the documents.
- [ ] **Step 2:** On the phone, for each question record: top source correct (yes/no), answer correct (yes/partly/no), said "couldn't find" correctly for the 3 out-of-scope questions. Store in `docs/eval.md` with model, settings and date.
- [ ] **Step 3:** Try at most two changes (e.g. `minVectorScore`, k = 3 vs 4, chunk 200 vs 250 tokens), re-run, keep a change only if it improves the counts. Record before/after in `docs/eval.md`. These counts stay internal; no accuracy claims in README or listing.
- [ ] **Step 4:** Commit: `docs: evaluation set and tuned retrieval settings`.

### Task 15: Hardening and release checks (day 15)

**Files:**
- Modify: as needed; `README.md` (create), `docs/BUILD-NOTES.md`
- Test: `inference-llamacpp/src/androidTest/.../CorruptModelTest.kt`, `app/src/androidTest/.../AirplaneModeSmokeTest.kt` (manual checklist if automation is impractical)

- [ ] **Step 1:** Failing instrumented test: loading a GGUF truncated to half its size returns `ModelLoadException` with a readable message, no crash. Make it pass.
- [ ] **Step 2:** Low-memory check: with the 1.5B model loaded, open several heavy apps, return; app either still answers or reloads the model with a "Loading model…" state. Fix what breaks. Note result.
- [ ] **Step 3:** Process death: start a long answer, `adb shell am kill com.akash.pocketmind` after backgrounding; reopen; the partial answer is shown as stopped. Fix what breaks.
- [ ] **Step 4:** Add "Report this answer" in the message menu: shows a confirm dialog, then `ACTION_SENDTO mailto:` with only the answer text (Play AI-content policy, design §9). Nothing sent automatically.
- [ ] **Step 5:** Run `./gradlew testDebugUnitTest`, `./gradlew connectedDebugAndroidTest` (phone), `./gradlew lintDebug`. Expected: all green; fix real lint errors.
- [ ] **Step 6:** README: what it is, privacy statement, architecture diagram (text), models + licences, how to build (NDK version, submodule init), benchmark table copied from `docs/benchmarks.md` with device and date. No numbers that are not in the committed CSV.
- [ ] **Step 7:** Commit: `chore: hardening, README, release checks`.

---

## Self-review notes

- Spec coverage: features §4.1–4.6 → Tasks 9, 11, 12, 13, 12, 12. Runtime §5.1–5.2 → Tasks 2–4. RAG §5.3 → Tasks 8–10. Data §6 → Task 6. Downloads §7 → Task 7. Benchmark §8 → Tasks 5, 13. Risks §9 → Tasks 4, 5, 7, 9, 11, 15. Testing §10 → per task + Task 14.
- Interface additions made during planning (keep consistent): `SamplingParams.ignoreEos`, `EmbeddingEngine.embedQuery`, `CatalogEntry.queryPrefix`, `ModelLoadException` (all in `inference-api`/`modelmanager` as stated above). Update design §5.1 if they survive implementation.
- Values left to measurement, never to be filled in by guesswork: default model/quant/threads (Task 5), embedding model (Task 8), `minVectorScore` (Task 14), all benchmark numbers.
