# Privacy Policy for MailAlert

- **App Name:** MailAlert (Package ID: `app.mailalert`)
- **Author:** SB Luwang
- **Publisher / Data Fiduciary:** Omega Offset Printers
- **Website:** https://omegaoffsetprinters.in
- **Privacy, Support & Grievance Contact:** Mail@omegaoffsetprinters.com
- **Live Policy URL:** https://pastemedia.github.io/Mail-Alert/privacy.html
- **Effective Date:** January 2, 2027

Omega Offset Printers ("we", "us", or "our") built **MailAlert** (`app.mailalert`) as a private, on-device Android reader for bank transaction emails and verification codes (OTPs). This Privacy Policy explains what data MailAlert accesses, how it is processed and protected, when optional cloud features transmit metadata, and how you can delete your data at any time.

## 1. Data MailAlert Accesses & Why

- **Read-Only Gmail Access (`https://www.googleapis.com/auth/gmail.readonly`):** When you connect a Google account, MailAlert searches your inbox for emails from supported bank domains, any additional sender addresses you explicitly add, and OTP verification phrases. Matching messages are fetched and parsed **locally on your Android device** to display transaction notifications, OTP alerts, inbox history, and spending reports. MailAlert never sends, modifies, marks as read, or deletes any email in your Gmail account.
- **Optional Android Notification Access (`BIND_NOTIFICATION_LISTENER_SERVICE`):** If you choose to enable faster local alerts, Android delivers notification events to MailAlert's listener service. MailAlert inspects **only the posting app package name** (`com.google.android.gm`) to trigger an immediate local Gmail sync instead of waiting ~15 minutes. MailAlert never reads, logs, stores, or transmits the title, body, or contents of notifications from Gmail or any other app.
- **Optional Device Lock / Biometrics (`USE_BIOMETRIC`):** Used strictly through Android's system authentication prompt to lock or unlock your local history. MailAlert never accesses, receives, or stores biometric templates or PINs.
- **Optional Offline Payment Speech:** If enabled, MailAlert uses Android's installed offline text-to-speech engine to announce recent incoming credits locally on your device. No speech audio is recorded or uploaded.

**Permissions & Data MailAlert Never Collects:** MailAlert does **not** request SMS permissions (`READ_SMS` / `RECEIVE_SMS`), Accessibility Services, Contacts, Location, Camera, Microphone, bank passwords, or UPI PINs. MailAlert contains **zero advertising SDKs**, zero third-party trackers, and does not upload analytics or crash telemetry.

## 2. On-Device Storage, Retention & Security

