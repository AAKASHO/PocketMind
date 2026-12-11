# Build notes

Running log of setup facts and deviations from `docs/plan.md`.

## 2026-12-05 — Task 1: project skeleton

Done:
- 15 Gradle modules created as in the plan's file map (flat names, Renewly style). Most are empty placeholders until their task.
  - Plain Kotlin/JVM: `core-common`, `core-model`, `inference-api`, `rag` (Java 17 bytecode).
  - Android libraries: `core-database`, `core-designsystem`, `inference-llamacpp`, `ingest`, `modelmanager`, `feature-*`.
- `app`: Hilt `PocketMindApp`, Compose `MainActivity` showing "PocketMind", `PocketMindTheme` (dynamic colour on Android 12+).
- IDs: `applicationId` / namespace `com.akash.pocketmind` (plan said `dev.akash.pocketmind`; changed to match Renewly). `minSdk 28`, `compileSdk`/`targetSdk 35`, `abiFilters arm64-v8a`.
- Versions, Gradle wrapper (8.9) and the low-memory `gradle.properties` copied from Renewly (read-only copy; Renewly untouched).
- llama.cpp added as a shallow git submodule at `inference-llamacpp/third_party/llama.cpp`, pinned to release tag **b13013** (commit `489b744`). Not wired into CMake yet (Task 3).
- `./gradlew assembleDebug`: **BUILD SUCCESSFUL**.

Toolchain:
- JDK: Android Studio's bundled JBR 21. The system JDK 25 is too new for Gradle 8.9, so run Gradle with:
  `export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`
- AGP 8.7.3, Kotlin 2.0.21, Gradle 8.9.

Still open from Task 1 (needs the owner):
- **NDK and CMake are not installed** (no `ndk/` or `cmake/` in the SDK, and no `sdkmanager` command-line tools). Install from Android Studio → Settings → Languages & Frameworks → Android SDK → SDK Tools: "NDK (Side by side)" and "CMake". Record the versions here. Needed before Task 3.
- **Phone CPU check not done** (no device connected). With the phone plugged in and USB debugging on, run:
  `~/Library/Android/sdk/platform-tools/adb shell cat /proc/cpuinfo | grep -m1 Features`
  and paste the output here. Looking for `asimddp` (dot product) and `fphp` (fp16). If `asimddp` is missing, Task 3 builds for plain `armv8-a`.

Cloning after checkout: `git submodule update --init --depth 1`.

## 2026-12-06 — Task 2: inference API, fakes, UTF-8 decoder

Done:
- `inference-api` (plain Kotlin): `InferenceEngine`, `EmbeddingEngine`, and the types from design §5.1 in `Types.kt`. Added during planning and now in code (and in design §5.1): `SamplingParams.ignoreEos`, `EmbeddingEngine.embedQuery`, `ModelLoadException`.
- `Utf8StreamDecoder`: holds incomplete UTF-8 bytes between tokens so emoji and Devanagari never come out garbled; leftover bytes become U+FFFD on `flush()`.
- Test fixtures (`java-test-fixtures`, `src/testFixtures`): `FakeInferenceEngine` (scripted tokens, optional per-token delay, counts `generateCalls`, keeps `lastRequest`, ~4 chars per token) and `FakeEmbeddingEngine` (scripted or hash-seeded normalised vectors). Other modules use them with `testImplementation(testFixtures(project(":inference-api")))`.
- Coroutines is now an `api` dependency of `inference-api` because `Flow`/`StateFlow` are in its public interfaces.
- Tests: `./gradlew :inference-api:test` — 11 tests, 0 failures. `assembleDebug` still green.

## 2026-12-06 — Toolchain installed, phone checked (rest of Task 1)

