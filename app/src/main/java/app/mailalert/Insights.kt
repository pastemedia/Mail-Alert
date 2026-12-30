package app.mailalert

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

const val DAY = 86_400_000L

data class Pattern(val party: String, val amount: Long, val days: Int, val next: LocalDate)

private fun Entry.identity(): List<String> = listOf(bank, account, party.trim().lowercase(), amount.toString())

fun recurring(rows: List<Entry>, today: LocalDate = LocalDate.now()): List<Pattern> =
    rows.filter { it.isCounted() && it.debit && it.party.isNotBlank() }
        .groupBy { it.identity() }
        .values
        .mapNotNull { group ->
            val dates = group
                .map { Instant.ofEpochMilli(it.time).atZone(ZoneId.systemDefault()).toLocalDate() }
                .distinct()
                .sortedDescending()
            if (dates.size < 3) return@mapNotNull null

            val gaps = dates.take(3).zipWithNext { newer, older -> newer.toEpochDay() - older.toEpochDay() }
            val period = when {
                gaps.all { it in 6L..8L } -> 7
                gaps.all { it in 26L..34L } -> 30
                else -> return@mapNotNull null
            }
            val next = if (period == 7) dates.first().plusWeeks(1) else dates.first().plusMonths(1)
            if (next.isBefore(today.minusDays(4))) {
                null
            } else {
                Pattern(group.first().party, group.first().amount, period, next)
            }
        }
        .sortedBy { it.next }

enum class Concern { Large, Rapid, Repeat }

fun concern(entry: Entry, previous: List<Entry>): Concern? {
    if (!entry.debit) return null
    val prior = previous.filter {
        it.isCounted() &&
            it.debit &&
            it.bank == entry.bank &&
            it.account == entry.account &&
            it.id != entry.id &&
            entry.time - it.time in 0L..(30 * DAY)
    }
    if (entry.party.isNotBlank() && prior.any { entry.time - it.time <= 120_000L && it.identity() == entry.identity() }) {
        return Concern.Repeat
    }
    if (prior.count { entry.time - it.time <= 300_000L } >= 2) {
        return Concern.Rapid
    }
    val values = prior.map { it.amount }.sorted()
    if (values.size >= 5 && entry.amount >= 100_000L && entry.amount >= values[values.size / 2] * 5) {
        return Concern.Large
    }
    return null
}

data class Words(
    val debit: String,
    val credit: String,
    val otp: String,
    val open: String,
    val check: String,
    val daily: String,
    val review: String,
    val copied: String,
    val speech: String
)

val languages = mapOf(
    "en" to Words(
        debit = "Spent",
        credit = "Received",
        otp = "Verification code",
        open = "View email",
        check = "Check this payment",
        daily = "Daily report",
        review = "Review email",
        copied = "Tap to reveal or copy",
        speech = "Email reports a credit of %s. Verify with your bank."
    ),
    "hi" to Words(
        debit = "खर्च",
        credit = "प्राप्त",
        otp = "सत्यापन कोड",
        open = "ईमेल खोलें",
        check = "भुगतान जाँचें",
        daily = "दैनिक रिपोर्ट",
        review = "ईमेल जाँचें",
        copied = "कोड देखने या कॉपी करने के लिए टैप करें",
        speech = "ईमेल के अनुसार %s जमा हुए। बैंक में पुष्टि करें।"
    ),
    "mni" to Words(
        debit = "ꯊꯥꯗꯣꯛꯈ꯭ꯔꯦ",
        credit = "ꯐꯪꯈ꯭ꯔꯦ",
        otp = "OTP",
        open = "ꯏꯃꯦꯜ ꯍꯥꯡꯕꯤꯌꯨ",
        check = "ꯁꯦꯜ ꯆꯦꯛꯁꯤꯟꯕꯤꯌꯨ",
        daily = "ꯅꯨꯃꯤꯠꯀꯤ ꯄꯥꯎ",
        review = "ꯏꯃꯦꯜ ꯌꯦꯡꯕꯤꯌꯨ",
        copied = "OTP ꯌꯦꯡꯅꯕ ꯅꯝꯕꯤꯌꯨ",
        speech = "ꯏꯃꯦꯜꯒꯤ ꯃꯇꯨꯡ ꯏꯟꯅ %s ꯐꯪꯈ꯭ꯔꯦ꯫ ꯕꯦꯉ꯭ꯛꯇ ꯌꯦꯡꯕꯤꯌꯨ꯫"
    ),
    "bn" to Words(
        debit = "খরচ",
        credit = "জমা",
        otp = "যাচাইকরণ কোড",
        open = "ইমেল খুলুন",
        check = "পেমেন্ট যাচাই করুন",
        daily = "দৈনিক হিসাব",
        review = "ইমেল যাচাই করুন",
        copied = "কোড দেখতে বা কপি করতে ট্যাপ করুন",
        speech = "ইমেল অনুযায়ী %s জমা হয়েছে। ব্যাঙ্কে যাচাই করুন।"
    )
)

