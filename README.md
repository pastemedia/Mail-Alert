# MailAlert • v0.4 (Android)

**Author:** SB Luwang · **Publisher:** Omega Offset Printers · **Website:** [omegaoffsetprinters.in](https://omegaoffsetprinters.in) · **Contact:** Mail@omegaoffsetprinters.com

MailAlert turns incoming Indian bank transaction emails and OTPs from Gmail into fast, private Android notifications — even for ₹1 UPI payments — with zero ads, zero SMS permissions, and 100% optional Bring-Your-Own Firebase.

> **Important:** MailAlert is an independent email reader, not a bank service. Never rely on an email alert as proof of settlement; always verify in your bank app.

---

## Download Release APK

Download the latest R8-optimized **MailAlert v0.4** APK from [GitHub Releases](https://github.com/pastemedia/Mail-Alert/releases/latest):

- **`MailAlert-0.4-release-test.apk`** (~25 MB) — R8-minified, resource-shrunk release build signed with a personal test key (`debuggable = false`) for direct installation on Android 10–16 (API 29–36).
- **`MailAlert-0.4-release-unsigned.apk`** (~25 MB) — Unsigned R8 release APK for operators signing with their own durable release keystore.
- **`SHA256SUMS.txt`** — SHA-256 verification checksums for both artifacts.

---

## Try it in 30 seconds (no Gmail required)

1. Install **`MailAlert-0.4-release-test.apk`** on Android 10 or later.
2. Allow notifications when prompted, then tap **₹150 spent**, **OTP**, or **+₹350** on Home.
3. Sample alerts are fictional and stay out of your history. Tap the OTP alert to view and copy the sample code securely.
4. Open **Settings → Android notification settings** to customize sound, vibration, or popups per channel.

---

## Everyday Setup (100% Local Mode — No Firebase Required)

MailAlert works **100% locally on your phone** out of the box. You do **not** need a Firebase project or cloud server.

To connect your own Gmail on a personal test APK, register the APK's signing certificate once in your Google Cloud project (Google matches Android OAuth clients by package name + SHA-1; no client secret or JSON file goes on the phone):

1. Create or select a project in [Google Cloud Console](https://console.cloud.google.com/?utm_source=antigravity) and enable the [Gmail API](https://console.cloud.google.com/apis/library/gmail.googleapis.com?utm_source=antigravity).
2. Under **Google Auth Platform**, configure Branding and Audience (**External → Testing** for personal use, and add your Gmail address as a test user). Under **Data Access**, add `https://www.googleapis.com/auth/gmail.readonly`.
3. Under **Clients**, create an **Android** OAuth client with package name `app.mailalert` and the signing SHA-1 of your APK:
   - Supplied GitHub Release test APK: copy the **Signing SHA-1** listed in the [GitHub Release notes](https://github.com/pastemedia/Mail-Alert/releases/latest) for the APK you downloaded.
   - Locally built APKs: run `./gradlew signingReport` to get your own SHA-1. Never reuse a test certificate for public store distribution.
4. In MailAlert, follow the 3-step **Easy Setup** card on Home:
   - **Step 1:** Allow notifications.
   - **Step 2:** Tap **Continue with Google** to grant read-only Gmail access.
   - **Step 3 (optional):** Turn on **Fast alerts** (Notification Access) so MailAlert checks Gmail within seconds of a Gmail ping instead of waiting ~15 minutes. Android shows a standard system warning for all apps — MailAlert only checks whether Gmail posted a notification and ignores every other app. (On Android 13+, if Android grays out Notification Access as a *Restricted setting*, tap **Open App Info → ⋮ → Allow restricted settings**.)
5. Want optional cloud push on your own free-tier Firebase project? Open **Settings → Advanced & Troubleshooting → Fast email alerts** and import your `google-services.json` in one tap. See [SETUP.md](SETUP.md) and [PUSH.md](PUSH.md).

---

## What's New in 0.4

### Everyday User Experience
- **Plain-English 3-step Easy Setup:** Zero Firebase jargon on Home, clear guidance before Android's Notification Access dialog, and an Android 13+ Restricted Settings helper.
- **Chronological Inbox by default:** Open Inbox to see your swipeable transaction timeline immediately, with bank monogram badges, search clear icon, swipe-to-archive **Undo** snackbar, quick category chips, and an optional **Group by bank** toggle.
- **Readable Reports & Charts:** Six-month cash-flow chart uses clear month labels (`Dec 2026`) and a color legend (**Green = Received · Red = Spent**), alongside Today / Week / Month breakdowns, monthly budget tracking, recurring payment detection, bill reminders, and PDF / XLSX exports.
- **Clean Settings & Rules:** Optional Firebase push, extra email senders, history retention, and local diagnostics are tucked inside a collapsible **Advanced & Troubleshooting** card; Rules uses everyday wording (*Unclear or unverified emails*) and hides raw bank domains behind a **Show domains** toggle.
- **4-Language Parity (98 localized labels):** English, हिन्दी (Hindi), বাংলা (Bengali), and ꯃꯤꯇꯩꯂꯣꯟ (Manipuri) across UI, notifications, and offline payment speech, with Play AAB language splitting disabled (`enableSplit = false`) so the in-app switcher always works.
- **Updated About Page:** Expanded in-app **Settings → About** and [`docs/index.html`](docs/index.html) with version/build info, supported languages, Privacy Policy, Terms of Use, Updates & Source, and support contact.

### Security, Privacy & Reliability Hardening
- **100% Optional BYO Free-Tier Firebase:** Works completely locally by default, or lets users import their own `google-services.json` at runtime without rebuilding.
- **Strict Relay URL Allowlist:** Relay and merchant verification URLs are validated via `URI` to allow only clean HTTPS `*.cloudfunctions.net` or `*.run.app` endpoints (blocking arbitrary hosts, embedded credentials, IP literals, queries, fragments, and non-443 ports) before any Google ID token is ever sent.
- **Encrypted Local Vault & Unblocked Erase:** SQLCipher + Android Keystore AES-GCM encryption, `FLAG_SECURE` screenshot/recents blocking, cloud backup and device-transfer exclusions (`no_backup.xml`), off-main-thread erase with `FirebaseApp` teardown, and safe no-PIN fallback so users without a screen lock are never locked out of erasing local data or exporting.
- **Hardened Email Parser & Bounded I/O:** Explicit RFC 5322 `From` and topmost `mx.google.com;` DMARC organizational-domain alignment; 10 Indian bank templates (`SBI`, `HDFC`, `ICICI`, `Axis`, `PNB`, `Bank of Baroda`, `Canara`, `Union Bank`, `Kotak`, `Federal`); HTML `<head>`/`<style>`/`<script>` and stub handling; forwarded/reply, phishing, credit-limit, and foreign-currency defenses; bounded 256 KB JSON import / depth-32 parser and 2 MB Gmail response cap.
- **Faster Sync & Room v3:** Indexed Room schema v3 with automatic v1 → v2 → v3 migration, reactive `Flow` + `MailViewModel` rotation safety, bounded 4-thread chunked message fetching during 30-day backfill, and 429/5xx WorkManager retries.
- **Formula-Safe XLSX Exports:** Neutralizes leading `=`, `+`, `-`, `@` formula triggers in exported text cells alongside XML escaping and control-character stripping.
- **Android 16 Ready & Hardened Relay:** `compileSdk 36` / `targetSdk 36`, R8 minification + resource shrinking (`proguard-rules.pro`), AndroidX Credential Manager (`GetSignInWithGoogleOption`), default `firebase.json` deploying deny-all `firestore.rules` + TTL `firestore.indexes.json`, and hardened Cloud Functions HTTP status handling (`400`/`401`/`403`/`405`/`409`/`502`/`503`/`504`).

---

## Behaviour & Limits

- **Supported banks (provisional templates):** SBI, HDFC, ICICI, Axis, PNB, Bank of Baroda, Canara, Union Bank, Kotak, and Federal Bank. Real-world templates change over time; unsupported wording or missing DMARC authentication results may trigger a generic **Review** alert or be ignored.
- **Sync timing:** Scheduled WorkManager checks run every ~15 minutes (subject to Android battery optimization). Optional Gmail Notification Access or optional BYO Firebase cloud push triggers near-instant syncs.
- **OTPs & Clipboard:** Detected codes live only in RAM for at most 5 minutes (or the email's shorter expiry) and are never written to SQLite. Copied codes are flagged `IS_SENSITIVE` with best-effort 60-second clipboard clearing.
- **Privacy & Revocation:** Disconnect and erase removes all local history, preferences, and keys. Revoke Google access anytime at [myaccount.google.com/connections](https://myaccount.google.com/connections) and disable Notification Access in Android Settings. No bank passwords, UPI PINs, SMS permissions, or Accessibility Services are ever requested.

---

## Build & Verification

Requires **JDK 17**, **Android SDK 36**, **Node 22**, and **Python 3.12+**:

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug assembleInternal assembleRelease compileDebugAndroidTestKotlin
python3 checks/migration.py
python3 -m unittest discover -s checks -p "test_*.py" -v
npm ci --prefix relay && npm test --prefix relay
```

- **Build variants:**
  - `debug` — debuggable development APK.
  - `internal` — personal-test APK signed with the local debug key (`debuggable = false`).
  - `release` — R8-minified & resource-shrunk production build; reads `MAILALERT_KEYSTORE`, `MAILALERT_STORE_PASSWORD`, `MAILALERT_KEY_ALIAS`, and `MAILALERT_KEY_PASSWORD` from environment variables (`./gradlew bundleRelease` for Play Store AAB).
- **Automated coverage:** 52 Android JVM unit tests (10-bank corpus, parser safety, CloudConfig URL/JSON hardening, 4-language 98-key localization parity, speaker diagnostics, XLSX formula safety), Compose UI & Room migration `androidTest` suites, Room v3 schema check, 4 Python preflight tests, 9 Node relay tests, and GitHub Actions CI (`.github/workflows/ci.yml`).

See [SETUP.md](SETUP.md), [PRIVACY.md](PRIVACY.md), [TERMS.md](TERMS.md), [PUSH.md](PUSH.md), and [RELEASE.md](RELEASE.md) for detailed guides and release prerequisites.
