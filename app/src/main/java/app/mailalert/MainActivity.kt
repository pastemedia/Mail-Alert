package app.mailalert

import android.app.NotificationManager
import android.app.Activity.RESULT_OK
import android.content.*
import android.os.*
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.*
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.work.WorkManager
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.*

class MainActivity:FragmentActivity(){
    var message by mutableStateOf("")
    var unlocked by mutableStateOf(false)
    var revision by mutableIntStateOf(0)
    private val changes=SharedPreferences.OnSharedPreferenceChangeListener { _,_-> revision++ }
    private val auth by lazy { Identity.getAuthorizationClient(this) }
    private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()){
        revision++
        if(it && config.contains("email")) schedule(expedited=true)
        message=if(it) "Alerts enabled" else "Allow notifications in Android settings to receive alerts."
    }
    private val consent=registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()){
        runCatching { complete(auth.getAuthorizationResultFromIntent(it.data)) }
            .onFailure { message="Gmail access was not granted." }
    }

    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        Alerts.channels(this)
        config.registerOnSharedPreferenceChangeListener(changes)
        if(config.contains("email")) {
            schedule(true)
            schedule(expedited=true)
            reports(true)
        }
        setContent { MailApp(this) }
    }
    override fun onDestroy(){
        config.unregisterOnSharedPreferenceChangeListener(changes)
        super.onDestroy()
    }
    override fun onResume(){
        super.onResume()
        revision++
        if(config.getInt("waiting",0)>0 && getSystemService(NotificationManager::class.java).areNotificationsEnabled()) schedule(expedited=true)
    }
    override fun onWindowFocusChanged(hasFocus:Boolean){
        super.onWindowFocusChanged(hasFocus)
        if(hasFocus) clearOldClip(this)
    }
    override fun onStop(){ unlocked=false; super.onStop() }

    fun notifications(){
        if(Build.VERSION.SDK_INT>=33 && !getSystemService(NotificationManager::class.java).areNotificationsEnabled())
            permission.launch("android.permission.POST_NOTIFICATIONS")
        else startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))
    }
    fun connect()=connectAccount(config.getString("email",null))
    fun connectAccount(address:String?){
        message="Requesting read-only Gmail access…"
        auth.authorize(request(address)).addOnSuccessListener { result->
            if(result.hasResolution()) consent.launch(IntentSenderRequest.Builder(result.pendingIntent!!.intentSender).build())
            else complete(result)
        }.addOnFailureListener { message="Sign-in failed. Check Google Play services and OAuth registration." }
    }
    private fun complete(result:AuthorizationResult){
        lifecycleScope.launch {
            try {
                val email=withContext(Dispatchers.IO){ Gmail(result.accessToken ?: throw NeedsLogin()).email() }
                val previous=config.getString("email",null)
                if(previous!=null && previous!=email && email !in mailboxes()){
                    config.edit().putStringSet("others",config.getStringSet("others",emptySet()).orEmpty()+email)
                        .putLong("start:"+email,System.currentTimeMillis()).apply()
                }
                if(previous==null) config.edit().putString("email",email).putLong("start",System.currentTimeMillis()).apply()
                schedule(true)
                reports(true)
                schedule(expedited=true)
                message="Connected. Watching new emails."
            }catch(e:Exception){ message="Cannot read the Gmail profile. Check API access." }
        }
    }
    private val pushConsent=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){
        if(it.resultCode==RESULT_OK && config.contains("email")){
            config.edit().putBoolean("push",true).apply()
            Push.renew(this)
            message="Setting up push delivery…"
        }else message="Push sign-in was cancelled or unavailable."
    }
    fun enablePush(){ pushConsent.launch(Push.signIn(this).signInIntent) }
    fun erase()=verify { eraseLocal() }
    private fun eraseLocal(){
        clearOldClip(this,true)
        Speaker.stop()
        Push.disable(this)
        WorkManager.getInstance(this).apply { cancelUniqueWork("mail"); cancelUniqueWork("reconcile"); cancelUniqueWork("evening"); cancelUniqueWork("recheck") }
        synchronized(Store) {
            Alerts.codes.clear()
            getSystemService(NotificationManager::class.java).cancelAll()
            Store.erase(this)
        }
        unlocked=false
        message="Local data erased. Remove MailAlert in Google Account connections to revoke the Google grant."
    }
    fun verify(action:()->Unit){
        val authTypes=BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if(BiometricManager.from(this).canAuthenticate(authTypes)!=BiometricManager.BIOMETRIC_SUCCESS){
            message="Set a secure screen lock in Android settings first."
            return
        }
        BiometricPrompt(this,mainExecutor,object:BiometricPrompt.AuthenticationCallback(){
            override fun onAuthenticationSucceeded(result:BiometricPrompt.AuthenticationResult){ action() }
            override fun onAuthenticationError(code:Int,error:CharSequence){ message=error.toString() }
        }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock MailAlert")
            .setAllowedAuthenticators(authTypes).build())
    }
}
