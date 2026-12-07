# Concepts: study notes for PocketMind

Two-line explanations, each with where it shows up in the code. Read alongside the code; the
interview-style "why" is in `docs/design.md`.

## 1. On-device LLM basics

| Concept | What it is | Where |
|---|---|---|
| Token | The unit a model reads and writes (a word piece, ~4 English characters). Prompt size and speed are counted in tokens. | `LlamaBackend.tokenize`, `countTokens` |
| Prefill vs decode | Prefill = the model reads the whole prompt at once (fast per token, but many tokens). Decode = it writes one token at a time. On phones, prefill of a long RAG prompt is often the slow part. | `LlamaInferenceEngine.runGeneration` (two loops) |
| Time to first token (TTFT) | Time from "Send" to the first answer token ≈ prefill time. The number users feel most. | `GenerationStats.timeToFirstTokenMs` |
| Quantisation (Q4_0, Q4_K_M, Q8_0) | Weights stored in 4 or 8 bits instead of 16, so a 1.5B model fits in ~1 GB. Q4_0 has fast ARM dot-product kernels; Q4_K_M keeps a bit more quality. | `ModelCatalog` |
| GGUF | llama.cpp's single-file model format: weights, tokenizer and chat template together. Starts with the bytes `GGUF`. | `pocketmind_jni.cpp` magic check |
| KV cache | Memory holding the attention state of tokens already read, so each new token does not re-read the prompt. Cleared after every answer. | `clearKv` |
| Context window | Max tokens the KV cache holds (2048 here). Prompt + answer must fit. | `LoadConfig.contextSize`, `FinishReason.ContextFull` |
| Sampling | Picking the next token: greedy (always the top one) or temperature + top-p (some randomness). | `setSampler` |
| Chat template | The model-specific wrapping of messages (`<|im_start|>user …`). Wrong template = poor answers. | `applyChatTemplate`, `chatMl` fallback |
| mmap | Model file mapped into memory; the OS loads pages on demand and can drop them, so it does not count against the Java heap. | `load_mode = LLAMA_LOAD_MODE_MMAP` |

## 2. RAG (retrieval-augmented generation)

| Concept | What it is | Where |
|---|---|---|
| Embedding | A list of numbers (384 here) describing a text's meaning; similar texts have similar vectors. | `LlamaEmbeddingEngine` |
| Chunking | Splitting documents into ~250-token passages with ~15% overlap so each can be found and fits in the prompt. Never across pages, so sources can say "p. 12". | `Chunker` |
| Cosine similarity | Angle between two vectors. With L2-normalised vectors it equals the dot product. | `BruteForceVectorIndex` |
| Brute-force search | Compare the question with every chunk. 5,000 × 384 multiply-adds is tiny next to one LLM token; no vector DB needed. | `VectorIndex` |
| Keyword search (FTS) | SQLite full-text index; finds exact words (names, codes) that embeddings can miss. | `chunks_fts`, `ChunkDao.keywordSearch` |
| Hybrid search + RRF | Merge vector and keyword rankings with reciprocal rank fusion: score = Σ 1/(60 + rank). No score scaling needed. | `RankFusion` |
| Grounding | The prompt says "use only these sources, else say not found". | `PromptBuilder.SYSTEM_PROMPT` |
| "Not found" threshold | If the best match is weak and no keyword hit, answer "I couldn't find this…" without running the LLM. | `AskQuestionUseCase` |
| Token budget | Fit system + sources + question + answer reserve into 2048 tokens, dropping the lowest-ranked sources first. | `PromptBuilder.build` |
| Eval set | A fixed list of questions to check quality before and after tuning. | `docs/eval.md` |

## 3. Native code

| Concept | What it is | Where |
|---|---|---|
| NDK / CMake | Android's C/C++ toolchain; CMake describes how to build llama.cpp and our bridge into `libpocketmind.so`. | `androidMain/cpp/CMakeLists.txt` |
| JNI | How Kotlin/Java calls C functions (`external fun`). Names must match `Java_<package>_<class>_<method>`. | `NativeLlama.kt`, `pocketmind_jni.cpp` |
| ABI / CPU features | `arm64-v8a` = 64-bit ARM. The T7250 has dot-product and fp16 instructions, so we compile with `-march=armv8.2-a+dotprod+fp16`. | `GGML_CPU_ARM_ARCH` |
| Handles and error codes | Native objects stay in C; Kotlin holds a `Long` handle. Errors come back as codes + a message, never as exceptions across JNI (they would crash). | `Session`, `nativeLastError` |
| cinterop (iOS) | Kotlin/Native reads a C header (`llama.h`) and generates Kotlin bindings, so Kotlin calls C directly: no JNI on iOS. | `llama.def`, `IosLlamaBackend` |
| XCFramework | Apple's bundle of a library for several targets (device + simulator). llama.cpp's script builds one with Metal. | `scripts/build-ios-llama.sh` |
| Metal | Apple's GPU API. `gpuLayers > 0` moves model layers to the iPhone GPU. | `LoadConfig.gpuLayers` |

## 4. Memory and performance

