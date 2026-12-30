package app.mailalert

import android.app.NotificationManager
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.work.WorkManager
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class MainActivity : FragmentActivity() {
    val viewModel: MailViewModel by viewModels()

    var message: String
        get() = viewModel.message
        set(value) {
            viewModel.message = value
        }

    var unlocked: Boolean
        get() = viewModel.unlocked
        set(value) {
            viewModel.unlocked = value
        }

    var revision by mutableIntStateOf(0)

    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        revision++
    }

    private val authClient by lazy { Identity.getAuthorizationClient(this) }

    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        revision++
        if (granted && config.contains("email")) schedule(expedited = true)
        message = if (granted) {
            "Alerts enabled"
        } else {
            "Allow notifications in Android settings to receive alerts."
        }
    }

    private val gmailConsent = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        runCatching { completeAuthorization(authClient.getAuthorizationResultFromIntent(result.data)) }
            .onFailure { message = "Gmail access was not granted." }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        Alerts.channels(this)
        config.registerOnSharedPreferenceChangeListener(preferenceListener)
        if (config.contains("email")) {
            schedule(periodic = true)
            schedule(expedited = true)
            reports(enabled = true)
        }
        setContent { MailApp(this) }
    }

    override fun onDestroy() {
        config.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        revision++
        if (config.getInt("waiting", 0) > 0 &&
            getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        ) {
            schedule(expedited = true)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) clearOldClip(this)
    }

    override fun onStop() {
        // Keep history unlocked across configuration changes (e.g., rotation), but re-lock when backgrounded.
        if (!isChangingConfigurations) {
            viewModel.unlocked = false
        }
        super.onStop()
    }

    fun notifications() {
        val nm = getSystemService(NotificationManager::class.java)
        val askedBefore = config.getBoolean("askedNotif", false)
        val canPrompt = Build.VERSION.SDK_INT >= 33 &&
            !nm.areNotificationsEnabled() &&
            (!askedBefore || shouldShowRequestPermissionRationale("android.permission.POST_NOTIFICATIONS"))
        if (canPrompt) {
            config.edit().putBoolean("askedNotif", true).apply()
            notificationPermission.launch("android.permission.POST_NOTIFICATIONS")
        } else {
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                )
            }
        }
    }

    fun openAppInfo() {
        runCatching {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package", packageName, null)
                )
            )
        }
    }

    fun connect() = connectAccount(config.getString("email", null))

    fun connectAccount(address: String?) {
        message = "Requesting read-only Gmail access…"
        authClient.authorize(request(address))
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    val sender = result.pendingIntent?.intentSender
                    if (sender != null) {
                        gmailConsent.launch(IntentSenderRequest.Builder(sender).build())
                    } else {
                        message = "Gmail authorization prompt unavailable."
                    }
                } else {
                    completeAuthorization(result)
                }
            }
            .addOnFailureListener {
                message = "Google sign-in did not finish. Please try again or check your internet connection."
            }
    }

    private fun completeAuthorization(result: AuthorizationResult) {
        lifecycleScope.launch {
            try {
                val email = withContext(Dispatchers.IO) {
                    Gmail(result.accessToken ?: throw NeedsLogin()).email()
                }
                val previous = config.getString("email", null)
                if (previous != null && previous != email && email !in mailboxes()) {
                    config.edit()
                        .putStringSet("others", config.getStringSet("others", emptySet()).orEmpty() + email)
                        .putLong("start:$email", System.currentTimeMillis())
                        .apply()
                }
                if (previous == null) {
                    config.edit()
                        .putString("email", email)
                        .putLong("start", System.currentTimeMillis())
                        .apply()
                }
                schedule(periodic = true)
                reports(enabled = true)
                schedule(expedited = true)
                message = "Connected. Watching for new bank and OTP emails."
            } catch (_: Exception) {
                message = "Could not connect to Gmail right now. Please try again in a moment."
            }
        }
    }

    fun enablePush() {
        val email = config.getString("email", null)
        if (email == null || !Push.isReady(this)) {
            message = "Add your Firebase keys in Settings → Advanced first, or keep using MailAlert without Firebase."
            return
        }
        message = "Confirming your Google account…"
        lifecycleScope.launch {
            val idToken = try {
                Push.requestIdentityToken(this@MainActivity, email)
            } catch (_: Exception) {
                message = "Google sign-in was cancelled or did not match your connected account."
                return@launch
            }
            try {
                withContext(Dispatchers.IO) {
                    val deviceToken = Tasks.await(Push.messaging(applicationContext).token, 20, TimeUnit.SECONDS)
                    Push.register(applicationContext, idToken, deviceToken)
                }
                config.edit()
                    .putBoolean("push", true)
                    .remove("watchError")
                    .remove("watchErrorCode")
                    .apply()
                Push.renew(this@MainActivity)
                message = "Cloud push connected. Fast alerts are turning on…"
            } catch (err: RelayHttpException) {
                message = when (err.statusCode) {
                    404 -> "Your Firebase key is saved, but the optional push relay is not deployed at this URL yet. See SETUP.md or use local mode."
                    401, 403 -> "Your Firebase setup did not match this account (code ${err.statusCode}). Check your Web Client ID."
                    else -> "Could not complete cloud push setup (code ${err.statusCode}). Check your Relay URL or try again."
                }
            } catch (_: Exception) {
                message = "Could not reach your cloud push URL. Check your internet connection or Relay URL."
            }
        }
    }

    fun erase() = verify { eraseLocal() }

    private fun eraseLocal() {
        val appContext = applicationContext
        clearOldClip(this, force = true)
        Speaker.stop()
        viewModel.unlocked = false
        viewModel.selectedBank = ""
        viewModel.updateVaultState(connected = false, locked = false, generation = 0L)

        lifecycleScope.launch {
            Push.disable(appContext, resetApp = true)
            Push.clearCredentialState(appContext)
            withContext(Dispatchers.IO) {
                WorkManager.getInstance(appContext).cancelAllWork()
                synchronized(Store) {
                    Alerts.codes.clear()
                    appContext.getSystemService(NotificationManager::class.java).cancelAll()
                    Store.erase(appContext)
                }
            }
            revision++
            message = "Local data erased. Remove MailAlert in Google Account connections to revoke the Google grant."
        }
    }

    fun verify(requireLock: Boolean = false, action: () -> Unit) {
        val authTypes = BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(authTypes) != BiometricManager.BIOMETRIC_SUCCESS) {
            if (requireLock) {
                message = "Set a secure screen lock in Android settings first."
            } else {
                action()
            }
            return
        }
        BiometricPrompt(
            this,
            mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    action()
                }

                override fun onAuthenticationError(code: Int, error: CharSequence) {
                    message = error.toString()
                }
            }
        ).authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock MailAlert")
                .setAllowedAuthenticators(authTypes)
                .build()
        )
    }
}
