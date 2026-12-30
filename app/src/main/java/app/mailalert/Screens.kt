package app.mailalert

import android.app.NotificationManager
import android.content.*
import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter

private val pine=Color(0xff07584e)
private val muted:Color @Composable get()=MaterialTheme.colorScheme.onSurfaceVariant
private val coral:Color @Composable get()=MaterialTheme.colorScheme.error
private val lime=Color(0xffc6f996)
fun stamp(t:Long)=Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("dd MMM, h:mm a"))

@Composable fun Panel(content:@Composable ColumnScope.()->Unit){
    Surface(color=MaterialTheme.colorScheme.surface,shape=RoundedCornerShape(22.dp),modifier=Modifier.fillMaxWidth()){
        Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
    }
}
@Composable fun Heading(s:String)=Text(androidx.compose.ui.platform.LocalContext.current.label(s),fontSize=18.sp,fontWeight=FontWeight.Bold)
@Composable fun Note(s:String)=Text(androidx.compose.ui.platform.LocalContext.current.label(s),color=muted,fontSize=14.sp,lineHeight=20.sp)

@Composable fun MailApp(c:MainActivity){
    val p=c.config
    val revision=c.revision
    val email=p.getString("email",null)
    var tab by remember { mutableIntStateOf(0) }
    val names=listOf("Home","Inbox","Rules","Settings","Reports").map { c.label(it) }
    val icons=listOf(Icons.Default.Home,Icons.AutoMirrored.Filled.List,Icons.Default.CheckCircle,Icons.Default.Settings,Icons.Default.DateRange)
    val locked=p.getBoolean("lock",false) && !c.unlocked
    var entries by remember { mutableStateOf(emptyList<Entry>()) }
    var bank by remember { mutableStateOf("") }
    val nm=c.getSystemService(NotificationManager::class.java)
    val enabled=nm.areNotificationsEnabled()
    LaunchedEffect(revision,locked,email){
        entries=if(locked || email==null) emptyList() else withContext(Dispatchers.IO){
            runCatching { synchronized(Store){ if(p.contains("email")) Store.records(c).history() else emptyList() } }
                .getOrElse { c.message="Cannot unlock local history."; emptyList() }
        }
    }
    MaterialTheme(colorScheme=if(isSystemInDarkTheme()) darkColorScheme(primary=lime,secondaryContainer=pine) else lightColorScheme(primary=pine,secondaryContainer=lime,
        background=Color(0xfff2f6f3),onBackground=Color(0xff152d2a),surface=Color.White)){
        Scaffold(bottomBar={
            NavigationBar(containerColor=MaterialTheme.colorScheme.surface){
                names.forEachIndexed { i,name->
                    NavigationBarItem(tab==i,{tab=i},icon={ Icon(icons[i],null) },label={Text(name,maxLines=1)},alwaysShowLabel=tab==i)
                }
            }
        }){ pad->
            key(tab){
                LazyColumn(Modifier.padding(pad).fillMaxSize(),contentPadding=PaddingValues(18.dp),
                    verticalArrangement=Arrangement.spacedBy(14.dp)){
                    item {
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Text(if(tab==0) "MailAlert" else names[tab],Modifier.weight(1f),fontSize=30.sp,
                                fontWeight=FontWeight.Bold,letterSpacing=(-1).sp)
                            if(email!=null) IconButton(onClick={ c.schedule(); c.message="Refresh queued" }){
                                Icon(Icons.Default.Refresh,"Refresh Gmail",tint=MaterialTheme.colorScheme.primary)
                            }
                        }
                        if(!locked && c.message.isNotEmpty()) Text(c.message,Modifier.clickable { c.message="" }.padding(vertical=6.dp),color=MaterialTheme.colorScheme.primary)
                        p.getString("error",null)?.let { Text(it,color=coral) }
                    }
                    if(tab==0){
                        item { Summary(entries.filter { it.isCounted() && it.event!="Refund" },locked,email!=null,p.getLong("last",0)) }
                        if(!enabled) item { Button(onClick=c::notifications){ Text(c.label("Enable notifications")) } }
                        if(email==null) item { Connect(c) }
                        if(p.getInt("waiting",0)>0) item { Panel { Heading("Alerts waiting · "+p.getInt("waiting",0)); Note("Check notification access and individual channels."); Button(onClick=c::notifications){Text("Review permissions")} } }
                        if(email==null) item { Samples(c,enabled) }
                        if(!locked && email!=null && p.getLong("watchUntil",0)<System.currentTimeMillis() && (!p.getBoolean("wake",false) || !nm.isNotificationListenerAccessGranted(ComponentName(c,GmailSignal::class.java)))) item {
                            TextButton(onClick={tab=3}){Text("Set up faster Gmail alerts →")}
                        }
                    }
                    if(locked) item { Button(onClick={c.verify { c.unlocked=true }}){ Text(c.label("Unlock history")) } }
                    if(tab==0 && !locked && (email!=null || tab==1)){
                        if(tab==0 && p.getBoolean("patterns",true)) item { Insights(entries.filter { it.isCounted() }) }
                        item { Heading(c.label("Recent transactions")) }
                        if(entries.isEmpty()) item { Note("New transactions appear after sync.") }
                        items(entries.filterNot { it.archived }.take(8),key={it.id}) { e->
                            EntryCard(c,e,false){ bank=e.bank; tab=1 }
                        }
                    }
                    if(!locked && tab==1) item { Inbox(c,entries,bank){bank=it} }
                    if(!locked && tab==4) item { Reports(c,entries,revision) }
                    if(!locked && tab==2) item { Rules(c,revision) }
                    if(!locked && tab==3) item { Preferences(c,enabled,revision) }
                }
            }
        }
    }
}

