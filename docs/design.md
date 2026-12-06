# PocketMind: design

Working name. An offline Android assistant that answers questions about the user's own PDFs and notes. The language model and the embedding model both run on the phone. Nothing the user imports ever leaves the device.

Status: design, written 2026-12-05. No app code yet. Plan: `docs/plan.md`.

---

## 1. Why this app

- **Owner's goal:** a flagship portfolio project for Android roles at startups and AI companies. It should show real on-device ML engineering (native code, memory, latency, streaming, cancellation), not just a wrapper around a cloud API.
- **The angle:** "runs well on a budget phone." Most on-device LLM demos assume a flagship chip. This one is built and measured on a low-end phone (Unisoc T7250, about 6 GB RAM, Android 15), and the app shows its own measured numbers on a Benchmark screen.
- **The user story:** "I have a manual, a lecture PDF and some notes. I want to ask questions about them on the train with no signal, and I don't want them uploaded anywhere."

### Goals (v1)
1. Import PDFs (text-based) and plain-text/Markdown notes; also type or paste a note in the app.
2. Ask a question; get an answer streamed token by token, grounded in the user's documents, with the source passages (document + page) shown under the answer.
3. Stop button that halts generation at once and leaves the engine ready for the next question.
4. Model manager: pick a model, download it once (resumable, storage-checked, checksum-verified), delete it.
5. Benchmark screen: time to first token, prompt processing speed, generation speed, peak memory. Real measured numbers only, saved with device and settings so runs can be compared.
6. Everything works in airplane mode after the models are downloaded.

### Non-goals (v1)
- No cloud fallback, accounts, sync, analytics, ads or billing.
- No OCR for scanned PDFs (detected and reported instead).
- No multi-turn memory beyond the current question plus, at most, the previous exchange (context is too small, see section 6).
- No GPU/NPU backends. The T7250 has no useful path for them; CPU only.
- No models of 3B parameters or more.
- No image, voice or other file types (DOCX, EPUB) in v1.

### Anti-goals (would count as failure even if it "works")
- Any user content sent over the network.
- Made-up performance numbers anywhere: in the app, README, store listing or resume. If a number has not been measured on a named device, it does not appear.
- Answers that hide where they came from. Sources are always shown, and the app says so when it found nothing relevant instead of letting the model guess.
- An app that crashes or freezes the phone when memory is tight. Failing to load a model must be a clear message, not a native crash.

---

## 2. Constraints

