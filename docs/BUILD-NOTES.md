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