@Composable private fun Summary(rows:List<Entry>,locked:Boolean,connected:Boolean,last:Long){
    val start=LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val today=rows.filter { it.time>=start }
    Column(Modifier.fillMaxWidth().background(pine,RoundedCornerShape(26.dp)).padding(22.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)){
        Text(if(connected) "TODAY  /  EMAIL ALERTS" else "BANKING  /  OTP",color=lime,fontSize=12.sp,letterSpacing=1.5.sp)
        if(!connected) Text("Spot small payments.",fontSize=30.sp,lineHeight=35.sp,color=Color.White,fontWeight=FontWeight.Bold)
        else if(locked) Text("History locked",color=Color.White,fontSize=24.sp)
        else Row {
            listOf(false,true).forEach { debit->
                Column(Modifier.weight(1f)){
                    Text(androidx.compose.ui.platform.LocalContext.current.label(if(debit) "Debit" else "Credit"),color=Color.White)
                    Text(money(today.filter {it.debit==debit}.sumOf { it.amount }),color=if(debit) Color.White else lime,
                        fontSize=22.sp,fontWeight=FontWeight.Bold)
                }
            }
        }
        Text(if(!connected) "Get private alerts from Gmail, even for ₹1." else if(last==0L) "Waiting for first sync" else "Last sync · "+stamp(last),
            color=Color.White,fontSize=13.sp)
    }
}

@Composable private fun Connect(c:MainActivity){
    Panel {
        Heading(c.config.getString("email",null) ?: "Connect your Gmail")
        Note("Read-only access covers your mailbox. MailAlert checks new bank and code emails on this phone. No mail is sent or changed.")
        Button(onClick=c::connect,modifier=Modifier.fillMaxWidth()){
            Text(if(c.config.contains("email")) "Reconnect Google account" else c.label("Continue with Google"))
        }
    }
}

@Composable private fun Samples(c:MainActivity,enabled:Boolean){
    Panel {
        Heading(c.label("Try a notification"))
        Note("Fictional alerts stay out of your history.")
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            listOf("₹150 spent" to Alert("HDFC",Kind.Debit,15000,"4521","UPI","Grocer"),
                "OTP" to Alert("SBI",Kind.OTP,code="482916"),
                "+₹350" to Alert("ICICI",Kind.Credit,35000,"7823","UPI","Rahul")).forEach { (label,a)->
                OutlinedButton(onClick={
                    if(!enabled) c.notifications() else Alerts.post(c,"sample"+a.kind,System.currentTimeMillis(),a,true)
                },contentPadding=PaddingValues(horizontal=12.dp)){Text(label)}
            }
        }
    }
}

