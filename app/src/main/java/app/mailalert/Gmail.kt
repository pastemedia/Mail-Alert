package app.mailalert

import android.accounts.Account
import android.content.Context
import android.net.Uri
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Base64
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

fun request(email: String? = null): AuthorizationRequest {
    val builder = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/gmail.readonly")))
    if (email != null) builder.setAccount(Account(email, "com.google"))
    return builder.build()
}

class NeedsLogin : Exception("Gmail authorization required")

class GmailHttpException(val statusCode: Int, val retryable: Boolean) : IOException("Gmail HTTP $statusCode")

class Gmail(private val token: String) {
    companion object {
        const val MAX_PAGES = 5
        const val MAX_MESSAGES_PER_SYNC = 500
        const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
        private val safeSenderEmail = Regex("""^[a-z0-9._+-]+@[a-z0-9.-]+\.[a-z]{2,}$""")

        internal fun readBoundedUtf8(stream: InputStream, maxBytes: Int = MAX_RESPONSE_BYTES): String {
            val out = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            var total = 0
            while (true) {
                val n = stream.read(chunk)
                if (n <= 0) break
                total += n
                if (total > maxBytes) throw IOException("Response exceeds size limit")
                out.write(chunk, 0, n)
            }
            return out.toString(Charsets.UTF_8.name())
        }
    }

    private fun requestJson(path: String, body: JSONObject? = null): JSONObject {
        val conn = URL("https://gmail.googleapis.com/gmail/v1/users/me/$path").openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.connectTimeout = 12_000
            conn.readTimeout = 18_000
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("User-Agent", "MailAlert/${BuildConfig.VERSION_NAME}")
            if (body != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            return when (val status = conn.responseCode) {
                200 -> conn.inputStream.use { JSONObject(readBoundedUtf8(it)) }
                401, 403 -> throw NeedsLogin()
                404 -> if (path.startsWith("messages/")) throw FileNotFoundException() else throw GmailHttpException(status, retryable = false)
                429, 500, 502, 503, 504 -> throw GmailHttpException(status, retryable = true)
                else -> throw GmailHttpException(status, retryable = false)
            }
        } finally {
            conn.disconnect()
        }
    }

    fun watch(projectId: String = BuildConfig.PROJECT_ID): Long = requestJson(
        "watch",
        JSONObject()
            .put("topicName", "projects/$projectId/topics/mailalert")
            .put("labelIds", JSONArray().put("INBOX"))
            .put("labelFilterBehavior", "INCLUDE")
    ).getLong("expiration")

    fun email(): String = requestJson("profile").getString("emailAddress")

    fun ids(since: Long, extra: Set<String>, maxPages: Int = MAX_PAGES): List<String> {
        val sanitizedExtra = extra.map { it.trim().lowercase() }.filter { safeSenderEmail.matches(it) }
        val hosts = (banks.values.joinToString(" ").split(" ") + sanitizedExtra).joinToString(" ") { "from:$it" }
        val query = "after:${since / 1000} -in:sent -in:drafts {$hosts OTP \"one time\" \"one-time\" \"verification code\" \"login code\"}"
        val result = mutableListOf<String>()
        var pageToken = ""
        var pagesFetched = 0

        do {
            val encodedQuery = Uri.encode(query)
            val tokenParam = if (pageToken.isNotEmpty()) "&pageToken=${Uri.encode(pageToken)}" else ""
            val data = requestJson("messages?maxResults=100&q=$encodedQuery$tokenParam")
            val messages = data.optJSONArray("messages")
            if (messages != null) {
                for (index in 0 until messages.length()) {
                    result.add(messages.getJSONObject(index).getString("id"))
                    if (result.size >= MAX_MESSAGES_PER_SYNC) return result
                }
            }
            pageToken = data.optString("nextPageToken")
            pagesFetched++
        } while (pageToken.isNotEmpty() && pagesFetched < maxPages)

        return result
    }

    private fun extractRawPart(part: JSONObject, mimeType: String): String {
        if (part.optString("filename").isNotEmpty()) return ""
        if (part.optString("mimeType").equals(mimeType, ignoreCase = true)) {
            val encoded = part.optJSONObject("body")?.optString("data").orEmpty()
            if (encoded.isEmpty()) return ""
            return runCatching {
                String(Base64.decode(encoded, Base64.URL_SAFE), Charsets.UTF_8)
            }.getOrDefault("")
        }
        val parts = part.optJSONArray("parts") ?: return ""
        return (0 until parts.length())
            .joinToString(" ") { extractRawPart(parts.getJSONObject(it), mimeType) }
            .trim()
    }

