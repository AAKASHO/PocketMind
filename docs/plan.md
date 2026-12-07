# PocketMind v1: implementation plan (KMP, 5 weeks)

**Goal:** Build PocketMind v1 from `docs/design.md` (v2): an offline Android + iOS app (Kotlin Multiplatform, Compose Multiplatform UI) that answers questions over the user's PDFs and notes with llama.cpp running on the phone, plus a Benchmark screen with real measured numbers.

**Spec:** `docs/design.md` (section numbers below refer to it). Toolchain and per-task log: `docs/BUILD-NOTES.md`. Study notes: `docs/concepts.md`.

**Replaces:** plan v1 (Android-only, 3 weeks, 2026-12-05). Tasks 1–2 of v1 (skeleton, inference API) are done and are ported in T1–T2 below.

**Schedule:** 5 weeks. Android first in each phase, then iOS. Week 2 (iOS foundation) needs Xcode installed; until then, Android tasks from weeks 3–5 move forward and iOS code is written but only compiled once Xcode is available.

---

## Global constraints

- `commonMain` uses no `java.*` / `android.*` APIs.
- No network except model downloads (design §7). A JVM test enforces it (T19).
- No invented numbers. Performance figures come only from saved Benchmark runs on a named device (§9).
- Model files pinned by Hugging Face commit revision + exact size + SHA-256 copied from the HF file page.
- Native code returns error codes; never throws across JNI; never `abort()` on bad input.
- TDD: failing test first, then code. Commit after each green task. Append to `BUILD-NOTES.md` per task.
- **Device steps** (anything run on the T7250 or the iPhone) wait for the owner to connect the device. Claude asks first.
- Gradle: `export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`. iOS targets are compiled only when `pocketmind.ios=true` in `gradle.properties` (needs Xcode).

## Review focus (check these in every review)

1. Stop during a long prefill lands within one batch; engine stays loaded and usable.
2. Multi-byte UTF-8 characters split across tokens are never garbled.
3. Interrupted downloads resume; a server that ignores `Range` (returns 200) restarts cleanly; checksum mismatch deletes the file.
4. A question with no relevant content answers "I couldn't find this in your documents." **without calling the LLM**.
5. A document deleted while being indexed, or while cited by a saved answer, causes no crash (sources show "deleted").
6. Nothing in `commonMain` touches `java.*` / `android.*`.

---

## File map (after T1)

```
build-logic/                 convention plugins: pocketmind.kmp.library, pocketmind.kmp.compose
androidApp/                  MainActivity, PocketMindApplication (Koin start), manifest
iosApp/                      iOSApp.swift, ContentView.swift, Info.plist, PrivacyInfo.xcprivacy (T6)
shared-app/                  App(), navigation, Koin modules, iOS framework PocketMindKit
core-common/ core-model/ core-database/ core-designsystem/
inference-api/ inference-testing/ inference-llamacpp/
rag/ ingest/ modelmanager/ platform/
feature-library/ feature-chat/ feature-models/ feature-benchmark/ feature-settings/
docs/                        design.md, plan.md, BUILD-NOTES.md, concepts.md, benchmarks.md, eval.md
```

---

## Week 1: KMP foundation + Android runtime

### T1: Convert to Kotlin Multiplatform
- Version catalog with latest stable Kotlin, Compose Multiplatform, Room KMP, `sqlite-bundled`, Koin, DataStore, JetBrains lifecycle/navigation; versions recorded in BUILD-NOTES.
- `build-logic` convention plugins; every library module becomes KMP (`androidTarget` + guarded `iosArm64`/`iosSimulatorArm64`).
- `app` → `androidApp`; Hilt removed, Koin added; `shared-app` holds `App()`.
- **Done when:** `./gradlew assembleDebug` green; app shows "PocketMind" on the phone/emulator.

### T2: inference-api in commonMain + inference-testing
- Pure-Kotlin `Utf8StreamDecoder` (no `java.nio`); same tests move to `commonTest` (+ new: 4-byte emoji split 1+3, 2+2, invalid continuation → U+FFFD).
- `LoadConfig.gpuLayers`; fakes move to `inference-testing` (commonMain).
- **Done when:** `./gradlew :inference-api:allTests :inference-testing:allTests` green.

### T3: Android JNI + CMake build
- `inference-llamacpp/src/androidMain/cpp/CMakeLists.txt` adds llama.cpp (`GGML_OPENMP=OFF`, `GGML_NATIVE=OFF`, `-march=armv8.2-a+dotprod+fp16`), `pocketmind_jni.cpp` with handle-based C API (load, free, tokenize, chat template, prefill batch, next token bytes, clear KV, embed, last error).
- `AndroidLlamaBackend : LlamaBackend` with `external` functions; every native call returns a code.
- **Done when:** `assembleDebug` builds `libpocketmind.so`; instrumented smoke test (owner connects phone) loads Qwen2.5-0.5B Q4_0 from `/data/local/tmp/pm/` and generates text.

### T4: Shared LlamaInferenceEngine over LlamaBackend
- `LlamaBackend` interface (commonMain), `LlamaInferenceEngine`, `LlamaEmbeddingEngine`; single-thread dispatcher; prefill batches with `ensureActive()`; decode loop; context-full; UTF-8 decoder; KV clear after stop.
- `FakeLlamaBackend` tests: `stopDuringPrefill_stopsWithinOneBatch_andEngineStaysReady`, `splitEmoji_isDecodedWhole`, `contextFull_finishesWithContextFull`, `maxTokens_finishesWithMaxTokens`, `ignoreEos_keepsGenerating`, `loadFailure_throwsModelLoadException_stateFailed`.