@Composable fun Toggle(c:MainActivity,key:String,label:String,default:Boolean=true,revision:Int){
    var checked by remember(revision){mutableStateOf(c.config.getBoolean(key,default))}
    Row(verticalAlignment=Alignment.CenterVertically){
        Text(c.label(label),Modifier.weight(1f))
        Switch(checked,{ checked=it; c.config.edit().putBoolean(key,it).apply() })
    }
}

@Composable private fun Rules(c:MainActivity,r:Int){
    val p=c.config
    var low by remember {mutableStateOf((p.getLong("min",0)/100).toString())}
    var high by remember {mutableStateOf(if(p.contains("max")) (p.getLong("max",0)/100).toString() else "")}
    Panel {
        Heading("Alert types")
        Kind.entries.forEach { Toggle(c,it.name,if(it==Kind.Review) "Unverified email notices" else it.name,true,r) }
        Toggle(c,"small","Include amounts below ₹500",true,r)
        Note("Filters affect popups only. Transaction history keeps all recognised payments.")
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
            OutlinedTextField(low,{low=it.filter(Char::isDigit).take(10)},Modifier.weight(1f),label={Text("Min ₹")})
            OutlinedTextField(high,{high=it.filter(Char::isDigit).take(10)},Modifier.weight(1f),label={Text("Max ₹")})
        }
        Note("Whole rupees, inclusive. Leave maximum blank for no limit.")
        Button(onClick={
            val min=(low.toLongOrNull() ?: 0)*100
            val max=high.toLongOrNull()?.times(100)
            if(max!=null && max<min) c.message="Maximum must be at least the minimum."
            else {
                p.edit().putLong("min",min).also { if(max==null) it.remove("max") else it.putLong("max",max) }.apply()
                c.message="Limits saved"
            }
        }){Text(c.label("Save limits"))}
        HorizontalDivider()
        Toggle(c,"compact","Bank first in popup",false,r)
        Toggle(c,"repeat","Repeat pinned unread alerts daily",false,r)
        Heading("Banks")
        banks.forEach { (bank,hosts)-> Toggle(c,bank,bank,true,r); Note(hosts) }
    }
}

@Composable private fun Preferences(c:MainActivity,enabled:Boolean,r:Int){
    val p=c.config
    val nm=c.getSystemService(NotificationManager::class.java)
    val granted=nm.isNotificationListenerAccessGranted(ComponentName(c,GmailSignal::class.java))
    var erase by remember {mutableStateOf(false)}
    Column(verticalArrangement=Arrangement.spacedBy(14.dp)){
        Connect(c)
        Delivery(c,r)
        Controls(c,r)
        Extras(c,r)
        Panel {
            Heading("Android delivery")
            Note(if(enabled) "Notifications allowed" else "Android notifications are off")
            Button(onClick=c::notifications){ Text("Android notification settings") }
            Note("Choose a channel in Android settings to change sound, vibration or popups. Alerts stay hidden on the lock screen.")
            Toggle(c,"wake","Check on Gmail notifications",false,r)
            Note("Optional notification access lets Android deliver notifications from all apps. MailAlert only checks the app name to trigger Gmail sync. Otherwise checks run about every 15 minutes or later.")
            OutlinedButton(onClick={c.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))}){
                Text(if(granted) "Manage notification access" else "Grant notification access")
            }
            Toggle(c,"balance","Include available balance",false,r)
        }
        Samples(c,enabled)
        Panel {
            Heading("Privacy")
            Row(verticalAlignment=Alignment.CenterVertically){
                Text("App lock · biometric or screen lock",Modifier.weight(1f))
                Switch(p.getBoolean("lock",false),{ value-> c.verify {
                    c.unlocked=true
                    p.edit().putBoolean("lock",value).apply()
                } })
            }
            Note("History is encrypted on this phone. Codes expire from memory within five minutes. Android may retain copied codes on the clipboard.")
            TextButton(onClick={erase=true}){ Text("Disconnect and erase local data",color=coral) }
        }
    }
    if(erase) AlertDialog(onDismissRequest={erase=false},title={Text("Delete all local data?")},
        text={Text("This removes your history, preferences and connection. Gmail messages stay intact.")},
        confirmButton={TextButton(onClick={erase=false; c.erase()}){Text("Erase",color=coral)}},
        dismissButton={TextButton(onClick={erase=false}){Text(c.label("Cancel"))}})
}

