# Play Console setup walkthrough — PocketMind

Do this in your browser, signed in to your Play Console developer account. Values to paste
come from [play-store-listing.md](play-store-listing.md). Claude can't click through Play
Console for you (your Google account, your acceptance of Google's terms), so this is the map.

Order matters: you can fill Store listing and App content in any order, but you **cannot ship
to production** until a closed test has run (new personal accounts: 12 testers, 14 days).

---

## 0. Before you start (have these ready)
- **Developer account:** already created (your Play Console URL has a developer ID). If Google
  still shows "complete your account details", finish identity verification first — on a
  personal account this can take a few days and blocks publishing.
- **Release bundle:** `androidApp-release.aab` — build with
  `./gradlew :androidApp:bundleRelease` (remember `export JAVA_HOME=".../Android Studio.app/Contents/jbr/Contents/Home"`).
- **Graphics** (not yet made): 512×512 icon, 1024×500 feature graphic, 2–8 phone screenshots.
- **Privacy policy URL:** https://github.com/AAKASHO/PocketMind/blob/main/docs/privacy-policy.md

---

## 1. Create the app
On the "Create new app" page enter:
- **App name:** `PocketMind: Offline AI`
- **Default language:** English (United States) – en-US
- **App or game:** App
- **Free or paid:** Free  ⚠️ this is permanent — you can never switch a free app to paid.
- Tick the two **declarations** (Developer Program Policies, US export laws).
- Click **Create app.**

> The package name `com.akash.pocketmind` is set by the first bundle you upload, not here.
> It locks permanently once uploaded.

## 2. Dashboard → "Set up your app"
Play shows a checklist. Work top to bottom. The main items:

### 2a. App access
- Choose **All functionality is available without special access** (no login in the app).

### 2b. Ads
- **No**, this app contains no ads.

### 2c. Content rating
- Start the IARC questionnaire.
- Email: your contact email. Category: **"All other app types".**
- Answer **No** to violence, sexual content, profanity, drugs, gambling, user-to-user
  interaction and location sharing.
- If asked about **generative AI / user-generated content**: the app generates AI text, so
  answer **Yes** to "does your app use generative AI". It does **not** let users share content
  with each other.
- Submit → Play assigns the rating automatically.

### 2d. Target audience and content
- **Target age group:** 18 and over (keeps you out of Families policy scope).
- Not appealing to children: **No.**

### 2e. Data safety
- Does your app collect or share any required user data types? **No.**
  (Everything stays on the device; Google counts on-device-only data as *not collected*.)
- Is all data encrypted in transit? **Yes** (model downloads use HTTPS).
- Can users request data deletion? Not applicable — no data collected; uninstall removes
  everything local.

### 2f. Other declarations (answer as they appear)
- **News app:** No · **COVID-19 contact tracing:** No · **Government app:** No
- **Financial features:** None · **Health:** No health features

### 2g. Privacy policy
- Paste the Privacy policy URL above.

## 3. Store listing (Grow → Store presence → Main store listing)
Paste from [play-store-listing.md](play-store-listing.md):
- **App name:** `PocketMind: Offline AI`
- **Short description** (79 chars):
  `A private AI assistant that runs fully offline. Chat, summarise, ask your PDFs.`
- **Full description:** the WHAT YOU CAN DO / PRIVATE BY DESIGN / HOW IT WORKS block.
- **App icon:** 512×512 PNG · **Feature graphic:** 1024×500 · **Phone screenshots:** 2–8.
- **App category:** Productivity · **Contact email:** akashkumarprasad048@gmail.com

## 4. Closed testing (Test and release → Testing → Closed testing)
New personal developer accounts must run this before production:
- Create a **closed testing track**, upload `androidApp-release.aab`.
- Add **≥12 testers** (email list or a Google Group) and keep the test running **14 days**.
- After 14 days with 12+ opted-in testers, Play unlocks the **"Apply for production"** button.

## 5. Production (after the closed-test gate)
- Promote the build to **Production**, fill the release notes, review, and **Send for review**.
- First review for a new account can take several days.

---

## What's still blocking you (as of 2026-12-12)
1. **Graphics** — icon, feature graphic, screenshots not yet created.
2. **Identity verification** — must be complete on the developer account, or publishing is blocked.
3. **The 14-day closed test** — unavoidable wait for a new personal account.