    fun read(id: String, extra: Set<String>): Pair<Long, Alert?> {
        val mail = requestJson("messages/${Uri.encode(id)}?format=full")
        val payload = mail.getJSONObject("payload")
        val rawHeaders = payload.getJSONArray("headers")
        val headerList = (0 until rawHeaders.length()).map { index ->
            val obj = rawHeaders.getJSONObject(index)
            obj.getString("name") to obj.getString("value")
        }

        fun firstHeader(name: String): String =
            headerList.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second.orEmpty()

        val fromAddress = MailExtractor.extractFromAddress(firstHeader("From"))
        val host = fromAddress?.substringAfter('@')?.lowercase().orEmpty()
        val valid = fromAddress != null && MailExtractor.isAuthenticatedSender(headerList, host)

        val subject = firstHeader("Subject")
        val content = MailExtractor.selectBestBody(
            extractRawPart(payload, "text/plain"),
            extractRawPart(payload, "text/html")
        )
        val parsed = if (MailExtractor.isForwardedOrReply(subject, content)) {
            if (valid && banks.values.any { d -> d.split(" ").any { host == it || host.endsWith(".$it") } }) {
                Alert("Email", Kind.Review)
            } else {
                null
            }
        } else {
            Parser.parse(host, valid, "$subject $content")
        }

        // A user-added sender can request review, never give itself bank privileges.
        val alert = parsed ?: if (valid && fromAddress.lowercase() in extra) Alert("Email", Kind.Review) else null
        return mail.getLong("internalDate") to alert
    }
}

fun Context.schedule(periodic: Boolean = false, expedited: Boolean = false) {
    val work = WorkManager.getInstance(this)
    val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    if (periodic) {
        work.enqueueUniquePeriodicWork(
            "reconcile",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<Sync>(15, TimeUnit.MINUTES).setConstraints(online).build()
        )
    } else {
        work.enqueueUniqueWork(
            "mail",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<Sync>()
                .addTag("immediate")
                .setConstraints(online)
                .apply {
                    if (expedited && Build.VERSION.SDK_INT >= 31) {
                        setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    }
                }
                .build()
        )
        // Gmail search indexing can trail the notification. Coalesce bursts, then reconcile once.
        work.enqueueUniqueWork(
            "recheck",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<Sync>()
                .setConstraints(online)
                .setInitialDelay(25, TimeUnit.SECONDS)
                .build()
        )
    }
}

class GmailSignal : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == "com.google.android.gm" &&
            config.contains("email") &&
            config.getBoolean("wake", false)
        ) {
            schedule(expedited = true)
        }
    }
}

fun Context.mailboxes(): List<String> =
    listOfNotNull(config.getString("email", null)) + config.getStringSet("others", emptySet()).orEmpty()

class Sync(private val context: Context, params: WorkerParameters) : Worker(context, params) {
    private val prefs = context.config

