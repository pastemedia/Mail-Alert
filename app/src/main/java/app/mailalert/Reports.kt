package app.mailalert

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.*
import kotlinx.coroutines.*

@Composable fun Reports(c:MainActivity,rows:List<Entry>,revision:Int){
    val p=c.config
    val today=LocalDate.now()
    var period by remember { mutableStateOf("Month") }
    var account by remember { mutableStateOf("All") }
    var budget by remember { mutableStateOf(p.getString("budget","").orEmpty()) }
    val entries=rows.filter { it.isCounted() && (account=="All" || it.label()==account) }
    val start=when(period){
        "Today"->today
        "Week"->today.minusDays(6)
        else->today.withDayOfMonth(1)
    }
    val prior=when(period){
        "Today"->start.minusDays(1)
        "Week"->start.minusWeeks(1)
        else->start.minusMonths(1)
    }
    val current=entries.filter { it.localDate() in start..today }
    val total=totals(current)
    val previous=totals(entries.filter { it.localDate() in prior..start.minusDays(1) })
    Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
        Panel {
            Heading("Cash flow")
            Chips(listOf("Today","Week","Month"),period){period=it}
            Chips(listOf("All")+entriesForFilter(rows),account){account=it}
            Note("$start – $today  ·  $account")
            Heading(c.words.credit+"  "+money(total.income))
            Heading(c.words.debit+"  "+money(total.spent))
            Note("Refunds "+money(total.refunds)+" · Net "+money(total.income-total.spent+total.refunds))
            Note("Previous period · "+money(previous.income)+" in · "+money(previous.spent)+" out")
            current.filter { it.debit }.groupBy { it.category.ifBlank { "Other" } }.forEach { (name,group)->
                val value=group.sumOf { it.amount }
                Text(name+" · "+money(value))
                LinearProgressIndicator(progress={value.toFloat()/total.spent.coerceAtLeast(1)},modifier=Modifier.fillMaxWidth())
            }
            Note("Email estimates only. Files include private transaction data and are saved without encryption.")
            Export(c,current)
        }
        Panel {
            Heading("Six months · income and spending")
            val months=(5 downTo 0).map { YearMonth.from(today).minusMonths(it.toLong()) }
            val stats=months.associateWith { m-> totals(entries.filter { YearMonth.from(it.localDate())==m }) }
            val scale=stats.values.maxOf { maxOf(it.income,it.spent) }.coerceAtLeast(1)
            stats.forEach { (m,t)->
                Note(m.toString()+"    "+money(t.income)+" / "+money(t.spent))
                LinearProgressIndicator(progress={t.income.toFloat()/scale},modifier=Modifier.fillMaxWidth())
                LinearProgressIndicator(progress={t.spent.toFloat()/scale},modifier=Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.error)
            }
        }
        Panel {
            Heading("Monthly budget · all accounts")
            OutlinedTextField(budget,{budget=it.filter(Char::isDigit).take(10)},label={Text("Rupees")},singleLine=true)
            Button(onClick={p.edit().putString("budget",budget).apply()}){Text(c.label("Save"))}
            val limit=(p.getString("budget","")?.toLongOrNull() ?: 0)*100
            val spent=totals(rows.filter { YearMonth.from(it.localDate())==YearMonth.from(today) }).spent
            if(limit>0) Text(if(limit>=spent) money(limit-spent)+" left" else "Over budget by "+money(spent-limit))
        }
        Bills(c,revision)
    }
}
private fun entriesForFilter(rows:List<Entry>)=rows.map { it.label() }.distinct()

@Composable private fun Bills(c:MainActivity,revision:Int){
    var list by remember { mutableStateOf(emptyList<Reminder>()) }
    var name by remember { mutableStateOf("") }
    var day by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("EMI") }
    LaunchedEffect(revision){
        if(c.config.contains("email")) list=withContext(Dispatchers.IO){
            synchronized(Store){ if(c.config.contains("email")) Store.records(c).reminders() else emptyList() }
        }
    }
    Panel {
        Heading("Bills and subscriptions")
        Note("Monthly reminders after 9 am. Shorter months use their last day. Adding the same name updates it.")
        list.forEach { item->
            Text(item.type+" · "+item.name+" · "+money(item.amount)+" · day "+item.day)
            TextButton(onClick={c.change { it.remove(item) }}){Text("Stop reminder")}
        }
        Chips(listOf("EMI","Credit card","Subscription"),type){type=it}
        OutlinedTextField(name,{name=it.take(40)},label={Text(c.label("Name"))},singleLine=true)
        OutlinedTextField(day,{day=it.filter(Char::isDigit).take(2)},label={Text("Day 1–31")},singleLine=true)
        OutlinedTextField(value,{value=it.filter(Char::isDigit).take(10)},label={Text(c.label("Amount ₹"))},singleLine=true)
        Button(enabled=c.config.contains("email") && name.isNotBlank() && (day.toIntOrNull() ?: 0) in 1..31 &&
            (value.toLongOrNull() ?: 0)>0,onClick={
            val item=Reminder(name.trim(),day.toInt(),type,value.toLong()*100)
            c.change { it.remind(item) }; c.reports(true); name="";value="";day=""
        }){ Text("Save monthly reminder") }
    }
}

