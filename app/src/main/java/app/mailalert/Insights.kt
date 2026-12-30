package app.mailalert

import android.app.*
import android.content.Context
import androidx.work.*
import java.time.*
import java.util.concurrent.TimeUnit

const val DAY=86400000L
data class Pattern(val party:String,val amount:Long,val days:Int,val next:LocalDate)
private fun Entry.identity()=listOf(bank,account,party.trim().lowercase(),amount.toString())
fun recurring(rows:List<Entry>,today:LocalDate=LocalDate.now()):List<Pattern> =
    rows.filter { it.debit && it.party.isNotBlank() }.groupBy { it.identity() }.values.mapNotNull { group->
        val dates=group.map { Instant.ofEpochMilli(it.time).atZone(ZoneId.systemDefault()).toLocalDate() }
            .distinct().sortedDescending()
        if(dates.size<3) return@mapNotNull null
        val gaps=dates.take(3).zipWithNext { a,b-> a.toEpochDay()-b.toEpochDay() }
        val period=when {
            gaps.all { it in 6L..8L } -> 7
            gaps.all { it in 26L..34L } -> 30
            else -> return@mapNotNull null
        }
        val next=if(period==7) dates.first().plusWeeks(1) else dates.first().plusMonths(1)
        if(next.isBefore(today.minusDays(4))) null else Pattern(group.first().party,group.first().amount,period,next)
    }.sortedBy { it.next }

enum class Concern { Large, Rapid, Repeat }
fun concern(e:Entry,previous:List<Entry>):Concern? {
    if(!e.debit) return null
    val prior=previous.filter { it.isCounted() && it.debit && it.bank==e.bank && it.account==e.account &&
        it.id!=e.id && e.time-it.time in 0L..30*DAY }
    if(e.party.isNotBlank() && prior.any { e.time-it.time<=120000 && it.identity()==e.identity() })
        return Concern.Repeat
    if(prior.count { e.time-it.time<=300000 }>=2) return Concern.Rapid
    val values=prior.map { it.amount }.sorted()
    if(values.size>=5 && e.amount>=100000 && e.amount>=values[values.size/2]*5) return Concern.Large
    return null
}

data class Words(val debit:String,val credit:String,val otp:String,val open:String,val check:String,
    val daily:String,val review:String,val copied:String,val speech:String)
val languages=mapOf(
    "en" to Words("Spent","Received","Verification code","View email","Check this payment","Daily report","Review email","Tap to reveal or copy","Email reports a credit of %s. Verify with your bank."),
    "hi" to Words("खर्च","प्राप्त","सत्यापन कोड","ईमेल खोलें","भुगतान जाँचें","दैनिक रिपोर्ट","ईमेल जाँचें","कोड देखने या कॉपी करने के लिए टैप करें","ईमेल के अनुसार %s जमा हुए। बैंक में पुष्टि करें।"),
    "mni" to Words("ꯊꯥꯗꯣꯛꯈ꯭ꯔꯦ","ꯐꯪꯈ꯭ꯔꯦ","OTP","ꯏꯃꯦꯜ ꯍꯥꯡꯕꯤꯌꯨ","ꯁꯦꯜ ꯆꯦꯛꯁꯤꯟꯕꯤꯌꯨ","ꯅꯨꯃꯤꯠꯀꯤ ꯄꯥꯎ","ꯏꯃꯦꯜ ꯌꯦꯡꯕꯤꯌꯨ","OTP ꯌꯦꯡꯅꯕ ꯅꯝꯕꯤꯌꯨ","ꯏꯃꯦꯜꯒꯤ ꯃꯇꯨꯡ ꯏꯟꯅ %s ꯐꯪꯈ꯭ꯔꯦ꯫ ꯕꯦꯉ꯭ꯛꯇ ꯌꯦꯡꯕꯤꯌꯨ꯫"),
    "bn" to Words("খরচ","জমা","যাচাইকরণ কোড","ইমেল খুলুন","পেমেন্ট যাচাই করুন","দৈনিক হিসাব","ইমেল যাচাই করুন","কোড দেখতে বা কপি করতে ট্যাপ করুন","ইমেল অনুযায়ী %s জমা হয়েছে। ব্যাঙ্কে যাচাই করুন।")
)
val Context.language get()=config.getString("language","en") ?: "en"
val Context.words get()=languages[language] ?: languages.getValue("en")

fun Context.reports(enabled:Boolean){
    val manager=WorkManager.getInstance(this)
    if(!enabled && !config.contains("email")){ manager.cancelUniqueWork("evening"); return }
    manager.enqueueUniquePeriodicWork("evening",ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<Evening>(30,TimeUnit.MINUTES).build())
}

class Evening(private val c:Context,params:WorkerParameters):Worker(c,params){
    override fun doWork():Result = synchronized(Store){
        val p=c.config
        val now=ZonedDateTime.now()
        val date=now.toLocalDate()
        val nm=c.getSystemService(NotificationManager::class.java)
        if(!p.contains("email") || !nm.areNotificationsEnabled()) return Result.success()
        nm.createNotificationChannel(NotificationChannel("reports","Reports and reminders",NotificationManager.IMPORTANCE_DEFAULT))
        if(nm.getNotificationChannel("reports").importance==NotificationManager.IMPORTANCE_NONE) return Result.success()
        val db=Store.records(c)
        val tap=PendingIntent.getActivity(c,0,android.content.Intent(c,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        if(now.hour>=9){
            val due=db.reminders().filter { due(it.day,date) }
            if(due.isNotEmpty() && p.getString("dueDate",null)!=date.toString()){
                nm.notify(31,Notification.Builder(c,"reports").setSmallIcon(R.drawable.alert).setContentTitle("Due today")
                    .setContentText(due.joinToString { it.name+" "+money(it.amount) }).setContentIntent(tap)
                    .setAutoCancel(true).setVisibility(Notification.VISIBILITY_SECRET).build())
                p.edit().putString("dueDate",date.toString()).apply()
            }
            if(p.getBoolean("repeat",false) && p.getString("repeatDate",null)!=date.toString() &&
                db.history().any { it.pinned && !it.opened && !it.archived }){
                nm.notify(32,Notification.Builder(c,"reports").setSmallIcon(R.drawable.alert).setContentTitle("Unread pinned alerts")
                    .setContentText("Review your saved bank messages").setContentIntent(tap)
                    .setAutoCancel(true).setVisibility(Notification.VISIBILITY_SECRET).build())
                p.edit().putString("repeatDate",date.toString()).apply()
            }
        }
        if(now.hour<20 || !p.contains("email") || !p.getBoolean("report",false) ||
            p.getString("reported",null)==date.toString() || !nm.areNotificationsEnabled()) return Result.success()
        val from=date.atStartOfDay(now.zone).toInstant().toEpochMilli()
        val rows=Store.records(c).history().filter { it.time>=from && it.isCounted() && it.event!="Refund" }
        val words=c.words
        val body=words.credit+"  "+money(rows.filterNot { it.debit }.sumOf { it.amount })+
            "    ·    "+words.debit+"  "+money(rows.filter { it.debit }.sumOf { it.amount })
        nm.notify(29,Notification.Builder(c,"reports").setSmallIcon(R.drawable.alert).setContentTitle(words.daily)
            .setContentText(body).setVisibility(Notification.VISIBILITY_SECRET).setAutoCancel(true).setContentIntent(tap).build())
        p.edit().putString("reported",date.toString()).apply()
        Result.success()
    }
}
