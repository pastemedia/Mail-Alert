package app.mailalert

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val pine = Color(0xff07584e)
private val muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val coral: Color @Composable get() = MaterialTheme.colorScheme.error
private val lime = Color(0xffc6f996)

fun stamp(epochMillis: Long): String = Instant.ofEpochMilli(epochMillis)
    .atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("dd MMM, h:mm a"))

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(22.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
fun Heading(text: String) = Text(
    text = LocalContext.current.label(text),
    fontSize = 18.sp,
    fontWeight = FontWeight.Bold,
    modifier = Modifier.semantics { heading() }
)

@Composable
fun Note(text: String) =
    Text(LocalContext.current.label(text), color = muted, fontSize = 14.sp, lineHeight = 20.sp)

@Composable
fun MailApp(activity: MainActivity) {
    val prefs = activity.config
    val vm = activity.viewModel
    val revision = activity.revision
    val email = prefs.getString("email", null)
    val generation = prefs.getLong("start", 0L)
    val tab = vm.tab
    val names = listOf("Home", "Inbox", "Rules", "Settings", "Reports").map { activity.label(it) }
    val icons = listOf(
        Icons.Default.Home,
        Icons.AutoMirrored.Filled.List,
        Icons.Default.CheckCircle,
        Icons.Default.Settings,
        Icons.Default.DateRange
    )
    val locked = prefs.getBoolean("lock", false) && !vm.unlocked
    val nm = activity.getSystemService(NotificationManager::class.java)
    val notificationsEnabled = nm.areNotificationsEnabled()

    // Reactive Room Flows driven only by connection/lock/session state, not unrelated preference edits.
    LaunchedEffect(email, locked, generation) {
        vm.updateVaultState(connected = email != null, locked = locked, generation = generation)
    }
    val entries by vm.entries.collectAsState()
    val reminders by vm.reminders.collectAsState()
    val syncing by vm.syncing.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showFirebaseSetup by remember { mutableStateOf(false) }

    val lastSync = prefs.getLong("last", 0L)
    LaunchedEffect(lastSync) {
        if (lastSync > 0L && activity.message == "Refresh queued") {
            activity.message = ""
        }
    }
    val matched = remember(entries) { matchedRefunds(entries) }

    val colorScheme = if (isSystemInDarkTheme()) {
        darkColorScheme(primary = lime, secondaryContainer = pine)
    } else {
        lightColorScheme(
            primary = pine,
            secondaryContainer = lime,
            background = Color(0xfff2f6f3),
            onBackground = Color(0xff152d2a),
            surface = Color.White
        )
    }

    MaterialTheme(colorScheme = colorScheme) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    names.forEachIndexed { index, name ->
                        NavigationBarItem(
                            selected = tab == index,
                            onClick = { vm.tab = index },
                            modifier = Modifier.testTag("nav_$index"),
                            icon = { Icon(icons[index], contentDescription = name) },
                            label = { Text(name, maxLines = 1) },
                            alwaysShowLabel = tab == index
                        )
                    }
                }
            }
        ) { pad ->
            key(tab) {
                LazyColumn(
                    Modifier.padding(pad).fillMaxSize(),
                    contentPadding = PaddingValues(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (tab == 0) "MailAlert" else names[tab],
                                modifier = Modifier.weight(1f).semantics { heading() },
                                fontSize = 30.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-1).sp
                            )
                            if (email != null) {
                                IconButton(
                                    onClick = {
                                        activity.schedule()
                                        activity.message = "Refresh queued"
                                    }
                                ) {
                                    Icon(
                                        Icons.Default.Refresh,
                                        contentDescription = "Refresh Gmail",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                        if (syncing) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                        }
                        if (activity.message.isNotEmpty()) {
                            Text(
                                text = activity.message,
                                modifier = Modifier
                                    .clickable { activity.message = "" }
                                    .padding(vertical = 6.dp),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        prefs.getString("error", null)?.let { Text(it, color = coral) }
                    }

                    if (tab == 0) {
                        val activePush = prefs.getBoolean("push", false) && Push.isReady(activity)
                        item {
                            Summary(
                                rows = entries.filter { it.isCounted() && it.event != "Refund" },
                                locked = locked,
                                connected = email != null,
                                last = lastSync,
                                cloudPush = activePush
                            )
                        }
                        val listenerGranted = nm.isNotificationListenerAccessGranted(
                            ComponentName(activity, GmailSignal::class.java)
                        )
                        val wakeReady = prefs.getBoolean("wake", false) && listenerGranted
                        val showWizard = !prefs.getBoolean("setupDismissed", false) &&
                            (!notificationsEnabled || email == null || (!wakeReady && !activePush))
                        if (showWizard) {
                            item {
                                EasySetupCard(
                                    activity = activity,
                                    notificationsEnabled = notificationsEnabled,
                                    listenerGranted = listenerGranted
                                )
                            }
                        } else if (!notificationsEnabled) {
                            item {
                                Button(onClick = activity::notifications) {
                                    Text(activity.label("Enable notifications"))
                                }
                            }
                        }
                        val waitingCount = prefs.getInt("waiting", 0)
                        if (waitingCount > 0) {
                            item {
                                Panel {
                                    Heading("Alerts waiting · $waitingCount")
                                    Note("Check notification access and individual channels.")
                                    Button(onClick = activity::notifications) { Text("Review permissions") }
                                }
                            }
                        }
                        if (email == null) {
                            item { Samples(activity, notificationsEnabled) }
                        }
                    }

                    if (locked) {
                        item {
                            Panel {
                                Heading("History locked")
                                Note("Your transaction history is encrypted on this phone. Unlock with fingerprint, face, or screen PIN.")
                                Button(onClick = { activity.verify(requireLock = true) { vm.unlocked = true } }) {
                                    Text(activity.label("Unlock history"))
                                }
                            }
                        }
                    }

                    if (tab == 0 && !locked && email != null) {
                        if (prefs.getBoolean("patterns", true)) {
                            item { Insights(entries) }
                        }
                        item { Heading("Recent transactions") }
                        if (entries.isEmpty()) {
                            item {
                                Panel {
                                    Note("New transactions appear automatically after sync. Want to load recent history right away?")
                                    OutlinedButton(
                                        onClick = {
                                            activity.verify {
                                                val edit = prefs.edit()
                                                activity.mailboxes().forEachIndexed { index, address ->
                                                    val key = if (index == 0) "import" else "import:$address"
                                                    edit.putLong(key, System.currentTimeMillis() - 30 * DAY)
                                                }
                                                edit.apply()
                                                activity.schedule()
                                                activity.message = "30-day history import queued"
                                            }
                                        }
                                    ) {
                                        Text("Import previous 30 days")
                                    }
                                }
                            }
                        }
                        items(entries.filterNot { it.archived }.take(8), key = { it.id }) { entry ->
                            EntryCard(entry, matched = entry.id in matched) {
                                vm.selectedBank = entry.bank
                                vm.tab = 1
                            }
                        }
                    }

                    if (!locked && tab == 1) {
                        item {
                            Inbox(
                                activity = activity,
                                rows = entries,
                                bank = vm.selectedBank,
                                selectBank = { vm.selectedBank = it },
                                onArchiveToggle = { entry ->
                                    val updated = entry.copy(archived = !entry.archived)
                                    activity.change { it.update(updated) }
                                    scope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        val label = if (updated.archived) "Archived ${entry.label()}" else "Restored ${entry.label()}"
                                        val result = snackbarHostState.showSnackbar(
                                            message = label,
                                            actionLabel = activity.label("Undo"),
                                            duration = SnackbarDuration.Short
                                        )
                                        if (result == SnackbarResult.ActionPerformed) {
                                            activity.change { it.update(entry) }
                                        }
                                    }
                                }
                            )
                        }
                    }
                    if (!locked && tab == 4) item { Reports(activity, entries, reminders) }
                    if (!locked && tab == 2) item { Rules(activity, revision) }
                    if (!locked && tab == 3) {
                        item {
                            Preferences(
                                activity = activity,
                                enabled = notificationsEnabled,
                                revision = revision,
                                onOpenFirebaseSetup = { showFirebaseSetup = true }
                            )
                        }
                    }
                }
            }
        }
        if (showFirebaseSetup) {
            OwnFirebaseDialog(activity = activity, onDismiss = { showFirebaseSetup = false })
        }
    }
}

