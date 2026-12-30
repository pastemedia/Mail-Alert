package app.mailalert

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*

private val labels=mapOf(
    "Banks" to "बैंक|ব্যাঙ্ক|ꯕꯦꯉ꯭ꯛ",
    "Privacy" to "गोपनीयता|গোপনীয়তা|ꯑꯔꯣꯟꯕ",
    "Cash flow" to "आय और खर्च|আয় ও খরচ|ꯁꯦꯜ ꯆꯪꯕ ꯑꯃꯁꯨꯡ ꯊꯣꯛꯄ",
    "Account" to "खाता|অ্যাকাউন্ট|ꯑꯦꯀꯥꯎꯟꯠ",
    "All accounts" to "सभी खाते|সব অ্যাকাউন্ট|ꯑꯦꯀꯥꯎꯟꯠ ꯄꯨꯝꯅꯃꯛ",
    "Connect your Gmail" to "Gmail जोड़ें|Gmail যুক্ত করুন|Gmail ꯁꯝꯅꯕꯤꯌꯨ",
    "Continue with Google" to "Google से जारी रखें|Google দিয়ে চালিয়ে যান|Google ꯒꯥ ꯃꯈꯥ ꯆꯠꯊꯕꯤꯌꯨ",
    "Alert types" to "अलर्ट के प्रकार|বিজ্ঞপ্তির ধরন|ꯄꯥꯎꯒꯤ ꯃꯈꯜ",
    "Mailboxes" to "ईमेल खाते|ইমেল অ্যাকাউন্ট|ꯏꯃꯦꯜ ꯑꯦꯀꯥꯎꯟꯠ",
    "Notification language" to "सूचनाओं की भाषा|বিজ্ঞপ্তির ভাষা|ꯄꯥꯎꯒꯤ ꯂꯣꯟ",
    "Unread" to "अपठित|অপঠিত|ꯄꯥꯗ꯭ꯔꯤꯕ",
    "Pinned" to "पिन किए गए|পিন করা|ꯄꯤꯟ ꯇꯧꯔꯕ",
    "Archived" to "संग्रहीत|সংরক্ষিত|ꯊꯝꯈ꯭ꯔꯕ",
    "Cancel" to "रद्द करें|বাতিল|ꯀꯀꯊꯠꯄꯤꯌꯨ",
    "Close" to "बंद करें|বন্ধ করুন|ꯊꯤꯡꯕꯤꯌꯨ",
    "Save limits" to "सीमा सहेजें|সীমা সংরক্ষণ করুন|ꯉꯝꯈꯩ ꯊꯝꯕꯤꯌꯨ",
    "Copy code" to "कोड कॉपी करें|কোড কপি করুন|ꯀꯣꯗ ꯀꯣꯄꯤ ꯇꯧꯕꯤꯌꯨ",
    "Name" to "नाम|নাম|ꯃꯃꯤꯡ",
    "Amount ₹" to "राशि ₹|পরিমাণ ₹|ꯁꯦꯜ ₹",
    "Merchant" to "व्यापारी|ব্যবসায়ী|ꯂꯜꯂꯣꯟꯕ",
    "Category" to "श्रेणी|বিভাগ|ꯃꯈꯜ",
    "Additional senders" to "अन्य प्रेषक|অন্য প্রেরক|ꯑꯇꯣꯞꯄ ꯊꯥꯔꯤꯕ",
    "Refund" to "वापसी|ফেরত|ꯍꯜꯂꯀꯄ ꯁꯦꯜ",
    "Home" to "होम|হোম|ꯌꯨꯝ",
    "Inbox" to "संदेश|বার্তা|ꯄꯥꯎ",
    "Rules" to "नियम|নিয়ম|ꯀꯥꯡꯂꯣꯟ",
    "Settings" to "सेटिंग|সেটিংস|ꯁꯦꯇꯤꯡ",
    "Reports" to "रिपोर्ट|প্রতিবেদন|ꯔꯤꯄꯣꯔꯠ",
    "Recent transactions" to "हाल के लेनदेन|সাম্প্রতিক লেনদেন|ꯅꯧꯅꯥ ꯇꯧꯈꯤꯕ ꯁꯦꯜ ꯂꯧꯁꯤꯟ ꯊꯥꯗꯣꯛ",
    "Enable notifications" to "सूचनाएँ चालू करें|বিজ্ঞপ্তি চালু করুন|ꯄꯥꯎ ꯐꯪꯅꯕ ꯍꯟꯊꯕꯤꯌꯨ",
    "Try a notification" to "सूचना आज़माएँ|বিজ্ঞপ্তি পরীক্ষা করুন|ꯄꯥꯎ ꯆꯥꯡꯌꯦꯡ ꯇꯧꯕꯤꯌꯨ",
    "Unlock history" to "अनलॉक करें|আনলক করুন|ꯂꯣꯛ ꯍꯥꯡꯕꯤꯌꯨ",
    "Search" to "खोजें|খুঁজুন|ꯊꯤꯕꯤꯌꯨ",
    "All" to "सभी|সব|ꯄꯨꯝꯅꯃꯛ",
    "Save" to "सहेजें|সংরক্ষণ করুন|ꯊꯝꯕꯤꯌꯨ",
    "Delete" to "हटाएँ|মুছুন|ꯃꯨꯠꯊꯠꯄꯤꯌꯨ",
    "Debit" to "खर्च|খরচ|ꯊꯥꯗꯣꯛꯈ꯭ꯔꯦ",
    "Credit" to "जमा|জমা|ꯐꯪꯈ꯭ꯔꯦ",
    "Today" to "आज|আজ|ꯉꯁꯤ",
    "Month" to "महीना|মাস|ꯊꯥ",
    "Week" to "सप्ताह|সপ্তাহ|ꯆꯌꯣꯜ"
)
fun Context.label(s:String)=labels[s]?.split('|')?.getOrNull(listOf("hi","bn","mni").indexOf(language)) ?: s

