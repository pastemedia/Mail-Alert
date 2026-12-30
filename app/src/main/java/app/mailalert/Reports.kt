package app.mailalert

import android.content.Intent
import android.provider.Settings
import android.util.Patterns
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun Reports(activity: MainActivity, rows: List<Entry>, reminders: List<Reminder>) {
    val prefs = activity.config
    val vm = activity.viewModel
    val today = LocalDate.now()
    val period = vm.reportPeriod
    val account = vm.reportAccount
    var budget by remember { mutableStateOf(prefs.getString("budget", "").orEmpty()) }

    val entries = rows.filter { it.isCounted() && (account == "All" || it.label() == account) }
    val start = when (period) {
        "Today" -> today
        "Week" -> today.minusDays(6)
        else -> today.withDayOfMonth(1)
    }
    val prior = when (period) {
        "Today" -> start.minusDays(1)
        "Week" -> start.minusWeeks(1)
        else -> start.minusMonths(1)
    }
    val current = entries.filter { it.localDate() in start..today }
    val total = totals(current)
    val previous = totals(entries.filter { it.localDate() in prior..start.minusDays(1) })

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel {
            Heading("Cash flow")
            Chips(listOf("Today", "Week", "Month"), period) { vm.reportPeriod = it }
            Chips(listOf("All") + entriesForFilter(rows), account) { vm.reportAccount = it }
            Note("$start – $today  ·  $account")
            Heading("${activity.words.credit}  ${money(total.income)}")
            Heading("${activity.words.debit}  ${money(total.spent)}")
            Note("Refunds ${money(total.refunds)} · Net ${money(total.income - total.spent + total.refunds)}")
            Note("Previous period · ${money(previous.income)} in · ${money(previous.spent)} out")
            current.filter { it.debit }.groupBy { it.category.ifBlank { "Other" } }.forEach { (name, group) ->
                val value = group.sumOf { it.amount }
                Text("$name · ${money(value)}")
                LinearProgressIndicator(
                    progress = { value.toFloat() / total.spent.coerceAtLeast(1) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Note("Email estimates only. Files include private transaction data and are saved without encryption.")
            Export(activity, current)
        }

        Panel {
            Heading("Six months · income and spending")
            val months = (5 downTo 0).map { YearMonth.from(today).minusMonths(it.toLong()) }
            val stats = months.associateWith { month ->
                totals(entries.filter { YearMonth.from(it.localDate()) == month })
            }
            val scale = stats.values.maxOf { maxOf(it.income, it.spent) }.coerceAtLeast(1)
            stats.forEach { (month, stat) ->
                Note("$month    ${money(stat.income)} / ${money(stat.spent)}")
                LinearProgressIndicator(
                    progress = { stat.income.toFloat() / scale },
                    modifier = Modifier.fillMaxWidth()
                )
                LinearProgressIndicator(
                    progress = { stat.spent.toFloat() / scale },
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.error
                )
            }
        }

        Panel {
            Heading("Monthly budget · all accounts")
            OutlinedTextField(
                value = budget,
                onValueChange = { budget = it.filter(Char::isDigit).take(10) },
                label = { Text("Rupees") },
                singleLine = true
            )
            Button(onClick = { prefs.edit().putString("budget", budget).apply() }) {
                Text(activity.label("Save"))
            }
            val limit = (prefs.getString("budget", "")?.toLongOrNull() ?: 0) * 100
            val spent = totals(rows.filter { YearMonth.from(it.localDate()) == YearMonth.from(today) }).spent
            if (limit > 0) {
                Text(
                    if (limit >= spent) "${money(limit - spent)} left"
                    else "Over budget by ${money(spent - limit)}"
                )
            }
        }

        Bills(activity, reminders)
    }
}

private fun entriesForFilter(rows: List<Entry>): List<String> = rows.map { it.label() }.distinct()

@Composable
private fun Bills(activity: MainActivity, list: List<Reminder>) {
    var name by remember { mutableStateOf("") }
    var day by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("EMI") }

    Panel {
        Heading("Bills and subscriptions")
        Note("Monthly reminders after 9 am. Shorter months use their last day. Adding the same name updates it.")
        list.forEach { item ->
            Text("${item.type} · ${item.name} · ${money(item.amount)} · day ${item.day}")
            TextButton(onClick = { activity.change { it.remove(item) } }) { Text("Stop reminder") }
        }
        Chips(listOf("EMI", "Credit card", "Subscription"), type) { type = it }
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(40) },
            label = { Text(activity.label("Name")) },
            singleLine = true
        )
        OutlinedTextField(
            value = day,
            onValueChange = { day = it.filter(Char::isDigit).take(2) },
            label = { Text("Day 1–31") },
            singleLine = true
        )
        OutlinedTextField(
            value = value,
            onValueChange = { value = it.filter(Char::isDigit).take(10) },
            label = { Text(activity.label("Amount ₹")) },
            singleLine = true
        )
        Button(
            enabled = activity.config.contains("email") &&
                name.isNotBlank() &&
                (day.toIntOrNull() ?: 0) in 1..31 &&
                (value.toLongOrNull() ?: 0) > 0,
            onClick = {
                val item = Reminder(name.trim(), day.toInt(), type, value.toLong() * 100)
                activity.change { it.remind(item) }
                activity.reports(enabled = true)
                name = ""
                value = ""
                day = ""
            }
        ) {
            Text("Save monthly reminder")
        }
    }
}