@Composable
private fun Summary(
    rows: List<Entry>,
    locked: Boolean,
    connected: Boolean,
    last: Long,
    cloudPush: Boolean
) {
    val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val today = rows.filter { it.time >= start }
    val context = LocalContext.current

    Column(
        Modifier
            .fillMaxWidth()
            .background(pine, RoundedCornerShape(26.dp))
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        val header = when {
            !connected -> "BANKING  /  OTP"
            cloudPush -> "TODAY  ·  ENCRYPTED  ·  CLOUD PUSH"
            else -> "TODAY  ·  ENCRYPTED  ·  LOCAL MODE"
        }
        Text(
            text = header,
            color = lime,
            fontSize = 12.sp,
            letterSpacing = 1.4.sp
        )
        when {
            !connected -> Text(
                "Spot small payments.",
                fontSize = 30.sp,
                lineHeight = 35.sp,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
            locked -> Text("History locked", color = Color.White, fontSize = 24.sp)
            else -> Row {
                listOf(false, true).forEach { isDebit ->
                    Column(Modifier.weight(1f)) {
                        Text(context.label(if (isDebit) "Debit" else "Credit"), color = Color.White)
                        Text(
                            money(today.filter { it.debit == isDebit }.sumOf { it.amount }),
                            color = if (isDebit) Color.White else lime,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        val footerText = when {
            !connected -> "Get private alerts from Gmail, even for ₹1."
            last == 0L -> "Waiting for first sync"
            else -> "${today.size} alert(s) today · Last sync ${stamp(last)}"
        }
        Text(text = footerText, color = Color.White, fontSize = 13.sp)
    }
}

@Composable
private fun Samples(activity: MainActivity, enabled: Boolean) {
    Panel {
        Heading("Try a notification")
        Note("Fictional alerts stay out of your history.")
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                "₹150 spent" to Alert("HDFC", Kind.Debit, 15_000, "4521", "UPI", "Grocer"),
                "OTP" to Alert("SBI", Kind.OTP, code = "482916"),
                "+₹350" to Alert("ICICI", Kind.Credit, 35_000, "7823", "UPI", "Rahul")
            ).forEach { (label, sampleAlert) ->
                OutlinedButton(
                    onClick = {
                        if (!enabled) {
                            activity.notifications()
                        } else {
                            val posted = Alerts.post(
                                activity,
                                "sample${sampleAlert.kind}",
                                System.currentTimeMillis(),
                                sampleAlert,
                                test = true
                            )
                            if (posted) {
                                activity.message = "Sample ${sampleAlert.kind.name} alert sent."
                            } else {
                                activity.message = "The ${sampleAlert.kind.name} alert channel is turned off in Android settings."
                                activity.notifications()
                            }
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Text(label)
                }
            }
        }
    }
}

@Composable
fun Toggle(activity: MainActivity, key: String, label: String, default: Boolean = true, revision: Int) {
    var checked by remember(revision) { mutableStateOf(activity.config.getBoolean(key, default)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(activity.label(label), Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = {
                checked = it
                activity.config.edit().putBoolean(key, it).apply()
            }
        )
    }
}

@Composable
private fun Rules(activity: MainActivity, revision: Int) {
    val prefs = activity.config
    var low by remember { mutableStateOf((prefs.getLong("min", 0) / 100).toString()) }
    var high by remember { mutableStateOf(if (prefs.contains("max")) (prefs.getLong("max", 0) / 100).toString() else "") }
    var showDomains by remember { mutableStateOf(false) }

    Panel {
        Heading("Alert types")
        Kind.entries.forEach { kind ->
            Toggle(
                activity,
                kind.name,
                if (kind == Kind.Review) "Unclear or unverified emails" else kind.name,
                true,
                revision
            )
        }
        Toggle(activity, "small", "Include amounts below ₹500", true, revision)
        Note("Filters affect popups only. Transaction history keeps all recognised payments.")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = low,
                onValueChange = { low = it.filter(Char::isDigit).take(10) },
                modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                label = { Text("Min ₹") }
            )
            OutlinedTextField(
                value = high,
                onValueChange = { high = it.filter(Char::isDigit).take(10) },
                modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                label = { Text("Max ₹") }
            )
        }
        Note("Whole rupees, inclusive. Leave maximum blank for no limit.")
        Button(
            onClick = {
                val min = (low.toLongOrNull() ?: 0) * 100
                val max = high.toLongOrNull()?.times(100)
                if (max != null && max < min) {
                    activity.message = "Maximum must be at least the minimum."
                } else {
                    prefs.edit().putLong("min", min).also { editor ->
                        if (max == null) editor.remove("max") else editor.putLong("max", max)
                    }.apply()
                    activity.message = "Limits saved"
                }
            }
        ) {
            Text(activity.label("Save limits"))
        }
        HorizontalDivider()
        Toggle(activity, "compact", "Bank first in popup", false, revision)
        Toggle(activity, "repeat", "Repeat pinned unread alerts daily", false, revision)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = activity.label("Banks"),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).semantics { heading() }
            )
            TextButton(onClick = { showDomains = !showDomains }) {
                Text(if (showDomains) "Hide domains" else "Show domains")
            }
        }
        banks.forEach { (bank, hosts) ->
            Toggle(activity, bank, bank, true, revision)
            if (showDomains) {
                Note(hosts)
            }
        }
    }
}

@Composable
private fun Preferences(
    activity: MainActivity,
    enabled: Boolean,
    revision: Int,
    onOpenFirebaseSetup: () -> Unit
) {
    val prefs = activity.config
    val nm = activity.getSystemService(NotificationManager::class.java)
    val granted = nm.isNotificationListenerAccessGranted(ComponentName(activity, GmailSignal::class.java))
    var confirmErase by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        MailboxesPanel(activity)
        Extras(activity, revision)
        SpeakerPanel(activity, revision)
        Panel {
            Heading("Android delivery")
            Note(if (enabled) "Notifications allowed" else "Android notifications are off")
            Button(onClick = activity::notifications) { Text("Android notification settings") }
            Note("Choose a channel in Android settings to change sound, vibration or popups. Alerts stay hidden on the lock screen.")
            Toggle(activity, "wake", "Check on Gmail notifications", false, revision)
            Note("Android shows a standard warning for all apps — MailAlert only checks when Gmail pings and ignores every other app. Otherwise checks run about every 15 minutes.")
            OutlinedButton(
                onClick = { activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            ) {
                Text(if (granted) "Manage notification access" else "Grant notification access")
            }
            Toggle(activity, "balance", "Include available balance", false, revision)
            if (prefs.getBoolean("setupDismissed", false)) {
                TextButton(onClick = {
                    prefs.edit().remove("setupDismissed").apply()
                    activity.viewModel.tab = 0
                }) {
                    Text("Show Easy Setup checklist on Home")
                }
            }
        }
        Samples(activity, enabled)
        Panel {
            Heading("Privacy")
            val activeCfg = Push.activeConfig(activity)
            val modeLine = if (prefs.getBoolean("push", false) && activeCfg.isPushReady) {
                "✓ Alerts mode: Optional Cloud Push (${activeCfg.projectId})"
            } else {
                "✓ Alerts mode: 100% on this phone (private local mode)"
            }
            Note(
                "✓ Saved history is locked and encrypted on this phone\n" +
                    "✓ Screenshots and app previews are blocked for your safety\n" +
                    "✓ Cloud backups are turned off · Zero ads or tracking\n" +
                    modeLine
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("App lock · biometric or screen lock", Modifier.weight(1f))
                Switch(
                    checked = prefs.getBoolean("lock", false),
                    onCheckedChange = { value ->
                        activity.verify(requireLock = value) {
                            activity.unlocked = true
                            prefs.edit().putBoolean("lock", value).apply()
                        }
                    }
                )
            }
            Note("Codes expire from memory within five minutes. Android may retain copied codes on the clipboard.")
            TextButton(onClick = { confirmErase = true }) {
                Text("Disconnect and erase local data", color = coral)
            }
        }
        Panel {
            Heading("Advanced & Troubleshooting")
            Note("Optional Firebase cloud push, extra email senders, history retention, and local diagnostics.")
            OutlinedButton(
                onClick = { showAdvanced = !showAdvanced },
                modifier = Modifier.testTag("advanced_toggle")
            ) {
                Text(if (showAdvanced) "Hide advanced options" else "Show advanced options")
            }
            if (showAdvanced) {
                HorizontalDivider()
                DeliveryContent(activity, onOpenFirebaseSetup)
                HorizontalDivider()
                AdvancedControls(activity)
            }
        }
        Panel(Modifier.testTag("about_panel")) {
            Heading("About")
            Text(
                text = "MailAlert ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                fontWeight = FontWeight.Bold
            )
            Note(
                "Private Android alerts for Indian bank transaction emails and OTPs — works 100% locally on your phone with zero ads, zero SMS permissions, and optional Bring-Your-Own Firebase."
            )
            Note(
                "Author · SB Luwang\n" +
                    "Publisher · Omega Offset Printers\n" +
                    "Languages · English, हिन्दी, বাংলা, ꯃꯤꯇꯩꯂꯣꯟ"
            )
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        runCatching {
                            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://omegaoffsetprinters.in")))
                        }.onFailure { activity.message = "omegaoffsetprinters.in" }
                    }
                ) {
                    Text("Website")
                }
                OutlinedButton(
                    onClick = {
                        runCatching {
                            activity.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/pastemedia/Mail-Alert/releases"))
                            )
                        }.onFailure { activity.message = "github.com/pastemedia/Mail-Alert" }
                    }
                ) {
                    Text("Updates & Source")
                }
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TextButton(
                    onClick = {
                        runCatching {
                            activity.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/pastemedia/Mail-Alert/blob/main/PRIVACY.md"))
                            )
                        }.onFailure { activity.message = "See PRIVACY.md on GitHub" }
                    }
                ) {
                    Text("Privacy Policy")
                }
                TextButton(
                    onClick = {
                        runCatching {
                            activity.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/pastemedia/Mail-Alert/blob/main/TERMS.md"))
                            )
                        }.onFailure { activity.message = "See TERMS.md on GitHub" }
                    }
                ) {
                    Text("Terms of Use")
                }
                TextButton(
                    onClick = {
                        runCatching {
                            activity.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:Mail@omegaoffsetprinters.com")))
                        }.onFailure { activity.message = "Mail@omegaoffsetprinters.com" }
                    }
                ) {
                    Text("Support")
                }
            }
            Note("Contact · Mail@omegaoffsetprinters.com\nIndependent email reader, not a bank service. Always confirm settlement in your bank app.")
        }
    }

    if (confirmErase) {
        AlertDialog(
            onDismissRequest = { confirmErase = false },
            title = { Text("Delete all local data?") },
            text = { Text("This removes your history, preferences and connection. Gmail messages stay intact.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmErase = false
                        activity.erase()
                    }
                ) {
                    Text("Erase", color = coral)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmErase = false }) { Text(activity.label("Cancel")) }
            }
        )
    }
}

