# MailAlert • OAuth registration and review packet

## Identity and project

Use a dedicated, publisher-owned Google project shared by Gmail API, Android OAuth, the Web OAuth client for the relay, Firebase, Pub/Sub and Cloud Functions. Use External / Testing for a consumer pilot. Add only authorised test users. Separate testing from any public distribution. Do not register a debug certificate as the production app signing identity.

| Field | Value |
|---|---|
| Product | MailAlert |
| Author | SB Luwang |
| Publisher | Omega Offset Printers |
| Website / Domain | https://omegaoffsetprinters.in (`omegaoffsetprinters.in`) |
| Support & Privacy Contact | Mail@omegaoffsetprinters.com |
| Android package | app.mailalert |
| Existing test APK certificate SHA-1 | 8A:16:24:FB:8B:DE:8D:99:6E:70:02:79:46:68:05:ED:55:48:12:B2 |
| Existing test APK certificate SHA-256 | 81:DF:DF:0F:9B:5F:56:49:5F:83:A8:AD:B5:80:08:E9:C5:7F:63:17:BD:5D:63:10:CF:EF:5F:56:38:06:16:6D |
| Restricted Gmail scope | https://www.googleapis.com/auth/gmail.readonly |
| Additional identity for optional relay | Google ID token with verified email and Web client audience |
| Production certificate | Obtain from Play App Signing for the exact store package |
| Pending verification items | Verified domain ownership for `omegaoffsetprinters.in`, hosted homepage/privacy/terms URLs, and dedicated review test account |

Confirm the Play package is available before the initial upload. The Android app uses native Google authorisation. Never put a web client secret in an APK. Re-register each independently signed variant.

## Proposed scope justification

MailAlert helps people notice time-sensitive email on their own Android devices. It searches for transaction and verification messages, reads sender authentication results, and extracts amounts, transaction status, references and short-lived verification codes from plain text or HTML. Subject lines and metadata alone cannot establish these facts. A metadata-only scope also cannot support the required Gmail search queries. The app does not send, delete or modify Gmail messages. Users can turn off notifications, remove local records and revoke authorisation.

The app uses a read-only scope that can read the entire mailbox. It targets matches by query but unrelated emails can match. Matching messages are processed locally. Selected transaction details and Gmail identifiers are retained in encrypted local storage. Detected codes stay in memory and can be copied to the system clipboard. User-initiated statement exports are unencrypted. Speech and notifications can reveal amounts.

Optional push sends mailbox address and change metadata through Gmail watch and Pub/Sub. The relay authenticates registrations with a Google ID token and stores a hashed address, FCM device token and expiration. Only a wake-up event returns through FCM. The relay does not need a Gmail access token. If enabled, merchant mode separately sends an email-derived payment ID, reference and amount for provider verification. Identify all processors and data transfers in the final submission and assess Google Limited Use compliance before enabling merchant mode.

## Evidence required before requesting public verification

1. Confirm that Google permits this specific use of restricted Gmail data. Determine whether an external security assessment is required for the actual server data flow. Do not claim a local-only exemption for push or merchant services.
2. Verify domain ownership and publish a consistent product homepage, privacy notice and terms with the actual operator's contacts. Remove draft language after review.
3. Record the consent flow from a clean install, show the app name, OAuth project and requested scopes, then demonstrate each use with synthetic messages in a dedicated account. Show recovery, disconnect, local deletion and revocation. Exclude personal mail, live OTPs and secrets from the video.
4. Attach the requested evidence and any applicable assessment. Record Google's decision. Test-mode consent and project creation do not establish public approval.
