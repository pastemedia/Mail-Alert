# Google Play Console Launch Pack — MailAlert

- **Developer ID:** `5028889456539123948`
- **Play Console Dashboard:** https://play.google.com/console/u/0/developers/5028889456539123948/app-list
- **Package Name (`applicationId`):** `app.mailalert`
- **Publisher / Author:** Omega Offset Printers / SB Luwang
- **Website:** https://omegaoffsetprinters.in
- **Support & Privacy Email:** Mail@omegaoffsetprinters.com

---

## Step 1 — Create Your Permanent Upload Keystore Once (Required for Play Store)

Google Play locks your upload signing certificate the very first time you upload an `.aab`. **Never use an ephemeral test key or debug keystore for Play Console.**

Run this once on your own computer (keep `mailalert-upload.jks` backed up safely in a password manager — **never commit it to Git**):

```bash
keytool -genkeypair -v \
  -keystore mailalert-upload.jks \
  -alias mailalert-upload \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=SB Luwang, O=Omega Offset Printers, C=IN"
```

Convert it to base64 and add these **4 Repository Secrets** in GitHub (**Settings → Secrets and variables → Actions → New repository secret**):

1. `MAILALERT_KEYSTORE_BASE64` — output of `base64 -w 0 mailalert-upload.jks` (or `base64 mailalert-upload.jks | tr -d '\n'` on macOS)
2. `MAILALERT_STORE_PASSWORD` — keystore password you chose
3. `MAILALERT_KEY_ALIAS` — `mailalert-upload`
4. `MAILALERT_KEY_PASSWORD` — key password you chose

Then open GitHub **Actions → Release APK → Run workflow** (`tag: v0.4`). In ~3 minutes your release will contain **`MailAlert-0.4-play.aab`**, signed with your permanent upload key and ready for Google Play Console.

---

## Step 2 — Create the App in Play Console

