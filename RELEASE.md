# MailAlert 0.3 • release assessment

**Decision — internal testing only.** The test APK uses the existing Android debug certificate and disables debugging. It is unsuitable for production or merchant settlement decisions. Never distribute the private debug key. The APK runs local samples without Google credentials. Real Gmail access requires registering the application signing certificate and obtaining consent. Cloud and merchant features require a separately configured build.

## Audit response

| Area | Change | Evidence still needed |
|---|---|---|
| False payments | Match amount to completion wording. Reject cancellation, requests, fraud prompts, negation and uncertain status. Keep refunds separate and flag older history for review. | Representative, redacted subject and body pairs from each bank, including forwarded mail, changed formats and multiple currencies |
| Lost notification | Retain an encrypted pointer and retry while eligible. Use expedited work where available, Gmail triggers, a delayed reconciliation and periodic sync. | On-device permission, channel, idle, offline and power-management tests. NotificationManager accepting a post does not prove display. |
| Security | Authenticated erase and export, device lock, storage limits, masked numbers, duplicate controls, optional push removal, private notification content, clipboard cleanup when foreground access returns | Independent security assessment, real hardware testing, processor contracts and Google restricted-scope review |
| Account management | Multiple mailboxes on one device, one shared encrypted ledger, primary-only cloud push, 30-day import, bank filters, review-only senders | Multi-account authorisation testing. Active account switching is dependent on Google Play services. |
| Merchant | Optional single-owner Razorpay capture lookup. No announcement for a missing match. | Authorised provider integration, payout reconciliation and real-world reversal and refund testing |
| Languages | English, Hindi, Bengali and Manipuri notification phrases, navigation and selected labels, system night mode | Finish untranslated explanatory copy, native-speaker review, large text, TalkBack and visual device tests |
| Diagnostics | Local crash count, sync state, blocked count and last posting delay | Fleet-level crash and delivery monitoring with consent, redaction and a retention policy. No remote telemetry deployed. |

## Reproduce local checks

Use JDK 17, Android API 35 and Build Tools 35.0.0, Node 22 and Python 3.

    ./gradlew testDebugUnitTest assembleDebug
    ./gradlew lintDebug
    python3 checks/migration.py
    npm ci --prefix relay
    npm test --prefix relay

The migration check compares SQLite schema and data with generated Room definitions. It does not exercise Android Keystore or SQLCipher on a phone. Tests use synthetic amounts, three previously adapted historical templates and mocked cloud endpoints. The sender-domain list does not imply certification by any bank.

## Required before release

1. Name the legal operator, support contact and grievance channel. Finalise and publish the privacy notice and terms after review. Complete Play Data Safety, permission disclosures and any financial-app declarations applicable to the actual product. Review Indian privacy, consumer and payments rules with qualified counsel.
2. Configure Gmail OAuth, app identity and consent as in README.md. Complete applicable Google verification and assessment. Follow PUSH.md to configure the relay, restrict access, set TTL, review permissions and monitor spend. Enable only authorised merchant integrations. Never put production credentials in the repository.
3. Use a dedicated upload key under the operator's control. The release Gradle configuration reads MAILALERT_KEYSTORE (absolute path), MAILALERT_KEY_ALIAS, MAILALERT_STORE_PASSWORD and MAILALERT_KEY_PASSWORD from the build environment. Run ./gradlew bundleRelease in secured CI. Verify the bundle signature. Register the Play app signing certificate for installed clients. Check target SDK and policy requirements on the actual submission date.
4. Test installation and migration on Android 10 through current Android versions with Samsung, Xiaomi, OnePlus, Vivo and Pixel devices. Check notification channel denial, listener revoked, offline recovery, Gmail labels, delayed search indexing, battery saver, force-stop, time changes, duplicate pushes, account removal, expired OTP, device lock, multi-window, no voice, Bluetooth routing and export permissions.
5. Independently label held-out authentic data across supported banks. Report missed transactions, false payments, direction, paise, reference and sender-validation errors separately. Target at least 99% correct on representative data and zero false payment confirmations on the negative safety set. Treat a new false payment as a release blocker. Synthetic tests cannot establish field accuracy.
6. Measure Gmail arrival to actual heads-up display, including p50/p95, with screen recordings on consenting devices. Target p95 at most five seconds on normal connections. Measure onboarding under a minute with new users. Report missed alerts separately from latency. Verify email timestamps and handset clock synchronisation.
7. Conduct an internal pilot before any public rollout. Pause rollout on a false payment announcement, leaked data, skipped migration, material increase in misses or crashes. Disable affected cloud endpoints and use a forward-fix build with a higher version code. Do not downgrade the encrypted database.

## Limitations for evaluators

Email cannot replace independently confirmed settlement. Some valid emails will be suppressed by conservative wording checks. Cross-account deduplication cannot reliably identify payments without a reference. Old mail may arrive late, apps may be suspended and an email may never be sent. The app cannot guarantee instantaneous alerts or reliable background clipboard removal. The bank template collection is incomplete. Google, Firebase and payment provider deployments and marketplace submission have not been performed.