| Constraint | Consequence |
|---|---|
| Test phone: Unisoc T7250 (2x Cortex-A75 @ 1.8 GHz + 6x Cortex-A55 @ 1.6 GHz, per Unisoc's spec page), ~6 GB RAM, Android 15 | CPU inference only. Small Q4 models. Prompt processing (prefill) will be the slow part, so keep prompts short. Thread count must be tuned on the device, not guessed. |
| Dev machine: M1 MacBook, 8 GB RAM | Gradle with low heap (as in Renewly). Compiling llama.cpp with the NDK is heavy: limit parallel jobs, build arm64 only. Test on the real phone, not the emulator. |
| Network only for model downloads | `INTERNET` permission exists solely for the model manager. Privacy policy and store listing must say this plainly. |
| Owner prefers no needless dependencies | One native runtime (llama.cpp) for both chat and embeddings. Room for vectors. No vector DB, no LangChain-style framework. |
| Money/numbers rules from Renewly do not apply here, but the "no invented metrics" rule does | Benchmark numbers come only from the Benchmark screen's saved runs. |

---

## 3. Approaches considered

### 3.1 Inference runtime

| Option | Trade-off |
|---|---|
| **llama.cpp via JNI (chosen)** | Widest GGUF model choice, well-tuned ARM CPU kernels (including dot-product paths for Q4), runs both chat and embedding models, active project. Costs: we own the JNI layer, CMake/NDK build, and native crash risk. That cost is also the resume value. |
| MediaPipe LLM Inference / LiteRT-LM | Easy Kotlin API and Google support, but a narrower model list, less control over prompt processing and memory, and less to show as engineering work. Kept as a possible second implementation behind the same interface. |
| ONNX Runtime GenAI / MLC LLM | Workable, but heavier toolchains and fewer ready-made small quantised models in the needed shape. Not worth the setup time in a 3-week plan. |

**Decision:** llama.cpp, pinned to one release tag as a git submodule, behind a Kotlin `InferenceEngine` interface (section 5) so MediaPipe/LiteRT can be added later without touching features.

### 3.2 Chat model

| Option | Licence | Notes |
|---|---|---|
| **Qwen2.5-1.5B-Instruct, Q4 GGUF (default)** | Apache 2.0, official GGUF repo from Qwen, not gated | Good instruction following for its size; multilingual. Roughly 1 GB on disk at Q4. |
| Qwen2.5-0.5B-Instruct, Q4 GGUF ("fast" option) | Apache 2.0 | Much faster prefill on the T7250; weaker answers. Useful as the low-end fallback and as a benchmark comparison point. |
| Gemma 3 1B IT, Q4 GGUF | Gemma Terms of Use (not Apache); Google's Hugging Face repo is gated behind accepting terms | Good quality, but redistribution/download terms need care. Not in the default catalog for v1; can be added later after reading the terms properly. |

**Decision:** Qwen2.5-1.5B-Instruct default, Qwen2.5-0.5B-Instruct as the fast option. The model catalog is data (a Kotlin list), so adding Gemma 3 1B or a newer small model later is one entry plus a licence check. Context window: 2048 tokens.

Which Q4 variant (Q4_0 vs Q4_K_M) is decided by measurement in week 1: llama.cpp can repack Q4_0 at load time into a layout that suits ARM dot-product instructions, which may make Q4_0 faster on this chip. Both are benchmarked; the faster one with acceptable answers becomes the catalog default.

### 3.3 Embeddings and search

| Option | Trade-off |
|---|---|
| **Small embedding model in GGUF, run by the same llama.cpp library (chosen)** | One native runtime, no extra dependency. Candidates: `bge-small-en-v1.5` (MIT, 384 dims) or `all-MiniLM-L6-v2` (Apache 2.0, 384 dims). Tens of MB. |
| TFLite/MediaPipe Text Embedder | Second runtime and second set of model files; no benefit here. |
| Keyword search only (FTS) | Simple, but misses paraphrased questions. Used as a second signal instead (see below). |

**Vector search: brute-force cosine over vectors stored in Room. No vector database.** Why that is fine:
- Scale: a heavy user might import a few hundred pages, which is a few thousand chunks. Take 5,000 chunks x 384 dimensions x 4 bytes = about 7.7 MB of floats.
- Work per query: 5,000 dot products of length 384 is about 2 million multiply-adds. That is a tiny job for a phone CPU, far below the cost of generating even one LLM token. (To be measured and reported on the Benchmark screen as "retrieval time", not assumed.)
- Vectors are L2-normalised at write time, so cosine similarity is a plain dot product.
- All vectors are loaded once into one flat `FloatArray` in memory (rebuilt when documents change), so search does not hit the database.
- An approximate index (HNSW etc.) only pays off at hundreds of thousands of vectors and adds complexity, build time and recall loss. If the corpus ever grows that large, the `VectorIndex` interface allows swapping one in.

**Hybrid retrieval:** small embedding models are weak at exact terms (part numbers, names). Room's FTS4 table over chunk text gives a keyword ranking for free. The two rankings are merged with reciprocal rank fusion (RRF). This is cheap, needs no new dependency, and is easy to test.

### 3.4 PDF text extraction

- Android's `PdfRenderer` before API 35 renders pages to bitmaps and cannot extract text. Android 15 docs list newer `PdfRenderer.Page` content APIs (including text contents), but they are not available on older devices and the exact availability needs checking, so v1 does not rely on them.
- **Chosen: PdfBox-Android** (`com.tom-roush:pdfbox-android`, a port of Apache PDFBox), **Apache License 2.0**: compatible with a closed or open source app; must include the licence/NOTICE in an in-app "Open-source licences" screen.
- Rejected: MuPDF (AGPL, would force the app to be AGPL), commercial SDKs (cost), pdfium (needs another native build).
- Scanned/image-only PDFs: if extracted text is near-empty, the document is marked "No text found (scanned PDF?)" and not indexed. OCR is a later feature.

---

## 4. Features and screens

1. **Library** – list of documents and notes with status (Importing, Indexing x/y, Ready, No text found, Failed). Import via the system file picker (PDF, .txt, .md). "New note" opens a simple editor. Delete removes the document, its chunks, vectors and FTS rows.
2. **Chat** – question box; answer streams in; a Stop button replaces Send while generating. Under each answer: source chips ("Manual.pdf, p. 12"), tapping one shows the passage text. A scope selector: all documents, or one document. Shows a short status line while working: "Searching your documents…", "Reading sources…" (prefill, with progress), then tokens. Conversation history is kept and browsable, but only the current question (and optionally the last exchange) goes into the prompt.
3. **Models** – catalog with name, size, licence, "recommended for this phone" tag (based on total RAM), download/pause/resume/delete, progress, and which model is active. Embedding model is listed too and downloaded with the first chat model.
4. **Benchmark** – run a fixed, versioned test (fixed prompt of a set token length, fixed generation length, greedy sampling, fixed thread count) and show: model load time, time to first token, prompt processing tokens/sec, generation tokens/sec, peak memory, retrieval time for the current library. Results saved; list of past runs; share/export as text or CSV. Every row records device model, SoC (from `Build.SOC_MODEL`), Android version, app version, llama.cpp commit, model + quant, threads, context size.
5. **Settings** – threads (auto or 1–8), context (fixed 2048 in v1, shown read-only), temperature, "download only on Wi-Fi", answer length limit, open-source licences, privacy statement.
6. **First run** – explains "everything stays on your phone, the only download is the model", checks free storage, recommends the model for this phone, starts the download.

---

## 5. Architecture and modules

Multi-module, Clean Architecture-style, using the same flat module naming (`core-common`, `feature-x`) and the same known-good library versions as Renewly, so shared modules can move between apps later.

```
:app                      Activity, nav graph, Hilt setup, Application
:core-common              Dispatchers qualifiers, Result helpers, time source
:core-model               Plain Kotlin domain models (Document, Chunk, ModelSpec, BenchmarkRun ...)
:core-database            Room DB, DAOs, entities, FTS, migrations
:core-designsystem        Compose theme and shared components
:inference-api            InferenceEngine, EmbeddingEngine, events, params (pure Kotlin, no Android)
:inference-llamacpp       JNI bridge + CMake build of llama.cpp (git submodule), implements :inference-api
:rag                      Chunker, VectorIndex (brute force), RRF fusion, PromptBuilder, token budget (pure Kotlin/JVM)
:ingest                   Text extraction (PdfBox-Android, txt/md), ingest pipeline, IngestWorker
:modelmanager             Catalog, DownloadWorker, storage check, SHA-256 verify, installed-model store
:feature-library          Library screen + ViewModel
:feature-chat             Chat screen + ViewModel (uses AskQuestionUseCase)
:feature-models           Models screen
:feature-benchmark        Benchmark screen + runner
:feature-settings         Settings + licences
```

Dependency rules: features depend on `:inference-api`, `:rag`, `:core-*`, never on `:inference-llamacpp`. Only `:app` wires the llama.cpp implementation in via Hilt. `:rag` and `:inference-api` have no Android dependency, so most logic is plain JVM unit tests.

### 5.1 Runtime interface (`:inference-api`)

```kotlin
interface InferenceEngine {
    val state: StateFlow<EngineState>          // Unloaded, Loading, Ready(model), Busy, Failed(reason)

    suspend fun load(model: LocalModel, config: LoadConfig)   // config: contextSize, threads, batchSize
    suspend fun unload()

    /** Tokens as they are produced. Cancelling the collecting coroutine stops native generation. */
    fun generate(request: ChatRequest, params: SamplingParams): Flow<GenerationEvent>

    suspend fun countTokens(text: String): Int  // exact count with the loaded model's tokenizer
}

data class ChatRequest(val messages: List<ChatMessage>)   // system/user/assistant; template applied by engine
data class SamplingParams(val temperature: Float, val topP: Float, val maxTokens: Int, val seed: Int? = null,
                          val ignoreEos: Boolean = false)   // ignoreEos: benchmarks only

sealed interface GenerationEvent {
    data class PrefillProgress(val done: Int, val total: Int) : GenerationEvent
    data class Token(val text: String) : GenerationEvent
    data class Finished(val reason: FinishReason, val stats: GenerationStats) : GenerationEvent
}
enum class FinishReason { EndOfText, MaxTokens, Cancelled, ContextFull }

data class GenerationStats(
    val promptTokens: Int, val generatedTokens: Int,
    val prefillMs: Long, val timeToFirstTokenMs: Long, val decodeMs: Long,
)

interface EmbeddingEngine {
    val dimensions: Int
    suspend fun load(model: LocalModel, config: LoadConfig)
    suspend fun unload()
    suspend fun embed(texts: List<String>): List<FloatArray>   // L2-normalised
    suspend fun embedQuery(text: String): FloatArray           // adds the model's query prefix, if any
}

class ModelLoadException(message: String) : Exception(message)  // thrown by load(); message shown to the user
```

A `FakeInferenceEngine` and `FakeEmbeddingEngine` (in a `testFixtures` source set of `:inference-api`) emit scripted tokens/vectors, so ViewModels, the RAG pipeline and the stop button are testable without native code.

### 5.2 Native layer (`:inference-llamacpp`)

- llama.cpp as a git submodule pinned to a release tag; built by CMake from the module's `build.gradle.kts`, `arm64-v8a` only.
- CPU flags: target ARMv8.2-A with dot-product and fp16 (both A55 and A75 are ARMv8.2 cores). **Day-1 check:** read `/proc/cpuinfo` on the phone via adb and confirm `asimddp` and `fphp` are listed. If not, build plain ARMv8-A.
- One small C++ file (`pocketmind_jni.cpp`) exposes a handle-based API: `nativeLoadModel`, `nativeFree`, `nativeTokenize`, `nativeApplyChatTemplate`, `nativePrefill`, `nativeNextToken`, `nativeEmbed`, `nativeRequestStop`. No logic beyond calling llama.cpp.
- **Threading:** each engine owns one single-thread dispatcher. All native calls for a context happen on it (llama contexts are not thread-safe). llama.cpp itself spreads matrix work over `threads` worker threads.
- **Streaming:** `generate` is a `flow {}` running on that dispatcher: prefill in batches (emitting `PrefillProgress`), then a loop of `nativeNextToken` → emit `Token`. The loop calls `currentCoroutineContext().ensureActive()` between tokens.
- **Stop:** the Stop button cancels the collecting job. Cancellation is seen between tokens (one decode step, so the delay is one token's time). For the long prefill step, a native stop flag (`std::atomic<bool>`, set by `nativeRequestStop` from any thread) is checked between prefill batches, and set from an `onCompletion`/cancellation handler. After a stop, the KV cache is cleared for the next request; the model stays loaded.
- **UTF-8 safety:** one token can be part of a multi-byte character (emoji, Hindi script). Native code returns raw bytes (`ByteArray`), and Kotlin decodes with a streaming `CharsetDecoder` that holds incomplete sequences until the next token. Never `NewStringUTF` on token pieces (it expects modified UTF-8 and breaks on 4-byte characters).
- **Chat template:** applied with llama.cpp's built-in template support using the template stored in the GGUF, so switching models does not need Kotlin changes.
- **Errors:** native functions return error codes, never throw across JNI or abort. Loading checks free RAM first (`ActivityManager.MemoryInfo`) and refuses with a clear message if the model plus context clearly will not fit.
- **Memory:** model weights are memory-mapped (llama.cpp default), so they count as file-backed pages the OS can drop rather than Java heap. Only one chat model is loaded at a time. The embedding model is small and is loaded when indexing or answering a question.

### 5.3 RAG pipeline (`:rag`, `:ingest`)

**Ingest (in `IngestWorker`, WorkManager, so it survives leaving the screen):**
1. Copy the picked file into app storage (so the source URI can go away), compute SHA-256 (skip if already imported).
2. Extract text per page (PdfBox `PDFTextStripper` with start/end page) or whole text for .txt/.md.
3. Clean: normalise whitespace, join hyphenated line breaks, drop repeated header/footer lines that appear on most pages.
4. Chunk: target ~250 tokens (estimated as characters/4 for speed), ~15% overlap, split on paragraph then sentence boundaries, never across pages for PDFs (so each chunk has one page number).
5. Embed chunks in batches with `EmbeddingEngine`, normalise, store vectors; update progress "Indexing 120/480".
6. Insert into FTS table; mark document Ready.

**Answer a question (`AskQuestionUseCase`):**
1. Embed the question (with the query prefix the embedding model expects, if any).
2. Vector top-20 by dot product + FTS top-20 by BM25-style rank; fuse with RRF (k = 60); take top `k` (default 4).
3. If the best vector score is below a threshold (tuned in week 2 on a small test set) and FTS found nothing, answer "I couldn't find this in your documents" without calling the LLM.
4. Build the prompt within the token budget (below), using exact `countTokens`; drop the lowest-ranked chunk until it fits.
5. Stream the answer; save the message with the IDs of the chunks used, which become the source chips.

**Token budget (2048 context):**

| Part | Tokens (approx.) |
|---|---|
| System prompt (answer only from sources, say when not found, cite as [1], [2]) | ~120 |
| Retrieved chunks: 4 x ~250 | ~1000 |
| Previous exchange (optional, trimmed) | ~0–200 |
| Question | ~50–100 |
| Reserved for the answer (`maxTokens`) | ~400–512 |

On this CPU the prefill of ~1,200 prompt tokens is expected to dominate the wait. That is why k, chunk size and history are settings measured on the Benchmark screen, and why the UI shows prefill progress. Prefix caching of the fixed system prompt in the KV cache is a later optimisation (section 9).

---

## 6. Data model (Room, `:core-database`)

```
documents        id PK, title, kind (PDF|TEXT|NOTE), localPath, sha256 UNIQUE, sizeBytes,
                 pageCount, status (IMPORTING|INDEXING|READY|NO_TEXT|FAILED), errorMessage,
                 embeddingModelId, chunkCount, createdAt, updatedAt
chunks           id PK, documentId FK→documents ON DELETE CASCADE, ordinal, page (nullable),
                 text, charCount, INDEX(documentId)
chunk_vectors    chunkId PK FK→chunks ON DELETE CASCADE, modelId, dims, vector BLOB (float32 LE, L2-normalised)
chunks_fts       FTS4, contentEntity = chunks (text)
conversations    id PK, title, documentScopeId (nullable FK), createdAt, updatedAt
messages         id PK, conversationId FK CASCADE, role (USER|ASSISTANT), text, createdAt,
                 finishReason, modelId, promptTokens, generatedTokens, ttftMs, decodeMs
message_sources  messageId FK CASCADE, chunkId FK (SET NULL on delete), rank, score, PK(messageId, rank)
models           id PK (catalog id), kind (CHAT|EMBEDDING), fileName, sizeBytes, sha256,
                 state (NOT_DOWNLOADED|DOWNLOADING|PAUSED|VERIFYING|READY|FAILED), downloadedBytes, localPath
benchmark_runs   id PK, createdAt, appVersion, llamaCppCommit, deviceModel, socModel, androidSdk, totalRamMb,
                 modelId, quant, threads, contextSize, promptTokens, genTokens,
                 loadMs, ttftMs, prefillTokPerSec, genTokPerSec, peakRssMb, retrievalMs, chunkCount, notes
```

- Vectors are stored with their `modelId`. Changing the embedding model marks documents as needing re-index; mixing vectors from different models is never allowed.
- The model catalog itself (URLs, sizes, checksums, licences) lives in code (`ModelCatalog.kt`), not the database; the `models` table only tracks local state.
- Settings in DataStore (Preferences).

---

## 7. Model download manager (`:modelmanager`)

- **Catalog entries** pin everything: Hugging Face repo, **commit revision** (not `main`, so the file cannot change under us), file name, exact size, SHA-256 (copied from the Hugging Face file page's LFS info during implementation, never made up), licence name and URL.
- **DownloadWorker** (`CoroutineWorker`, unique work per model, `setForeground` with a progress notification, `foregroundServiceType="dataSync"`). Constraints: network connected; unmetered when "Wi-Fi only" is on (default on).
- **Storage check** before starting and before resuming: `StatFs` on the files dir must have remaining bytes + 500 MB margin; otherwise fail with "Need X GB free".
- **Resumable:** writes to `<name>.part`; on retry sends `Range: bytes=<partSize>-`; accepts `206`; if the server replies `200`, restarts from zero. Progress saved to the `models` row (throttled).
- **Verify:** stream SHA-256 over the finished file (on `Dispatchers.IO`, state VERIFYING); mismatch deletes the file and fails clearly. Then atomic rename `.part` → final name, state READY.
- **HTTP client:** `HttpURLConnection` (no new dependency), follows the Hugging Face CDN redirect, sets a generic User-Agent.
- **Network is used only here.** No other code path opens a connection. A unit test/lint check greps that no other module references `java.net`/`HttpURLConnection`.

---

## 8. Benchmark method (`:feature-benchmark`)

Numbers are only meaningful if the method is fixed and written down. The screen shows the method next to the results.

- Preconditions shown to the user: charger state and battery temperature recorded (`BatteryManager`), app in foreground, run starts after a 5-second idle.
- **Load time:** wall clock around `load()` (cold: first load after app start; noted).
- **Prompt processing:** a fixed prompt (versioned text in the app, e.g. "bench-prompt-v1") tokenised to a known length (~512 tokens); prefill time from native timings → prompt tokens/sec.
- **Time to first token:** from `generate()` call to first `Token` event, including prefill.
- **Generation speed:** 128 tokens, greedy sampling, fixed seed, ignore end-of-text; tokens/sec over the decode phase.
- **Peak memory:** sample `VmRSS` from `/proc/self/status` every 100 ms during the run; record the maximum (labelled "peak RSS, sampled"). Also record `ActivityManager.MemoryInfo.availMem` before/after.
- **Retrieval time:** median of 20 searches over the current library, with chunk count recorded.
- Each config is run 3 times; the screen shows the median and all three values. Thread sweep option (1, 2, 4, 6, 8) to find the best setting for this SoC.
- Results are only ever reported with the device and settings attached. The README's performance table is filled from exported runs, with the export file committed.

---

## 9. Risks and how they are handled

| Risk | Likelihood / impact | Mitigation |
|---|---|---|
| Prefill is too slow on the T7250, so the wait for the first token feels broken | High / high | Measure in week 1 before building UI on top. Levers: 0.5B model, Q4_0 repacking, smaller k and chunks, no history, thread tuning, prefill progress UI. If still too slow, the default becomes 0.5B and the README says so honestly. |
| App killed in background during long generation or indexing (6 GB phone, Android LMK) | Medium / medium | Indexing runs in WorkManager. Generation runs only while the chat screen is visible; on process death the partial answer is saved with `finishReason = Cancelled`. |
| Native crash takes down the app | Medium / high | Thin JNI layer, error codes not exceptions, RAM check before load, instrumented smoke tests on the phone, test with corrupt/truncated GGUF. |
| Stop button does not stop quickly during prefill | Medium / medium | Native atomic stop flag checked between prefill batches; tested with an instrumented test that cancels mid-prefill. |
| Garbled text (emoji, non-Latin scripts) from split tokens | High if ignored / medium | Byte-level token output + streaming UTF-8 decoder; unit test with split multi-byte sequences. |
| Small model ignores sources or invents answers | High / medium | Strict system prompt, "not found" threshold that skips the LLM, sources always shown, small evaluation set (20 questions over 3 public-domain PDFs) checked by hand each week. No accuracy percentage is claimed publicly. |
| Model licence problems | Low with Qwen2.5 / high if wrong | Default models are Apache 2.0. Licence shown in the Models screen. Gemma excluded from v1 until its terms are reviewed. |
| Hugging Face URL or file changes | Low / medium | Pin commit revision; verify SHA-256; clear error if the download fails. |
| PdfBox-Android is slow or memory-heavy on large PDFs | Medium / medium | Extract page by page in the worker; cap at a page limit in v1 (e.g. 500 pages, shown to the user); measure on a large PDF in week 2. |
| Scanned PDFs give no text | Certain for some files / low | Detect near-empty text; status "No text found"; OCR listed as future work. |
| NDK build of llama.cpp is slow or runs out of memory on the 8 GB Mac | Medium / medium | arm64 only, limit CMake/Ninja jobs, low Gradle heap, build native once and rely on incremental builds. |
| Google Play policy for generative AI apps (user reporting of offensive output) and data-safety form | Certain before release / medium | Add a "Report this answer" action (opens an email draft with the answer text only after the user confirms) before release; data-safety form: no data collected. To be checked against current Play policy text at release time. |
| CPU feature assumptions wrong (no dot-product) | Low / medium | Check `/proc/cpuinfo` on day 1; fall back to plain ARMv8-A build. |
| Thermal throttling skews benchmarks | High / low | Record battery temperature; 3 runs with median; note in the method. |

---

## 10. Testing approach

- **JVM unit tests (most logic):** chunker (boundaries, overlap, page tagging), vector index top-k vs. a naive reference, RRF fusion, prompt token budget trimming, UTF-8 streaming decoder, download resume logic (fake HTTP), SHA-256 verify, ViewModels with fake engines (streaming, stop, error states).
- **Instrumented tests on the phone:** Room DAOs and FTS queries; PdfBox extraction on sample PDFs in `androidTest` assets; native smoke test (load model from `/data/local/tmp`, pushed by adb; skipped if missing), generate 8 tokens, cancel mid-prefill, unload and reload.
- **Manual eval set:** 20 questions over 3 public-domain PDFs with expected source pages; results noted in `docs/eval.md` each week.
- **Release checks:** airplane-mode run-through; `lintDebug`; check that only `:modelmanager` touches the network.

---

## 11. Left to the builder (calls made in this design, open to change)

- Exact chunk size, overlap, k and similarity threshold: starting values above, tuned with the eval set.
- Q4_0 vs Q4_K_M default: decided by the week-1 benchmark.
- `bge-small-en-v1.5` vs `all-MiniLM-L6-v2`: pick the one that loads and embeds correctly via llama.cpp and scores better on the eval set; record which in `docs/BUILD-NOTES.md`.
- Default thread count: from the thread sweep on the T7250 (likely around the big-core count plus some little cores, but measured, not assumed).
- minSdk: 28 proposed (arm64 phones of the last several years); confirm nothing in PdfBox-Android or WorkManager needs higher.
- UI polish level and app icon: kept simple in v1.

## 12. Later (not v1)
- Prefix KV-cache reuse for the system prompt; save/restore KV state per document.
- MediaPipe/LiteRT engine as a second `InferenceEngine` implementation, compared on the Benchmark screen.
- OCR for scanned PDFs (ML Kit text recognition runs on device).
- DOCX/EPUB import; share-to-PocketMind intent.
- Gemma 3 1B or newer small models after licence review.
- Shared modules (`:core-designsystem`, `:modelmanager`) extracted for other apps.