@Composable fun Controls(c:MainActivity,r:Int){
    val p=c.config
    var mailbox by remember { mutableStateOf("") }
    var sender by remember { mutableStateOf("") }
    var importAsk by remember { mutableStateOf(false) }
    Panel {
        Heading("Mailboxes")
        c.mailboxes().forEach { address->
            TextButton(onClick={c.connectAccount(address)}){Text("Reconnect · "+address)}
        }
        OutlinedTextField(mailbox,{mailbox=it.trim()},label={Text("Google account on this phone")},singleLine=true)
        Button(enabled=android.util.Patterns.EMAIL_ADDRESS.matcher(mailbox).matches(),onClick={
            c.verify { c.connectAccount(mailbox) }
        }){Text("Add Gmail account")}
        Note("All connected accounts share this inbox. Cloud push covers the first account. Others use Gmail triggers and scheduled checks.")
        if(p.contains("email")) OutlinedButton(onClick={importAsk=true}){Text("Import previous 30 days")}
        if(importAsk) TextButton(onClick={ c.verify {
            val edit=p.edit()
            c.mailboxes().forEachIndexed { i,address->edit.putLong(if(i==0) "import" else "import:"+address,System.currentTimeMillis()-30*DAY) }
            edit.apply(); c.schedule(); importAsk=false
        } }){Text("Confirm import · no historical popups")}
        HorizontalDivider()
        Heading("Additional senders")
        Note("Extra addresses receive review alerts only. They cannot create payments.")
        val senders=p.getStringSet("senders",emptySet()).orEmpty()
        senders.forEach { address->TextButton(onClick={p.edit().putStringSet("senders",senders-address).apply()}){Text("Remove "+address)} }
        OutlinedTextField(sender,{sender=it.trim().lowercase()},singleLine=true,label={Text("Exact address")})
        Button(enabled=sender.matches(Regex("[a-z0-9._+-]+@[a-z0-9.-]+[.][a-z]{2,}")) && senders.size<10,onClick={
            p.edit().putStringSet("senders",senders+sender).apply(); sender=""
        }){Text("Add sender")}
    }
    Panel {
        Heading("Storage and delivery")
        Note("History retention in days. Older transactions are removed during sync.")
        Chips(listOf("30","90","180","365"),p.getInt("keep",180).toString()){ value->
            c.verify { p.edit().putInt("keep",value.toInt()).apply(); if(p.contains("email")) c.schedule() }
        }
        Note("Waiting for delivery · "+p.getInt("waiting",0))
        if(p.contains("deliveryDelay")) Note("Last alert posted "+p.getLong("deliveryDelay",0)/1000+" s after Gmail receipt. This measures posting, not screen display.")
        Note("Unexpected app exits recorded locally · "+p.getInt("crashes",0))
        Note("MailAlert reads matching Gmail messages on this phone. Optional push sends mailbox metadata and a device token to the relay. Check the bank app before releasing goods. You can revoke Google access in Google Account connections.")
    }
    Panel {
        Heading("Speaker controls")
        Toggle(c,"merchant","Merchant mode · verified payments only",false,r)
        Note(if(!Push.ready || !BuildConfig.VERIFY_URL.startsWith("https://"))
            "Provider unavailable in this build. Merchant mode silences all real announcements."
            else "Merchant mode sends payment ID, UPI reference and amount to the Razorpay verification service. Capture is not final settlement.")
        Note("Android controls Bluetooth and speaker routing. Choose a voice by its Android voice name.")
        TextButton(onClick={c.startActivity(android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))}){Text("Bluetooth settings")}
        Text("Personal announcement")
        Chips(listOf("Standard","Brief","Check bank"),p.getString("phrase","Standard").orEmpty()){ p.edit().putString("phrase",it).apply() }
        Text("Notification preview")
        val title=if(p.getBoolean("compact",false)) "SBI · ₹150 · "+c.words.debit else "₹150 · "+c.words.debit
        Note(title+"   /   UPI · ••4521")
        listOf("rate" to "Speed","volume" to "Volume").forEach { (key,label)->
            var v by remember { mutableFloatStateOf(p.getFloat(key,if(key=="rate") 1f else .8f)) }
            Text(label+" · "+(v*100).toInt()+"%")
            Slider(v,{v=it},valueRange=if(key=="rate") .5f..1.75f else 0f..1f,onValueChangeFinished={p.edit().putFloat(key,v).apply()})
        }
        Note("Start and end hour · equal hours allow all day")
        listOf("fromHour","toHour").forEach { key->
            Chips((0..23).map { it.toString() },p.getInt(key,0).toString()){p.edit().putInt(key,it.toInt()).apply()}
        }
        val voices=p.getStringSet("voices",emptySet()).orEmpty()
        if(voices.isNotEmpty()) Chips(listOf("Default")+voices,p.getString("voice","Default").orEmpty()){p.edit().putString("voice",it).apply()}
        else Note("Play a sample to discover available offline voices.")
    }
}