    override fun doWork(): Result = synchronized(gate) {
        val boxes = context.mailboxes()
        if (boxes.isEmpty()) return Result.success()

        var failed = 0
        var shouldRetry = false
        var lastReason: String? = null
        val generation = prefs.getLong("start", 0)

        for ((index, account) in boxes.withIndex()) {
            if (isStopped || generation != prefs.getLong("start", 0)) return Result.success()
            try {
                syncMailbox(account, primary = index == 0, generation = generation)
            } catch (err: Exception) {
                failed++
                when (err) {
                    is NeedsLogin -> lastReason = "auth_expired"
                    is GmailHttpException -> {
                        lastReason = "http_${err.statusCode}"
                        if (err.retryable) shouldRetry = true
                    }
                    is IOException -> {
                        lastReason = "network"
                        shouldRetry = true
                    }
                    else -> lastReason = "sync_error"
                }
            }
        }

        synchronized(Store) {
            if (prefs.getLong("start", 0) != generation) return Result.success()
            val editor = prefs.edit()
            if (failed > 0) {
                val hint = when (lastReason) {
                    "auth_expired" -> "Sync failed for $failed mailbox(es): Google sign-in expired. Reconnect in Settings."
                    "http_429" -> "Sync rate-limited for $failed mailbox(es). Retrying shortly."
                    else -> "Sync failed for $failed mailbox(es). Check connection or reconnect."
                }
                editor.putString("error", hint)
                if (lastReason != null) editor.putString("lastErrorCode", lastReason)
            } else {
                editor.remove("error").remove("lastErrorCode")
            }
            editor.apply()
        }

        if (shouldRetry && runAttemptCount < 3 && !tags.contains("immediate")) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    private fun syncMailbox(account: String, primary: Boolean, generation: Long) {
        val suffix = if (primary) "" else ":$account"
        val start = prefs.getLong("start$suffix", generation)
        val now = System.currentTimeMillis()

        fun active(): Boolean =
            !isStopped && prefs.getLong("start", 0) == generation && account in context.mailboxes()

        val auth = Tasks.await(
            Identity.getAuthorizationClient(context).authorize(request(account)),
            30,
            TimeUnit.SECONDS
        )
        val api = Gmail(auth.accessToken ?: throw NeedsLogin())
        if (!api.email().equals(account, ignoreCase = true)) throw NeedsLogin()
        if (primary && prefs.getLong("watchUntil", 0) < now + 172_800_000L) Push.renew(context)

        val extraSenders = prefs.getStringSet("senders", emptySet()).orEmpty()
        val pendingByMessage = synchronized(Store) {
            if (!active()) return
            Store.records(context).pending(account, now).associateBy { it.message }
        }

        val lastSync = prefs.getLong("last$suffix", start)
        val backfill = prefs.getLong("import$suffix", 0)
        val since = if (backfill > 0) minOf(start, backfill) else queryStart(start, lastSync)
        val ids = api.ids(since, extraSenders)

        val candidates = (ids + pendingByMessage.keys).distinct()
        val toFetch = synchronized(Store) {
            if (!active()) return
            val db = Store.records(context)
            candidates.mapNotNull { rawId ->
                val recordId = if (primary) rawId else "$account:$rawId"
                val replay = rawId in pendingByMessage
                if (!replay && db.seen(recordId)) null else Triple(rawId, recordId, replay)
            }
        }

        val fetchPool = if (toFetch.size > 1) Executors.newFixedThreadPool(minOf(4, toFetch.size)) else null
        try {
            for (chunk in toFetch.chunked(8)) {
                if (!active()) return
                val fetched: List<Pair<Triple<String, String, Boolean>, kotlin.Result<Pair<Long, Alert?>?>>> =
                    if (fetchPool == null || chunk.size == 1) {
                        chunk.map { item ->
                            val outcome = runCatching {
                                try {
                                    api.read(item.first, extraSenders)
                                } catch (_: FileNotFoundException) {
                                    null
                                }
                            }
                            item to outcome
                        }
                    } else {
                        val futures = chunk.map { item ->
                            fetchPool.submit(Callable {
                                val outcome = runCatching {
                                    try {
                                        api.read(item.first, extraSenders)
                                    } catch (_: FileNotFoundException) {
                                        null
                                    }
                                }
                                item to outcome
                            })
                        }
                        futures.map { it.get() }
                    }

                for ((item, outcome) in fetched) {
                    if (!active()) return
                    val (rawId, recordId, replay) = item
                    val readResult = outcome.getOrElse { throw it }
                    if (readResult == null) {
                        synchronized(Store) { if (active()) Store.records(context).delivered(recordId) }
                        continue
                    }
                    val (date, alert) = readResult

                    synchronized(Store) {
                        if (!active()) return
                        val db = Store.records(context)
                        val current = System.currentTimeMillis()
                        val cutoff = current - prefs.getInt("keep", 180) * DAY
                        var handled = true

                        if (date >= cutoff &&
                            (replay || date >= since) &&
                            alert != null &&
                            (date >= start || backfill > 0) &&
                            date <= current + 60_000
                        ) {
                            val isDebit = alert.kind == Kind.Debit
                            val isFinancial = isDebit || alert.kind == Kind.Credit
                            val existing = db.get(recordId)
                            val isDuplicate = isFinancial &&
                                existing == null &&
                                alert.ref.isNotBlank() &&
                                db.duplicate(alert.bank, alert.ref, isDebit, alert.amount, alert.last4)

                            if (!isDuplicate) {
                                val entry = Entry(
                                    id = recordId,
                                    time = date,
                                    bank = alert.bank,
                                    debit = isDebit,
                                    amount = alert.amount,
                                    account = alert.last4,
                                    method = alert.rail,
                                    party = alert.party,
                                    ref = alert.ref,
                                    event = alert.event,
                                    category = category(alert.party),
                                    source = account,
                                    paymentId = alert.paymentId
                                )
                                val flag = if (isDebit && prefs.getBoolean("fraud", true)) {
                                    concern(entry, db.previous(alert.bank, alert.last4, date - 30 * DAY, date))
                                } else {
                                    null
                                }
                                val isLive = eligible(date, start, current, alert.kind) &&
                                    (replay || existing == null) &&
                                    existing?.event.orEmpty() !in setOf("Ignored", "Edited", "Legacy")

                                // Persist only the Gmail pointer, never an OTP or the original email.
                                if (isLive) {
                                    db.queue(
                                        Pending(
                                            id = recordId,
                                            source = account,
                                            message = rawId,
                                            until = date + if (alert.kind == Kind.OTP) alert.validity else DAY
                                        )
                                    )
                                }
                                if (isFinancial && existing == null) db.save(entry)
                                if (isLive) {
                                    handled = Alerts.post(
                                        context,
                                        recordId,
                                        date,
                                        alert,
                                        flag = flag,
                                        source = account,
                                        replay = replay
                                    )
                                }
                            }
                        }
                        db.mark(Seen(recordId, current))
                        if (handled) db.delivered(recordId)
                    }
                }
            }
        } finally {
            fetchPool?.shutdownNow()
        }

        synchronized(Store) {
            if (!active()) return
            val db = Store.records(context)
            db.prune(now - 31 * DAY)
            db.expire(now)
            db.retain(now - prefs.getInt("keep", 180) * DAY)
            val edit = prefs.edit()
                .putLong("last$suffix", now)
                .putInt("waiting", db.waiting())
            if (backfill > 0) edit.remove("import$suffix")
            edit.apply()
        }
    }

    companion object {
        private val gate = Any()
    }
}
