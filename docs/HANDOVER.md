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

## Current state of the repo (updated 2026-12-09, third session)
- Converted to **KMP** (T1); most of the plan is implemented in code. See `docs/BUILD-NOTES.md` for versions, deviations and the full test list, in date order -- it is the real log, read its last two or three entries first.
- **Android: real device tested, not just unit-tested.** App installed and run on the owner's actual Android phone (a Xiaomi POCO M4 5G -- not the T7250 in "Machine and devices" below; owner has not said which is the primary benchmark device, confirm before saving benchmark numbers). Room/FTS and native llama.cpp (load, generate, stop mid-prefill, corrupt file, embeddings) all verified on real hardware with real numbers (informal, not the official Benchmark-screen run). Three real chat bugs were found by actually using the app and fixed (conversation resuming, spurious citations on short chitchat, degenerate "[2]"-only answers) -- see BUILD-NOTES 2026-12-09. 90 unit tests green.
- **iOS: environment is now real, not just written.** Xcode 26.3 installed, iPhone 15 paired (`xcrun devicectl list devices` shows it available), iOS Simulator runtime downloaded, `iosApp/PocketMind.xcodeproj` generated (XcodeGen, gitignored, regenerate with `xcodegen generate --spec iosApp/project.yml --project iosApp` -- the binary itself needs the owner's own terminal, not Claude's: see BUILD-NOTES for why), and **`llama.xcframework` built successfully** (both device and simulator slices, Metal on). Kotlin code for every iOS platform service, PDFKit, background downloads, picker and database already compiled clean against Xcode's real headers (checked with `-Ppocketmind.ios=true`) -- only the cinterop bridge to `llama.h` (`IosLlamaBackend`) has never actually been compiled yet.
- `docs/plan.md` is the 5-week KMP plan; `docs/concepts.md` written.
- Not committed: `androidApp/.../ChatSmokeTest.kt` + a `MainActivity.kt` intent hook (a way to drive the real ChatViewModel without tapping, since HyperOS blocks simulated taps on this phone). Written but never run -- abandoned mid-way in favour of pushing on iOS instead. Safe to finish or discard.

## Next steps (in order)
1. **iOS, picking up exactly where tonight stopped** (see BUILD-NOTES 2026-12-09 late entry for the full list): build the Kotlin `shared-app` framework for iOS; compile `IosLlamaBackend` for the first time against the real llama.h headers (expect to need fixes -- it was written carefully but never compiled); link `llama.xcframework` into the Xcode project; build and run on the simulator, then on the paired iPhone 15; only then an iOS device test + the iOS benchmark gate (plan T8).
2. **On Android:** the official Benchmark-screen run (thread sweep, 3 runs, saved + exported) is still outstanding -> `docs/benchmarks.md`. Confirm which phone (POCO M4 5G vs T7250) is the one to name in saved benchmarks.
3. Eval set (T18) on both phones once each has a benchmark; tune chunk size, k, threshold.

(The earlier outline of the plan is kept in `docs/plan.md`.)

## Open items for the owner
- ~~iPhone model~~ Recorded 2026-12-08: **iPhone 15** (A16 Bionic, 6 GB RAM). Now also paired with Xcode.
- ~~Install Xcode~~ Done 2026-12-09.
- Which Android phone is the primary benchmark device: the POCO M4 5G actually used for testing so far, or the T7250 named in "Machine and devices" below?
- Apple Developer Program (US$99/yr) only when TestFlight/App Store is needed; a free Apple ID is enough to run on their own iPhone.

## Things verified vs not verified
- Verified: llama.cpp b13013 ships `build-xcframework.sh` (static XCFramework, Metal on, iOS min 16.4). Its Android example uses NDK 29 and CMake 3.31.6. Room KMP docs recommend `BundledSQLiteDriver` on iOS. Qwen2.5 GGUFs are Apache 2.0 and not gated. Phone CPU features (`asimddp`, `fphp`).
- Not verified (check during the plan): Room `@Fts4` on iOS; whether the new `com.android.kotlin.multiplatform.library` plugin supports `externalNativeBuild` (design avoids it: use `com.android.library` + `kotlin("multiplatform")` for `inference-llamacpp`); exact latest stable versions of Kotlin / Compose Multiplatform / Room / Koin at conversion time.