1. Open your [Play Console App List](https://play.google.com/console/u/0/developers/5028889456539123948/app-list) and click **Create app**.
2. Fill in:
   - **App name:** `MailAlert`
   - **Default language:** `English (India)` or `English (United States)`
   - **App or game:** `App`
   - **Free or paid:** `Free`
   - Accept the Developer Program Policies and US export laws.

---

## Step 3 — Main Store Listing (Copy & Paste)

- **App name:** `MailAlert`
- **Short description (79 chars):**
  > Private bank & OTP email alerts from Gmail — ₹1+ UPI, encrypted, zero ads.
- **Full description:**
  > MailAlert turns incoming Indian bank transaction emails and OTPs from Gmail into fast, private Android notifications — even for ₹1 UPI payments — with zero ads, zero tracking, and no SMS permission required.
  >
  > **Key Features**
  > • **100% Local & Private by Default:** Runs entirely on your phone with read-only Gmail access. No third-party server or Firebase account is required.
  > • **Optional Bring-Your-Own Free-Tier Firebase:** Power users can optionally import their own `google-services.json` inside Settings for cloud wake-ups without coding.
  > • **Strong On-Device Security:** Transaction history is encrypted locally using SQLCipher with Android Keystore, screenshots are blocked, cloud backups are disabled, and OTPs live only in memory for up to 5 minutes.
  > • **Clean Inbox & Spending Reports:** Chronological transaction list with optional bank grouping, search, swipe-to-archive with Undo, Today/Week/Month cash flow, 6-month chart, recurring payment detection, monthly bill reminders, and PDF / Excel exports.
  > • **10 Indian Banks Supported:** SBI, HDFC, ICICI, Axis, PNB, Bank of Baroda, Canara, Union Bank, Kotak, and Federal Bank.
  > • **4 Indian Languages:** English, हिन्दी (Hindi), বাংলা (Bengali), and ꯃꯤꯇꯩꯂꯣꯟ (Manipuri) UI, alerts, and offline payment speech.
  >
  > **Important Notice**
  > MailAlert is an independent email reader, not a bank service. Never rely on an email alert as proof of settlement; always verify in your bank app.
- **App category:** `Finance` (or `Tools`)
- **Email:** `Mail@omegaoffsetprinters.com`
- **Website:** `https://omegaoffsetprinters.in`
- **Graphics (already generated in this repository):**
  - App icon (`512 × 512 PNG`): `docs/play-store/icon-512x512.png`
  - Feature graphic (`1024 × 500 PNG`): `docs/play-store/feature-1024x500.png`
  - Phone screenshots: capture 2–4 screenshots (Home, Inbox, Reports, Settings) from a real phone or emulator.

---

## Step 4 — App Content & Policy Declarations

### 1. Privacy Policy URL
Host `docs/privacy.html` on `https://omegaoffsetprinters.in/privacy.html` (or enable **GitHub Pages → Source: `main` / `/docs`** on your repository to immediately publish `https://pastemedia.github.io/Mail-Alert/privacy.html`).

### 2. Ads
- Select **No, my app does not contain ads**.

### 3. App Access (For Play Reviewers)
- Select **All or some functionality is restricted**, add instruction:
  - **Name:** `Demo sample alerts (no login required)`
  - **Instructions:** *"On the Home screen, allow notifications and tap the sample buttons (`₹150 spent`, `OTP`, `+₹350`) to inspect debit, credit, and secure OTP notifications without connecting a Google account. Connecting a real Gmail account uses read-only Google OAuth (`gmail.readonly`) and requires a test account added in Google Cloud Auth Platform."*

### 4. Data Safety Form
- **Does your app collect or share any of the required user data types?**
  - **Local-only default:** No user data is transmitted off the device by default (all Gmail parsing and SQLCipher storage stay on-device).
  - If optional BYO Firebase cloud push or Merchant verification is described: declare **Personal info → Email address** and **Device or other IDs → FCM device token** as *optional, ephemeral/encrypted in transit, user-controlled, not shared for advertising, and deletable via Settings → Disconnect and erase local data*.
- **Is all data encrypted in transit?** `Yes` (HTTPS/TLS only; `usesCleartextTraffic="false"`).
- **Do you provide a way for users to request data deletion?** `Yes` — in-app **Settings → Privacy → Disconnect and erase local data**, plus email requests to `Mail@omegaoffsetprinters.com`.

### 5. Financial Features Declaration
- Select **My app doesn't provide any financial features** (MailAlert is a personal read-only email notification reader — it does not offer loans, credit, banking, wallets, trading, crypto, or fund transfers).

### 6. Notification Listener (`BIND_NOTIFICATION_LISTENER_SERVICE`) Declaration
When Play Console prompts for Notification Listener permission justification:
- **Core functionality explanation:**
  > MailAlert turns bank transaction emails arriving in Gmail into real-time, accessible Android notifications and spending summaries. Notification Listener access (`GmailSignal`) is completely optional and is used solely to detect when the Gmail app (`com.google.android.gm`) posts a notification so MailAlert can immediately trigger a local read-only Gmail sync instead of waiting 15 minutes for periodic WorkManager checks. MailAlert never reads, stores, or transmits the text or contents of any notification from Gmail or any other app.
- **Short screen-recording video (20–30 sec):** Show tapping **Step 3 → Turn on fast alerts**, enabling MailAlert in Android Notification Access, receiving a Gmail notification, and MailAlert syncing immediately.

---

## Step 5 — Upload to Internal Testing (Installs Immediately With Zero Play Protect Block!)

1. In Play Console, go to **Testing → Internal testing → Create new release**.
2. Let Google manage **Play App Signing** (recommended default).
3. Upload **`MailAlert-0.4-play.aab`**, enter release notes, and click **Next → Save → Start rollout to Internal testing**.
4. Go to **Testers**, create an email list with your own Gmail address, copy the **Join on Android** opt-in link, open it on your phone, and install **MailAlert** directly from Google Play!
5. **Crucial Final Step for Gmail Sign-In:**
   - In Play Console, go to **Test and release → Setup → App signing** and copy the **App signing key certificate → SHA-1**.
   - In [Google Cloud Console → Clients](https://console.cloud.google.com/auth/clients?utm_source=antigravity), add an **Android OAuth Client** with package `app.mailalert` and that **Play App Signing SHA-1** (so Play-installed builds can sign in to Gmail immediately).
