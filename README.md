# PocketMind

A general offline AI assistant for **Android and iOS**: chat, summarise, rewrite and brainstorm, and get answers from your own PDFs and notes.
The language model and the search model both run **on the phone** (llama.cpp); nothing you import
ever leaves the device. One Kotlin Multiplatform codebase with a shared Compose UI.

> Status: v1 in development. Android app builds and its logic is covered by unit tests; on-device
> measurements and the iOS build are pending. No performance numbers are published until they are
> measured on a named device (see `docs/benchmarks.md`).

## What it does
- **Library:** import PDFs and text/Markdown files or write notes. Each is split into passages, embedded and indexed on the phone.
- **Chat:** ask anything; answers stream token by token and follow-ups work. When your Library has a relevant passage, the answer uses it and shows source chips ("Manual.pdf, p. 12"); pick one document to talk to it directly. Stop works instantly, even while the model is still reading. Answers come from a small on-phone model and can be wrong.
- **Models:** download a model once (resumable, storage-checked, SHA-256 verified), then everything works in airplane mode.
- **Benchmark:** measures load time, time to first token, prompt and generation speed and peak memory on your phone, with history and CSV export.

## How it works
```
PDF / note ─► extract text per page ─► clean ─► chunk (~250 tokens) ─► embed (bge-small, llama.cpp)
                                                              └─► Room KMP: chunks + vectors + FTS4
question ─► embed ─► vector top-20 + keyword top-20 ─► reciprocal rank fusion ─► top 4
         ─► prompt within 2048 tokens (sources only if relevant) ─► Qwen2.5 (llama.cpp) ─► streamed answer
```
- **Shared Kotlin:** streaming/stop loop, RAG, database, downloads logic, all screens.
- **Android:** llama.cpp via NDK/CMake + a thin JNI bridge; PdfBox-Android; WorkManager.
- **iOS:** llama.cpp XCFramework (Metal) via Kotlin/Native cinterop; PDFKit; background URLSession.

## Modules
`androidApp`, `iosApp`, `shared-app`, `core-*`, `inference-api`, `inference-testing`,
`inference-llamacpp`, `rag`, `ingest`, `modelmanager`, `platform`, `feature-*`. See `docs/design.md` §5.

## Build
```bash
git submodule update --init --depth 1
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew testDebugUnitTest          # unit tests (JVM)
./gradlew :androidApp:assembleDebug  # APK (arm64-v8a)
```
iOS (needs the Xcode app): `scripts/build-ios-llama.sh`, then `cd iosApp && xcodegen generate`, open the project and run.

## Privacy
No accounts, analytics, ads, crash reporters or cloud calls. The only network use is downloading
model files from Hugging Face (pinned commit + SHA-256). A unit test fails the build if network
APIs appear outside the model manager.

## Models and licences
Qwen2.5 0.5B/1.5B Instruct GGUF (Apache 2.0), bge-small-en-v1.5 GGUF (MIT), llama.cpp (MIT).

## Docs
`docs/design.md` (design), `docs/plan.md` (plan), `docs/BUILD-NOTES.md` (log), `docs/concepts.md` (study notes),
`docs/benchmarks.md`, `docs/eval.md`.