Toolchain (installed with `sdkmanager` from Google's official SDK repository):
- Android SDK command-line tools 17093898 (macOS arm64) → `~/Library/Android/sdk/cmdline-tools/latest`
- **NDK r29: `29.0.14206865`** — same major version as llama.cpp's own Android example (`examples/llama.android`, which pins 29.0.13113456).
- **CMake `3.31.6`** — same version that example uses. llama.cpp needs CMake ≥ 3.14.
- No new licence had to be accepted (the existing Android SDK licence covers these).

Phone (read over adb):
- Model `25028PC03I`, SoC `UMS9230E` (Unisoc T7250), Android 15, MemTotal 5,939,688 kB.
- Cores: 2 × CPU part `0xd0a` (Cortex-A75) + 6 × `0xd05` (Cortex-A55).
- Features: `fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp cpuid asimdrdm lrcpc dcpop asimddp`
  - `asimddp` (dot product) ✔ and `fphp`/`asimdhp` (fp16) ✔ → Task 3 can target `armv8.2-a+dotprod+fp16`.
  - No `i8mm`, no `sve`, so the Q4_0 repack path llama.cpp uses on this chip is the dot-product one.

Note for Task 3: llama.cpp's Android example builds with `GGML_BACKEND_DL=ON` + `GGML_CPU_ALL_VARIANTS=ON`, which picks the best CPU variant at runtime. For a single known phone, one fixed `armv8.2-a+dotprod+fp16` build is simpler; consider the runtime-variant build later if the app targets other phones.

## 2026-12-07 — Plan v2 and the KMP build (T1, T2, T3–T4 code, T9–T17 Android, iOS code)

Plan: `docs/plan.md` rewritten as the 5-week KMP plan (T1–T19).

### Versions (chosen 2026-12-07, latest stable that work together)
| What | Version | Why not newer |
|---|---|---|
| Gradle | 8.13 | Already cached; AGP 8.13 minimum |
| AGP | 8.13.2 | AGP 9.x changes how `com.android.library` + KMP works; design §5 keeps the classic plugin for the CMake build |
| Kotlin | 2.4.21 | 2.5.0 is out; 2.4.21 was cached and works |
| KSP | 2.3.12 | KSP2, independent of Kotlin version |
| Compose Multiplatform | 1.11.1 (androidx compose 1.11.x) | CMP 1.12 needs AGP 9.1 and compileSdk 37 |
| Compose Material3 (JetBrains) | 1.9.0 | |
| JetBrains lifecycle (ViewModel KMP) | 2.10.0 | 2.11.0 needs AGP 9.1 |
| AndroidX core-ktx | 1.17.0 | 1.19 needs AGP 9.1 |
| Room KMP / sqlite-bundled | 2.8.4 / 2.6.2 | |
| DataStore Preferences KMP | 1.2.1 | |
| Koin | 4.2.2 | |
| kotlinx-coroutines / kotlinx-io | 1.10.2 / 0.9.3 | |
| WorkManager | 2.11.2 | |
| PdfBox-Android | 2.0.27.0 | |
| compileSdk / targetSdk / minSdk | 36 / 36 / 28 | |

- New dependencies (all named by design): Koin, Room KMP + bundled SQLite, DataStore KMP, Compose Multiplatform, JetBrains lifecycle, kotlinx-io, PdfBox-Android, WorkManager. Hilt and navigation-compose removed (navigation is a simple tab state; no extra library).
- `gradle.properties`: Gradle heap raised to `-Xmx1536m -XX:MaxMetaspaceSize=1g` (D8 dex merging ran out of Metaspace at 512 MB).
- `pocketmind.ios=false` by default. With `-Ppocketmind.ios=true` Kotlin/Native **compiles** iOS code without Xcode (checked: platform, core-database incl. Room KSP, ingest, modelmanager, feature-library all compile for `iosSimulatorArm64`). **cinterop to `llama.h` and linking need the full Xcode app**, so `IosLlamaBackend` and everything that depends on it (shared-app iOS) are written but not yet compiled.
- Lint: 0 errors, 31 warnings (newer versions, PdfBox's bouncycastle). AGP 8.13's lint reads Kotlin metadata up to 2.2, so it prints "incompatible version" messages for Kotlin 2.4 classes; the run still completes.

### Structure
- `build-logic/` convention plugins `pocketmind.kmp.library` and `pocketmind.kmp.compose`. Namespace = `com.akash.pocketmind.<module without dashes>`.
- New modules: `shared-app`, `inference-testing` (fake engines + in-memory repositories), `platform`. `app` renamed `androidApp`.
- Repository interfaces live in `core-model`; Room implementations in `core-database`. Features and RAG depend only on the interfaces.
- `ModelSessions` (core-model) loads the active chat/search models on demand; implemented by `DefaultModelSessions` in shared-app.

### Native (Android)
- `inference-llamacpp/src/androidMain/cpp`: CMake adds the llama.cpp submodule (static, `GGML_OPENMP=OFF`, `GGML_NATIVE=OFF`, `GGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16`, tools/tests/server off) and `pocketmind_jni.cpp`.
- llama.cpp b13013 marks `llama_batch_get_one` / `llama_decode` deprecated; the bridge uses the new `llama_batch_ext_*` + `llama_process(…DECODE…)` API (same as llama.cpp's own Android example). `use_mmap` was replaced by `load_mode = LLAMA_LOAD_MODE_MMAP`.
- Text crosses JNI as UTF-8 byte arrays (Java's modified UTF-8 would break emoji).
- 16 KB page alignment linker flag set for Android 15+.
- `assembleDebug` packages `lib/arm64-v8a/libpocketmind.so` (debug, unstripped ≈ 52 MB).

### Deviations from the design (small)
- `documents.indexedChunks` added (drives "Indexing x/y"); `models.errorMessage` added.
- FTS ranking: FTS4 has no `bm25()`; keyword hits are ordered by `length(offsets(...))` (more matches first). Only used as one input to RRF.
- `LlamaInferenceEngine.generate` uses a rendezvous buffer so the native loop never runs ahead of the collector (stop lands within one batch/token).
- Default threads on Android = 4 and iOS GPU layers = 99 are **provisional** until the device gates (T5, T8).
- iOS available memory: `os_proc_available_memory()` is not in Kotlin/Native's platform libs; `IosMemoryInfo.availableMb()` estimates 60% of RAM minus our footprint. Replace with a small Swift helper if measurements show it is off.
- Model catalog values were copied from the Hugging Face API on 2026-12-07: `/api/models/<repo>` (`sha` = commit) and `/api/models/<repo>/tree/<commit>` (`size`, `lfs.oid` = SHA-256). Embedding model: `CompendiumLabs/bge-small-en-v1.5-gguf`, file `bge-small-en-v1.5-q8_0.gguf` (MIT).

### Tests
- 72 unit tests, all green (`./gradlew testDebugUnitTest`): UTF-8 decoder, fake engines, shared Llama engine with `FakeLlamaBackend` (stop mid-prefill, split emoji, context full, max tokens, ignore EOS, load failure), SHA-256, vector packing + FTS query, chunker, vector index vs naive, RRF, prompt budget, ask use case ("not found" without calling the LLM), downloader (206 resume, 200 restart, checksum mismatch, low space), ingest (dedupe, scanned PDF, delete during indexing, notes, cleaner), Chat ViewModel (stream+save, stop → Cancelled, status line, not found, deleted source, missing model), Library status strings, benchmark runner + CSV, model sessions, source rules (network only in :modelmanager, no java./android. in commonMain).
- Written, not yet run (need the phone): `core-database` `DatabaseDeviceTest` (FTS match/rank, delete cascade, vector BLOB), `inference-llamacpp` `LlamaDeviceTest` (generate, stop mid-prefill latency, corrupt GGUF, embeddings).

### Still open
- **Device:** T3 smoke test, T5 week-1 gate (benchmarks → `docs/benchmarks.md`, pick defaults), Room/FTS device test, manual app run, T18 eval.
- **Xcode:** T6–T8 (Xcode project via `iosApp/project.yml` + XcodeGen, `scripts/build-ios-llama.sh`, compile `IosLlamaBackend`, run on simulator/iPhone, iOS gate).

## 2026-12-08 — Fix: every answer was "I couldn't find this in your documents."

Device: POCO M4 5G (MediaTek MT6833, Android 14), a second test phone (not the T7250).

- **Symptom:** after importing a PDF (resume, 1 page, 4 chunks), every question got "I couldn't find this in your documents."
- **Evidence (app database pulled with `run-as`):** search worked: every question retrieved all 4 chunks (cosine 0.47–0.63, keyword hits for "mobikwik"), and the LLM *was* called (~1,060 prompt tokens). The model itself generated the 9-token refusal each time.
- **Root cause:** the chat always sent the previous question and answer with each new question (design §4.2 says this is optional and off by default). The first question in that chat was asked before any document existed and correctly got "not found"; from then on every prompt carried that refusal as the previous answer, and the 0.5B model copied it.
- **Fix:** new setting `includePreviousExchange` (default **off**, Settings → Answers, persisted in DataStore). Even when on, a "not found" answer is never sent back as context.
- **Tests:** `ChatViewModelTest.previousExchange_isNotSentByDefault`, `previousExchange_whenEnabled_neverCarriesANotFoundAnswer` (failed before the fix, pass now). All unit tests green; debug APK installed on the POCO M4 5G. On-device confirmation by the owner pending.

## 2026-12-08 — General assistant instead of document-only (owner's request)

Owner: "Remove those, keep it general; the user should be able to do multiple things with this."
- System prompt is now general (help with anything; use and cite document sources when relevant; say when sources don't cover it or when unsure). The fixed "I couldn't find this in your documents." reply and the not-found gate are gone.
- `AskQuestionUseCase`: search runs only if something is indexed (`Retriever.hasContent()`); passages are added when one document is selected, or in all-documents scope when best cosine ≥ 0.5 or a keyword matched. 0.5 is provisional, from the first device test (resume: related questions 0.52–0.63, "yo" 0.50); tune with the eval set.
- With an empty library only the chat model is needed (search model not loaded).
- Follow-ups: `includePreviousExchange` now defaults to **on**. Old fixed "not found" answers are still never sent back as context. Note: a phone that saved this setting as off with the previous build keeps it off until toggled in Settings → Answers.
- Chat screen: "Ask anything" empty state and placeholder, with a note that the small on-phone model can be wrong. Status shows "Thinking… n%" when no sources are used.
- Tests: rag `AskQuestionUseCaseTest` (general answer without sources, scoped document always uses passages, no search model skips search, system prompt not document-only), `ChatViewModelTest` (general answer without sources, empty library doesn't load the search model, follow-ups on by default, off sends only the question, old not-found answer never resent). All unit tests green.
- 2026-12-08: owner confirmed on the POCO M4 5G that general chat and document answers work ("Works well"). This also confirms the earlier previous-exchange fix.

## 2026-12-08 — Download notification permission (Android 13+)

- **Bug:** no "Downloading…" notification. `POST_NOTIFICATIONS` was declared in the manifest but never requested at runtime, so on Android 13+ the system hid the foreground-service notification (downloads still ran). Checked on the POCO M4 5G: `granted=false`.
- **Fix:** `rememberNotificationPermissionRequest()` (feature-models, expect/actual like the document picker). Tapping Download / Resume / "Download and continue" asks for the permission first on Android 13+, then starts the download whatever the answer. iOS: no-op (background URLSession needs no notification). Decision logic `needsNotificationPermission(sdkInt, granted)` has a common test (3 cases).
- First-run tagline updated to the general-assistant wording.
- Unit tests green; iOS side compiles (`-Ppocketmind.ios=true :feature-models:compileKotlinIosSimulatorArm64`); APK installed on the POCO M4 5G. Owner check on device pending.

## 2026-12-08/09 — First real device run: Room/FTS + native llama.cpp pass on an actual phone

**Device used today:** Xiaomi POCO M4 5G (22041219PI), MediaTek Dimensity 700 (MT6833), 2×Cortex-A76 + 6×Cortex-A55, ~5.5 GB RAM, Android 14, HyperOS (`ro.mi.os.version.name=OS1.0`). CPU features: `asimddp`, `fphp` (same as the T7250 the design targets). **Not** the Unisoc T7250 named in CLAUDE.md — owner to confirm which phone is the primary Android target before benchmark numbers are saved under its name.

### Device install friction (HyperOS/MIUI) — resolved
- `adb install` (and anything that routes through it, e.g. Gradle's `connectedAndroidTest`) is gated by MIUI's `com.miui.securitycenter/.../AdbInstallActivity`, which needs a tap within a very short window — fails as `INSTALL_FAILED_USER_RESTRICTED` otherwise, even with the phone unlocked and "Install via USB" on. A second toggle ("USB debugging (Security settings)", needs Mi Account) fixes this properly; owner will enable it.
- Workaround used meanwhile: push the APK to `/sdcard/Download/` and tap-install it manually (the install path the phone allows unprompted), or use an Android Studio AVD (arm64-v8a, matches this Mac's Apple Silicon and the app's `arm64-v8a`-only native build) where `adb install`/`am instrument`/`adb shell input` all work with no gating at all.
- `adb shell input tap` is also blocked on the real device by the same security layer (requires `INJECT_EVENTS`); works fine on the emulator. On the real phone, taps need the owner.

### Room/FTS device test (`core-database:connectedDebugAndroidTest`)
- All 3 tests green on the POCO once the phone was unlocked for the install prompt: FTS keyword ranking, cascade delete (document → chunks → vectors → FTS), vector BLOB round-trip.

### Native llama.cpp smoke test — real numbers, real phone
`connectedDebugAndroidTest` for `:inference-llamacpp` hit the same MIUI install gate repeatedly even with the phone unlocked (timing-sensitive). Rather than keep fighting it, added a **debug-only in-app runner** (`androidApp/.../SmokeTest.kt`, triggered by a "Native smoke test" FAB shown only when `BuildConfig.DEBUG`) that exercises the same checks as `LlamaDeviceTest` inside the already-installed app and logs to Logcat (`adb logcat -s PocketMindSmoke:V`) — no extra install needed once the app itself is on the phone. Qwen2.5-0.5B-Instruct Q4_0 and bge-small-en-v1.5 Q8_0 downloaded from Hugging Face (SHA-256 verified against the catalog) and pushed to `/data/local/tmp/pm/`.

**Result on the POCO M4 5G: 4/4 passed.**
```
loadGenerate: loadMs=1687 text='Hello! How can I help you today?'
  stats=(promptTokens=14, generatedTokens=9, prefillMs=118, ttftMs=122, decodeMs=299) reason=EndOfText
stopMidPrefill: latencyMs=1494 engineReady=true  (then generated again successfully)
corruptFile: "The model file is damaged. Delete it and download it again." (ModelLoadException, no crash)
embeddings: dims=384 norm=1.0000000376 sim(router,router-steps)=0.942 sim(router,banana-bread)=0.374
```
These are **sanity-check numbers from the debug runner, not official Benchmark-screen results** (not 3 runs, not median, not saved to `benchmark_runs`) — not for README/store/resume use per the "no invented numbers" rule. They confirm the engine, JNI bridge, stop/cancel, error handling and embeddings all work correctly end to end on real hardware.

**Also verified on an Android Studio emulator (`Medium_Phone_API_36.0`, arm64-v8a system image, matches Apple Silicon):** clean `adb install`, app launch, first-run screen rendered correctly, smoke test runs (slower — limited virtual CPU — but no crash, same code path).

### Added (debug tooling, not part of the shipped feature set)
- `androidApp/.../SmokeTest.kt`, a "Native smoke test" FAB in `MainActivity` (debug builds only via `BuildConfig.DEBUG`).
- `androidApp/build.gradle.kts`: added `compose-ui`/`compose-foundation`/`compose-material3` directly (shared-app's Compose deps are `implementation`-scoped in `KmpComposePlugin`, so they don't propagate) and `buildFeatures.buildConfig = true` (AGP 8 requires this explicitly).

### Still open
- Owner confirms primary Android device (POCO M4 5G vs T7250) for the record.
- Owner enables "USB debugging (Security settings)" → re-enables clean `adb install`/`connectedAndroidTest` on this phone.
- Official Benchmark screen run (3 runs, thread sweep, saved + exported) → `docs/benchmarks.md`.
- `inference-llamacpp:connectedDebugAndroidTest` / `LlamaDeviceTest` itself still not run as an instrumented test (covered functionally by the in-app smoke test instead for now).

## 2026-12-09 — Three real bugs found from on-device chat (owner report)

Found by actually using Chat on the phone, not by inspection. Diagnosed by pulling the real SQLite
database off the device (`adb shell run-as com.akash.pocketmind cat databases/pocketmind.db*`) and
reading it directly with `sqlite3` locally — confirmed the DB itself had no duplicate rows, which
pointed the first bug away from storage/queries and onto ViewModel lifecycle.

1. **A plain greeting ("hi") pulled in 4 identical-looking resume citations.** Two independent causes, both fixed:
   - FTS wildcard: `FtsQuery` turned any 2-letter word into a `word*` prefix match, so "hi" became `hi*`, which matches "high", "hire", etc. in an indexed document. Minimum word length raised 2 -> 3.
   - Vector threshold: on-device, "yo" scored 0.50 cosine against the resume and real resume questions scored 0.52-0.63 -- a 0.02 gap, not a safe cut. `AskQuestionUseCase.relevance` raised 0.5 -> 0.58, plus a cheap guard: inputs under 4 characters never search at all (chitchat), independent of embedding score.
2. **One chat looked like "many separate chats."** Root cause: `ChatViewModel` always started with `conversationId = null`, so every app restart (not every message) silently created a brand-new conversation. On-device data showed 6 conversations from one testing session, most with 1-2 messages. Fixed: on init, resume the most recently updated conversation instead of starting blank.
3. **One answer was saved as the bare text `"[2]"`** -- a citation marker with no actual sentence, from the 0.5B model (small models are weak at the "cite like [1]" instruction). System prompt reworded to say a citation marker alone is never an acceptable whole answer; `ChatViewModel` also now checks the final text and replaces a letter/digit-free answer with a plain "couldn't put together a clear answer" message before saving, so this can't be silently persisted even if the model ignores the prompt again.

Also: `MessageSource.label` now includes a short snippet of the chunk's own text (e.g. "Resume, p. 1 — Worked at MobiKwik building…"), not just document+page -- three sources from the same page of a one-page document previously rendered as three identical-looking chips with no way to tell them apart before tapping.

10 new/updated tests across `core-model`, `core-database`, `rag`, `feature-chat`; full suite 90/90 green; `assembleDebug` green.

## 2026-12-09 (late) — iOS environment stood up: Xcode, iPhone paired, llama.xcframework built

Xcode 26.3 installed (owner moved it from Downloads, ran `sudo xcode-select -s .../Xcode.app/Contents/Developer` themselves). iOS Simulator runtime (26.3.1, 8.39 GB) downloaded. iPhone 15 ("Akash server") confirmed **paired and available** via `xcrun devicectl list devices` (model `iPhone15,4`).

- **XcodeGen** (2.44.1): no Homebrew on this Mac; got the official prebuilt release zip. Claude Code's own safety classifier correctly refused to let Claude unzip/execute it itself ("Undermining Oversight") -- the owner ran the extraction and every `xcodegen` invocation themselves in their own terminal. `iosApp/PocketMind.xcodeproj` generated from `iosApp/project.yml`.
- **llama.xcframework built successfully** (`inference-llamacpp/third_party/llama.cpp/build-apple/llama.xcframework`, 236 MB, both `ios-arm64` and `ios-arm64_x86_64-simulator` slices, Metal on). `scripts/build-ios-llama.sh` had a bug: it called llama.cpp's `build-xcframework.sh` without forwarding its own arguments, so it always built all 7 Apple platforms instead of just iOS -- fixed (`"$@"` now passed through). Also needed a standalone CMake on `PATH` (llama.cpp's script requires it; only the Android SDK's bundled CMake was present) -- used the one already installed for the Android NDK build (`~/Library/Android/sdk/cmake/3.31.6/bin`), no new install needed.
- A first attempt building all 7 platforms was interrupted (killed) to restrict to iOS only; that left a corrupted/partial `build-ios-sim` directory which then failed with a disk-I/O error on the real iOS-only rebuild -- fixed by deleting `build-ios-sim`/`build-ios-device`/`build-apple` and rebuilding clean.

### Still open for iOS (next session)
1. Build the Kotlin `shared-app` framework for iOS (`-Ppocketmind.ios=true :shared-app:embedAndSignAppleFrameworkForXcode` or equivalent) -- not run yet tonight, deliberately, to avoid running the native Xcode build and a Gradle/Kotlin-Native build at once on this 8 GB Mac.
2. Compile `IosLlamaBackend` (the cinterop bridge to `llama.h`) for the first time ever against the now-real Xcode/llama.cpp headers -- written carefully against the pinned header at b13013, but never compiled; expect some fix-up.
3. Link `llama.xcframework` into the Xcode project (`iosApp/project.yml` already points at `build-apple/llama.xcframework`), build, run on the simulator, then on the paired iPhone 15.
4. Only once it runs: an iOS device test (same shape as the Android `LlamaDeviceTest`/in-app smoke test) and the iOS benchmark gate (design plan T8).

### Not committed (abandoned mid-approach, left for the record)
`androidApp/.../ChatSmokeTest.kt` and a `MainActivity.kt` intent-extra hook to trigger it: a plan to drive the real `ChatViewModel` against the on-device DB/model without needing taps (HyperOS blocks `adb shell input tap` on this phone). Superseded by the decision to verify the Chat fixes by pivoting to iOS for the rest of tonight; the code was never run or verified, so it was deliberately left uncommitted rather than committed as "done". Safe to pick up, finish, and commit later, or discard.

## 2026-12-09 (later) — USB debugging (Security settings) fixed; official instrumented tests pass

Owner enabled HyperOS's "USB debugging (Security settings)" (the second, separate toggle from
plain USB debugging, needs a Mi Account). `adb install` now works cleanly with no popup, no
screen-unlock timing dance -- confirmed by re-running `core-database:connectedDebugAndroidTest`
(3/3) and, for the first time as a real instrumented test rather than the in-app workaround,
`inference-llamacpp:connectedDebugAndroidTest` (`LlamaDeviceTest`, 4/4) on the POCO M4 5G:
- `loadGenerate_streamsText`: "Hello! How can I help you today?", prefillMs=105, ttftMs=107, decodeMs=286 (9 tokens)
- `cancelMidPrefill_returnsQuickly_andEngineStaysUsable`: stop latency 394 ms, engine usable immediately after
- `corruptFile_givesModelLoadException_notACrash`: clean ModelLoadException both for a non-GGUF file and a truncated real GGUF header
- `embeddings_areNormalised_andSimilarTextsAreCloser`: dims=384, load=348 ms, sim(related)=0.942, sim(unrelated)=0.374

(One retry was still needed once -- the very first attempt hit the same MIUI popup gate, screen genuinely unlocked at the time; inconsistent, not fully understood, but reliable on retry.)

The debug-only in-app `SmokeTest`/`ChatSmokeTest` workaround (added when `adb install` was still blocked) is no longer strictly necessary for Android now that this is fixed, but left in place -- harmless (debug builds only) and still useful as a fast manual check without touching `connectedAndroidTest`.

## 2026-12-09 (later) — Chat made production-smooth: driven live on-device, 3 real UI bugs fixed

Now that `adb install` + `adb shell input` work (USB debugging security setting), drove the real
Chat UI on the POCO M4 5G with scripted taps/typing (coords resolved from `uiautomator dump`, not
guessed) and verified each fix with a screenshot. Bugs found by actually using it:

1. **Big gap between the input bar and the keyboard.** Nested Scaffolds double-counted window insets: `MainActivity` wrapped `App()` in an extra `Scaffold` (added only for a debug FAB), `App()` has its own `Scaffold` with the bottom `NavigationBar`, and `ChatScreen` adds `imePadding()`. The IME inset was applied without consuming the nav-bar inset, so the input floated a nav-bar-height gap above the keyboard. Fixed by (a) removing the extra `MainActivity` Scaffold -- `setContent { App() }` now -- and (b) `consumeWindowInsets(padding)` on `App`'s Scaffold content so `imePadding()` adds only the keyboard overlap. Verified flush on device.
2. **Every just-sent message showed twice during generation.** The user question is committed to the message list (rendered as a user bubble) *and* `LiveBubble` rendered `live.question` again as a header. Removed the question header from `LiveBubble`; it now shows only the streaming answer.
3. **Sources from one document showed as several near-identical chips ("attachment multiple times").** A 4-chunk answer from a single file rendered 4 look-alike chips. Added `sourceChips()` which groups passages by document (one chip per document, e.g. "Akash Kumar Android De… (4)"), shortens long file-name titles, and opens the best-ranked passage on tap. Applied to both the live and committed bubbles.

Also removed the dead debug `SmokeTest.kt` / `ChatSmokeTest.kt` + the FAB (workarounds from when `adb install` was blocked; proper `connectedAndroidTest` works now).

Observed but not a code bug: the 0.5B model sometimes returns an empty/degenerate answer for an odd instruction ("...Just acknowledge."), correctly caught by the existing degenerate-answer guard and replaced with a "couldn't put together a clear answer" message. Follow-up context *is* wired (a follow-up turn produced "I understand the question now…", showing the previous exchange reached the model); the model just isn't strong enough to always use it. These are model-capability limits, documented, not fixed in code.

90/90 unit tests still green; verified live on device.

## 2026-12-09 (later) — Three chat UX fixes found while using it on-device

Driven live on the POCO M4 5G (owner-reported):

1. **Long document name hid History/New.** When a document with a long file-name was picked as the chat scope, the "Search: <name>" pill grew to full width (wrapping to two lines) and pushed the History and New buttons off-screen. Fixed: the scope pill now lives in a `weight(1f)` box so History/New (measured at their intrinsic width first) always stay visible, the pill text is single-line + `TextOverflow.Ellipsis`, and the document name is shortened (`shortenSourceTitle`). Verified: "Search: Akash Kumar Android Deve…" with History/New both on screen.
2. **Source chip had no real way to view the passage.** The old sheet showed one chunk's raw text with no structure. Rewrote `SourceSheet` into a proper passage viewer: "SOURCE" label, clean document title, "N passages this answer used", each passage in its own card with its page number, scrollable, with a Done button. The grouped chip now passes *all* of that document's used passages (not just the best one) via `SourcePassage(title, chunks)`.
3. **Landscape looked broken.** In landscape the fixed chrome (app bar, toolbar, input, nav) left the message list squished to ~2 lines and wasted the width. Locked `MainActivity` to `android:screenOrientation="portrait"` -- standard for a phone-first chat app and eliminates the whole class of landscape layout bugs. Verified: forcing the system to landscape keeps the app in portrait.

90/90 unit tests green; assembleDebug green; all three verified live.

## Design v2 (production redesign), phase 1
- Figma: https://www.figma.com/design/GT0UI5JfzBshCmZaFwqCCC (variables: Primitives, Color Light, Color Dark, Spacing, Radius; 9 text styles; Chat screens light/empty/dark). Plan allows 1 mode per collection, so light/dark are two collections with identical token names.
- Code: `Theme.kt` rewritten (warm neutrals + deep teal, type scale, shapes), new `Icons.kt` (Feather-style outline icons, MIT, (c) Cole Bemis; add to licences screen), `App.kt` icon nav bar, `ChatScreen.kt` redesigned (app bar with offline status, suggestion empty state, teal user bubble, flat assistant text with avatar, source cards, pill input with circular send/stop).
- Not yet done: Library/Models/Settings/Benchmark/First-run screens restyle; on-device verification (phone was not connected to adb); Figma frames for those screens.
- Chat app bar status reads "On-device · Offline" (no model name shown yet).
- Phase 2: shared `AppCard`/`IconTile`/restyled `Pill`; Library and Models cards redesigned (verified on device, dark mode). Still plain: Settings, Benchmark, first-run, note editor; light mode unverified; no Figma frames for these yet.
- Phase 3: Settings (section cards, About links) and Benchmark restyled; Feather MIT credit added to the licences text. Verified on device (Xiaomi, Android) in dark and light. Not yet restyled: first-run screen, note editor. iOS not rebuilt with the new UI.

## Chat fixes: clipped answer and answer quality
- Chat list: `scrollToItem(last, Int.MAX_VALUE)` replaces `animateScrollToItem`, so the end of a tall last answer is never clipped (verified on phone).
- Sampler (Android JNI + iOS): repetition penalty 1.15 over the last 128 tokens and top-k 40, ahead of top-p/temp. Stops the "rule of law" x3 loops small models fall into. Greedy path (benchmarks) unchanged.
- System prompt: says it is offline with a knowledge cutoff, so recent-fact questions should carry an "may be out of date" caveat; asks for no repeated points. Test added in `AskQuestionUseCaseTest`.
- Finding: only Qwen2.5-0.5B is installed on the test phone. It still hallucinates facts (e.g. wrong dates for a head of government) and ignores the cutoff caveat. 1.5B is the intended default; download it from the Models screen. No accuracy claim made.

## 2026-12-09: "Editorial Ink & Clay" redesign (replaces teal design v2)
- Source: design package from the owner (PocketMindTheme.kt, tokens JSON, Figma artboards SVG, AGENT_HANDOFF.md). Light only; dark mode and the teal theme removed.
- Code: `Theme.kt` (palette, spacing, shapes, type scale, `PocketFonts`, `MetricTextStyle`), `Components.kt` (zero-pill `Pill`/`MetaText`, `PrimaryButton`/`SecondaryButton`/`QuietButton`, `Hairline`, `ScreenHeader`), Feather icons at 1.75 stroke plus editor icons, custom 64dp bottom bar, Chat/Library/Models/Settings/Benchmark restyled, 3-step `FirstRunScreen`, new `NoteEditorScreen` (toolbar inserts Markdown), Library "Ask" opens Chat scoped to that document.
- Not implemented (no backing feature): note Pin, Index preview, topic selector, Summarise/Rewrite/Next-steps note actions, library snippet and Pinned label. Artboard sample numbers (tok/s, TTFT, RAM) deliberately not used.
- Fonts bundled (variable TTFs from github.com/google/fonts, SIL OFL 1.1) in `core-designsystem/src/commonMain/composeResources/font/`: Fraunces, Plus Jakarta Sans, JetBrains Mono. New dependency `org.jetbrains.compose.components:components-resources` (same version as Compose MP) for loading them; credited on the licences screen. Weights applied via `FontVariation`; not yet checked on a device or on iOS.
- Verified: `compileDebugKotlin` and `testDebugUnitTest` pass. Not run on device; iOS not rebuilt.

## 2026-12-09: prototype features (Google AI Studio design in ~/Downloads/pocketmind)
- Decision: keep the Editorial Ink & Clay colours already in the app; do NOT build the prototype's Figma/handoff kit or its theme picker/other themes. Take its features and layouts instead.
- Chat done: header with history, conversation title, "On-device · Offline", library scope selector ("All library (n)") and New; composer mode row (Ask Library / Summarise / Rewrite / Brainstorm, `ChatMode`, adds a short instruction to the prompt, saved text stays what the user typed); mode-specific placeholder; real metrics line under answers (tok/s, TTFT, tokens from saved stats).
- Not done yet (prototype has them; need new storage or LLM wiring): pin and topic on library items, library text snippets and the PDF "Chunks" sheet, editing existing notes and Delete in the note editor, Index preview, note AI actions (Summarise / Rewrite clearer / Next steps), context-window meter, RRF retrieval trace table, inline [n] citation badges, first-run device-profile preview.
- Library/editor pass (same day): `ChunkRepository.chunksOf` (test `chunksOf_returnsADocumentsChunksInOrder`), pinned items (`AppSettings.pinnedDocumentIds`, stored as a comma string in DataStore, no DB migration), card snippets, search + All/Notes/PDFs filter, PDF "Chunks" sheet, editable notes (saving an edit replaces the note: old note and index deleted, new text indexed; pin kept), Delete, Index preview, "Ask" and the three note actions open Chat scoped to the document and send a prompt. Verified on the POCO: card, pin, snippet, editor. Still not done: topics, context meter, retrieval trace, inline [n] badges, first-run device profile.

## 2026-12-09: chat memory (multi-turn context)
- Before: only the last question+answer was sent with a new message. Now the last 6 exchanges are (`MEMORY_EXCHANGES` in `ChatViewModel`; each question cut to 400 chars, each answer to 600). `PromptBuilder.build(..., history)` keeps the order and drops the oldest exchanges first, then the lowest-ranked document chunks, until the prompt fits the context window (2048).
- Storage: `ConversationRepository.lastExchange` replaced by `recentExchanges(conversationId, max)` (shared `pairExchanges` skips questions with no saved answer). Fixed "not found" replies are still never sent back.
- Tests: `history_keepsOrder_andDropsOldestFirstWhenFull`, `history_allKept_whenItFits`, `recentExchanges_areAllSent_oldestFirst_forChatMemory`; full `testDebugUnitTest` green.
- Device check (POCO, Qwen2.5-0.5B): told it a name, then a colour in two separate turns; a third turn asking for both got both back. Answer wording was first-person ("My name is Akash") -- a 0.5B quirk, not a memory problem. Memory is only as good as the model: a wrong earlier answer is also sent back.
- Setting `includePreviousExchange` (Settings) now means "chat memory" on/off; the stored key is unchanged.

## 2026-12-09: importing a PDF got stuck on "Importing" (Android)
- Cause 1 (crash): the file picker result was delivered twice, so two imports of the same PDF raced the duplicate check against the insert; the second insert hit `UNIQUE constraint failed: documents.sha256`, uncaught in `viewModelScope`, and the app died mid-import (logcat FATAL at 20:13:25).
- Cause 2 (stuck row): the document row was already saved as IMPORTING and its WorkManager job was left at the head of the unique "index" queue and never ran; every later job queued behind it. Nothing re-queued it after the restart.
- Fixes (tests first, `IngestPipelineTest`: `importRacingAnotherImportOfSameFile_isADuplicate_notACrash`, `resumePending_reschedulesUnfinishedDocumentsOnly`): `addDocument` is serialised with a mutex and a failed insert is reported as Duplicate/Failed, never thrown; `IngestPipeline.resumePending()` runs at Android app start, clears the "index" queue (`IngestScheduler.clearQueue`) and re-queues documents still IMPORTING/INDEXING; `IndexWorker` catches `Throwable` (e.g. OutOfMemoryError) and marks the document FAILED so Retry appears. iOS already resumed on launch (`resumePendingIndexing`), not changed.
- Verified on the POCO: the stuck 2 MB PDF finished after relaunch. Measured once (worker log, process just started so the embedding model load is included): `IndexWorker` 20:21:25 -> 20:21:52 = about 28 s for 98 pages / 138 chunks. Single run, not a benchmark.
- Not fixed: while PdfBox reads the file there is no real progress, only an animated bar with "0 chunks".

## 2026-12-09: real progress while a PDF is read
- `TextExtractor.extractPdf(path, onPage)` now reports (pagesDone, pageCount) after every page (PdfBox on Android, PDFKit on iOS; both also check for cancellation per page). While a document is IMPORTING the pipeline stores pages read / page count in the same two columns used later for chunk progress (`indexedChunks` / `chunkCount`) and resets `indexedChunks` to 0 when indexing starts, so no migration was needed.
- Library card: "Reading page 18 of 26" with a filled bar, then "Indexing 16/103"; the "0 chunks" line is hidden while importing, and the header chunk total ignores documents still being read.
- Tests: `pdfPageProgress_isSavedWhileReading_thenChunkProgressStartsAtZero`, `importing_showsPageProgress_whileThePdfIsRead`; full `testDebugUnitTest` green. Checked on the POCO with a generated 26-page text PDF (`progress-test`, left in the library). iOS compiled in common code only; not rebuilt or run.

## 2026-12-10: model download runs on Dispatchers.IO
- `ModelDownloader.download` ran on whatever dispatcher the caller used. `CoroutineWorker` defaults to `Dispatchers.Default` (a CPU-sized pool), so the blocking `response.read`, file writes and SHA-256 check were tying up a Default thread. Now `download` wraps the whole body in `withContext(Dispatchers.IO)` (`downloadBlocking`); cancellation and Pause behave as before. Room calls are main-safe and stay inside the same block.
- Test first: `download_runsBlockingWorkOnIoDispatcher` (spies the dispatcher seen inside `DownloadTransport.open`; failed before the change). `ModelDownloaderTest` 8/8 green. Only that module's tests were run; not run on the device.

## 2026-12-11: Live Activity / Dynamic Island progress (iOS)
- Common: `LiveProgress` (start/update/finish) + `LiveTask`/`LiveKind`/`LiveOutcome` and `NoOpLiveProgress` in `:platform`. `LiveProgressTracker` (shared-app commonMain) observes the same `ModelRepository`/`DocumentRepository` flows the UI uses and mirrors active model downloads and PDF/note imports to `LiveProgress`, so `ModelDownloader`, the iOS scheduler and `IngestPipeline` are untouched. It de-duplicates by whole percent. Tests first: `LiveProgressTrackerTest` (5 cases).
- Android: binds `NoOpLiveProgress` and does not run the tracker; the WorkManager download notification is unchanged.
- iOS: `startPocketMind(liveProgress:)` takes the Swift bridge. Swift: `iosApp/Shared/ProgressAttributes.swift` (shared by app and widget), `iosApp/iosApp/LiveActivityBridge.swift` (ActivityKit; activities are started only while the app is foreground, later updates retry; orphaned activities from a previous launch are ended), widget extension `iosApp/Widgets/ProgressLiveActivity.swift` (lock screen, compact, minimal and expanded Dynamic Island views; Ink & Clay colours, Fraunces / Plus Jakarta Sans / JetBrains Mono bundled from the Compose font files).
- `iosApp/project.yml`: new `PocketMindWidgets` app-extension target (`com.akash.pocketmind.widgets`), embedded in the app, `NSSupportsLiveActivities: true`. The Xcode project must be regenerated with XcodeGen.
- Live Activities can only be started from the foreground, and updates come from the running app (no push), so a download continuing while the app is suspended will not move the island until the app runs again.
- Follow-up same day: "Waiting for Wi-Fi" state (`LiveTask.waiting`; tracker takes a `waitingForWifi` flow = Wi-Fi-only setting && not on Wi-Fi, `wifi.slash` icon). Fixed iOS downloads ignoring a changed Wi-Fi-only setting: NSURLSession fixes cellular access at session creation, so `IosDownloadScheduler` now has two background sessions (`...models.wifi`, `...models.any`) and moves a running task across via resume data on re-enqueue. `shared-app` exports `:platform` to the Swift framework. Not yet verified on the device.

## 2026-12-12: Google Play release prep (Android)
- GitHub: repo is public at https://github.com/AAKASHO/PocketMind (created with `gh`, installed via Homebrew).
- Upload key: `~/Documents/PocketMind-release-keys/upload.jks` (PKCS12, RSA 2048, alias `upload`, valid to 2054; SHA-256 `D9:7C:96:6E:…:05:87:C7`). Passwords in `keystore.properties` next to it. Both live outside the repo; `local.properties` (gitignored) points at them with `pocketmind.keystoreProperties=`. Without that line release builds are unsigned. Back this folder up; with Play App Signing a lost upload key can be reset through Play support, but it takes days.
- `androidApp/build.gradle.kts`: `upload` signing config read from that file; `-Ppocketmind.releaseTest` adds `applicationIdSuffix ".releasetest"` so the shrunk release installs beside the debug app (separate data, no model wipe). Never use it for Play uploads.
- R8: only one missing-class error, PdfBox-Android's optional JPEG2000 decoder (`com.gemalto.jp2.JP2Decoder`); `-dontwarn com.gemalto.jp2.**` in `androidApp/proguard-rules.pro`. JNI is only Kotlin -> C++ (`external fun`, no `FindClass`/`GetMethodID` callbacks), and the default rules keep native method names, so no extra keep rules. Build prints "incompatible version of Kotlin (metadata 2.4.0, expected 2.2.0)" lines; they are non-fatal and the build succeeds.
- Release checked on the POCO (22041219PI, Android 14) as `com.akash.pocketmind.releasetest`: onboarding, notification permission, Qwen2.5-0.5B Q4_0 + bge-small download with SHA check, chat answer, PDF import (PdfBox) + indexing, Ask on the PDF with a source chip. No crashes in the crash buffer. Built from the working tree, which included the then-uncommitted chat scroll / tap-to-dismiss changes and the llama.cpp submodule at b13151.
- Quality seen in that check (not a release-build issue): asked to summarise a 1-page test PDF, 0.5B invented content and cited "page 2".
- Play files: `docs/privacy-policy.md` (URL for the Play form is the GitHub page), `docs/play-store-listing.md` (texts, Data safety and content-rating answers, generative-AI report note). AAB: `./gradlew :androidApp:bundleRelease` -> `androidApp/build/outputs/bundle/release/androidApp-release.aab` (versionCode 1, 0.1.0; copy kept in `~/Documents/PocketMind-release-keys/uploads/`). Bump `versionCode` for every upload.

## 2026-12-12: llama.cpp b13013 -> b13151
- Submodule moved to tag b13151 (`f7c9e79`). The release build checked on the POCO the same day (chat, PDF import, Ask) ran on it. `CLAUDE.md` and `design.md` updated; the figures in `docs/benchmarks.md` were measured on b13013 and say so.
- `IosLlamaBackend.kt` gained imports for `llama_sampler_init_penalties`, `llama_sampler_init_top_k` and `llama_vocab_n_tokens` (not used yet). iOS not rebuilt.