| Concept | What it is | Where |
|---|---|---|
| Native vs heap memory | Model weights live outside the Java/Kotlin heap (native + mmap), so `largeHeap` does not help; what matters is total process memory. | `DefaultModelSessions` memory check |
| RSS / VmRSS (Android) | Resident memory of the process, read from `/proc/self/status`. | `AndroidMemorySampler` |
| phys_footprint (iOS) | The number iOS uses to decide when to kill an app. Different metric from RSS; never compared directly. | `IosMemorySampler` |
| Low-memory killer / jetsam | Android and iOS kill apps under memory pressure. We check free memory before load and unload on warnings. | `MemoryPressureMonitor`, `App()` |
| Benchmark method | Fixed prompt, fixed token count, greedy, 3 runs, median + raw values, device and thermal state recorded. | `BenchmarkRunner` |
| Thermal throttling | Hot phones slow down; that is why runs are repeated and battery/thermal state saved. | `ThermalInfo` |

## 5. Concurrency details

| Concept | What it is | Where |
|---|---|---|
| Single-thread dispatcher | A llama context is not thread-safe, so all its calls run one at a time (`limitedParallelism(1)` + a Mutex). | `LlamaInferenceEngine` |
| Flow cancellation = Stop | Cancelling the collector cancels the producer; `ensureActive()` between batches/tokens stops native work within one step. | `ChatViewModel.stop` |
| Rendezvous buffer | The producer waits for the collector at each event, so it never runs ahead after a stop. | `.buffer(Channel.RENDEZVOUS)` |
| NonCancellable cleanup | After a stop we still need to save the partial answer; `withContext(NonCancellable)` lets that suspend call run. | `ChatViewModel.answer` |
| Streaming UTF-8 | One token can end mid-character (emoji). Bytes are held until the character is complete. | `Utf8StreamDecoder` |

## 6. Kotlin Multiplatform

| Concept | What it is | Where |
|---|---|---|
| Source sets | `commonMain` (all platforms), `androidMain`, `iosMain`; tests in `commonTest`. | every module |
| expect / actual | Declare in common, implement per platform. | `Sha256`, `rememberDocumentPicker` |
| Interfaces + DI instead | For bigger platform services we prefer an interface in common and an implementation bound by Koin. | `platform/PlatformServices.kt`, `AndroidModule.kt`, `IosEntry.kt` |
| Compose Multiplatform | The same Compose UI code drawn on Android and iOS. | `feature-*`, `App()` |
| Koin | Simple DI that works in KMP (Hilt is Android-only). | `Koin.kt` |
| Room KMP + bundled SQLite | Same Room API on iOS; the bundled driver ships its own SQLite (with FTS) so both platforms behave the same. | `PocketMindDatabase.configure()` |
| Kotlin/Native | Compiles Kotlin to native iOS code; can call Apple frameworks via `platform.*` packages. | `iosMain` |
| Framework for Swift | `shared-app` builds `PocketMindKit.framework`; Swift calls `IosEntryKt.MainViewController()`. | `iosApp/iosApp/iOSApp.swift` |
| Convention plugins | Shared Gradle setup in `build-logic` so each module's build file is two lines. | `KmpLibraryPlugin` |

## 7. iOS mapped to Android

| Android | iOS |
|---|---|
| Android Studio, Gradle, APK | Xcode, xcodebuild, IPA |
| Activity / Application | UIViewController (here wrapping Compose) / UIApplicationDelegate |
| `filesDir` | Application Support directory |
| WorkManager | No equivalent; `BGTaskScheduler` (runs when iOS decides) and background `URLSession` for downloads |
| Foreground service | None; only specific background modes |
| `onTrimMemory` | `UIApplicationDidReceiveMemoryWarningNotification` |
| `ConnectivityManager` | `NWPathMonitor` (Network framework) |
| Storage Access Framework picker | `UIDocumentPickerViewController` |
| Share intent | `UIActivityViewController` |
| Signing keystore | Apple ID + provisioning profile (free = 7-day apps on your own phone) |
| Play Data Safety | App Store privacy labels + `PrivacyInfo.xcprivacy` |

## 8. Platform components in KMP (pattern used here)
- **Downloads:** common `ModelDownloader`/`ModelInstaller`; Android runs it in a WorkManager worker; iOS hands the file from the background `NSURLSession` to the same installer.
- **Background indexing:** Android WorkManager worker; iOS indexes while the app is open and finishes leftovers at launch and in a `BGProcessingTask`.
- **Broadcast-style events:** memory pressure and connectivity are `Flow`s from platform implementations.
- **Deep links / services:** not used in v1.

## 9. Store policies
- Google Play: generative-AI apps must let users report offensive output ("Report this answer" opens an email draft); Data Safety form says "no data collected".
- Apple App Review: privacy labels ("Data Not Collected"), `PrivacyInfo.xcprivacy` with required-reason APIs (disk space, file timestamps, user defaults).
- Re-check the current policy text before release.

## 10. React Native / Flutter (comparison only)
Both draw UI from one codebase like Compose Multiplatform, but with JavaScript or Dart in the
middle. For this app the inference must be native anyway, so KMP keeps everything in Kotlin and
reuses the owner's Android skills.
