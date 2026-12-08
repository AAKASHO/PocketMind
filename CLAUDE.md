# PocketMind: instructions for Claude Code

## What this is
- PocketMind (working name): a general offline AI assistant for **Android and iOS** (chat, summarise, rewrite, brainstorm) that can also answer from the user's own PDFs and notes, using an LLM and an embedding model that run **on the phone** (local RAG with llama.cpp).
- Owner: Akash, Android developer (SDE-1; Kotlin, Compose, Hilt, Room). Goal: flagship resume project for Android/mobile roles at startups and AI companies. New to Kotlin Multiplatform and iOS, and wants to learn both through this project.
- Separate from the owner's other app, Renewly (`~/Documents/Renewly`). **Never modify anything in Renewly.** Reading it for reference (e.g. versions) is fine.

## Read first
1. `docs/HANDOVER.md`: how we got here, decisions, current status, next step.
2. `docs/design.md`: design v2 (Kotlin Multiplatform). Source of truth.
3. `docs/plan.md`: the 5-week KMP plan (T1–T19). Status per task in `docs/BUILD-NOTES.md`.
4. `docs/BUILD-NOTES.md`: toolchain, versions, device facts, deviations, per-task log.
5. `docs/concepts.md`: study notes for the owner.

## Key decisions (settled)
- **Kotlin Multiplatform + Compose Multiplatform UI** (owner's choice: iPhones are faster for this workload and iOS is the future paid target). Android stays first-class; Android first in each phase, then iOS.
- Runtime: **llama.cpp** (submodule `inference-llamacpp/third_party/llama.cpp`, tag **b13013**, commit `489b744`) behind the common `InferenceEngine` interface. Android: JNI + CMake + NDK. iOS: cinterop to `llama.h` + XCFramework (llama.cpp's `build-xcframework.sh`) with Metal GPU.
- Shared streaming/stop loop in common code over a small `LlamaBackend` interface (JNI on Android, cinterop on iOS).
- Models: Qwen2.5-1.5B-Instruct and Qwen2.5-0.5B-Instruct, Q4 GGUF, Apache 2.0, context 2048. No 3B+. Gemma excluded from v1 (licence/gated).
- Embeddings: small GGUF embedding model (bge-small-en-v1.5 or all-MiniLM-L6-v2) via llama.cpp. Brute-force cosine over vectors in Room KMP; FTS4 keyword search fused with RRF.
- PDF text: PdfBox-Android (Apache 2.0) on Android, PDFKit on iOS.
- DI: **Koin** (Hilt is Android-only). DB: Room KMP with `BundledSQLiteDriver`.
- Platform features (downloads, indexing, memory, connectivity, files, etc.) are interfaces in common code with Android and iOS implementations; table in design §7. Android downloads: WorkManager. iOS downloads: background `NSURLSession`.
- iOS code is written by Claude in `iosMain` (Kotlin calling Apple frameworks via Kotlin/Native bindings); Swift only for the thin app entry.

## Rules
- **No network except model downloads.** No analytics, ads, accounts, crash reporters or cloud calls.
- **No invented numbers.** Performance figures only from saved Benchmark runs on a named device. No public accuracy claims. Do not claim the app is published.
- Model files pinned by Hugging Face commit revision + exact size + SHA-256 copied from the HF file page.
- Native code returns error codes; never throws across JNI or aborts on bad input.
- `commonMain` uses no `java.*`/`android.*` APIs.
- Add dependencies only when the design/plan names them or a KMP need requires it; note each in BUILD-NOTES.
- TDD: failing test first, then code. Commit after each green task (end commit messages with the attribution line the harness provides).
- Append what changed to `docs/BUILD-NOTES.md` per task.

## Machine and devices
- Mac: Apple M1, **8 GB RAM**, ~23 GB free disk. Keep Gradle memory low (`gradle.properties` copied from Renewly). Don't run Xcode, Android Studio and Gradle builds at full load together.
- Run Gradle with Android Studio's JDK 21 (system JDK 25 is too new for Gradle 8.9):
  `export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`
- Android SDK: `~/Library/Android/sdk`; NDK r29 `29.0.14206865`, CMake 3.31.6, cmdline-tools installed. `adb` at `~/Library/Android/sdk/platform-tools/adb`.
- Android phone: model 25028PC03I, Unisoc UMS9230E (T7250), 2x Cortex-A75 + 6x Cortex-A55, ~5.9 GB RAM, Android 15. CPU features include `asimddp` and `fphp` (no `i8mm`). Prefer the real phone over the emulator.
- iPhone: **iPhone 15** (A16 Bionic, 6 GB RAM, Metal GPU). 6 GB means Qwen2.5-1.5B Q4 is the expected iOS default; confirm with the iOS benchmark gate (T8).
- **Xcode is not installed** (only Command Line Tools). Owner must install it from the Mac App Store after freeing ~15 GB of disk. iOS build steps wait for this; Android work does not.

## Owner preferences
- Plain English, short summaries. Explain new KMP/iOS/AI concepts briefly when they first appear (the owner is learning; `docs/concepts.md` is planned as study notes).
- Do the whole job without stopping between steps; ask only when a decision is genuinely theirs.
