package app.mailalert

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.time.LocalTime
import java.util.Locale

object Speaker {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var engine: TextToSpeech? = null

    private data class Line(val amount: Long, val date: Long, val sample: Boolean, val verified: Boolean)

    private val queue = ArrayDeque<Line>()
    private var ready = false

    private val shutdown = Runnable {
        engine?.stop()
        engine?.shutdown()
        engine = null
        queue.clear()
        ready = false
    }

    fun stop() {
        main.post(shutdown)
    }

    /**
     * Pure-logic check returning a human-readable reason when speech cannot play, or null if allowed.
     */
    fun blockReason(
        speakerEnabled: Boolean,
        hour: Int,
        fromHour: Int,
        toHour: Int,
        deviceLocked: Boolean,
        ringerNormal: Boolean,
        dndAllowsAll: Boolean
    ): String? = when {
        !speakerEnabled -> "Turn on Payment speaker first."
        !openHour(hour, fromHour, toHour) -> "Outside active speaking hours (${String.format(Locale.ROOT, "%02d:00–%02d:00", fromHour, toHour)})."
        deviceLocked -> "Unlock your phone to hear payment speech."
        !ringerNormal -> "Phone is on silent or vibrate. Switch to normal sound mode to hear speech."
        !dndAllowsAll -> "Do Not Disturb is active. Disable Do Not Disturb to hear speech."
        else -> null
    }

    fun checkStatus(context: Context): String? {
        val prefs = context.config
        return blockReason(
            speakerEnabled = prefs.getBoolean("speaker", false),
            hour = LocalTime.now().hour,
            fromHour = prefs.getInt("fromHour", 0),
            toHour = prefs.getInt("toHour", 0),
            deviceLocked = context.getSystemService(KeyguardManager::class.java).isDeviceLocked,
            ringerNormal = context.getSystemService(AudioManager::class.java).ringerMode == AudioManager.RINGER_MODE_NORMAL,
            dndAllowsAll = context.getSystemService(NotificationManager::class.java).currentInterruptionFilter ==
                NotificationManager.INTERRUPTION_FILTER_ALL
        )
    }

    fun formatAnnouncement(
        amountPaise: Long,
        languageCode: String,
        phrase: String,
        sample: Boolean,
        verified: Boolean
    ): String {
        val value = amountPaise.toBigDecimal().movePointLeft(2).stripTrailingZeros().toPlainString()
        val currency = when (languageCode) {
            "hi" -> "रुपये"
            "bn" -> "টাকা"
            "mni" -> "ꯂꯨꯄꯥ"
            else -> "rupees"
        }
        val voiceWords = languages[languageCode] ?: languages.getValue("en")
        return when {
            verified -> "Razorpay capture. $value rupees. Check settlement separately."
            !sample && languageCode == "en" && phrase == "Brief" ->
                "Unverified email. $value rupees."
            !sample && languageCode == "en" && phrase == "Check bank" ->
                "Please check your bank. An email mentions $value rupees."
            else -> (if (sample) "Demo. " else "") + String.format(Locale.ROOT, voiceWords.speech, "$value $currency")
        }
    }

    private fun allowed(context: Context): Boolean = checkStatus(context) == null

    fun credit(context: Context, amount: Long, time: Long, sample: Boolean = false, verified: Boolean = false): String? {
        val reason = checkStatus(context)
        if (reason != null) return reason

        val appContext = context.applicationContext
        main.post {
            if (!allowed(appContext)) return@post
            queue.addLast(Line(amount, time, sample, verified))
            main.removeCallbacks(shutdown)
            main.postDelayed(shutdown, 30_000L)
            if (engine == null) {
                engine = TextToSpeech(appContext) { status ->
                    main.post {
                        if (status == TextToSpeech.SUCCESS) {
                            ready = true
                            speak(appContext)
                        } else {
                            unavailable(appContext)
                        }
                    }
                }
            } else if (ready) {
                speak(appContext)
            }
        }
        return null
    }

    private fun unavailable(context: Context) {
        context.config.edit().putBoolean("noVoice", true).apply()
        shutdown.run()
    }

    private fun speak(context: Context) {
        val tts = engine ?: return
        val prefs = context.config
        val offline = tts.voices.orEmpty().filterNot { it.isNetworkConnectionRequired }
        val voice = offline.firstOrNull { it.name == prefs.getString("voice", "") && it.locale.language == context.language }
            ?: offline.firstOrNull { it.locale.language == context.language }
            ?: offline.firstOrNull { it.locale.language == "en" }
            ?: return unavailable(context)

        if (tts.setVoice(voice) == TextToSpeech.ERROR) return unavailable(context)

        prefs.edit()
            .putStringSet("voices", offline.filter { it.locale.language == context.language }.map { it.name }.toSet())
            .remove("noVoice")
            .apply()

        tts.setSpeechRate(prefs.getFloat("rate", 1f))
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )

        val phrase = prefs.getString("phrase", "Standard").orEmpty()
        while (queue.isNotEmpty()) {
            val (amount, date, sample, verified) = queue.removeFirst()
            if (!sample && prefs.getBoolean("merchant", false) != verified) continue
            if (!allowed(context) || System.currentTimeMillis() - date !in 0L..120_000L) continue

            val text = formatAnnouncement(amount, voice.locale.language, phrase, sample, verified)
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, prefs.getFloat("volume", 0.8f))
            }
            if (tts.speak(text, TextToSpeech.QUEUE_ADD, params, date.toString()) == TextToSpeech.ERROR) {
                return unavailable(context)
            }
        }
    }
}
