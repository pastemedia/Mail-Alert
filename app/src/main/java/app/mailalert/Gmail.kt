package app.mailalert

import android.accounts.Account
import android.content.Context
import android.net.Uri
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.text.Html
import android.util.Base64
import androidx.work.*
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

fun request(email:String?=null):AuthorizationRequest {
    val builder=AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/gmail.readonly")))
    if(email!=null) builder.setAccount(Account(email,"com.google"))
    return builder.build()
}

class NeedsLogin:Exception()
class Gmail(private val token:String) {
    private fun get(path:String,body:JSONObject?=null):JSONObject {
        val conn=URL("https://gmail.googleapis.com/gmail/v1/users/me/"+path).openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects=false
            conn.useCaches=false
            conn.connectTimeout=12000
            conn.readTimeout=18000
            conn.setRequestProperty("Authorization","Bearer "+token)
            if(body!=null){
                conn.requestMethod="POST"
                conn.doOutput=true
                conn.setRequestProperty("Content-Type","application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            when(conn.responseCode){
                401,403 -> throw NeedsLogin()
                404 -> if(path.startsWith("messages/")) throw java.io.FileNotFoundException() else throw IOException()
                200 -> return conn.inputStream.bufferedReader().use { JSONObject(it.readText()) }
                else -> throw IOException()
            }
        } finally { conn.disconnect() }
    }
    fun watch()=get("watch",JSONObject().put("topicName","projects/"+BuildConfig.PROJECT_ID+"/topics/mailalert")
        .put("labelIds",org.json.JSONArray().put("INBOX")).put("labelFilterBehavior","INCLUDE")).getLong("expiration")

    fun email()=get("profile").getString("emailAddress")

    fun ids(since:Long,extra:Set<String>):List<String> {
        val hosts=(banks.values.joinToString(" ").split(" ")+extra).joinToString(" ") { "from:"+it }
        val query="after:"+since/1000+" -in:sent -in:drafts {"+hosts+" OTP \"one time\" \"one-time\" \"verification code\" \"login code\"}"
        val result=mutableListOf<String>()
        var page=""
        do {
            val data=get("messages?maxResults=100&q="+Uri.encode(query)+"&pageToken="+Uri.encode(page))
            val messages=data.optJSONArray("messages")
            if(messages!=null) for(i in 0 until messages.length()) result.add(messages.getJSONObject(i).getString("id"))
            page=data.optString("nextPageToken")
        } while(page.isNotEmpty())
        return result
    }

    private fun body(part:JSONObject,type:String):String {
        if(part.optString("filename").isNotEmpty()) return ""
        if(part.optString("mimeType")==type){
            val data=part.optJSONObject("body")?.optString("data").orEmpty()
            val text=String(Base64.decode(data,Base64.URL_SAFE))
            return if(type=="text/html") Html.fromHtml(text,Html.FROM_HTML_MODE_COMPACT).toString() else text
        }
        val parts=part.optJSONArray("parts") ?: return ""
        return (0 until parts.length()).joinToString(" ") { body(parts.getJSONObject(it),type) }.trim()
    }

    fun read(id:String,extra:Set<String>):Pair<Long,Alert?> {
        val mail=get("messages/"+Uri.encode(id)+"?format=full")
        val part=mail.getJSONObject("payload")
        val headers=part.getJSONArray("headers")
        fun header(name:String)=(0 until headers.length()).map { headers.getJSONObject(it) }
            .firstOrNull { it.getString("name").equals(name,true) }?.getString("value").orEmpty()
        val from=header("From").trim().substringAfterLast('<').removeSuffix(">")
        val host=from.substringAfterLast('@',"").lowercase()
        val auth=header("Authentication-Results").trim()
        val valid=(0 until headers.length()).count { headers.getJSONObject(it).getString("name").equals("From",true) }==1 &&
            from.count { it=='@' }==1 && host.matches(Regex("[a-z0-9.-]+")) &&
            auth.startsWith("mx.google.com;",true) &&
            Regex("""(?i)\bdmarc=pass\b[^;]*\bheader\.from="""+Regex.escape(host)+"""(?=[;\s]|$)""").containsMatchIn(auth)
        val content=body(part,"text/plain").ifBlank { body(part,"text/html") }
        val text=header("Subject")+" "+content
        val parsed=Parser.parse(host,valid,text)
        // A user-added sender can request review, never give itself bank privileges.
        return mail.getLong("internalDate") to (parsed ?: if(valid && from.lowercase() in extra) Alert("Email",Kind.Review) else null)
    }
}

fun Context.schedule(periodic:Boolean=false,expedited:Boolean=false) {
    val work=WorkManager.getInstance(this)
    val online=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    if(periodic) work.enqueueUniquePeriodicWork("reconcile",ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<Sync>(15,TimeUnit.MINUTES).setConstraints(online).build())
    else work.enqueueUniqueWork("mail",ExistingWorkPolicy.KEEP,
        OneTimeWorkRequestBuilder<Sync>().addTag("immediate").setConstraints(online).apply {
            if(expedited && android.os.Build.VERSION.SDK_INT>=31) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        }.build())
    // Gmail search indexing can trail the notification. Coalesce bursts, then reconcile once.
    if(!periodic) work.enqueueUniqueWork("recheck",ExistingWorkPolicy.KEEP,
        OneTimeWorkRequestBuilder<Sync>().setConstraints(online).setInitialDelay(25,TimeUnit.SECONDS).build())
}

