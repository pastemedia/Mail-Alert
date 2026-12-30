package app.mailalert

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.unit.sp
import java.util.concurrent.ConcurrentHashMap

object Alerts {
    private val handler = Handler(Looper.getMainLooper())

    data class Secret(val code: String, val until: Long)

    val codes = ConcurrentHashMap<String, Secret>()

    fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        Kind.entries.forEach { kind ->
            val channel = NotificationChannel(kind.name, "${kind.name} alerts", NotificationManager.IMPORTANCE_HIGH)
            channel.enableVibration(true)
            channel.lockscreenVisibility = Notification.VISIBILITY_SECRET
            nm.createNotificationChannel(channel)
        }
    }

    fun post(
        context: Context,
        id: String,
        date: Long,
        alert: Alert,
        test: Boolean = false,
        flag: Concern? = null,
        source: String = "",
        replay: Boolean = false
    ): Boolean {
        val prefs = context.config
        if (!test && (!prefs.getBoolean(alert.kind.name, true) || !prefs.getBoolean(alert.bank, true))) {
            return true
        }

        val now = System.currentTimeMillis()
        val isOtp = alert.kind == Kind.OTP
        val ttl = minOf(codeLifetime(date, now), date - now + alert.validity, alert.validity)
        if (isOtp && ttl <= 0) return true

        if (!test && alert.amount > 0 && !amountAllowed(
                alert.amount,
                prefs.getLong("min", 0),
                prefs.getLong("max", Long.MAX_VALUE),
                prefs.getBoolean("small", true)
            )
        ) {
            return true
        }

        val nm = context.getSystemService(NotificationManager::class.java)
        if (!test && !prefs.getBoolean("notify.${alert.bank}.${alert.last4}", true)) return true
        if (!nm.areNotificationsEnabled()) return false

        channels(context)
        if (nm.getNotificationChannel(alert.kind.name)?.importance == NotificationManager.IMPORTANCE_NONE) {
            return false
        }

        val intent = when {
            isOtp -> Intent(context, CodeActivity::class.java).putExtra("id", id)
            !test -> Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://mail.google.com/mail/u/${Uri.encode(source)}/#all/${Uri.encode(id.substringAfterLast(":"))}")
            )
            else -> Intent(context, MainActivity::class.java)
        }
        val target = intent.setIdentifier(id)
        val tap = PendingIntent.getActivity(
            context,
            id.hashCode(),
            target,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val localized = context.words
        val hasWarning = flag != null && prefs.getBoolean("fraud", true)
        val baseTitle = when (alert.kind) {
            Kind.OTP -> "${alert.bank} • ${localized.otp}"
            Kind.Review -> localized.review
            else -> "${money(alert.amount)}  ·  ${if (alert.kind == Kind.Debit) localized.debit else localized.credit}"
        }
        val title = when {
            isOtp || alert.kind == Kind.Review -> baseTitle
            alert.event == "Refund" -> "Refund · ${money(alert.amount)}"
            prefs.getBoolean("compact", false) -> "${alert.bank} · $baseTitle"
            else -> baseTitle
        }
        val details = when (alert.kind) {
            Kind.OTP -> localized.copied
            Kind.Review -> localized.open
            else -> listOfNotNull(
                if (hasWarning) "⚠ ${localized.check}" else null,
                alert.bank,
                alert.rail,
                alert.party,
                alert.last4.takeIf { it.isNotEmpty() }?.let { "••$it" },
                alert.balance?.takeIf { prefs.getBoolean("balance", false) }?.let { "Balance ${money(it)}" }
            ).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "Transaction email" }
        }

        val prefix = when {
            test -> "Sample · "
            replay -> "Earlier · "
            else -> ""
        }
        val builder = Notification.Builder(context, alert.kind.name)
            .setSmallIcon(R.drawable.alert)
            .setContentTitle(prefix + title)
            .setContentText(details)
            .setStyle(Notification.BigTextStyle().bigText(details))
            .setWhen(date)
            .setAutoCancel(true)
            .setContentIntent(tap)
            .setVisibility(Notification.VISIBILITY_SECRET)

        val accent = when {
            hasWarning -> 0xffaa3d00
            isOtp -> 0xff5645c2
            alert.kind == Kind.Credit -> 0xff006653
            else -> 0xff234b89
        }.toInt()

        builder.setColor(accent)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setOnlyAlertOnce(true)
            .setSubText(if (test) "Demo" else "MailAlert")

        if (alert.amount > 0) {
            val icon = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(icon)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = accent
            canvas.drawCircle(64f, 64f, 63f, paint)
            paint.color = Color.WHITE
            paint.textSize = 78f
            paint.textAlign = Paint.Align.CENTER
            val glyph = if (hasWarning) "!" else if (alert.kind == Kind.Credit) "↙" else "↗"
            canvas.drawText(glyph, 64f, 90f, paint)
            builder.setLargeIcon(icon)
        }

        if (isOtp) {
            val item = Secret(alert.code, now + ttl)
            codes[id] = item
            handler.postDelayed({ codes.remove(id, item) }, ttl)
            builder.setTimeoutAfter(ttl)
        }
        if (!isOtp && !test) {
            builder.addAction(Notification.Action.Builder(null, localized.open, tap).build())
        }

        try {
            nm.notify(id, 1, builder.build())
        } catch (_: SecurityException) {
            return false
        }

        if (!test) {
            prefs.edit()
                .putLong("deliveryDelay", maxOf(0, now - date))
                .putLong("posted", now)
                .apply()
        }

        if (alert.kind == Kind.Credit &&
            alert.event.isEmpty() &&
            !test &&
            !replay &&
            !prefs.getBoolean("merchant", false) &&
            alert.ref.isNotBlank() &&
            alert.last4.isNotBlank() &&
            nm.getNotificationChannel(alert.kind.name)?.importance != NotificationManager.IMPORTANCE_NONE
        ) {
            Speaker.credit(context, alert.amount, date)
        }

        if (!test &&
            !replay &&
            prefs.getBoolean("merchant", false) &&
            prefs.getBoolean("speaker", false) &&
            alert.kind == Kind.Credit &&
            alert.event.isEmpty() &&
            alert.paymentId.isNotEmpty() &&
            source == prefs.getString("email", null) &&
            alert.ref.matches(Regex("[0-9]{12}")) &&
            Push.ready &&
            BuildConfig.VERIFY_URL.startsWith("https://")
        ) {
            Merchant.check(context, id)
        }
        return true
    }
}

class CodeActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val key = intent.getStringExtra("id").orEmpty()
        val secret = Alerts.codes[key]
        if (getSystemService(KeyguardManager::class.java).isDeviceLocked ||
            secret == null ||
            secret.until <= System.currentTimeMillis()
        ) {
            Toast.makeText(this, "Code unavailable. Open the original email.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        Handler(mainLooper).postDelayed(
            { finish() },
            (secret.until - System.currentTimeMillis()).coerceAtLeast(0)
        )

        setContent {
            MaterialTheme {
                AlertDialog(
                    onDismissRequest = { finish() },
                    title = { Text(words.otp) },
                    text = { Text(secret.code, fontSize = 36.sp) },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                if (Alerts.codes[key] == secret &&
                                    secret.until > System.currentTimeMillis() &&
                                    !getSystemService(KeyguardManager::class.java).isDeviceLocked
                                ) {
                                    copyCode(secret.code)
                                }
                                finish()
                            }
                        ) {
                            Text(label("Copy code"))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { finish() }) {
                            Text(label("Close"))
                        }
                    }
                )
            }
        }
    }

    override fun onStop() {
        super.onStop()
        finish()
    }

    private fun copyCode(value: String) {
        val clipboard = getSystemService(ClipboardManager::class.java)
        val clip = ClipData.newPlainText("MailAlert code", value)
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        clipboard.setPrimaryClip(clip)
        val stamp = clipboard.primaryClipDescription?.timestamp
        config.edit().putLong("clipTime", stamp ?: 0L).apply()
        Handler(mainLooper).postDelayed({ clearOldClip(applicationContext) }, 60_000L)
    }
}

fun clearOldClip(context: Context, force: Boolean = false) {
    val stamp = context.config.getLong("clipTime", 0)
    if (stamp <= 0L || (!force && System.currentTimeMillis() - stamp < 60_000L)) return
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    val desc = clipboard.primaryClipDescription ?: return
    if (desc.timestamp == stamp && desc.label == "MailAlert code") {
        clipboard.clearPrimaryClip()
    }
    context.config.edit().remove("clipTime").apply()
}
