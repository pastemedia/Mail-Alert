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
    private val main = Handler(Looper.getMainLooper())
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

    private fun allowed(context: Context): Boolean =
        context.config.getBoolean("speaker", false) &&
            openHour(LocalTime.now().hour, context.config.getInt("fromHour", 0), context.config.getInt("toHour", 0)) &&
            !context.getSystemService(KeyguardManager::class.java).isDeviceLocked &&
            context.getSystemService(AudioManager::class.java).ringerMode == AudioManager.RINGER_MODE_NORMAL &&
            context.getSystemService(NotificationManager::class.java).currentInterruptionFilter ==
            NotificationManager.INTERRUPTION_FILTER_ALL

    fun credit(context: Context, amount: Long, time: Long, sample: Boolean = false, verified: Boolean = false) {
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

        val voiceWords = languages[voice.locale.language] ?: languages.getValue("en")
        while (queue.isNotEmpty()) {
            val (amount, date, sample, verified) = queue.removeFirst()
            if (!sample && prefs.getBoolean("merchant", false) != verified) continue
            if (!allowed(context) || System.currentTimeMillis() - date !in 0L..120_000L) continue

            val value = amount.toBigDecimal().movePointLeft(2).stripTrailingZeros().toPlainString()
            val currency = when (voice.locale.language) {
                "hi" -> "रुपये"
                "bn" -> "টাকা"
                "mni" -> "ꯂꯨꯄꯥ"
                else -> "rupees"
            }
            val text = when {
                verified -> "Razorpay capture. $value rupees. Check settlement separately."
                !sample && voice.locale.language == "en" && prefs.getString("phrase", "") == "Brief" ->
                    "Unverified email. $value rupees."
                !sample && voice.locale.language == "en" && prefs.getString("phrase", "") == "Check bank" ->
                    "Please check your bank. An email mentions $value rupees."
                else -> (if (sample) "Demo. " else "") + String.format(Locale.ROOT, voiceWords.speech, "$value $currency")
            }
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, prefs.getFloat("volume", 0.8f))
            }
            if (tts.speak(text, TextToSpeech.QUEUE_ADD, params, date.toString()) == TextToSpeech.ERROR) {
                return unavailable(context)
            }
        }
    }
}
