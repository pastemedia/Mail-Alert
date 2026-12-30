# MailAlert 0.4 • release assessment

**Decision — internal testing only.** The `internal` test APK uses the existing Android debug certificate and disables debugging (`debug` remains debuggable for IDE use). It is unsuitable for production or merchant settlement decisions. Never distribute the private debug key. The APK runs local samples without Google credentials. Real Gmail access requires registering the application signing certificate and obtaining consent. Cloud and merchant features require a separately configured build.

## Audit response

| Area | Change | Evidence still needed |
|---|---|---|
| False payments | Match amount to completion wording across all ten bank templates (`BankCorpusTest`), including VPA/`Info: UPI` extraction and credit-card spend patterns. Strip HTML `<head>`/`<style>`/`<script>`, HTML-only plain-text stubs, footers and URLs before stop-word checks. Exclude credit limits, demote foreign-currency and forwarded/replied threads to `Review`. Validate RFC 5322 `From` and DMARC organizational-domain alignment. | Representative, redacted subject and body pairs from each bank in production mail |
| Lost notification | Retain an encrypted pointer and retry while eligible. Cap Gmail pagination per sync with 429/5xx retry handling. Use expedited work where available, Gmail triggers, live sync progress bar, delayed reconciliation and periodic sync. | On-device permission, channel, idle, offline and power-management tests. NotificationManager accepting a post does not prove display. |
| Security & lifecycle | Authenticated off-main-thread erase with `FirebaseApp` teardown and safe no-PIN fallback, `MailViewModel` + reactive Room Flows with v3 SQLite indexes, rotation-safe unlock and formula-safe XLSX export, AndroidX Credential Manager (`GetSignInWithGoogleOption`) + audience-scoped background ID tokens, strict `*.cloudfunctions.net`/`*.run.app` relay URL allowlist, bounded 256 KB JSON & 2 MB Gmail IO, R8 minification & resource shrinking (`proguard-rules.pro`), API 36 (`targetSdk 36`), default `firebase.json` Firestore rules/TTL deployment, hardened relay status codes | Independent security assessment, real hardware testing, processor contracts and Google restricted-scope review |
| Account management | Multiple mailboxes on one device, one shared encrypted ledger, primary-only cloud push, 100% optional runtime BYO free-tier Firebase (`google-services.json` 1-tap import), bounded 4-thread chunked 30-day import, bank filters, review-only senders | Multi-account authorisation testing. Active account switching is dependent on Google Play services. |
| Merchant | Optional single-owner Razorpay capture lookup with `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`, and distinct `400`/`401`/`403`/`405`/`409`/`502`/`503`/`504` responses. No announcement for a missing match. | Authorised provider integration, payout reconciliation and real-world reversal and refund testing |
| Languages & UI | 98-key English, Hindi, Bengali and Manipuri Android `strings.xml` parity (`LocalizationTest`), Play AAB `enableSplit = false`, chronological Inbox with optional Group by bank, 6-month `MMM yyyy` chart legend, collapsible Advanced & Troubleshooting, zero-jargon Easy Setup wizard, expanded About panel, bank monogram badges, quick category chips, TalkBack semantics, Speaker mute/DND diagnostics, swipe-to-archive Undo snackbar | Native-speaker translation review, large text, TalkBack and visual multi-OEM device tests |
| Diagnostics, CI & Web | Local crash count, sync state, blocked count, redacted error codes, plain-English Privacy checklist; GitHub Actions CI covering R8 release + Compose UI & vault instrumented tests; publish-ready `docs/` HTML pages for `omegaoffsetprinters.in` | Fleet-level crash and delivery monitoring with consent, redaction and a retention policy. No remote telemetry deployed. |

## Reproduce local checks

Use JDK 17, Android API 36, Node 22 and Python 3.

    ./gradlew testDebugUnitTest lintDebug assembleDebug assembleInternal assembleRelease compileDebugAndroidTestKotlin
    python3 checks/migration.py
    python3 -m unittest discover -s checks -p "test_*.py" -v
    npm ci --prefix relay
    npm test --prefix relay

The migration check compares v1 -> v2 -> v3 SQLite table and index definitions with generated Room definitions; on-device SQLCipher/Keystore, Room migration, and Compose UI tests live in `app/src/androidTest/`. Unit tests cover 52 JVM assertions across ten-bank templates, foreign-currency/forwarded/HTML-stub edge cases, 4-language parity, speaker diagnostics, formula-safe OOXML export, bounded IO, runtime Firebase config + URL allowlist, and mocked cloud endpoints. The sender-domain list does not imply certification by any bank.

## Required before release

1. Operator details are populated (**Author:** SB Luwang, **Publisher:** Omega Offset Printers, **Website:** https://omegaoffsetprinters.in, **Contact:** Mail@omegaoffsetprinters.com). Host the finalised privacy notice and terms on `omegaoffsetprinters.in`, complete Play Data Safety, permission disclosures and any financial-app declarations applicable to the actual product, and review Indian privacy, consumer and payments rules with qualified counsel.
2. Configure Gmail OAuth, app identity and consent as in README.md. Complete applicable Google verification and assessment. Follow PUSH.md to configure the relay, restrict access, set TTL, review permissions and monitor spend. Enable only authorised merchant integrations. Never put production credentials in the repository.
3. Use a dedicated upload key under the operator's control. The release Gradle configuration reads MAILALERT_KEYSTORE (absolute path), MAILALERT_KEY_ALIAS, MAILALERT_STORE_PASSWORD and MAILALERT_KEY_PASSWORD from the build environment. Run ./gradlew bundleRelease in secured CI. Verify the bundle signature. Register the Play app signing certificate for installed clients. Check target SDK and policy requirements on the actual submission date.
4. Test installation and migration on Android 10 through current Android versions with Samsung, Xiaomi, OnePlus, Vivo and Pixel devices. Check notification channel denial, listener revoked, offline recovery, Gmail labels, delayed search indexing, battery saver, force-stop, time changes, duplicate pushes, account removal, expired OTP, device lock, multi-window, no voice, Bluetooth routing and export permissions.
5. Independently label held-out authentic data across supported banks. Report missed transactions, false payments, direction, paise, reference and sender-validation errors separately. Target at least 99% correct on representative data and zero false payment confirmations on the negative safety set. Treat a new false payment as a release blocker. Synthetic tests cannot establish field accuracy.
6. Measure Gmail arrival to actual heads-up display, including p50/p95, with screen recordings on consenting devices. Target p95 at most five seconds on normal connections. Measure onboarding under a minute with new users. Report missed alerts separately from latency. Verify email timestamps and handset clock synchronisation.
7. Conduct an internal pilot before any public rollout. Pause rollout on a false payment announcement, leaked data, skipped migration, material increase in misses or crashes. Disable affected cloud endpoints and use a forward-fix build with a higher version code. Do not downgrade the encrypted database.

## Limitations for evaluators

Email cannot replace independently confirmed settlement. Some valid emails will be suppressed by conservative wording checks. Cross-account deduplication cannot reliably identify payments without a reference. Old mail may arrive late, apps may be suspended and an email may never be sent. The app cannot guarantee instantaneous alerts or reliable background clipboard removal. The bank template collection is incomplete. Google, Firebase and payment provider deployments and marketplace submission have not been performed.
