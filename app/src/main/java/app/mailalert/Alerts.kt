package app.mailalert

import android.app.*
import android.content.*
import android.os.*
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.*
import androidx.compose.ui.unit.sp
import java.util.concurrent.ConcurrentHashMap

object Alerts {
    private val handler=Handler(Looper.getMainLooper())
    data class Secret(val code:String,val until:Long)
    val codes=ConcurrentHashMap<String,Secret>()

    fun channels(c:Context){
        val nm=c.getSystemService(NotificationManager::class.java)
        Kind.entries.forEach {
            val channel=NotificationChannel(it.name,it.name+" alerts",NotificationManager.IMPORTANCE_HIGH)
            channel.enableVibration(true)
            channel.lockscreenVisibility=Notification.VISIBILITY_SECRET
            nm.createNotificationChannel(channel)
        }
    }

    fun post(c:Context,id:String,date:Long,a:Alert,test:Boolean=false,flag:Concern?=null,source:String="",replay:Boolean=false):Boolean{
        val p=c.config
        if(!test && (!p.getBoolean(a.kind.name,true) || !p.getBoolean(a.bank,true))) return true
        val now=System.currentTimeMillis()
        val otp=a.kind==Kind.OTP
        val ttl=minOf(codeLifetime(date,now),date-now+a.validity,a.validity)
        if(otp && ttl<=0) return true
        if(!test && a.amount>0 && !amountAllowed(a.amount,p.getLong("min",0),
                p.getLong("max",Long.MAX_VALUE),p.getBoolean("small",true))) return true
        val nm=c.getSystemService(NotificationManager::class.java)
        if(!test && !p.getBoolean("notify."+a.bank+"."+a.last4,true)) return true
        if(!nm.areNotificationsEnabled()) return false
        channels(c)
        if(nm.getNotificationChannel(a.kind.name)?.importance==NotificationManager.IMPORTANCE_NONE) return false
        val intent=if(otp) Intent(c,CodeActivity::class.java).putExtra("id",id)
            else if(!test) Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://mail.google.com/mail/u/"+android.net.Uri.encode(source)+"/#all/"+android.net.Uri.encode(id.substringAfterLast(":"))))
            else Intent(c,MainActivity::class.java)
        val target=intent.setIdentifier(id)
        val tap=PendingIntent.getActivity(c,id.hashCode(),target,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val words=c.words
        val warning=flag!=null && p.getBoolean("fraud",true)
        val baseTitle=when(a.kind){
            Kind.OTP -> a.bank+" • "+words.otp
            Kind.Review -> words.review
            else -> money(a.amount)+"  ·  "+(if(a.kind==Kind.Debit) words.debit else words.credit)
        }
        val title=when {
            otp || a.kind==Kind.Review -> baseTitle
            a.event=="Refund" -> "Refund · "+money(a.amount)
            p.getBoolean("compact",false) -> a.bank+" · "+baseTitle
            else -> baseTitle
        }
        val details=when(a.kind){
            Kind.OTP -> words.copied
            Kind.Review -> words.open
            else -> listOfNotNull(if(warning) "⚠ "+words.check else null,a.bank,a.rail,a.party,a.last4.takeIf { it.isNotEmpty() }?.let { "••"+it },
                a.balance?.takeIf { p.getBoolean("balance",false) }?.let { "Balance "+money(it) })
                .filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "Transaction email" }
        }
        val builder=Notification.Builder(c,a.kind.name).setSmallIcon(R.drawable.alert)
            .setContentTitle((if(test) "Sample · " else if(replay) "Earlier · " else "")+title)
            .setContentText(details).setStyle(Notification.BigTextStyle().bigText(details))
            .setWhen(date).setAutoCancel(true).setContentIntent(tap)
            .setVisibility(Notification.VISIBILITY_SECRET)
        val accent=when {
            warning -> 0xffaa3d00
            otp -> 0xff5645c2
            a.kind==Kind.Credit -> 0xff006653
            else -> 0xff234b89
        }.toInt()
        builder.setColor(accent).setCategory(Notification.CATEGORY_MESSAGE)
            .setOnlyAlertOnce(true).setSubText(if(test) "Demo" else "MailAlert")
        if(a.amount>0){
            val icon=android.graphics.Bitmap.createBitmap(128,128,android.graphics.Bitmap.Config.ARGB_8888)
            val canvas=android.graphics.Canvas(icon)
            val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            paint.color=accent
            canvas.drawCircle(64f,64f,63f,paint)
            paint.color=android.graphics.Color.WHITE
            paint.textSize=78f
            paint.textAlign=android.graphics.Paint.Align.CENTER
            canvas.drawText(if(warning) "!" else if(a.kind==Kind.Credit) "↙" else "↗",64f,90f,paint)
            builder.setLargeIcon(icon)
        }
        if(otp){
            val item=Secret(a.code,now+ttl)
            codes[id]=item
            handler.postDelayed({ codes.remove(id,item) },ttl)
            builder.setTimeoutAfter(ttl)
        }
        if(!otp && !test) builder.addAction(Notification.Action.Builder(null,words.open,tap).build())
        try { nm.notify(id,1,builder.build()) } catch(_:SecurityException){ return false }
        if(!test) p.edit().putLong("deliveryDelay",maxOf(0,now-date)).putLong("posted",now).apply()
        if(a.kind==Kind.Credit && a.event.isEmpty() && !test && !replay && !p.getBoolean("merchant",false) && a.ref.isNotBlank() && a.last4.isNotBlank() && nm.getNotificationChannel(a.kind.name)?.importance!=NotificationManager.IMPORTANCE_NONE)
            Speaker.credit(c,a.amount,date)
        if(!test && !replay && p.getBoolean("merchant",false) && p.getBoolean("speaker",false) &&
            a.kind==Kind.Credit && a.event.isEmpty() && a.paymentId.isNotEmpty() && source==p.getString("email",null) &&
            a.ref.matches(Regex("[0-9]{12}")) && Push.ready && BuildConfig.VERIFY_URL.startsWith("https://"))
            Merchant.check(c,id)
        return true
    }
}

