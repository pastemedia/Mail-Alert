package app.mailalert

import android.content.Intent
import android.provider.Settings
import android.util.Patterns
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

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
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true
            )
            Button(
                onClick = {
                    prefs.edit().putString("budget", budget).apply()
                    activity.message = if (budget.isBlank()) "Monthly budget cleared" else "Monthly budget saved"
                }
            ) {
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
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true
        )
        OutlinedTextField(
            value = value,
            onValueChange = { value = it.filter(Char::isDigit).take(10) },
            label = { Text(activity.label("Amount ₹")) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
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
                activity.message = "Reminder saved"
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
    val connectedBoxes = activity.mailboxes()

    Panel {
        Heading("Mailboxes")
        if (connectedBoxes.isEmpty()) {
            Note("Read-only access covers your mailbox. MailAlert checks new bank and code emails on this phone. No mail is sent or changed.")
            Button(onClick = activity::connect, modifier = Modifier.fillMaxWidth()) {
                Text(activity.label("Continue with Google"))
            }
        } else {
            connectedBoxes.forEach { address ->
                TextButton(onClick = { activity.connectAccount(address) }) {
                    Text("Reconnect · $address")
                }
            }
            OutlinedTextField(
                value = mailbox,
                onValueChange = { mailbox = it.trim() },
                label = { Text("Add another Google account") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                enabled = Patterns.EMAIL_ADDRESS.matcher(mailbox).matches(),
                onClick = { activity.verify { activity.connectAccount(mailbox) } }
            ) {
                Text("Add Gmail account")
            }
            Note("All connected accounts share this inbox. Optional cloud push covers the first account; others use local Gmail triggers and scheduled sync.")
            OutlinedButton(onClick = { confirmImport = true }) { Text("Import previous 30 days") }
            if (confirmImport) {
                TextButton(
                    onClick = {
                        activity.verify {
                            val edit = prefs.edit()
                            connectedBoxes.forEachIndexed { index, address ->
                                val key = if (index == 0) "import" else "import:$address"
                                edit.putLong(key, System.currentTimeMillis() - 30 * DAY)
                            }
                            edit.apply()
                            activity.schedule()
                            confirmImport = false
                            activity.message = "30-day history import queued"
                        }
                    }
                ) {
                    Text("Confirm import · no historical popups")
                }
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
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            label = { Text("Exact address") },
            modifier = Modifier.fillMaxWidth()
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

    SpeakerPanel(activity, revision)
}

@Composable
private fun SpeakerPanel(activity: MainActivity, revision: Int) {
    val prefs = activity.config
    val speakerOn = prefs.getBoolean("speaker", false)
    Panel {
        Heading("Payment speaker")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Read new credits aloud", Modifier.weight(1f))
            Switch(
                checked = speakerOn,
                onCheckedChange = { enabled ->
                    prefs.edit().putBoolean("speaker", enabled).apply()
                    if (!enabled) Speaker.stop()
                }
            )
        }
        Note("People nearby can hear the amount. Only recent credits are spoken, while unlocked and audible. Email alone cannot confirm payment.")

        if (speakerOn) {
            OutlinedButton(
                onClick = {
                    val blocked = Speaker.credit(activity, 35_000, System.currentTimeMillis(), sample = true)
                    activity.message = blocked ?: "Playing sample announcement…"
                }
            ) {
                Text("Try a sample · ₹350")
            }
            Note(
                if (prefs.getBoolean("noVoice", false)) "Install an offline Android speech voice."
                else "Uses an offline voice with English fallback."
            )

            HorizontalDivider()
            Toggle(activity, "merchant", "Merchant mode · verified payments only", false, revision)
            Note(
                if (!Push.isMerchantReady(activity)) {
                    "Provider unavailable in this build or custom Firebase config. Merchant mode silences all real announcements."
                } else {
                    "Merchant mode sends payment ID, UPI reference and amount to the Razorpay verification service. Capture is not final settlement."
                }
            )
            TextButton(
                onClick = {
                    runCatching { activity.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                }
            ) {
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

            Note("Active speaking hours · equal hours allow all day")
            HourStepper(
                label = "Start hour",
                hour = prefs.getInt("fromHour", 0),
                onChange = { prefs.edit().putInt("fromHour", it).apply() }
            )
            HourStepper(
                label = "End hour",
                hour = prefs.getInt("toHour", 0),
                onChange = { prefs.edit().putInt("toHour", it).apply() }
            )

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
}

@Composable
private fun HourStepper(label: String, hour: Int, onChange: (Int) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(label, Modifier.weight(1f))
        OutlinedButton(
            onClick = { onChange((hour + 23) % 24) },
            modifier = Modifier.semantics { contentDescription = "Decrease $label" }
        ) {
            Text("−")
        }
        Text(
            text = String.format(Locale.ROOT, "%02d:00", hour),
            fontWeight = FontWeight.Bold
        )
        OutlinedButton(
            onClick = { onChange((hour + 1) % 24) },
            modifier = Modifier.semantics { contentDescription = "Increase $label" }
        ) {
            Text("+")
        }
    }
}
