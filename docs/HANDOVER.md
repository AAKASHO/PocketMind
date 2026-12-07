# Handover: context from the first PocketMind chat (2026-12-05 to 2026-12-07)

The first sessions ran from the Renewly folder. This file carries that conversation's context into sessions opened in the PocketMind folder.

## How we got here
1. **Idea:** after comparing AI app ideas, the owner chose an on-device LLM app with local RAG as the flagship resume project. Low-end Android phone first, "runs well on a budget phone" as a selling point.
2. **Design v1 and plan v1** (Android only, 3 weeks) written and committed (`1231bf5`).
3. **Task 1 (skeleton)** done: 15 Gradle modules, Compose app shell, llama.cpp submodule at b13013, `assembleDebug` green (`fd7b277`).
4. **Task 2 (inference API)** done: `InferenceEngine`/`EmbeddingEngine` interfaces, types, `Utf8StreamDecoder` (Java `CharsetDecoder` version), fakes in Java test fixtures; 11 tests green (`9265fbf`).
5. **Toolchain:** Claude installed SDK cmdline-tools, NDK r29 and CMake 3.31.6, and read the phone's CPU features over adb (`f12d169`).
6. **Switch to Kotlin Multiplatform (owner's decision, 2026-12-06):** "Android phones are mostly slow; iOS users are more capable; if I add paid features later, iOS is the better target." Option A chosen: KMP + Compose Multiplatform UI (not SwiftUI, not React Native/Flutter).
7. **Learning discussion:** the owner asked what concepts this project teaches beyond the topics in `github.com/amitshekhariitbhu/android-interview-questions` (which covers coroutines, Flow, Compose, Hilt, Room, WorkManager, etc. but has nothing on on-device AI/RAG, little on KMP/NDK/JNI/CMake). Agreed:
   - Owner needs **working knowledge of iOS**, not full iOS-developer depth: map each iOS concept to its Android equivalent; learn Xcode, signing, app sandbox, jetsam/memory warnings, background URLSession, Kotlin↔Swift interop, cinterop/XCFramework/Metal, App Review/privacy labels.
   - Claude writes the iOS platform code (`iosMain`) against Apple frameworks; the owner reviews, runs on the iPhone and learns.
   - KMP handling of Android-only components was explained: deep links (parse in common, platform hands over URL; App Links vs Universal Links), WorkManager (iOS: BGTaskScheduler is opportunistic, URLSession background for downloads), services (no iOS equivalent; specific background modes only), broadcast receivers (NotificationCenter, NWPathMonitor, memory-warning notification; no BOOT_COMPLETED). Pattern: interface in common code, platform implementations, Koin binds them.
8. **Design v2 (KMP)** written to `docs/design.md` (2026-12-07). Not yet committed at the time this file was created; committed together with this handover.

## Current state of the repo
- Code is still the **Android-only skeleton** from Tasks 1–2 (Android Gradle modules, Hilt app, Java test-fixtures fakes). It has **not been converted to KMP yet**; that is the first task of the new plan.
- `docs/design.md`: v2, KMP. Read it fully.
- `docs/plan.md`: **v1, Android-only, outdated.** Rewrite it.
- `docs/BUILD-NOTES.md`: up to date through the toolchain install.

## Next steps (in order)
1. **Rewrite `docs/plan.md` as a 5-week KMP plan** from design v2, using the superpowers writing-plans format (header, Global Constraints, Review Focus, tasks with Files / Interfaces / failing tests / commands / commit). Outline agreed in the first chat:
   - **Week 1, KMP foundation + Android runtime:**
     - T1: Convert to KMP. New version catalog (latest stable Kotlin, Compose Multiplatform, Room KMP ≥ 2.7, Koin, DataStore KMP), `androidApp` + `shared-app` + KMP modules per design §5, Koin instead of Hilt. iOS targets (`iosArm64`, `iosSimulatorArm64`) declared but guarded by a Gradle property until Xcode is installed (Kotlin/Native Apple targets need Xcode). `assembleDebug` green on Android.
     - T2: Port `inference-api` to `commonMain`: pure-Kotlin `Utf8StreamDecoder` (same tests in `commonTest`), fakes moved to the `inference-testing` module.
     - T3: Android JNI + CMake build (`AndroidLlamaBackend`), smoke test on the T7250 with Qwen2.5-0.5B Q4_0 pushed to `/data/local/tmp/pm/`.
     - T4: Shared `LlamaInferenceEngine` over `LlamaBackend`: streaming, stop between batches/tokens, context-full, UTF-8; `commonTest` with `FakeLlamaBackend` + device tests.
     - T5: Benchmark runner (common) + Android memory sampler; **week-1 gate**: measure 0.5B/1.5B × Q4_0/Q4_K_M × threads on the T7250, record in `docs/benchmarks.md`, pick Android defaults.
   - **Week 2, iOS foundation (needs Xcode):** T6 `iosApp` Xcode project + `PocketMindKit` framework + Compose UI on the iPhone (free signing). T7 llama.cpp XCFramework + cinterop `IosLlamaBackend`, simulator (CPU) + iPhone (Metal). T8 iOS benchmark (phys_footprint, device info, thermal state), iOS gate for default model and GPU layers.
   - **Week 3, shared data + downloads:** T9 Room KMP schema + FTS (verify `@Fts4` on iOS, fallback per design §3.4). T10 catalog + `ModelInstaller` + Android WorkManager downloader. T11 iOS background `NSURLSession` downloader. T12 embeddings (both backends) + chunker + vector index + RRF.
   - **Week 4, RAG + screens:** T13 ingest (common pipeline, PdfBox / PDFKit, schedulers) + Library screen. T14 PromptBuilder + AskQuestionUseCase. T15 Chat screen. T16 Models screen, first run, Settings, file pickers.
   - **Week 5, finish + harden:** T17 Benchmark screen + CSV share. T18 eval set on both phones + tuning. T19 hardening: memory warnings/jetsam, process death, corrupt GGUF, airplane mode, privacy manifest, network-isolation test, "Report this answer", lint, README.
   - Keep the earlier plan's good parts: Review Focus items (stop during long prefill; split multi-byte tokens; interrupted downloads / server ignoring Range; no-relevant-content answers "I couldn't find this in your documents." without calling the LLM; document deleted while cited or indexing), exact test names/assertions style, "no invented numbers".
2. **Write `docs/concepts.md`:** study notes for the owner, each concept with a 2-line explanation and the task where it is first used. Sections: on-device LLM basics (tokens, prefill vs decode, quantisation, KV cache, sampling, chat templates); RAG (embeddings, chunking, cosine, hybrid search/FTS/RRF, grounding, eval); native code (JNI, CMake, ABIs/CPU features, `.so`, cinterop, XCFramework, Metal); memory/performance (native vs heap, mmap, RSS/phys_footprint, benchmark method, LMK/jetsam, thermal); concurrency details (Flow cancellation, single-thread dispatchers, streaming UTF-8); KMP (source sets, expect/actual, targets, Compose Multiplatform, Koin, Room KMP, Kotlin/Native, Kotlin↔Swift); iOS mapped to Android (tables: language/tools, lifecycle, concurrency, data/files, background work, permissions/signing/release, performance); platform components in KMP (deep links, WorkManager vs BGTaskScheduler/URLSession, services, broadcast receivers); store policies (Play generative-AI + Data Safety; App Review + privacy labels + privacy manifest); React Native/Flutter at comparison level.
3. Commit plan + concepts, then start **T1 (KMP conversion)** once the owner says go.

## Open items for the owner
- **iPhone model** (sets iOS default model size).
- **Install Xcode** from the Mac App Store after freeing ~15 GB of disk (23 GB free on 2026-12-06). Needed from week 2.
- Apple Developer Program (US$99/yr) only when TestFlight/App Store is needed; a free Apple ID is enough to run on their own iPhone.

## Things verified vs not verified
- Verified: llama.cpp b13013 ships `build-xcframework.sh` (static XCFramework, Metal on, iOS min 16.4). Its Android example uses NDK 29 and CMake 3.31.6. Room KMP docs recommend `BundledSQLiteDriver` on iOS. Qwen2.5 GGUFs are Apache 2.0 and not gated. Phone CPU features (`asimddp`, `fphp`).
- Not verified (check during the plan): Room `@Fts4` on iOS; whether the new `com.android.kotlin.multiplatform.library` plugin supports `externalNativeBuild` (design avoids it: use `com.android.library` + `kotlin("multiplatform")` for `inference-llamacpp`); exact latest stable versions of Kotlin / Compose Multiplatform / Room / Koin at conversion time.