class CodeActivity:ComponentActivity(){
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val key=intent.getStringExtra("id").orEmpty()
        val secret=Alerts.codes[key]
        if(getSystemService(KeyguardManager::class.java).isDeviceLocked || secret==null || secret.until<=System.currentTimeMillis()){
            Toast.makeText(this,"Code unavailable. Open the original email.",Toast.LENGTH_LONG).show()
            finish()
            return
        }
        Handler(mainLooper).postDelayed({ finish() },(secret.until-System.currentTimeMillis()).coerceAtLeast(0))
        setContent {
            MaterialTheme {
                AlertDialog(onDismissRequest={ finish() },title={ Text(words.otp) },
                    text={ Text(secret.code,fontSize=36.sp) },
                    confirmButton={ TextButton(onClick={
                        if(Alerts.codes[key]==secret && secret.until>System.currentTimeMillis()
                            && !getSystemService(KeyguardManager::class.java).isDeviceLocked) copyCode(secret.code)
                        finish()
                    }){ Text(label("Copy code")) } },
                    dismissButton={ TextButton(onClick={finish()}){ Text(label("Close")) } })
            }
        }
    }
    override fun onStop(){ super.onStop(); finish() }

    private fun copyCode(value:String){
        val clipboard=getSystemService(ClipboardManager::class.java)
        val clip=ClipData.newPlainText("MailAlert code",value)
        clip.description.extras=PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE",true) }
        clipboard.setPrimaryClip(clip)
        val stamp=clipboard.primaryClipDescription?.timestamp
        config.edit().putLong("clipTime",stamp ?: 0L).apply()
        Handler(mainLooper).postDelayed({
            clearOldClip(applicationContext)
        },60000)
    }
}

fun clearOldClip(c:Context,force:Boolean=false){
    val stamp=c.config.getLong("clipTime",0)
    if(stamp<=0L || (!force && System.currentTimeMillis()-stamp<60000)) return
    val cb=c.getSystemService(ClipboardManager::class.java)
    val desc=cb.primaryClipDescription ?: return
    if(desc.timestamp==stamp && desc.label=="MailAlert code") cb.clearPrimaryClip()
    c.config.edit().remove("clipTime").apply()
}
