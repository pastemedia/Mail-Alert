package app.mailalert

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val presetCategories = listOf(
    "Food", "Groceries", "Travel", "Utilities", "Subscriptions",
    "Health", "Shopping", "Bills", "Transfer", "Other"
)

fun bankMonogram(bank: String): String = when (bank) {
    "Bank of Baroda" -> "BB"
    "Union Bank" -> "UB"
    "SBI" -> "SB"
    "HDFC" -> "HD"
    "ICICI" -> "IC"
    "Axis" -> "AX"
    "PNB" -> "PN"
    "Canara" -> "CN"
    "Kotak" -> "KT"
    "Federal" -> "FB"
    else -> bank.trim().take(2).uppercase().ifEmpty { "BK" }
}

fun MainActivity.change(action: (Records) -> Unit) {
    val session = config.getLong("start", 0)
    lifecycleScope.launch {
        runCatching {
            withContext(Dispatchers.IO) {
                synchronized(Store) {
                    if (session == config.getLong("start", 0)) {
                        action(Store.records(this@change))
                    }
                }
            }
        }.onFailure { message = "Could not save changes." }
        revision++
    }
}

@Composable
fun Chips(items: List<String>, current: String, select: (String) -> Unit) {
    val context = LocalContext.current
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items.forEach { name ->
            FilterChip(
                selected = name == current,
                onClick = { select(name) },
                label = { Text(context.label(name)) }
            )
        }
    }
}

@Composable
fun EntryCard(entry: Entry, matched: Boolean, open: () -> Unit) {
    val badgeBg = when {
        !entry.isCounted() -> MaterialTheme.colorScheme.surfaceVariant
        entry.event == "Refund" -> MaterialTheme.colorScheme.tertiaryContainer
        entry.debit -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val badgeFg = when {
        !entry.isCounted() -> MaterialTheme.colorScheme.onSurfaceVariant
        entry.event == "Refund" -> MaterialTheme.colorScheme.onTertiaryContainer
        entry.debit -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }

    Box(Modifier.fillMaxWidth().clickable(onClick = open)) {
        Panel {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(badgeBg, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = bankMonogram(entry.bank),
                        color = badgeFg,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val prefix = (if (entry.pinned) "★ " else "") + (if (!entry.opened) "● " else "")
                        Text(
                            prefix + entry.label(),
                            Modifier.weight(1f),
                            fontWeight = FontWeight.Bold
                        )
                        val sign = if (!entry.isCounted()) "" else if (entry.debit) "−" else "+"
                        Text(
                            sign + money(entry.amount),
                            color = if (entry.debit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Note(
                        listOf(
                            entry.event,
                            entry.category.takeIf { it.isNotBlank() && it != "Other" }.orEmpty(),
                            entry.method,
                            entry.party,
                            if (matched) "Matched refund" else "",
                            stamp(entry.time)
                        ).filter(String::isNotBlank).joinToString(" · ")
                    )
                }
            }
            if (entry.event == "Legacy") {
                Note("Review this earlier entry to include it in totals.")
            }
        }
    }
}

@Composable
fun Inbox(
    activity: MainActivity,
    rows: List<Entry>,
    bank: String,
    selectBank: (String) -> Unit,
    onArchiveToggle: (Entry) -> Unit
) {
    val vm = activity.viewModel
    val view = vm.inboxView
    val query = vm.searchQuery
    var selected by remember { mutableStateOf<Entry?>(null) }
    var limit by remember(bank, view, query) { mutableIntStateOf(30) }
    val matched = remember(rows) { matchedRefunds(rows) }
    val trimmedQuery = query.trim()

    val visible = remember(rows, bank, view, trimmedQuery) {
        rows.filter { entry ->
            (bank.isEmpty() || bank == entry.bank) &&
                entry.archived == (view == "Archived") &&
                (view != "Pinned" || entry.pinned) &&
                (view != "Unread" || !entry.opened) &&
                (trimmedQuery.isEmpty() || listOf(
                    entry.party,
                    entry.bank,
                    entry.ref,
                    entry.account,
                    entry.category,
                    entry.source,
                    money(entry.amount)
                ).any { field -> field.contains(trimmedQuery, ignoreCase = true) })
        }.sortedByDescending { it.pinned }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { vm.searchQuery = it },
            modifier = Modifier.fillMaxWidth().testTag("inbox_search"),
            singleLine = true,
            label = { Text(activity.label("Search")) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { vm.searchQuery = "" }) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear search")
                    }
                }
            }
        )
        Chips(listOf("All", "Unread", "Pinned", "Archived"), view) { vm.inboxView = it }
        Chips(listOf("All") + rows.map { it.bank }.distinct(), bank.ifEmpty { "All" }) {
            selectBank(if (it == "All") "" else it)
        }
        if (bank.isEmpty() && trimmedQuery.isEmpty() && visible.isNotEmpty()) {
            FilterChip(
                selected = vm.groupByBank,
                onClick = { vm.groupByBank = !vm.groupByBank },
                label = { Text(activity.label("Group by bank")) }
            )
        }
        if (visible.isEmpty()) Note("No matching transactions.")

        if (vm.groupByBank && bank.isEmpty() && trimmedQuery.isEmpty()) {
            visible.groupBy { it.bank }.forEach { (name, thread) ->
                Box(Modifier.fillMaxWidth().clickable { selectBank(name) }) {
                    Panel {
                        Heading("$name  ·  ${thread.count { !it.opened }} unread")
                        val latest = thread.maxBy { it.time }
                        Note("${stamp(latest.time)}   ·   ${money(latest.amount)}   ·   ${thread.size} messages")
                    }
                }
            }
        } else if (visible.isNotEmpty()) {
            Note("Swipe to archive or restore. Tap to edit.")
            visible.take(limit).forEach { entry ->
                key(entry.id, entry.archived) {
                    val swipeState = rememberSwipeToDismissBoxState(
                        confirmValueChange = { target ->
                            if (target != SwipeToDismissBoxValue.Settled) {
                                onArchiveToggle(entry)
                            }
                            false
                        }
                    )
                    SwipeToDismissBox(
                        state = swipeState,
                        backgroundContent = {
                            val alignment = if (swipeState.dismissDirection == SwipeToDismissBoxValue.EndToStart) {
                                Alignment.CenterEnd
                            } else {
                                Alignment.CenterStart
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        MaterialTheme.colorScheme.secondaryContainer,
                                        RoundedCornerShape(22.dp)
                                    )
                                    .padding(horizontal = 20.dp),
                                contentAlignment = alignment
                            ) {
                                Text(
                                    text = activity.label(if (entry.archived) "Restore" else "Archive"),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    ) {
                        EntryCard(entry, entry.id in matched) {
                            selected = entry.copy(opened = true)
                            if (!entry.opened) {
                                activity.change { it.update(entry.copy(opened = true)) }
                            }
                        }
                    }
                }
            }
            if (limit < visible.size) {
                TextButton(onClick = { limit += 30 }) { Text("More messages") }
            }
        }
    }

    selected?.let { entry ->
        Editor(activity, entry) { selected = null }
    }
}