val Context.language: String
    get() = config.getString("language", "en") ?: "en"

val Context.words: Words
    get() = languages[language] ?: languages.getValue("en")

fun Context.reports(enabled: Boolean) {
    val manager = WorkManager.getInstance(this)
    if (!enabled && !config.contains("email")) {
        manager.cancelUniqueWork("evening")
        return
    }
    manager.enqueueUniquePeriodicWork(
        "evening",
        ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<Evening>(30, TimeUnit.MINUTES).build()
    )
}

class Evening(private val context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result = synchronized(Store) {
        val prefs = context.config
        val now = ZonedDateTime.now()
        val date = now.toLocalDate()
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!prefs.contains("email") || !nm.areNotificationsEnabled()) return Result.success()

        nm.createNotificationChannel(
            NotificationChannel("reports", "Reports and reminders", NotificationManager.IMPORTANCE_DEFAULT)
        )
        if (nm.getNotificationChannel("reports").importance == NotificationManager.IMPORTANCE_NONE) {
            return Result.success()
        }

        val db = Store.records(context)
        val tap = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        if (now.hour >= 9) {
            val dueReminders = db.reminders().filter { due(it.day, date) }
            if (dueReminders.isNotEmpty() && prefs.getString("dueDate", null) != date.toString()) {
                nm.notify(
                    31,
                    Notification.Builder(context, "reports")
                        .setSmallIcon(R.drawable.alert)
                        .setContentTitle("Due today")
                        .setContentText(dueReminders.joinToString { "${it.name} ${money(it.amount)}" })
                        .setContentIntent(tap)
                        .setAutoCancel(true)
                        .setVisibility(Notification.VISIBILITY_SECRET)
                        .build()
                )
                prefs.edit().putString("dueDate", date.toString()).apply()
            }
            if (prefs.getBoolean("repeat", false) &&
                prefs.getString("repeatDate", null) != date.toString() &&
                db.history().any { it.pinned && !it.opened && !it.archived }
            ) {
                nm.notify(
                    32,
                    Notification.Builder(context, "reports")
                        .setSmallIcon(R.drawable.alert)
                        .setContentTitle("Unread pinned alerts")
                        .setContentText("Review your saved bank messages")
                        .setContentIntent(tap)
                        .setAutoCancel(true)
                        .setVisibility(Notification.VISIBILITY_SECRET)
                        .build()
                )
                prefs.edit().putString("repeatDate", date.toString()).apply()
            }
        }

        if (now.hour < 20 ||
            !prefs.contains("email") ||
            !prefs.getBoolean("report", false) ||
            prefs.getString("reported", null) == date.toString() ||
            !nm.areNotificationsEnabled()
        ) {
            return Result.success()
        }

        val from = date.atStartOfDay(now.zone).toInstant().toEpochMilli()
        val rows = db.history().filter { it.time >= from && it.isCounted() && it.event != "Refund" }
        val localized = context.words
        val creditSum = rows.filterNot { it.debit }.sumOf { it.amount }
        val debitSum = rows.filter { it.debit }.sumOf { it.amount }
        val body = "${localized.credit}  ${money(creditSum)}    ·    ${localized.debit}  ${money(debitSum)}"

        nm.notify(
            29,
            Notification.Builder(context, "reports")
                .setSmallIcon(R.drawable.alert)
                .setContentTitle(localized.daily)
                .setContentText(body)
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setAutoCancel(true)
                .setContentIntent(tap)
                .build()
        )
        prefs.edit().putString("reported", date.toString()).apply()
        Result.success()
    }
}
