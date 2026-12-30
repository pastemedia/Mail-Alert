package app.mailalert

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Plain-English, zero-jargon setup checklist shown on Home for new users and accessible from Settings.
 * Makes Firebase 100% optional: local Gmail alerts work out of the box with zero cloud setup,
 * while anyone can optionally import their own free-tier Firebase `google-services.json` in one tap.
 */
@Composable
fun EasySetupCard(
    activity: MainActivity,
    notificationsEnabled: Boolean,
    listenerGranted: Boolean,
    onOpenFirebaseSetup: () -> Unit
) {
    val prefs = activity.config
    val email = prefs.getString("email", null)
    val wakeOn = prefs.getBoolean("wake", false) && listenerGranted
    val activeFirebase = Push.activeConfig(activity)
    val pushActive = prefs.getBoolean("push", false) && activeFirebase.isPushReady

    val step1Done = notificationsEnabled
    val step2Done = email != null
    val step3Done = wakeOn || pushActive
    val completed = listOf(step1Done, step2Done, step3Done).count { it }

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${activity.label("Easy setup")} · $completed / 3",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            if (step1Done && step2Done) {
                TextButton(onClick = { prefs.edit().putBoolean("setupDismissed", true).apply() }) {
                    Text(activity.label("Hide"))
                }
            }
        }
        Note("No technical setup or Firebase account is required. You can use MailAlert 100% locally for free, or plug in your own free-tier Firebase key anytime.")

        SetupStepRow(
            number = "1",
            title = activity.label("Allow notifications"),
            done = step1Done,
            subtitle = if (step1Done) "Popups are allowed on this phone." else "Let MailAlert alert you when a payment or OTP arrives."
        ) {
            if (!step1Done) {
                Button(onClick = activity::notifications) { Text(activity.label("Enable notifications")) }
            }
        }

        HorizontalDivider()

        SetupStepRow(
            number = "2",
            title = activity.label("Connect your Google account"),
            done = step2Done,
            subtitle = if (step2Done) "Connected to $email (read-only)." else "Read-only access on your phone. MailAlert never sends, edits, or deletes email."
        ) {
            if (!step2Done) {
                Button(onClick = activity::connect) { Text(activity.label("Continue with Google")) }
            }
        }

        HorizontalDivider()

        SetupStepRow(
            number = "3",
            title = activity.label("Fast alerts (optional)"),
            done = step3Done,
            subtitle = when {
                pushActive -> "Using your own Firebase push (${activeFirebase.projectId})."
                wakeOn -> "Fast Gmail wake-up is active (100% local, no Firebase needed)."
                prefs.getBoolean("wake", false) && !listenerGranted ->
                    "Almost done: Android Notification Access is still OFF for MailAlert. Turn it ON in settings below to finish."
                else -> "Works without Firebase! Turn on Gmail wake-up for faster local alerts, or optionally add your own free-tier Firebase key."
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!wakeOn) {
                    OutlinedButton(
                        onClick = {
                            prefs.edit().putBoolean("wake", true).apply()
                            runCatching {
                                activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                activity.message = "Find MailAlert, turn it ON, then press Back."
                            }.onFailure {
                                activity.message = "Open Android Settings → Notification access → MailAlert."
                            }
                        }
                    ) {
                        Text(
                            if (prefs.getBoolean("wake", false) && !listenerGranted) {
                                "Finish: Grant Notification Access"
                            } else {
                                "Recommended: Fast local alerts (No Firebase)"
                            }
                        )
                    }
                    if (Build.VERSION.SDK_INT >= 33 && !listenerGranted) {
                        Note("Grayed out as a 'Restricted setting' on Android 13+? Open App Info → tap ⋮ (top right) → Allow restricted settings, then retry.")
                        TextButton(onClick = activity::openAppInfo) {
                            Text(activity.label("Open App Info"))
                        }
                    }
                }
                if (activeFirebase.isPushReady && email != null && !pushActive) {
                    Button(onClick = activity::enablePush) {
                        Text(activity.label("Enable cloud push"))
                    }
                }
                TextButton(onClick = onOpenFirebaseSetup) {
                    Text(
                        if (activeFirebase.source == ConfigSource.USER_CUSTOM) {
                            "Manage my Firebase key (${activeFirebase.projectId})"
                        } else {
                            "Optional: Use my own free-tier Firebase key"
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SetupStepRow(
    number: String,
    title: String,
    done: Boolean,
    subtitle: String,
    action: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (done) "✓  $title" else "$number.  $title",
                fontWeight = FontWeight.Bold,
                color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
        }
        Note(subtitle)
        action()
    }
}

/**
 * Guided dialog allowing any non-technical user to optionally bring their own Firebase free-tier keys
 * via one-tap `google-services.json` import or manual entry, or remove them to stay 100% local.
 */
@Composable
fun OwnFirebaseDialog(
    activity: MainActivity,
    onDismiss: () -> Unit
) {
    val existing = remember { Push.activeConfig(activity) }
    val scope = rememberCoroutineScope()

    var projectId by remember { mutableStateOf(existing.projectId) }
    var senderId by remember { mutableStateOf(existing.senderId) }
    var appId by remember { mutableStateOf(existing.appId) }
    var apiKey by remember { mutableStateOf(existing.apiKey) }
    var webClientId by remember { mutableStateOf(existing.webClientId) }
    var relayUrl by remember { mutableStateOf(existing.relayUrl) }
    var verifyUrl by remember { mutableStateOf(existing.verifyUrl) }
    var showManual by remember { mutableStateOf(existing.source == ConfigSource.USER_CUSTOM) }
    var statusText by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf("") }

    val jsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val content = withContext(Dispatchers.IO) {
                runCatching {
                    activity.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }.getOrNull()
            }
            if (content.isNullOrBlank()) {
                errorText = "Could not read that file. Please choose your google-services.json file."
                return@launch
            }
            CloudConfig.parseGoogleServicesJson(content)
                .onSuccess { parsed ->
                    projectId = parsed.projectId
                    senderId = parsed.senderId
                    appId = parsed.appId
                    apiKey = parsed.apiKey
                    if (parsed.webClientId.isNotBlank()) webClientId = parsed.webClientId
                    if (relayUrl.isBlank()) relayUrl = parsed.relayUrl
                    showManual = true
                    errorText = ""
                    statusText = if (parsed.webClientId.isNotBlank()) {
                        "Imported all keys for '${parsed.projectId}'! Tap Save & Verify below."
                    } else {
                        "Imported Firebase keys for '${parsed.projectId}'. Add your Web Client ID if you plan to use cloud push."
                    }
                }
                .onFailure { err ->
                    statusText = ""
                    errorText = err.message ?: "Could not read google-services.json."
                }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Heading("Your own Firebase (optional)") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Note("Firebase is completely optional. MailAlert works without it. If you want cloud push on your own Firebase free tier:")
                Note("1. Open Firebase Console and create a free project.\n2. Add an Android app with package name app.mailalert.\n3. Download google-services.json and import it below.")

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                activity.startActivity(
                                    Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://console.firebase.google.com/?utm_source=antigravity")
                                    )
                                )
                            }.onFailure {
                                errorText = "Could not open browser. Visit console.firebase.google.com."
                            }
                        }
                    ) {
                        Text("Open Firebase Console")
                    }
                    OutlinedButton(
                        onClick = {
                            val cb = activity.getSystemService(ClipboardManager::class.java)
                            cb.setPrimaryClip(ClipData.newPlainText("Package name", CloudConfig.PACKAGE_NAME))
                            statusText = "Copied package name: ${CloudConfig.PACKAGE_NAME}"
                        }
                    ) {
                        Text("Copy package (app.mailalert)")
                    }
                }

                Button(
                    onClick = { jsonPicker.launch(arrayOf("application/json", "application/octet-stream", "*/*")) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(activity.label("Import google-services.json"))
                }

                if (statusText.isNotEmpty()) {
                    Text(statusText, color = MaterialTheme.colorScheme.primary)
                }
                if (errorText.isNotEmpty()) {
                    Text(errorText, color = MaterialTheme.colorScheme.error)
                }

                TextButton(onClick = { showManual = !showManual }) {
                    Text(if (showManual) "Hide manual keys" else "Or enter keys manually")
                }

                if (showManual) {
                    OutlinedTextField(
                        value = projectId,
                        onValueChange = {
                            projectId = it.trim()
                            if (relayUrl.isBlank() || relayUrl.startsWith("https://asia-south1-")) {
                                relayUrl = CloudConfig.defaultRelayUrl(projectId)
                            }
                        },
                        label = { Text("Firebase Project ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = senderId,
                        onValueChange = { senderId = it.filter(Char::isDigit) },
                        label = { Text("Project Number (Sender ID)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = appId,
                        onValueChange = { appId = it.trim() },
                        label = { Text("Firebase Android App ID (1:...:android:...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it.trim() },
                        label = { Text("Android API Key") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = webClientId,
                        onValueChange = { webClientId = it.trim() },
                        label = { Text("Web Client ID (for push sign-in)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = relayUrl,
                        onValueChange = { relayUrl = it.trim() },
                        label = { Text("Relay URL (https://...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = verifyUrl,
                        onValueChange = { verifyUrl = it.trim() },
                        label = { Text("Optional Merchant Verify URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (existing.source == ConfigSource.USER_CUSTOM) {
                    TextButton(
                        onClick = {
                            Push.disable(activity)
                            CloudConfig.clearCustom(activity)
                            Push.resetFirebaseApp(activity)
                            activity.message = "Custom Firebase key removed. MailAlert is running in local-only mode."
                            onDismiss()
                        }
                    ) {
                        Text("Remove my Firebase key (use without Firebase)", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = projectId.isNotBlank() && senderId.isNotBlank() && appId.isNotBlank() && apiKey.isNotBlank(),
                onClick = {
                    val candidate = FirebaseConfig(
                        projectId = projectId.trim(),
                        appId = appId.trim(),
                        apiKey = apiKey.trim(),
                        senderId = senderId.trim(),
                        webClientId = webClientId.trim(),
                        relayUrl = relayUrl.trim(),
                        verifyUrl = verifyUrl.trim(),
                        source = ConfigSource.USER_CUSTOM
                    )
                    val errors = CloudConfig.validate(candidate)
                    if (errors.isNotEmpty()) {
                        errorText = errors.first()
                        statusText = ""
                        return@Button
                    }
                    Push.disable(activity)
                    CloudConfig.saveCustom(activity, candidate)
                    Push.verifyLocalFirebase(activity)
                        .onSuccess { msg ->
                            activity.message = msg
                            onDismiss()
                        }
                        .onFailure { err ->
                            errorText = err.message ?: "Could not initialize Firebase with these keys."
                        }
                }
            ) {
                Text(activity.label("Save & Verify"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(activity.label("Close")) }
        }
    )
}
