package app.mailalert

import android.accounts.Account
import android.app.Activity
import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.tasks.Tasks
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

class RelayHttpException(val statusCode: Int) : IOException("Relay HTTP $statusCode")

object Push {
    val ready: Boolean = listOf(
        BuildConfig.PROJECT_ID,
        BuildConfig.APP_ID,
        BuildConfig.API_KEY,
        BuildConfig.SENDER_ID,
        BuildConfig.WEB_CLIENT
    ).all { it.isNotBlank() } && BuildConfig.RELAY_URL.startsWith("https://")

    /**
     * Interactive Google ID sign-in via AndroidX Credential Manager for enabling push delivery.
     * Verifies that the selected credential matches the connected primary Gmail address.
     */
    suspend fun requestIdentityToken(activity: Activity, expectedEmail: String): String {
        val option = GetGoogleIdOption.Builder()
            .setServerClientId(BuildConfig.WEB_CLIENT)
            .setFilterByAuthorizedAccounts(false)
            .setAutoSelectEnabled(false)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()
        val response = CredentialManager.create(activity).getCredential(activity, request)
        val credential = response.credential
        require(
            credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) { "Unsupported credential type" }
        val googleId = GoogleIdTokenCredential.createFrom(credential.data)
        check(googleId.id.equals(expectedEmail, ignoreCase = true)) {
            "Selected Google account does not match connected mailbox"
        }
        return googleId.idToken
    }

    /**
     * Obtains an audience-scoped Google ID token for background workers without ever requesting
     * or exposing the Gmail OAuth access token to the relay.
     */
    fun backgroundIdToken(context: Context, email: String): String {
        val scope = "audience:server:client_id:${BuildConfig.WEB_CLIENT}"
        return GoogleAuthUtil.getToken(context.applicationContext, Account(email, "com.google"), scope)
    }

    suspend fun clearCredentialState(context: Context) {
        withContext(Dispatchers.IO) {
            runCatching {
                CredentialManager.create(context.applicationContext)
                    .clearCredentialState(ClearCredentialStateRequest())
            }
        }
    }

    @Synchronized
    fun messaging(context: Context): FirebaseMessaging {
        if (FirebaseApp.getApps(context).none { it.name == FirebaseApp.DEFAULT_APP_NAME }) {
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setProjectId(BuildConfig.PROJECT_ID)
                    .setApplicationId(BuildConfig.APP_ID)
                    .setApiKey(BuildConfig.API_KEY)
                    .setGcmSenderId(BuildConfig.SENDER_ID)
                    .build()
            )
        }
        return FirebaseMessaging.getInstance()
    }

    fun renew(context: Context) {
        if (!ready || !context.config.getBoolean("push", false)) return
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "watch",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<Watch>().setConstraints(constraints).build()
        )
    }

    fun disable(context: Context) {
        val prefs = context.config
        val wasEnabled = prefs.getBoolean("push", false)
        val email = prefs.getString("email", null)
        prefs.edit()
            .remove("push")
            .remove("watchUntil")
            .remove("watchError")
            .remove("watchErrorCode")
            .apply()
        WorkManager.getInstance(context).cancelUniqueWork("watch")

        if (ready && wasEnabled && email != null) {
            val appContext = context.applicationContext
            val service = messaging(appContext)
            val pool = Executors.newSingleThreadExecutor()
            pool.execute {
                try {
                    val idToken = backgroundIdToken(appContext, email)
                    val deviceToken = Tasks.await(service.token, 15, TimeUnit.SECONDS)
                    if (!appContext.config.getBoolean("push", false)) {
                        register(idToken, deviceToken, remove = true)
                    }
                } catch (_: Exception) {
                    // Offline routes expire automatically. Local reception stops immediately.
                } finally {
                    if (!appContext.config.getBoolean("push", false)) {
                        service.deleteToken()
                    }
                    pool.shutdown()
                }
            }
        }
    }

    fun register(idToken: String, deviceToken: String, remove: Boolean = false) {
        post(
            BuildConfig.RELAY_URL,
            idToken,
            JSONObject().put("token", deviceToken).put("remove", remove)
        )
    }

    fun post(endpoint: String, idToken: String, data: JSONObject) {
        require(endpoint.startsWith("https://"))
        val conn = URL(endpoint).openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Authorization", "Bearer $idToken")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.doOutput = true
            conn.outputStream.use { it.write(data.toString().toByteArray(Charsets.UTF_8)) }
            val status = conn.responseCode
            if (status != 204) throw RelayHttpException(status)
        } finally {
            conn.disconnect()
        }
    }
}

