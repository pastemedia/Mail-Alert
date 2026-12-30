# MailAlert • Android 0.4 personal test build

**Author:** SB Luwang · **Publisher:** Omega Offset Printers · **Website:** [omegaoffsetprinters.in](https://omegaoffsetprinters.in) · **Contact:** Mail@omegaoffsetprinters.com

MailAlert turns selected incoming Gmail messages into Android notifications. It is an independent email reader, not a bank service. Never rely on an email alert as proof of payment. Verify the transaction in your bank app.

## Try it without Gmail

Install MailAlert-0.4.apk on Android 10 or later. Allow notifications, then tap ₹150 spent, OTP or +₹350. The examples are fictional and bypass filters. Tap the OTP notification to see the sample code. In Settings, open Android notification settings and enable popups for individual channels. Heads-up behaviour depends on Android, the phone manufacturer and Do Not Disturb.

## One-time Gmail setup for the supplied APK

A Google Cloud administrator must register this build. Google matches Android apps by package and signing certificate. No client secret or JSON file goes on the phone.

1. Create or select your own project in [Google Cloud](https://console.cloud.google.com/). Enable the [Gmail API](https://console.cloud.google.com/apis/library/gmail.googleapis.com).
2. In Google Auth Platform configure Branding and Audience. For personal testing use External, Testing and add your Gmail address as a test user. In Data Access add https://www.googleapis.com/auth/gmail.readonly. This restricted scope can read the whole mailbox. Google may require periodic reauthorisation of test users.
3. In Clients create an Android OAuth client. Use package app.mailalert and SHA-1 8A:16:24:FB:8B:DE:8D:99:6E:70:02:79:46:68:05:ED:55:48:12:B2 for this test APK only. A separately built APK must use its own signing SHA-1 from ./gradlew signingReport. Do not use the test certificate for public distribution.
4. On a device with Google Play services, tap Continue with Google and grant read-only access. Confirm the account and last sync time. Only mail received since connection is considered. Reconnect using Settings if access expires.
5. For quicker checks, enable notifications in Gmail for all relevant messages. In MailAlert Settings enable Check on Gmail notifications and grant Android notification access. This optional system permission is broad. The service checks the posting package only and never reads notification text. Android may restrict this setting for sideloaded apps. Manual refresh and periodic sync also work without it.
6. Ensure your bank sends transaction emails to that account. Use a new, known transaction to check the extracted amount against your actual email. Don't share real codes or full banking messages with anyone.

## What changed in 0.4

- **Easy non-technical setup & optional BYO free-tier Firebase**: Firebase is 100% optional — MailAlert works locally out of the box with zero cloud setup, and anyone can optionally import their own free-tier `google-services.json` (or paste keys) directly inside the app's **Easy Setup** / **Settings → Fast email alerts** screen without rebuilding the APK. See [SETUP.md](SETUP.md) for the plain-English walkthrough.
- Hardened email extraction and parsing: HTML `<head>`, `<style>`, `<script>` and comments are stripped before parsing; RFC 5322 `From` headers and Gmail `mx.google.com` DMARC organizational-domain alignment are validated explicitly; footer/disclaimer and URL stripping prevent common help/fraud-notice footers from dropping valid alerts; added template patterns across all ten listed banks.
- Added SQLite indexes on `Entry` (Room schema v3 with automatic v1 -> v2 -> v3 migration), reactive Room `Flow` queries, and `MailViewModel` so UI filters, tabs, exports and unlock state survive screen rotation without re-querying on every preference toggle. Local erase now runs off the main thread.
- Migrated optional push sign-in off deprecated `GoogleSignIn` to AndroidX Credential Manager + audience-scoped background ID tokens, capped Gmail pagination per sync with 429/5xx retry handling, added swipe-to-archive Undo snackbars, moved UI labels into Android `strings.xml` resources, and split `debug` (debuggable) from `internal` (`debuggable false`).
- Hardened the Firebase relay with strict request validation and distinct HTTP status codes (`400`/`401`/`403`/`405`/`409`/`502`/`503`/`504`), added Android instrumented vault/migration tests, and added GitHub Actions CI.

## What changed in 0.3

- This test APK can update the previous test build with the same signing certificate. Back up anything essential before upgrading. Transactions from 0.2 become Legacy entries. They remain visible but are excluded from totals until you review and save each one. The default retention is 180 days. A sync can remove older transactions. Change retention under Settings if needed.
- Open Inbox, select a bank and tap a transaction. Edit category, merchant, direction or amount. Use Ignored to exclude incorrect entries, or Refund to separate money returned from new income. Matching references, amounts and masked accounts link reversals to original debits. Pin, mark unread, swipe to archive or restore, or delete after device authentication.
- Reports shows today, rolling seven days, and this calendar month through today. The previous figure covers the preceding day, seven days or entire calendar month. Gross debits and refunds are separate. Net adds refunds back. The budget tracks gross spending across accounts. PDF columns may abbreviate long fields. XLSX includes full text and numeric INR values. Files are unencrypted. Choose a private location. Unlock when prompted.
- Set recurring monthly reminders for EMIs, cards and subscriptions. Android checks after 9 am local time, with last-day adjustment. An evening snapshot is optional. Estimates do not change a payment mandate or cancel a subscription at the provider.
- Settings adds Gmail accounts by the Google address already on your device. The first address is the cloud push identity. The other addresses share local notification triggers and scheduled sync. Clear local data to disconnect all. A 30-day import retrieves matching history without sending old alerts. Sender additions get review notices only. Cross-account deduplication requires matching bank, reference, direction, amount and masked account. Missing or reused references can defeat that heuristic.
- Notification retries store pointers to blocked messages, not codes. The app refetches these messages while eligible, checks notification channels and discards expired codes. Restoring permissions triggers a check. Scheduled or manual checks catch missed events. The OS can still suppress a posted alert. Replayed credits do not speak.
- Personal speech requires a recent credit with bank reference and account digits. Refunds are excluded. Android supplies offline voices and Bluetooth routing. The brief speech variants apply to English personal alerts. Merchant mode stays silent without the optional provider. Never accept an email as proof of payment.
- Pre-release privacy and terms drafts are in PRIVACY.md and TERMS.md. Read RELEASE.md for prerequisites and verification limits.

## Existing features

- The APK is a personal test build. To use real mail, complete the OAuth registration above once. For an owner-configured deployment see PUSH.md. The local database upgrades from schema version 1 to 2.
- New color-coded transaction notifications include direction, amount, bank and a shortcut to Gmail. Browser account selection may be necessary when several accounts are signed in. OTP notifications omit the code. Tap to reveal it securely. Shorter recognised validity windows are respected.
- Settings covers notification phrases in English, Hindi, Manipuri and Bengali. Navigation and selected controls are translated. Some screens, instructions and parser templates remain English. Translations are drafts pending native-speaker review.
- Turn on Payment speaker and try the ₹350 sample while unlocked in normal sound mode. Speech uses Android's installed offline voices, with English fallback. Real announcements require a permitted credit notification no older than two minutes. Everyone nearby can hear the amount. Verify in the bank app before handing over goods.
- Unusual debit alerts flag a repeat to the same merchant within two minutes, a third debit within five minutes, or a debit of at least ₹1,000 and five times the recent median with five prior observations. Signals are estimates scoped to bank and masked account. They do not certify fraud or block transfers.
- Home shows possible weekly or monthly payments based on three matching merchant, account and amount observations. Predicted dates are estimates. Enable Evening report for a daily summary of locally recognised emails after 8 pm. Android scheduling may delay or skip a report. It is a snapshot at the time of delivery.
- The template tests include adaptations of three historical ICICI and SBI email previews with synthetic identifiers and values. Full-message authentication and format coverage across all ten banks have not been validated.

## Behaviour and limits

- Several Google accounts and multiple bank accounts. The Rules screen lists candidate sender domains for ten banks. Domain coverage and the shared English parser are provisional. Real bank templates still need redacted validation. Unsupported languages, senders, missing authentication results, changing templates or delayed mail may cause missed or generic alerts. A DMARC match is a heuristic, not a bank guarantee.
- Scheduled WorkManager checks have a minimum 15-minute interval and can be delayed by power saving. The Gmail notification trigger is best effort. Codes older than five minutes are suppressed. The bank may expire them earlier. No cloud push service is deployed.
- Codes are held in process memory and shown after tapping the notification. Reopening after Android kills the process requires checking Gmail. The app marks copied codes sensitive and tries to clear an unchanged clipboard after 60 seconds. Android may block background access. Clear it yourself if needed.
- Account email, rules and sync times are in private preferences. Transaction summaries and message IDs are in SQLCipher with a Keystore-wrapped key. Raw messages and codes are not stored in the database. Bank and amount filters suppress notifications only. Today totals are based on recognised emails, not a reconciled bank statement. History uses the local date of mail receipt.
- Disconnect and erase removes local data and cancels work. Also revoke access at https://myaccount.google.com/connections and remove Android notification access. No bank passwords, UPI PINs, SMS permissions or accessibility service are required.

## Build and verification

Use JDK 17, SDK 35, Build Tools 35.0.0, Android platform tools and the included Gradle wrapper. Open this folder in Android Studio or run:

    ./gradlew testDebugUnitTest lintDebug assembleDebug assembleInternal compileDebugAndroidTestKotlin
    ./gradlew signingReport

The `debug` variant is debuggable for local development. The `internal` personal-test variant uses the local Android debug signing key with `debuggable false`. The archive excludes private keys. Use a separate durable signing key for production (`bundleRelease`). Before public distribution complete Google verification, privacy disclosures and applicable security review.

## Device acceptance checklist

- Check fresh install, permission denial, channel sound/vibration and hidden content on a secure lock screen. Check biometric lock on background and return.
- Confirm no old emails trigger on first sync. Check manual, scheduled and notification-triggered sync against the same message, two real equal-amount payments with distinct references, airplane mode recovery, restart and revoked OAuth.
- Compare ₹1, ₹10, ₹499, ₹500 and ₹501, credit, debit, failed, refund, reversal and OTP results against redacted messages. Measure retrieval-to-alert and end-to-end latency separately. Target under two seconds after retrieval and at least 98% classification on representative supported templates. Neither target has been established.
- Test on Samsung, Xiaomi, OnePlus, Vivo and Pixel devices before wider use. Check clipboard expiry and code dismissal under process death. Verify local deletion and Google grant revocation independently.