@Composable
private fun Insights(rows: List<Entry>) {
    val patterns = remember(rows) { recurring(rows) }
    if (patterns.isEmpty()) return
    Panel {
        Heading("Likely subscriptions")
        Note("Estimates from at least three matching debits. Check the merchant before changing payments.")
        patterns.forEach { item ->
            Row {
                Text(item.party, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Text(money(item.amount), color = MaterialTheme.colorScheme.primary)
            }
            Note("${if (item.days == 7) "Weekly" else "Monthly"} · Next around ${item.next}")
        }
    }
}

@Composable
private fun DeliveryContent(activity: MainActivity, onOpenFirebaseSetup: () -> Unit) {
    val prefs = activity.config
    val until = prefs.getLong("watchUntil", 0)
    val active = prefs.getBoolean("push", false)
    val cfg = Push.activeConfig(activity)
    val ready = cfg.isPushReady

    Heading("Fast email alerts")
    Note(
        when {
            !ready && cfg.hasFirebaseApp ->
                "Firebase project '${cfg.projectId}' is saved. Add your Web Client ID and Relay URL to turn on cloud push, or keep using local alerts for free."
            !ready ->
                "Firebase is optional. MailAlert works 100% locally without it. To use cloud push on your own Firebase free tier, import your google-services.json below."
            !prefs.contains("email") ->
                "Connect your Google account first."
            prefs.getBoolean("watchError", false) ->
                "Push setup failed. Reconnect to try again. Local scheduled checks continue."
            active && until > System.currentTimeMillis() ->
                "Push active (${cfg.projectId}) · renews before ${stamp(until)}"
            active ->
                "Waiting for Google to confirm push delivery."
            else ->
                "Firebase project '${cfg.projectId}' is ready. Enable cloud wake-ups whenever you want."
        }
    )
    OutlinedButton(onClick = onOpenFirebaseSetup) {
        Text(
            when (cfg.source) {
                ConfigSource.USER_CUSTOM -> "Manage my Firebase key (${cfg.projectId})"
                ConfigSource.BUILT_IN -> "Use my own Firebase key instead"
                ConfigSource.NONE -> "Set up my own free-tier Firebase key (optional)"
            }
        )
    }
    if (ready && prefs.contains("email")) {
        Note("Your relay only receives your Google identity, mailbox change ping, and device token. Email text and OTPs stay on this phone.")
        if (!active || prefs.getBoolean("watchError", false)) {
            Button(onClick = activity::enablePush) { Text(activity.label("Enable cloud push")) }
        }
        if (active) {
            TextButton(onClick = { Push.disable(activity) }) { Text(activity.label("Disable cloud push")) }
        }
    }
}

@Composable
private fun Extras(activity: MainActivity, revision: Int) {
    val prefs = activity.config
    Panel {
        Heading("Alerts and insights")
        Note("Notification language")
        listOf(
            "en" to "English",
            "hi" to "हिन्दी",
            "mni" to "ꯃꯤꯇꯩꯂꯣꯟ · Manipuri",
            "bn" to "বাংলা"
        ).chunked(2).forEach { pair ->
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pair.forEach { (key, label) ->
                    FilterChip(
                        selected = activity.language == key,
                        onClick = {
                            Speaker.stop()
                            prefs.edit().putString("language", key).apply()
                        },
                        label = { Text(label) }
                    )
                }
            }
        }
        Toggle(activity, "fraud", "Unusual debit warnings", true, revision)
        Note("Flags repeated payments, rapid spending and larger-than-usual debits. Always verify in the bank app.")
        Toggle(activity, "patterns", "Estimate recurring payments", true, revision)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Evening report", Modifier.weight(1f))
            Switch(
                checked = prefs.getBoolean("report", false),
                onCheckedChange = {
                    prefs.edit().putBoolean("report", it).apply()
                    activity.reports(it)
                }
            )
        }
        Note("Summarise today's recognised emails after 8 pm local time. Android may delay the report.")
    }
}