fun MainActivity.change(action:(Records)->Unit){
    val session=config.getLong("start",0)
    lifecycleScope.launch {
        runCatching { withContext(Dispatchers.IO){ synchronized(Store){
            if(session==config.getLong("start",0)) action(Store.records(this@change))
        } } }.onFailure { message="Could not save changes." }
        revision++
    }
}
@Composable fun Chips(items:List<String>,current:String,select:(String)->Unit){
    val context=androidx.compose.ui.platform.LocalContext.current
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        items.forEach { name->FilterChip(name==current,{select(name)},{Text(context.label(name))}) }
    }
}
@Composable fun EntryCard(c:MainActivity,e:Entry,matched:Boolean,open:()->Unit){
    Box(Modifier.fillMaxWidth().clickable(onClick=open)){
        Panel {
            Row {
                Text((if(e.pinned) "★ " else "")+(if(!e.opened) "● " else "")+e.label(),
                    Modifier.weight(1f),fontWeight=FontWeight.Bold)
                Text((if(!e.isCounted()) "" else if(e.debit) "−" else "+")+money(e.amount),
                    color=if(e.debit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    fontWeight=FontWeight.Bold)
            }
            Note(listOf(e.event,e.method,e.party,if(matched) "Matched refund" else "",stamp(e.time))
                .filter(String::isNotBlank).joinToString(" · "))
            if(e.event=="Legacy") Note("Review this earlier entry to include it in totals.")
        }
    }
}

@Composable fun Inbox(c:MainActivity,rows:List<Entry>,bank:String,select:(String)->Unit){
    var view by remember { mutableStateOf("All") }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Entry?>(null) }
    var limit by remember(bank,view,query){ mutableIntStateOf(30) }
    val matched=remember(rows){matchedRefunds(rows)}
    val visible=rows.filter {
        (bank.isEmpty() || bank==it.bank) && it.archived==(view=="Archived") &&
            (view!="Pinned" || it.pinned) && (view!="Unread" || !it.opened) &&
            listOf(it.party,it.bank,it.ref,it.account,it.category,it.source,money(it.amount)).any { s->s.contains(query.trim(),true) }
    }.sortedByDescending { it.pinned }
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
        OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,label={Text(c.label("Search"))})
        Chips(listOf("All","Unread","Pinned","Archived"),view){view=it}
        Chips(listOf("All")+rows.map { it.bank }.distinct(),bank.ifEmpty { "All" }){select(if(it=="All") "" else it)}
        if(visible.isEmpty()) Note("No matching transactions.")
        if(bank.isEmpty() && query.isEmpty()){
            visible.groupBy { it.bank }.forEach { (name,thread)->
                Box(Modifier.fillMaxWidth().clickable { select(name) }){
                    Panel {
                        Heading(name+"  ·  "+thread.count { !it.opened }+" unread")
                        val latest=thread.maxBy { it.time }
                        Note(stamp(latest.time)+"   ·   "+money(latest.amount)+"   ·   "+thread.size+" messages")
                    }
                }
            }
        }else {
            Note("Swipe to archive or restore. Tap to edit.")
            visible.take(limit).forEach { e->key(e.id,e.archived){
                val swipe=rememberSwipeToDismissBoxState(confirmValueChange={
                    if(it!=SwipeToDismissBoxValue.Settled) c.change { db->db.update(e.copy(archived=!e.archived)) }
                    false
                })
                SwipeToDismissBox(state=swipe,backgroundContent={Text(if(e.archived) "Restore" else "Archive")}){
                    EntryCard(c,e,e.id in matched){
                        selected=e.copy(opened=true)
                        c.change { it.update(e.copy(opened=true)) }
                    }
                }
            } }
            if(limit<visible.size) TextButton(onClick={limit+=30}){Text("More messages")}
        }
    }
    selected?.let { entry->Editor(c,entry){selected=null} }
}