@Composable
private fun Editor(activity: MainActivity, entry: Entry, close: () -> Unit) {
    var amount by remember { mutableStateOf(entry.amount.toBigDecimal().movePointLeft(2).toPlainString()) }
    var party by remember { mutableStateOf(entry.party) }
    var group by remember { mutableStateOf(entry.category.ifBlank { category(entry.party) }) }
    var kind by remember {
        mutableStateOf(
            when (entry.event) {
                "Refund", "Ignored" -> entry.event
                else -> if (entry.debit) "Debit" else "Credit"
            }
        )
    }
    var confirmDelete by remember { mutableStateOf(false) }

    val paise = amount
        .takeIf { Regex("[0-9]{1,12}([.][0-9]{1,2})?").matches(it) }
        ?.toBigDecimalOrNull()
        ?.movePointRight(2)
        ?.toLong()

    fun save(updated: Entry) {
        activity.change { it.update(updated) }
        close()
    }

    AlertDialog(
        onDismissRequest = close,
        title = { Heading(entry.label()) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Note(listOf(entry.source, entry.ref, stamp(entry.time)).filter(String::isNotBlank).joinToString(" · "))
                Chips(listOf("Debit", "Credit", "Refund", "Ignored"), kind) { kind = it }
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text(activity.label("Amount ₹")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
                OutlinedTextField(
                    value = party,
                    onValueChange = { party = it.take(70) },
                    label = { Text(activity.label("Merchant")) },
                    singleLine = true
                )
                Chips(presetCategories, group) { group = it }
                OutlinedTextField(
                    value = group,
                    onValueChange = { group = it.take(35) },
                    label = { Text(activity.label("Category")) },
                    singleLine = true
                )
                Toggle(activity, entry.accountKey(), "Alerts for this account", true, activity.revision)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton(onClick = { save(entry.copy(pinned = !entry.pinned)) }) {
                        Text(if (entry.pinned) "Unpin" else "Pin")
                    }
                    TextButton(onClick = { save(entry.copy(opened = false)) }) {
                        Text(activity.label("Unread"))
                    }
                    TextButton(onClick = { save(entry.copy(archived = !entry.archived)) }) {
                        Text(activity.label(if (entry.archived) "Restore" else "Archive"))
                    }
                }
                TextButton(
                    onClick = {
                        if (!confirmDelete) {
                            confirmDelete = true
                        } else {
                            activity.verify {
                                activity.change {
                                    it.delivered(entry.id)
                                    it.delete(entry)
                                }
                                close()
                            }
                        }
                    }
                ) {
                    Text(if (confirmDelete) "Confirm local deletion" else activity.label("Delete"))
                }
            }
        },
        confirmButton = {
            Button(
                enabled = paise != null && paise > 0,
                onClick = {
                    save(
                        entry.copy(
                            amount = paise!!,
                            debit = kind == "Debit",
                            party = party,
                            category = group,
                            event = if (kind in listOf("Debit", "Credit")) "Edited" else kind,
                            paymentId = ""
                        )
                    )
                }
            ) {
                Text(activity.label("Save"))
            }
        },
        dismissButton = {
            TextButton(onClick = close) { Text(activity.label("Close")) }
        }
    )
}
