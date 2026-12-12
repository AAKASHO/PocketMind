# Google Play listing: PocketMind

Copy these into Play Console. Character limits are Google's.

## App details
- **App name** (max 30): `PocketMind: Offline AI`
- **Default language:** English (United States) – en-US
- **App or game:** App · **Free or paid:** Free
- **Category:** Productivity
- **Tags:** AI assistant, Productivity, Notes
- **Contact email:** akashkumarprasad048@gmail.com (Play shows it publicly)
- **Privacy policy URL:** https://github.com/AAKASHO/PocketMind/blob/main/docs/privacy-policy.md

### Verified build facts (from androidApp/build.gradle.kts)
- **Package name:** `com.akash.pocketmind` (locked once the first release is uploaded — cannot be changed later)
- **Version:** versionName `0.1.0`, versionCode `1`
- **Min Android:** API 28 (Android 9), 64-bit · **Target:** API 36

## Short description (max 80)
```
A private AI assistant that runs fully offline. Chat, summarise, ask your PDFs.
```
(79 chars. The previous version was 83 and would be rejected.)

## Full description (max 4000)
```
PocketMind is an AI assistant that runs entirely on your phone. After a one-time model download, it works with no internet at all, even in airplane mode. Nothing you type or import ever leaves your device.

WHAT YOU CAN DO
• Chat: ask questions, get explanations and talk ideas through.
• Summarise: turn long text or a whole document into a short summary.
• Rewrite: make a message clearer, shorter, friendlier or more formal.
• Brainstorm: get lists of ideas, names and next steps.
• Ask your library: import PDFs, text and Markdown files, or write notes, then ask questions about them. Answers that use your documents show which file and page they came from, so you can check them.

PRIVATE BY DESIGN
• No account, no sign-in.
• No ads, no analytics, no tracking, no cloud.
• The only internet use is downloading the AI model you choose. After that, PocketMind works fully offline.
• Your chats, notes and documents are stored only on your phone.

HOW IT WORKS
PocketMind runs open AI models (Qwen2.5 Instruct, Apache 2.0 licence) directly on your phone using llama.cpp. A small search model finds the most relevant passages in your documents, combining meaning and keywords, all on the device.

CHOOSE YOUR MODEL
• Qwen2.5 0.5B: fastest, about 430 MB. Good for quick answers on most phones.
• Qwen2.5 1.5B: better answers, about 1 GB. Best on phones with 6 GB+ RAM.
Each download is checked to make sure the file is complete and unmodified.

GOOD TO KNOW
• Answers come from a small on-device model and can be wrong. Check important facts.
• Speed depends on your phone. A built-in Benchmark screen shows how fast the model runs on your device.
• Requires a 64-bit Android phone (Android 9 or later). A recent phone with 4 GB+ RAM is recommended.
```

## Graphics (upload in Store listing)
Ready-made files are in `docs/store-assets/` (made 2026-12-12 from the debug build on the phone):
- `icon-512.png` (512 × 512) · `feature-graphic-1024x500.png` (1024 × 500)
- `screenshots/01…06-*.png` (each 1080 × 1920, 9:16): chat home, answer with citation, answer with
  source chips, library, models, benchmark. Upload in that order.
- `screenshots-captioned/01…06-*.png` are the same six on a terracotta background with a one-line
  caption (1080 × 1920). Upload these in place of the plain ones, or mix. Captions: "Private AI that
  runs on your phone", "Ask your documents, get cited answers", "See which file each answer came
  from", "Import PDFs and write notes", "Download once, then work fully offline", "Test how fast it
  runs on your device".
- `src/*.svg` are the editable sources for the icon and feature graphic.
The notes below are the specs, for reference.

- **App icon:** 512 × 512 PNG, 32-bit, no transparency. Export from the app icon source.
- **Feature graphic:** 1024 × 500 PNG/JPG, no transparency.
- **Phone screenshots:** 2–8, PNG/JPG, 16:9 or 9:16, each side 320–3840 px. Take on the phone
  (`adb exec-out screencap -p > shot.png`): onboarding, chat with an answer, an answer with source
  chips, Library, Models.

## Policy forms (App content)
- **Privacy policy:** URL above.
- **Ads:** No, the app contains no ads.
- **App access:** All functionality is available without special access (no login).
- **Content rating (IARC questionnaire):** Category "All other app types". Answer No to violence,
  sexual content, profanity, drugs, gambling. Users can't interact with each other or share content
  with each other. Note: it does generate AI text, so answer the generative AI question Yes if asked.
- **Target audience:** 18 and over (keeps the app out of Families policy scope).
- **News app:** No. **COVID-19 app:** No. **Government app:** No. **Financial features:** None.
- **Health apps:** No health features.
- **Data safety:**
  - Does your app collect or share any of the required user data types? **No.**
  - (Everything stays on the device; Google counts data that never leaves the device as not collected.)
  - Is all data encrypted in transit? **Yes** (model downloads use HTTPS).
  - Account creation: **No accounts.**
  - Data deletion: not applicable (no data collected); uninstalling removes all local data.

## Generative AI policy
Google requires AI apps to let users report offensive output. PocketMind has a **Report** action on
each answer that opens the user's email app with the question and answer. Mention this if review asks.

## Release
- Upload `androidApp-release.aab` (built by `./gradlew :androidApp:bundleRelease`).
- Turn on **Play App Signing** when asked (Google keeps the app signing key; our key is the upload key).
- New personal developer accounts: run a **closed test with at least 12 testers for 14 days** before
  you can apply for production.
