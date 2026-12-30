# Fast delivery setup for the app owner

The bundled APK uses local Gmail notification triggers and scheduled sync. Live cloud push requires an owner-configured build and a Google Cloud project. Users of that build do not create a cloud project. They tap Continue with Google, grant Gmail access, and optionally enable push with their Google account.

## Architecture

Gmail users.watch sends an inbox-change event to Pub/Sub. A Firebase function maps a hash of the mailbox address to one FCM device token and sends only an event named mail. Android schedules a Gmail API check, expedited on Android 12+ when quota permits. Periodic checks recover missing signals. FCM prioritisation, phone battery policies and Gmail indexing may delay alerts. No latency guarantee is implied.

Google validates read-only mailbox access on the phone. A separate Google ID token proves account ownership at registration. The server receives account identity and mailbox change metadata, including the mailbox address and history ID. It receives no Gmail access token, message content, amount or code. A hashed address is pseudonymous. Protect access to both the registry and Pub/Sub.

## Deploy in a dedicated project

1. Use the same project for the Gmail API, Firebase Android app, OAuth clients, Pub/Sub, Firestore and Firebase Cloud Messaging. Register the Android signing SHA-1 for app.mailalert. Add a Web OAuth client for the relay audience. Keep all service account credentials off the phone. Google consent-screen configuration and test-user instructions are in README.md.
2. Use a billing-enabled Firebase project with Google Cloud Functions, Eventarc, Pub/Sub, FCM HTTP v1 and Firestore enabled. Create the default Firestore database in production mode. Deny direct client access to mailalertDevices and enable a TTL policy on its expires timestamp. The route stops working at expiry even if physical deletion is delayed. Use a least-privilege runtime identity with Firestore data access and permission to send FCM messages. Set cost limits and monitoring appropriate to your environment.
3. With the Firebase CLI, gcloud and Node 22 installed, configure the project and create the topic. Substitute your project ID and web client ID.

    export PROJECT=YOUR_PROJECT_ID
    gcloud pubsub topics create mailalert --project="$PROJECT"
    gcloud pubsub topics add-iam-policy-binding mailalert --project="$PROJECT" --member=serviceAccount:gmail-api-push@system.gserviceaccount.com --role=roles/pubsub.publisher
    npm ci --prefix relay
    npm test --prefix relay
    firebase deploy --only functions:register,functions:notify --project "$PROJECT"

Supply WEB_CLIENT when prompted. For the alerts-only configuration, only register should be reachable by the app over HTTPS. It verifies the bearer ID token and rejects unverified email claims. Keep notify restricted to its event trigger. The relay uses asia-south1. Verify service policies and enable abuse controls before distribution.

4. Add the following public app identifiers to the developer's Gradle user properties. Copy the Firebase values from the Android app registration and the register URL from deployment. Never put private keys or OAuth secrets in the APK.

    MAILALERT_PROJECT_ID=YOUR_PROJECT_ID
    MAILALERT_APP_ID=YOUR_FIREBASE_MOBILESDK_APP_ID
    MAILALERT_API_KEY=YOUR_ANDROID_FIREBASE_API_KEY
    MAILALERT_SENDER_ID=YOUR_NUMERIC_PROJECT_NUMBER
    MAILALERT_WEB_CLIENT=YOUR_WEB_CLIENT_ID.apps.googleusercontent.com
    MAILALERT_RELAY_URL=https://YOUR_REGISTER_FUNCTION_URL

5. Run ./gradlew testDebugUnitTest lintDebug assembleDebug. Register the resulting signing certificate. For public release use a durable release key, Google restricted-scope verification, privacy review and Play policy checks. Production signing uses the environment settings documented in RELEASE.md.

## Acceptance checks

