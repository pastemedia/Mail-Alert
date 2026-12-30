package app.mailalert

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.util.Locale

object Speaker {
    private val main=Handler(Looper.getMainLooper())
    private var engine:TextToSpeech?=null
    private data class Line(val amount:Long,val date:Long,val sample:Boolean,val verified:Boolean)
    private val queue=ArrayDeque<Line>()
    private var ready=false
    private val shutdown=Runnable {
        engine?.stop()
        engine?.shutdown()
        engine=null
        queue.clear()
        ready=false
    }
    fun stop(){ main.post(shutdown) }
    private fun allowed(c:Context)=c.config.getBoolean("speaker",false) &&
        openHour(java.time.LocalTime.now().hour,c.config.getInt("fromHour",0),c.config.getInt("toHour",0)) &&
        !c.getSystemService(KeyguardManager::class.java).isDeviceLocked &&
        c.getSystemService(AudioManager::class.java).ringerMode==AudioManager.RINGER_MODE_NORMAL &&
        c.getSystemService(NotificationManager::class.java).currentInterruptionFilter==NotificationManager.INTERRUPTION_FILTER_ALL

    fun credit(c:Context,amount:Long,time:Long,sample:Boolean=false,verified:Boolean=false){
        val ctx=c.applicationContext
        main.post {
            if(!allowed(ctx)) return@post
            queue.addLast(Line(amount,time,sample,verified))
            main.removeCallbacks(shutdown)
            main.postDelayed(shutdown,30000)
            if(engine==null){
                engine=TextToSpeech(ctx){ status-> main.post {
                    if(status==TextToSpeech.SUCCESS){
                        ready=true
                        speak(ctx)
                    }else unavailable(ctx)
                } }
            }else if(ready) speak(ctx)
        }
    }
    private fun unavailable(c:Context){
        c.config.edit().putBoolean("noVoice",true).apply()
        shutdown.run()
    }
    private fun speak(c:Context){
        val tts=engine ?: return
        val offline=tts.voices.orEmpty().filterNot { it.isNetworkConnectionRequired }
        val voice=offline.firstOrNull { it.name==c.config.getString("voice","") && it.locale.language==c.language } ?:
            offline.firstOrNull { it.locale.language==c.language } ?:
            offline.firstOrNull { it.locale.language=="en" } ?: return unavailable(c)
        if(tts.setVoice(voice)==TextToSpeech.ERROR) return unavailable(c)
        c.config.edit().putStringSet("voices",offline.filter { it.locale.language==c.language }.map { it.name }.toSet()).apply()
        tts.setSpeechRate(c.config.getFloat("rate",1f))
        tts.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        val words=languages.getValue(voice.locale.language)
        c.config.edit().remove("noVoice").apply()
        while(queue.isNotEmpty()){
            val (amount,date,sample,verified)=queue.removeFirst()
            if(!sample && c.config.getBoolean("merchant",false)!=verified) continue
            if(!allowed(c) || System.currentTimeMillis()-date !in 0L..120000L) continue
            val value=amount.toBigDecimal().movePointLeft(2).stripTrailingZeros().toPlainString()
            val currency=when(voice.locale.language){"hi"->"रुपये";"bn"->"টাকা";"mni"->"ꯂꯨꯄꯥ";else->"rupees"}
            val text=if(verified) "Razorpay capture. "+value+" rupees. Check settlement separately."
                else if(!sample && voice.locale.language=="en" && c.config.getString("phrase","")=="Brief")
                    "Unverified email. "+value+" rupees."
                else if(!sample && voice.locale.language=="en" && c.config.getString("phrase","")=="Check bank")
                    "Please check your bank. An email mentions "+value+" rupees."
                else (if(sample) "Demo. " else "")+String.format(Locale.ROOT,words.speech,value+" "+currency)
            val params=android.os.Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME,c.config.getFloat("volume",0.8f)) }
            if(tts.speak(text,TextToSpeech.QUEUE_ADD,params,date.toString())==TextToSpeech.ERROR) return unavailable(c)
        }
    }
}