@Composable private fun Insights(rows:List<Entry>){
    val patterns=remember(rows){ recurring(rows) }
    if(patterns.isEmpty()) return
    Panel {
        Heading("Likely subscriptions")
        Note("Estimates from at least three matching debits. Check the merchant before changing payments.")
        patterns.forEach { item->
            Row {
                Text(item.party,Modifier.weight(1f),fontWeight=FontWeight.Bold)
                Text(money(item.amount),color=MaterialTheme.colorScheme.primary)
            }
            Note((if(item.days==7) "Weekly" else "Monthly")+" · Next around "+item.next)
        }
    }
}

@Composable private fun Delivery(c:MainActivity,revision:Int){
    val p=c.config
    val until=p.getLong("watchUntil",0)
    val active=p.getBoolean("push",false)
    Panel {
        Heading("Fast email alerts")
        Note(when {
            !Push.ready -> "Cloud push is unavailable in this build. For quicker alerts, enable Gmail notification checks below."
            !p.contains("email") -> "Connect Gmail first."
            p.getBoolean("watchError",false) -> "Push setup failed. Reconnect to try again. Scheduled checks continue."
            active && until>System.currentTimeMillis() -> "Push active · renews before "+stamp(until)
            active -> "Waiting for Google to confirm delivery."
            else -> "Get a wake-up when your inbox changes."
        })
        if(Push.ready && p.contains("email")){
            Note("The relay receives your Google identity, mailbox change events and device token. Email contents and codes stay on this phone. One phone per account.")
            if(!active || p.getBoolean("watchError",false)) Button(onClick=c::enablePush){Text("Enable with Google")}
            if(active) TextButton(onClick={Push.disable(c)}){Text("Disable push")}
        }
    }
}

@Composable private fun Extras(c:MainActivity,r:Int){
    val p=c.config
    Panel {
        Heading("Alerts and insights")
        Note("Notification language")
        listOf("en" to "English","hi" to "हिन्दी","mni" to "ꯃꯤꯇꯩꯂꯣꯟ · Manipuri","bn" to "বাংলা").chunked(2).forEach { pair->
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                pair.forEach { (key,label)->
                    FilterChip(c.language==key,{
                        Speaker.stop()
                        p.edit().putString("language",key).apply()
                    },{Text(label)})
                }
            }
        }
        Toggle(c,"fraud","Unusual debit warnings",true,r)
        Note("Flags repeated payments, rapid spending and larger-than-usual debits. Always verify in the bank app.")
        Toggle(c,"patterns","Estimate recurring payments",true,r)
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("Evening report",Modifier.weight(1f))
            Switch(p.getBoolean("report",false),{ p.edit().putBoolean("report",it).apply(); c.reports(it) })
        }
        Note("Summarise today's recognised emails after 8 pm local time. Android may delay the report.")
        HorizontalDivider()
        Heading("Payment speaker")
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("Read new credits aloud",Modifier.weight(1f))
            Switch(p.getBoolean("speaker",false),{ p.edit().putBoolean("speaker",it).apply(); if(!it) Speaker.stop() })
        }
        Note("People nearby can hear the amount. Only recent credits are spoken, while unlocked and audible. Email alone cannot confirm payment.")
        if(p.getBoolean("speaker",false)){
            OutlinedButton(onClick={Speaker.credit(c,35000,System.currentTimeMillis(),sample=true)}){Text("Try a sample · ₹350")}
            Note(if(p.getBoolean("noVoice",false)) "Install an offline Android speech voice." else "Uses an offline voice with English fallback.")
        }
    }
}