@Composable
fun Controls(activity: MainActivity, revision: Int) {
    val prefs = activity.config
    var mailbox by remember { mutableStateOf("") }
    var sender by remember { mutableStateOf("") }
    var confirmImport by remember { mutableStateOf(false) }

    Panel {
        Heading("Mailboxes")
        activity.mailboxes().forEach { address ->
            TextButton(onClick = { activity.connectAccount(address) }) {
                Text("Reconnect · $address")
            }
        }
        OutlinedTextField(
            value = mailbox,
            onValueChange = { mailbox = it.trim() },
            label = { Text("Google account on this phone") },
            singleLine = true
        )
        Button(
            enabled = Patterns.EMAIL_ADDRESS.matcher(mailbox).matches(),
            onClick = { activity.verify { activity.connectAccount(mailbox) } }
        ) {
            Text("Add Gmail account")
        }
        Note("All connected accounts share this inbox. Cloud push covers the first account. Others use Gmail triggers and scheduled checks.")
        if (prefs.contains("email")) {
            OutlinedButton(onClick = { confirmImport = true }) { Text("Import previous 30 days") }
        }
        if (confirmImport) {
            TextButton(
                onClick = {
                    activity.verify {
                        val edit = prefs.edit()
                        activity.mailboxes().forEachIndexed { index, address ->
                            val key = if (index == 0) "import" else "import:$address"
                            edit.putLong(key, System.currentTimeMillis() - 30 * DAY)
                        }
                        edit.apply()
                        activity.schedule()
                        confirmImport = false
                    }
                }
            ) {
                Text("Confirm import · no historical popups")
            }
        }

        HorizontalDivider()
        Heading("Additional senders")
        Note("Extra addresses receive review alerts only. They cannot create payments.")
        val senders = prefs.getStringSet("senders", emptySet()).orEmpty()
        senders.forEach { address ->
            TextButton(onClick = { prefs.edit().putStringSet("senders", senders - address).apply() }) {
                Text("Remove $address")
            }
        }
        OutlinedTextField(
            value = sender,
            onValueChange = { sender = it.trim().lowercase() },
            singleLine = true,
            label = { Text("Exact address") }
        )
        Button(
            enabled = sender.matches(Regex("[a-z0-9._+-]+@[a-z0-9.-]+[.][a-z]{2,}")) && senders.size < 10,
            onClick = {
                prefs.edit().putStringSet("senders", senders + sender).apply()
                sender = ""
            }
        ) {
            Text("Add sender")
        }
    }

    Panel {
        Heading("Storage and delivery")
        Note("History retention in days. Older transactions are removed during sync.")
        Chips(listOf("30", "90", "180", "365"), prefs.getInt("keep", 180).toString()) { value ->
            activity.verify {
                prefs.edit().putInt("keep", value.toInt()).apply()
                if (prefs.contains("email")) activity.schedule()
            }
        }
        Note("Waiting for delivery · ${prefs.getInt("waiting", 0)}")
        if (prefs.contains("deliveryDelay")) {
            Note("Last alert posted ${prefs.getLong("deliveryDelay", 0) / 1000} s after Gmail receipt. This measures posting, not screen display.")
        }
        Note("Unexpected app exits recorded locally · ${prefs.getInt("crashes", 0)}")
        val diagCodes = listOfNotNull(
            prefs.getString("lastErrorCode", null)?.let { "sync=$it" },
            prefs.getString("watchErrorCode", null)?.let { "push=$it" },
            prefs.getString("merchantErrorCode", null)?.let { "merchant=$it" }
        )
        if (diagCodes.isNotEmpty()) {
            Note("Last local status code · ${diagCodes.joinToString(", ")}")
        }
        Note("MailAlert reads matching Gmail messages on this phone. Optional push sends mailbox metadata and a device token to the relay. Check the bank app before releasing goods. You can revoke Google access in Google Account connections.")
    }

    Panel {
        Heading("Speaker controls")
        Toggle(activity, "merchant", "Merchant mode · verified payments only", false, revision)
        Note(
            if (!Push.ready || !BuildConfig.VERIFY_URL.startsWith("https://")) {
                "Provider unavailable in this build. Merchant mode silences all real announcements."
            } else {
                "Merchant mode sends payment ID, UPI reference and amount to the Razorpay verification service. Capture is not final settlement."
            }
        )
        Note("Android controls Bluetooth and speaker routing. Choose a voice by its Android voice name.")
        TextButton(onClick = { activity.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }) {
            Text("Bluetooth settings")
        }
        Text("Personal announcement")
        Chips(listOf("Standard", "Brief", "Check bank"), prefs.getString("phrase", "Standard").orEmpty()) {
            prefs.edit().putString("phrase", it).apply()
        }
        Text("Notification preview")
        val previewTitle = if (prefs.getBoolean("compact", false)) {
            "SBI · ₹150 · ${activity.words.debit}"
        } else {
            "₹150 · ${activity.words.debit}"
        }
        Note("$previewTitle   /   UPI · ••4521")

        listOf("rate" to "Speed", "volume" to "Volume").forEach { (key, label) ->
            var sliderValue by remember { mutableFloatStateOf(prefs.getFloat(key, if (key == "rate") 1f else 0.8f)) }
            Text("$label · ${(sliderValue * 100).toInt()}%")
            Slider(
                value = sliderValue,
                onValueChange = { sliderValue = it },
                valueRange = if (key == "rate") 0.5f..1.75f else 0f..1f,
                onValueChangeFinished = { prefs.edit().putFloat(key, sliderValue).apply() }
            )
        }
        Note("Start and end hour · equal hours allow all day")
        listOf("fromHour", "toHour").forEach { key ->
            Chips((0..23).map { it.toString() }, prefs.getInt(key, 0).toString()) {
                prefs.edit().putInt(key, it.toInt()).apply()
            }
        }
        val voices = prefs.getStringSet("voices", emptySet()).orEmpty()
        if (voices.isNotEmpty()) {
            Chips(listOf("Default") + voices, prefs.getString("voice", "Default").orEmpty()) {
                prefs.edit().putString("voice", it).apply()
            }
        } else {
            Note("Play a sample to discover available offline voices.")
        }
    }
}
