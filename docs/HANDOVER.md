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

## Current state of the repo (updated 2026-12-07, second session)
- Converted to **KMP** (T1) and most of the plan is implemented in code; see `docs/BUILD-NOTES.md` (2026-12-07 entry) for versions, deviations and test list.
- **Android:** builds (`assembleDebug`), llama.cpp compiled via NDK, all screens wired (Library, Ask, Models + first run, Benchmark, Settings). 72 unit tests green. Not yet run on the phone.
- **iOS:** Kotlin code for every platform service, PDFKit, background downloads, picker, database and the cinterop llama backend is written; everything except the llama cinterop compiles without Xcode. Swift entry, Info.plist, privacy manifest, XcodeGen spec and the XCFramework script are in `iosApp/` and `scripts/`.
- `docs/plan.md` is the 5-week KMP plan; `docs/concepts.md` written.

## Next steps (in order)
1. **On the T7250 (owner connects the phone):** run `DatabaseDeviceTest` and `LlamaDeviceTest` (push models to `/data/local/tmp/pm/`), install the app, download models, run the Benchmark thread sweep (T5 gate), record in `docs/benchmarks.md`, set Android defaults.
2. Manual pass of every screen on the phone; airplane-mode check; fix what shows up.
3. Eval set (T18) on the phone; tune chunk size, k, threshold.
4. **After Xcode is installed:** `scripts/build-ios-llama.sh`, `-Ppocketmind.ios=true` build, fix `IosLlamaBackend` compile errors if any, XcodeGen project, run on simulator then iPhone (T6–T8), iOS benchmark gate.

(The earlier outline of the plan is kept in `docs/plan.md`.)

## Open items for the owner
- ~~iPhone model~~ Recorded 2026-12-08: **iPhone 15** (A16 Bionic, 6 GB RAM).
- **Install Xcode** from the Mac App Store after freeing ~15 GB of disk (23 GB free on 2026-12-06). Needed from week 2.
- Apple Developer Program (US$99/yr) only when TestFlight/App Store is needed; a free Apple ID is enough to run on their own iPhone.

## Things verified vs not verified
- Verified: llama.cpp b13013 ships `build-xcframework.sh` (static XCFramework, Metal on, iOS min 16.4). Its Android example uses NDK 29 and CMake 3.31.6. Room KMP docs recommend `BundledSQLiteDriver` on iOS. Qwen2.5 GGUFs are Apache 2.0 and not gated. Phone CPU features (`asimddp`, `fphp`).
- Not verified (check during the plan): Room `@Fts4` on iOS; whether the new `com.android.kotlin.multiplatform.library` plugin supports `externalNativeBuild` (design avoids it: use `com.android.library` + `kotlin("multiplatform")` for `inference-llamacpp`); exact latest stable versions of Kotlin / Compose Multiplatform / Room / Koin at conversion time.