### T5: Benchmark runner + week-1 gate (device)
- `BenchmarkRunner` (common): fixed `bench-prompt-v1`, 128 tokens, greedy, seed, ignore EOS; 3 runs, medians + raw values; `MemorySampler` (Android `VmRSS`).
- Bare `BenchmarkScreen` (model path, threads, Run, results).
- **Gate (owner connects phone):** 0.5B/1.5B × Q4_0/Q4_K_M × threads 1/2/4/6/8 → `docs/benchmarks.md`; pick Android defaults in BUILD-NOTES.

## Week 2: iOS foundation (needs Xcode)

### T6: iosApp + PocketMindKit
- Xcode project (thin Swift entry calling `MainViewControllerKt.MainViewController()`), free signing, `PrivacyInfo.xcprivacy`.
- **Done when:** Compose UI shows on simulator and the owner's iPhone.

### T7: llama XCFramework + cinterop IosLlamaBackend
- `scripts/build-ios-llama.sh` runs llama.cpp's `build-xcframework.sh`; `llama.def` cinterop; `IosLlamaBackend` in Kotlin with `memScoped`/`nativeHeap`.
- **Done when:** simulator (CPU) and iPhone (Metal) generate text; same `FakeLlamaBackend` tests pass on `iosSimulatorArm64Test`.

### T8: iOS benchmark + gate (device)
- `MemorySampler` = `task_info` `phys_footprint`; `DeviceInfo` (`hw.machine`); thermal state.
- **Gate:** GPU on/off, 0.5B/1.5B → `docs/benchmarks.md`; iOS default model and GPU layers.

## Week 3: shared data + downloads

### T9: Room KMP schema + FTS
- Entities and DAOs exactly as design §6; `BundledSQLiteDriver`; expect/actual builder; vector LE packing helpers (common).
- Tests: DAO + FTS match on Android (instrumented) and iOS (simulator); `vectorPacking_roundTrips`.
- If `@Fts4` fails on iOS: raw-SQL FTS fallback (design §3.4), noted in BUILD-NOTES.

### T10: Model catalog, installer, Android downloader
- `ModelCatalog` (pinned revision/size/SHA-256, licence, `minRamMb`, `queryPrefix`), `ModelInstaller` (verify, atomic rename, DB state), `DownloadStateMachine`.
- Android: WorkManager `CoroutineWorker`, foreground `dataSync`, `HttpURLConnection` + `Range`, unmetered constraint when Wi-Fi-only.
- Tests: `resume_206_appends`, `serverIgnoresRange_200_restarts`, `checksumMismatch_deletesFile_failed`, `notEnoughSpace_doesNotStart`.

### T11: iOS background NSURLSession downloader
- Background configuration, resume data, `allowsCellularAccess`, delegate → `ModelInstaller`; `handleEventsForBackgroundURLSession` hook in Swift entry.

### T12: Embeddings + chunker + vector index + RRF
- `Chunker` (~250 tokens as chars/4, ~15% overlap, never across pages), `BruteForceVectorIndex` (flat `FloatArray`, dot product), `RankFusion` (RRF k=60).
- Tests: `vectorIndex_matchesNaive`, `rrf_ordersByFusedScore`, `chunker_neverCrossesPages`, `chunker_overlapIsAbout15Percent`.

## Week 4: RAG + screens

### T13: Ingest + Library screen
- `IngestPipeline` (common: copy, SHA-256 dedupe, extract, clean, chunk, embed in batches, store, FTS, READY; checks document still exists between batches), `TextCleaner`, `TextExtractor` (PdfBox / PDFKit), `IngestScheduler` (WorkManager / foreground + `BGProcessingTask`).
- `LibraryScreen` + `LibraryViewModel` + `NoteEditorScreen`; statuses from §4.1; delete with confirm.
- Tests: `duplicateFile_isSkipped`, `scannedPdf_noText_status`, `documentDeletedDuringIndexing_stopsCleanly`, ViewModel status mapping.

### T14: PromptBuilder + AskQuestionUseCase
- Budget per §5.5 with exact `countTokens`; threshold 0.35; top-k 4.
- Tests: `noRelevantContent_answersNotFound_withoutCallingLlm`, `promptFitsBudget_dropsLowestRankedChunks`, `sourcesSavedWithRankAndScore`.

### T15: Chat screen
- Streaming, Stop replaces Send, status line (Searching / Reading sources x% / tokens), source chips → `SourceSheet`, scope selector, conversation list; partial answer saved as `Cancelled` on stop or `onCleared`.
- Tests (Turbine): `stop_savesPartialAsCancelled`, `statusLine_followsEvents`, `deletedSource_showsDeleted`.

### T16: Models screen, first run, Settings, file pickers
- Catalog with size, licence, "recommended for this phone", download/pause/resume/delete, progress, active model; first-run flow; Settings (DataStore): threads, GPU, temperature, Wi-Fi-only, answer length, licences, privacy; `DocumentPicker` (SAF / `UIDocumentPickerViewController`).

## Week 5: finish + harden

### T17: Benchmark screen + CSV share
- Method text above results; history; thread sweep (Android) / GPU on-off (iOS); `CsvExporter`; `Sharer` (`ACTION_SEND` / `UIActivityViewController`).

### T18: Eval set (device)
- 20 questions over 3 public-domain PDFs on both phones → `docs/eval.md`; tune chunk size, k, threshold.

### T19: Hardening
- Memory warnings (`onTrimMemory` / iOS notification) unload chat model; process death saves partial answer; corrupt GGUF → clear message; airplane-mode check; `PrivacyInfo.xcprivacy`; `NetworkIsolationTest`; "Report this answer" (user-confirmed email draft); `lintDebug`; README with measured numbers only.