class GmailSignal:NotificationListenerService(){
    override fun onNotificationPosted(sbn:StatusBarNotification) {
        if(sbn.packageName=="com.google.android.gm" && config.contains("email") &&
            config.getBoolean("wake",false)) schedule(expedited=true)
    }
}

fun Context.mailboxes()=listOfNotNull(config.getString("email",null))+config.getStringSet("others",emptySet()).orEmpty()

class Sync(private val c:Context,params:WorkerParameters):Worker(c,params) {
    private val p=c.config
    override fun doWork():Result = synchronized(gate) {
        val boxes=c.mailboxes()
        if(boxes.isEmpty()) return Result.success()
        var failed=0
        var retry=false
        val generation=p.getLong("start",0)
        for((index,account) in boxes.withIndex()){
            if(isStopped || generation!=p.getLong("start",0)) return Result.success()
            try { sync(account,index==0,generation) } catch(e:Exception){
                failed++
                if(e is IOException) retry=true
            }
        }
        synchronized(Store){
            if(p.getLong("start",0)!=generation) return Result.success()
            val editor=p.edit()
            if(failed>0) editor.putString("error","Sync failed for $failed mailbox(es). Check access or reconnect.")
            else editor.remove("error")
            editor.apply()
        }
        if(retry && runAttemptCount<3 && !tags.contains("immediate")) Result.retry() else Result.success()
    }

    private fun sync(account:String,primary:Boolean,generation:Long){
        val suffix=if(primary) "" else ":"+account
        val start=p.getLong("start"+suffix,generation)
        val now=System.currentTimeMillis()
        fun active()= !isStopped && p.getLong("start",0)==generation && account in c.mailboxes()
        val auth=Tasks.await(Identity.getAuthorizationClient(c).authorize(request(account)),30,TimeUnit.SECONDS)
        val api=Gmail(auth.accessToken ?: throw NeedsLogin())
        if(!api.email().equals(account,true)) throw NeedsLogin()
        if(primary && p.getLong("watchUntil",0)<now+172800000L) Push.renew(c)
        val extra=p.getStringSet("senders",emptySet()).orEmpty()
        val pending=synchronized(Store){
            if(!active()) return
            Store.records(c).pending(account,now).associateBy { it.message }
        }
        val last=p.getLong("last"+suffix,start)
        val backfill=p.getLong("import"+suffix,0)
        val since=if(backfill>0) minOf(start,backfill) else queryStart(start,last)
        val ids=api.ids(since,extra)
        for(raw in (ids+pending.keys).distinct()){
            if(!active()) return
            val id=if(primary) raw else account+":"+raw
            val replay=raw in pending
            if(!replay && synchronized(Store){ !active() || Store.records(c).seen(id) }) continue
            val (date,a)=try { api.read(raw,extra) } catch (_:java.io.FileNotFoundException) {
                synchronized(Store){ if(active()) Store.records(c).delivered(id) }
                continue
            }
            synchronized(Store){
                if(!active()) return
                val db=Store.records(c)
                val current=System.currentTimeMillis()
                val cutoff=current-p.getInt("keep",180)*DAY
                var handled=true
                if(date>=cutoff && (replay || date>=since) && a!=null &&
                    (date>=start || backfill>0) && date<=current+60000){
                    val debit=a.kind==Kind.Debit
                    val financial=debit || a.kind==Kind.Credit
                    val old=db.get(id)
                    val duplicate=financial && old==null && a.ref.isNotBlank() &&
                        db.duplicate(a.bank,a.ref,debit,a.amount,a.last4)
                    if(!duplicate){
                        val entry=Entry(id,date,a.bank,debit,a.amount,a.last4,a.rail,a.party,a.ref,
                            event=a.event,category=category(a.party),source=account,paymentId=a.paymentId)
                        val flag=if(debit && p.getBoolean("fraud",true))
                            concern(entry,db.previous(a.bank,a.last4,date-30*DAY,date)) else null
                        val live=eligible(date,start,current,a.kind) && (replay || old==null) && old?.event.orEmpty() !in setOf("Ignored","Edited","Legacy")
                        // Persist only the Gmail pointer, never an OTP or the original email.
                        if(live) db.queue(Pending(id,account,raw,date+if(a.kind==Kind.OTP) a.validity else DAY))
                        if(financial && old==null) db.save(entry)
                        if(live) handled=Alerts.post(c,id,date,a,flag=flag,source=account,replay=replay)
                    }
                }
                db.mark(Seen(id,current))
                if(handled) db.delivered(id)
            }
        }
        synchronized(Store){
            if(!active()) return
            val db=Store.records(c)
            db.prune(now-31*DAY)
            db.expire(now)
            db.retain(now-p.getInt("keep",180)*DAY)
            val edit=p.edit().putLong("last"+suffix,now).putInt("waiting",db.waiting())
            if(backfill>0) edit.remove("import"+suffix)
            edit.apply()
        }
    }
    companion object { private val gate=Any() }
}
