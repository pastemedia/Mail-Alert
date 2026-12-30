# Easy Setup Guide (No Coding Required)

MailAlert works in **two ways** — choose whichever fits you best:

| Mode | Needs Firebase? | Cost | Best For |
|---|---|---|---|
| **1. Local Mode (Default)** | **No** | Free | Almost everyone — works on your phone with zero cloud setup |
| **2. Your Own Firebase (Optional)** | **Your own free-tier project** | Free tier | People who want instant cloud push wake-ups without relying on the Gmail app notification |

---

## Option 1: Use MailAlert Without Firebase (Recommended · 2 Minutes)

You do **not** need Firebase, servers, or any API keys. Everything stays on your phone.

1. **Install MailAlert** on Android 10 or newer and open it.
2. On the Home screen, follow the **Easy setup** card:
   - **Step 1 — Allow notifications**: Tap **Enable notifications** and tap **Allow**.
   - **Step 2 — Connect your Google account**: Tap **Continue with Google** and pick the Gmail address where your bank sends alerts. MailAlert only asks for **read-only** access — it can never send, edit, or delete email.
   - **Step 3 — Fast local alerts (No Firebase)**: Tap **Recommended: Fast local alerts (No Firebase)**, find **MailAlert** in the Android list, turn it **ON**, and press Back.
     - *What does this do?* Whenever Gmail notifies your phone about new mail, MailAlert immediately checks for new bank alerts or OTPs. It never reads notification text from other apps.
3. Tap any sample button (**₹150 spent**, **OTP**, or **+₹350**) to confirm popups appear the way you like.

Done!

---

## Option 2: Bring Your Own Free-Tier Firebase Key (Optional · No Rebuilding)

If you want optional cloud push alerts using **your own** Firebase free tier, you never have to edit code or rebuild the APK. You can import your own `google-services.json` file straight into the app:

1. Open [Firebase Console](https://console.firebase.google.com/?utm_source=antigravity) and sign in with your Google account.
2. Click **Add project** (or select an existing project) and follow the prompts.
3. On your project overview page, click the **Android** icon to register an Android app:
   - **Android package name**: `app.mailalert` *(you can copy this with one tap inside MailAlert)*
   - Download the **`google-services.json`** file to your phone.
4. Open **MailAlert → Settings → Fast email alerts** (or tap **Optional: Use my own free-tier Firebase key** inside Easy Setup on Home).
5. Tap **Import google-services.json** and choose the file you downloaded.
   - MailAlert automatically reads your Project ID, Project Number, App ID, Android API Key, and Web Client ID.
6. Tap **Save & Verify**.
7. *(Optional)* If you also want live cloud wake-up notifications from Gmail Watch + Pub/Sub, deploy the small relay in `relay/` to your project (see [PUSH.md](PUSH.md)) and tap **Enable cloud push**.

### Switching Back to Local-Only Mode

Open **Settings → Fast email alerts → Manage my Firebase key → Remove my Firebase key (use without Firebase)**. MailAlert immediately clears your saved keys and returns to 100% local mode.