class Watch(private val context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val prefs = context.config
        val email = prefs.getString("email", null) ?: return Result.success()

        fun active(): Boolean =
            !isStopped &&
                Push.ready &&
                prefs.getBoolean("push", false) &&
                prefs.getString("email", null) == email

        if (!active()) return Result.success()

        return try {
            val idToken = Push.backgroundIdToken(context, email)
            val deviceToken = Tasks.await(Push.messaging(context).token, 30, TimeUnit.SECONDS)
            if (!active()) return Result.success()
            Push.register(idToken, deviceToken)

            val authResult = Tasks.await(
                Identity.getAuthorizationClient(context).authorize(request(email)),
                30,
                TimeUnit.SECONDS
            )
            val api = Gmail(requireNotNull(authResult.accessToken))
            check(api.email().equals(email, ignoreCase = true))
            val expiration = api.watch()

            if (active()) {
                prefs.edit()
                    .putLong("watchUntil", expiration)
                    .remove("watchError")
                    .remove("watchErrorCode")
                    .apply()
            }
            Result.success()
        } catch (err: Exception) {
            val reason = when (err) {
                is RelayHttpException -> "relay_${err.statusCode}"
                is GmailHttpException -> "gmail_${err.statusCode}"
                is NeedsLogin -> "auth_required"
                is IOException -> "network"
                else -> "setup_error"
            }
            if (active()) {
                prefs.edit()
                    .putBoolean("watchError", true)
                    .putString("watchErrorCode", reason)
                    .apply()
            }
            val retryable = err is IOException &&
                (err !is RelayHttpException || err.statusCode >= 500 || err.statusCode == 429)
            if (retryable && runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}

class PushSignal : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        Push.renew(this)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (config.getBoolean("push", false) &&
            message.data["event"] == "mail" &&
            config.contains("email")
        ) {
            schedule(expedited = true)
        }
    }
}

class MailApplication : android.app.Application() {
    override fun onCreate() {
        super.onCreate()
        val fallback = Thread.getDefaultUncaughtExceptionHandler()
        if (fallback != null) {
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    config.edit().putInt("crashes", config.getInt("crashes", 0) + 1).commit()
                } finally {
                    fallback.uncaughtException(thread, throwable)
                }
            }
        }
        if (Push.ready && config.getBoolean("push", false)) {
            Push.messaging(this)
        }
    }
}

class Merchant(private val context: Context, params: WorkerParameters) : Worker(context, params) {
    companion object {
        fun check(context: Context, id: String) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "verify-$id",
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<Merchant>()
                    .addTag("merchant_verify")
                    .setInputData(workDataOf("entry" to id))
                    .build()
            )
        }
    }

    override fun doWork(): Result {
        val id = inputData.getString("entry") ?: return Result.failure()
        val prefs = context.config
        val session = prefs.getLong("start", 0)

        fun enabled(): Boolean =
            session != 0L &&
                session == prefs.getLong("start", 0) &&
                prefs.getBoolean("merchant", false) &&
                prefs.getBoolean("speaker", false)

        val entry = synchronized(Store) {
            if (enabled()) Store.records(context).get(id) else null
        } ?: return Result.success()

        if (entry.debit || entry.event.isNotBlank() || System.currentTimeMillis() - entry.time !in 0L..120_000L) {
            return Result.success()
        }

        return try {
            val idToken = Push.backgroundIdToken(context, entry.source)
            check(enabled())
            Push.post(
                BuildConfig.VERIFY_URL,
                idToken,
                JSONObject()
                    .put("id", entry.paymentId)
                    .put("ref", entry.ref)
                    .put("amount", entry.amount)
            )
            var shouldSpeak = false
            synchronized(Store) {
                if (enabled()) {
                    val db = Store.records(context)
                    val current = db.get(id)
                    if (current != null && current.event.isEmpty() && current.paymentId == entry.paymentId) {
                        db.update(current.copy(event = "Captured"))
                        prefs.edit()
                            .putLong("capture", System.currentTimeMillis())
                            .remove("merchantErrorCode")
                            .apply()
                        shouldSpeak = true
                    }
                }
            }
            if (shouldSpeak) {
                Speaker.credit(context, entry.amount, entry.time, verified = true)
            }
            Result.success()
        } catch (err: Exception) {
            val reason = when (err) {
                is RelayHttpException -> "verify_${err.statusCode}"
                is IOException -> "verify_network"
                else -> "verify_error"
            }
            if (enabled()) {
                prefs.edit().putString("merchantErrorCode", reason).apply()
            }
            Result.failure()
        }
    }
}