- Connect the registered Gmail account, enable push in Settings and check for the watch expiry time. A watch should refresh during scheduled sync when fewer than two days remain. A second phone replaces the first phone's route for that address.
- Turn off the optional Gmail listener for the push test. Send an ordinary test email to trigger a mailbox check and compare the last sync time. Validate alert delivery with a genuine new transaction email. Measure timestamps without logging email content or identifiers.
- Verify disabled permissions, offline recovery, revoked grants, delayed or duplicate events and expired watches. A failed watch shows a retry option. Expired or missing routes are dropped. Events older than two minutes are ignored.
- Disabling push cancels renewals, attempts authenticated removal of the matching route, requests FCM token deletion and locally ignores later signals. Disconnect offline or process termination can interrupt remote cleanup. It does not immediately remove the Gmail watch. Watches expire automatically, normally within seven days. Registry routes expire after eight days from registration. For immediate server deletion the operator can remove the mailbox's SHA-256 document in mailalertDevices. Disconnect also clears local state. Revoke the Google grant separately.
- Only routing logic and local function loading were tested here. No live cloud deployment, remote database, billing change or external mail delivery was performed.


## Optional merchant lookup

This is a single-merchant integration choice. It requires an authorised live Razorpay account and performs a read-only payment lookup. Do not supply live credentials in chat, Gradle, the APK or source control. Use the Firebase CLI secrets prompts in the deployment environment.

    firebase functions:secrets:set MERCHANT_EMAIL --project "$PROJECT"
    firebase functions:secrets:set RAZORPAY_ID --project "$PROJECT"
    firebase functions:secrets:set RAZORPAY_SECRET --project "$PROJECT"
    firebase deploy --only functions:verifyPayment --project "$PROJECT"

Use the verified Google address that owns the merchant integration. Set a TTL on mailalertCaptures.expires and deny direct client access. Set MAILALERT_VERIFY_URL to the HTTPS endpoint in Gradle user properties before building. Configure push and sign in on the primary account for the Google ID token. Obtain appropriate consent for sharing payment identifiers, amounts and references before enabling this feature.

In Settings enable the speaker and merchant mode. Only recent primary-account credits containing a Razorpay payment ID and a 12-digit UPI reference can trigger verification. Most bank emails do not contain both. The relay checks the authorised Google email, provider payment ID, INR amount, UPI RRN, capture status, no refunded amount and a two-minute creation window. A Firestore create prevents a second confirmation. On any mismatch, unavailable identity, offline state or failed lookup the device stays silent. This is not a general UPI soundbox. Capture does not establish settlement. The provider code has only been exercised against mock responses. Do not enable for paying customers before a controlled integration and security review.


## Dedicated project safeguards

The default Firebase configuration deploys functions only. The separate firebase.dedicated.json denies all direct Firestore client access and defines expiration policies for both server collections. It is only appropriate for an empty dedicated database. Never apply it over a shared app database. Inspect the active project's rules, indexes and TTL policies before deployment. For a dedicated project use:

    firebase deploy --config firebase.dedicated.json --only firestore:rules,firestore:indexes --project "$PROJECT"

Verify both TTL policies are active in Firestore. TTL deletion is asynchronous and billable. Registration expiry is also enforced by the relay. Review budget alerts and monitoring before allowing traffic. A budget alert is not a hard spending cap. The predeploy hook runs the local Node test suite. Deploy only register and notify for an alerts-only pilot. Do not deploy the optional verification endpoint without the merchant integration decision and secrets.

After adding the signing certificate and OAuth clients, download the refreshed Android configuration to a private location outside the repository. Check the intended project, SHA-1 and canonical HTTPS register URL locally. The check applies to the default Mumbai function URL. Alternate hosting or Cloud Run URLs require independent verification. It does not contact Google or validate a deployed endpoint.

    python3 checks/cloud_preflight.py --project "$PROJECT" --android-config "$CONFIG_PATH" --web-client "$WEB_CLIENT" --register-url "$REGISTER_URL" --sha1 "$CERT_SHA1"

