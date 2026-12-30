# MailAlert 0.3 privacy notice · pre-release draft

The publisher must add the operator's legal identity, grievance contact, policy URL, effective date, authorised processors and applicable jurisdiction after review of the actual deployment.

## What the app reads

Connecting a Google account grants read-only access to Gmail. Google does not offer a read scope limited to bank alerts. MailAlert searches for candidate sender domains, user-selected addresses and verification phrases. It retrieves matching messages, including headers and contents, and checks them on your phone. Queries may match unrelated mail. MailAlert does not send, delete or mark email as read.

Optional Android notification access lets the system deliver notifications from all apps to the listener. MailAlert checks only whether Gmail posted one. It uses that event to request a sync. You can disable this in Android Settings. Without fast delivery, scheduled sync can take 15 minutes or longer.

## Storage and choices

- The encrypted local database contains extracted transaction details, source mailboxes, Gmail identifiers, alert status and reminder information. Android Keystore protects the database key. Mailbox names, additional sender addresses, settings, budget, timestamps and diagnostic counters are stored in private Android preferences. Backup and transfer exclusions are requested from Android.
- Transactions default to 180 days. Choose 30, 90, 180 or 365 days in Settings. Cleanup runs on successful sync. Older history can be deleted at the next sync. Message deduplication records are retained for about 31 days. Unposted alerts retain message references for at most a day of retries, with shorter OTP eligibility. Expired references are cleaned during sync. Reminders persist until removed.
- The app keeps detected codes in memory for at most five minutes of normal operation. It checks expiry before display and copying. Clipboard cleanup after a minute is best effort because Android restricts background clipboard access. Your keyboard or clipboard manager may keep copied data. Never share an OTP.
- Notifications may be visible to other authorised notification listeners. Amounts can be heard by people nearby if you enable speech. Speech uses the installed Android engine with an offline voice. Android controls audio routing.
- Reports are unencrypted PDF or Excel files saved to your chosen destination. You control those copies. A selected cloud provider may receive the file. Deleting MailAlert does not delete exports.
- Local diagnostic counters track last delivery delay, waiting notifications and uncaught exceptions. They contain no raw messages. The app does not upload crash reports or use advertising SDKs.

## Optional cloud services

Cloud push uses Google identity, Gmail watch, Pub/Sub, Firebase messaging and an operator relay. The relay receives your address and mailbox change metadata. It keeps a hash of the address and a device token for up to eight days of eligibility per registration. An address hash remains personal data. Physical cleanup depends on Firestore TTL. Push does not forward email bodies or codes. Disabling it requests removal online and immediately stops local handling. Gmail watches expire separately.

If configured and enabled, merchant mode sends the Google identity token, payment identifier, reference and amount to the operator's verification endpoint for a Razorpay lookup. The endpoint stores a short-lived payment identifier to prevent repeat announcements. The app cannot move funds. Processor logging, hosting locations and retention must be confirmed by the operator before launch.

## Access and deletion

Review, correct and delete individual entries in Inbox. Disconnect and erase clears local accounts, history and preferences after device authentication. A working device credential or enrolled biometric is required. Android app storage can also be cleared through system settings. Remove the Google grant at https://myaccount.google.com/connections and revoke Android notification access separately. Remove your own statement exports. For server-side requests use the publisher's verified privacy contact once published.

Use of Google user data is limited to requested user-facing features. The publisher must validate compliance with the Google API Services User Data Policy, including Limited Use, before offering the service.
