@file:Suppress("DEPRECATION")
package app.mailalert

import android.content.Context
import androidx.work.*
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import org.json.JSONObject
import java.net.URL
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

object Push {
    val ready = listOf(BuildConfig.PROJECT_ID,BuildConfig.APP_ID,BuildConfig.API_KEY,
        BuildConfig.SENDER_ID,BuildConfig.WEB_CLIENT).all { it.isNotBlank() } &&
        BuildConfig.RELAY_URL.startsWith("https://")

    fun signIn(c:Context)=GoogleSignIn.getClient(c,GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
        .requestEmail().requestIdToken(BuildConfig.WEB_CLIENT).setAccountName(requireNotNull(c.config.getString("email",null))).build())

    @Synchronized fun messaging(c:Context):FirebaseMessaging {
        if(FirebaseApp.getApps(c).none { it.name==FirebaseApp.DEFAULT_APP_NAME }){
            FirebaseApp.initializeApp(c,FirebaseOptions.Builder().setProjectId(BuildConfig.PROJECT_ID)
                .setApplicationId(BuildConfig.APP_ID).setApiKey(BuildConfig.API_KEY)
                .setGcmSenderId(BuildConfig.SENDER_ID).build())
        }
        return FirebaseMessaging.getInstance()
    }

    fun renew(c:Context){
        if(!ready || !c.config.getBoolean("push",false)) return
        WorkManager.getInstance(c).enqueueUniqueWork("watch",ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<Watch>().setConstraints(Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }

    fun disable(c:Context){
        val enabled=c.config.getBoolean("push",false)
        c.config.edit().remove("push").remove("watchUntil").remove("watchError").apply()
        WorkManager.getInstance(c).cancelUniqueWork("watch")
        if(ready && enabled && c.config.contains("email")){
            val ctx=c.applicationContext
            val identity=signIn(ctx)
            val service=messaging(ctx)
            java.util.concurrent.Executors.newSingleThreadExecutor().also { pool->
                pool.execute {
                    try {
                        val id=Tasks.await(identity.silentSignIn(),15,TimeUnit.SECONDS)
                        val token=Tasks.await(service.token,15,TimeUnit.SECONDS)
                        if(!ctx.config.getBoolean("push",false))
                            register(requireNotNull(id.idToken),token,true)
                    } catch(_:Exception) {
                        // Offline routes expire automatically. Local reception stops immediately.
                    } finally {
                        if(!ctx.config.getBoolean("push",false)) service.deleteToken()
                        pool.shutdown()
                    }
                }
            }
        }
    }

    fun register(idToken:String,device:String,remove:Boolean=false)=post(BuildConfig.RELAY_URL,idToken,
        JSONObject().put("token",device).put("remove",remove))
    fun post(endpoint:String,idToken:String,data:JSONObject){
        require(endpoint.startsWith("https://"))
        val conn=URL(endpoint).openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects=false
            conn.requestMethod="POST"
            conn.connectTimeout=10000
            conn.readTimeout=20000
            conn.setRequestProperty("Authorization","Bearer "+idToken)
            conn.setRequestProperty("Content-Type","application/json")
            conn.doOutput=true
            conn.outputStream.use { it.write(data.toString().toByteArray()) }
            check(conn.responseCode==204)
        } finally { conn.disconnect() }
    }
}

class Watch(private val c:Context,params:WorkerParameters):Worker(c,params){
    override fun doWork():Result {
        val p=c.config
        val email=p.getString("email",null) ?: return Result.success()
        fun active()= !isStopped && Push.ready && p.getBoolean("push",false) && p.getString("email",null)==email
        if(!active()) return Result.success()
        return try {
            val identity=Tasks.await(Push.signIn(c).silentSignIn(),30,TimeUnit.SECONDS)
            check(email.equals(identity.email,true))
            val token=Tasks.await(Push.messaging(c).token,30,TimeUnit.SECONDS)
            if(!active()) return Result.success()
            Push.register(requireNotNull(identity.idToken),token)
            val result=Tasks.await(com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(c)
                .authorize(request(email)),30,TimeUnit.SECONDS)
            val api=Gmail(requireNotNull(result.accessToken))
            check(api.email().equals(email,true))
            val expiration=api.watch()
            if(active()) p.edit().putLong("watchUntil",expiration).remove("watchError").apply()
            Result.success()
        } catch(_:Exception){
            if(active()) p.edit().putBoolean("watchError",true).apply()
            if(runAttemptCount<3) Result.retry() else Result.failure()
        }
    }
}

class PushSignal:FirebaseMessagingService(){
    override fun onNewToken(token:String){ Push.renew(this) }
    override fun onMessageReceived(message:RemoteMessage){
        if(config.getBoolean("push",false) && message.data["event"]=="mail" && config.contains("email"))
            schedule(expedited=true)
    }
}

class MailApplication:android.app.Application(){
    override fun onCreate(){
        super.onCreate()
        val fallback=Thread.getDefaultUncaughtExceptionHandler()
        if(fallback!=null) Thread.setDefaultUncaughtExceptionHandler { thread,throwable->
            try { config.edit().putInt("crashes",config.getInt("crashes",0)+1).commit() }
            finally { fallback.uncaughtException(thread,throwable) }
        }
        if(Push.ready && config.getBoolean("push",false)) Push.messaging(this)
    }
}

class Merchant(private val c:Context,params:WorkerParameters):Worker(c,params){
    companion object {
        fun check(c:Context,id:String){
            WorkManager.getInstance(c).enqueueUniqueWork("verify-"+id,ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<Merchant>().setInputData(workDataOf("entry" to id)).build())
        }
    }
    override fun doWork():Result {
        val id=inputData.getString("entry") ?: return Result.failure()
        val p=c.config
        val session=p.getLong("start",0)
        fun enabled()=session!=0L && session==p.getLong("start",0) &&
            p.getBoolean("merchant",false) && p.getBoolean("speaker",false)
        val e=synchronized(Store){ if(enabled()) Store.records(c).get(id) else null } ?: return Result.success()
        if(e.debit || e.event.isNotBlank() || System.currentTimeMillis()-e.time !in 0L..120000L) return Result.success()
        return try {
            val identity=Tasks.await(Push.signIn(c).silentSignIn(),10,TimeUnit.SECONDS)
            check(identity.email.equals(e.source,true) && enabled())
            Push.post(BuildConfig.VERIFY_URL,requireNotNull(identity.idToken),JSONObject().put("id",e.paymentId)
                .put("ref",e.ref).put("amount",e.amount))
            synchronized(Store){
                if(enabled()){
                    val db=Store.records(c)
                    val current=db.get(id)
                    if(current!=null && current.event=="" && current.paymentId==e.paymentId){
                        db.update(current.copy(event="Captured"))
                        Speaker.credit(c,e.amount,e.time,verified=true)
                        p.edit().putLong("capture",System.currentTimeMillis()).apply()
                    }
                }
            }
            Result.success()
        } catch(_:Exception){ Result.failure() }
    }
}