@Composable private fun Editor(c:MainActivity,e:Entry,close:()->Unit){
    var amount by remember { mutableStateOf(e.amount.toBigDecimal().movePointLeft(2).toPlainString()) }
    var party by remember { mutableStateOf(e.party) }
    var group by remember { mutableStateOf(e.category.ifBlank { category(e.party) }) }
    var kind by remember { mutableStateOf(when(e.event){"Refund","Ignored"->e.event;else-> if(e.debit) "Debit" else "Credit"}) }
    var remove by remember { mutableStateOf(false) }
    val paise=amount.takeIf { Regex("[0-9]{1,12}([.][0-9]{1,2})?").matches(it) }?.toBigDecimalOrNull()?.movePointRight(2)?.toLong()
    fun save(item:Entry){ c.change { it.update(item) }; close() }
    AlertDialog(onDismissRequest=close,title={Heading(e.label())},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Note(listOf(e.source,e.ref,stamp(e.time)).filter(String::isNotBlank).joinToString(" · "))
            Chips(listOf("Debit","Credit","Refund","Ignored"),kind){kind=it}
            OutlinedTextField(amount,{amount=it},label={Text(c.label("Amount ₹"))},singleLine=true)
            OutlinedTextField(party,{party=it.take(70)},label={Text(c.label("Merchant"))},singleLine=true)
            OutlinedTextField(group,{group=it.take(35)},label={Text(c.label("Category"))},singleLine=true)
            Toggle(c,e.accountKey(),"Alerts for this account",true,c.revision)
            Row(Modifier.horizontalScroll(rememberScrollState())){
                TextButton(onClick={save(e.copy(pinned=!e.pinned))}){Text(if(e.pinned) "Unpin" else "Pin")}
                TextButton(onClick={save(e.copy(opened=false))}){Text("Unread")}
                TextButton(onClick={save(e.copy(archived=!e.archived))}){Text(if(e.archived) "Restore" else "Archive")}
            }
            TextButton(onClick={if(!remove) remove=true else c.verify {
                c.change { it.delivered(e.id); it.delete(e) }; close()
            }}){Text(if(remove) "Confirm local deletion" else c.label("Delete"))}
        }
    },confirmButton={ Button(enabled=paise!=null && paise>0,onClick={
        save(e.copy(amount=paise!!,debit=kind=="Debit",party=party,category=group,
            event=if(kind in listOf("Debit","Credit")) "Edited" else kind,paymentId=""))
    }){Text(c.label("Save"))} },dismissButton={TextButton(onClick=close){Text(c.label("Close"))}})
}