- **Encrypted Local Database:** Extracted transaction summaries (bank name, direction, amount, masked last-4 account digits, payment method, merchant/party, reference ID, timestamp, category, and connected mailbox email) and bill reminders are stored exclusively on your device in a **SQLCipher AES-256** encrypted SQLite database whose key is wrapped by **Android Keystore (AES-GCM)**.
- **Screen & Backup Protection:** Screenshots and recent-apps thumbnails are blocked (`FLAG_SECURE`). Android cloud backup and device-to-device transfer are explicitly disabled (`allowBackup="false"` and `dataExtractionRules`). All network traffic requires HTTPS/TLS (`usesCleartextTraffic="false"`).
- **OTPs Never Written to Disk:** Detected verification codes are kept strictly in volatile process memory (RAM) for at most **5 minutes** (or the email's shorter expiry window) and are never stored in SQLite or logs. When you tap *Copy code*, Android's `IS_SENSITIVE` clipboard flag is set and MailAlert attempts best-effort clipboard clearing after 60 seconds.
- **Retention Controls:** Transaction history defaults to **180 days** (configurable to 30, 90, 180, or 365 days in Settings) and older entries are automatically purged during sync. Deduplication message IDs are pruned after ~31 days; retry pointers expire within 24 hours (shorter for OTPs).
- **Local Preferences & Diagnostics:** Connected email addresses, filter rules, language preference, budget, and non-content local counters (last sync timestamp, delivery delay, blocked notification count, local uncaught crash count, and short status codes) are stored in private on-device `SharedPreferences` and never uploaded.
- **User-Initiated Exports:** When you export a PDF or Excel (`.xlsx`) statement, the file is saved unencrypted to the folder or provider you pick. You are solely responsible for safeguarding exported files.

## 3. Optional Cloud Services (BYO Firebase & Merchant Verification)

MailAlert works **100% locally without Firebase or any external server**. You only use cloud features if you explicitly configure and enable them inside **Settings → Advanced & Troubleshooting**:

- **Optional Cloud Push (Bring-Your-Own Firebase):** If you import your own Firebase project (`google-services.json`) and enable cloud push, MailAlert verifies your Google identity via a Google ID token and sends only your Firebase Cloud Messaging (FCM) device token to a validated HTTPS Google Cloud Functions (`*.cloudfunctions.net`) or Cloud Run (`*.run.app`) relay endpoint. The relay stores only a **SHA-256 hash** of your verified email address, your FCM device token, and an **8-day automatic expiry (TTL)** timestamp so Gmail watch pings can wake up your device. **No Gmail OAuth access tokens, email bodies, amounts, or OTPs are ever sent to the relay.**
- **Optional Merchant Verification Mode:** If configured and enabled by a merchant, MailAlert sends the Google ID token, payment ID, UPI reference number (RRN), and amount to the configured HTTPS verification endpoint solely to confirm whether Razorpay shows the payment as captured. A 24-hour TTL deduplication record prevents repeat announcements. MailAlert cannot initiate, capture, or refund payments.

## 4. Data Sharing & Third-Party Services

We do **not** sell, rent, trade, or share your personal or financial data with advertisers, data brokers, or marketing networks. Data is transmitted solely as necessary to provide features you enable:

- **Google LLC (Gmail API & Google Identity):** Used directly from your device to authenticate your account and read matching Gmail messages.
- **Optional User-Configured Cloud Relay / Firebase:** Used only if you explicitly enable cloud push or merchant verification.

## 5. Google API Services User Data Policy (Limited Use)

MailAlert's use and transfer to any other app of information received from Google APIs will adhere to the [Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy), including the Limited Use requirements.

Specifically, Gmail data accessed by MailAlert is used exclusively to provide user-facing notification, history, and reporting features on your device. We do **not** use Google Workspace or Gmail data to serve advertisements, sell data to third parties, or develop, improve, or train generalized artificial intelligence (AI) or machine learning (ML) models.

## 6. Data Deletion, Revocation & Your Privacy Rights

- **Delete Individual Entries:** Open **Inbox**, tap any transaction, and tap **Delete**.
- **Delete All Local Data (In-App):** Open **Settings → Privacy → Disconnect and erase local data**. This immediately deletes your encrypted database, Keystore encryption key, preferences, pending notifications, and in-memory codes, cancels background jobs, and unregisters optional push delivery.
- **Revoke Google Access:** Remove MailAlert anytime at https://myaccount.google.com/connections.
- **Revoke Notification Access:** Turn off MailAlert under **Android Settings → Notification access**.
- **Deletion Requests by Email:** Email Mail@omegaoffsetprinters.com with the subject *"MailAlert Data Deletion Request"*. We respond within 7 business days (and optional relay routes automatically expire via Firestore TTL within 8 days).

## 7. Children's Privacy

MailAlert is designed for adults managing personal or business bank email alerts and is not directed to children under 13 years of age (or under 18 without parental/guardian consent where required by applicable Indian law). We do not knowingly collect personal information from children.

## 8. Changes to This Privacy Policy

We may update this Privacy Policy from time to time to reflect app improvements or legal requirements. Any changes will be posted on this page with an updated **Effective Date**.

## 9. Contact & Grievance Officer

For privacy questions, data deletion requests, or grievances under applicable law (including India's Digital Personal Data Protection Act, 2023), contact:

- **Grievance & Privacy Contact:** SB Luwang
- **Publisher / Data Fiduciary:** Omega Offset Printers
- **Website:** https://omegaoffsetprinters.in
- **Email:** Mail@omegaoffsetprinters.com
