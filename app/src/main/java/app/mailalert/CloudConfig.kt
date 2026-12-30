package app.mailalert

import android.content.Context

enum class ConfigSource {
    NONE,
    BUILT_IN,
    USER_CUSTOM
}

/**
 * Runtime-resolved Firebase and optional relay configuration.
 * Users can run MailAlert 100% locally with zero Firebase setup (`ConfigSource.NONE`),
 * or import their own free-tier `google-services.json` / keys right inside the app (`ConfigSource.USER_CUSTOM`).
 */
data class FirebaseConfig(
    val projectId: String = "",
    val appId: String = "",
    val apiKey: String = "",
    val senderId: String = "",
    val webClientId: String = "",
    val relayUrl: String = "",
    val verifyUrl: String = "",
    val source: ConfigSource = ConfigSource.NONE
) {
    val hasFirebaseApp: Boolean
        get() = projectId.isNotBlank() &&
            appId.isNotBlank() &&
            apiKey.isNotBlank() &&
            senderId.isNotBlank()

    val isPushReady: Boolean
        get() = hasFirebaseApp &&
            webClientId.isNotBlank() &&
            CloudConfig.isAllowedRelayEndpoint(relayUrl)

    val isMerchantReady: Boolean
        get() = isPushReady && CloudConfig.isAllowedRelayEndpoint(verifyUrl)
}

object CloudConfig {
    const val PACKAGE_NAME = "app.mailalert"
    const val MAX_JSON_BYTES = 256 * 1024

    private const val KEY_CUSTOM = "fb_custom_enabled"
    private const val KEY_PROJECT_ID = "fb_project_id"
    private const val KEY_APP_ID = "fb_app_id"
    private const val KEY_API_KEY = "fb_api_key"
    private const val KEY_SENDER_ID = "fb_sender_id"
    private const val KEY_WEB_CLIENT = "fb_web_client"
    private const val KEY_RELAY_URL = "fb_relay_url"
    private const val KEY_VERIFY_URL = "fb_verify_url"

    private val projectIdRegex = Regex("""^[a-z][a-z0-9-]{4,30}$""")
    private val senderIdRegex = Regex("""^\d{6,20}$""")
    private val appIdRegex = Regex("""^1:\d+:android:[a-fA-F0-9]+$""")
    private val webClientRegex = Regex("""^\d+-[a-zA-Z0-9_-]+\.apps\.googleusercontent\.com$""")
    private val allowedRelayHostRegex = Regex(
        """^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)*\.(?:cloudfunctions\.net|run\.app)$"""
    )

    /**
     * Validates that a relay or merchant verification endpoint is a clean HTTPS URL on
     * Google Cloud Functions (`*.cloudfunctions.net`) or Cloud Run (`*.run.app`) with no
     * embedded credentials, query strings, fragments, or non-standard ports, preventing
     * Google ID tokens from being sent to untrusted hosts.
     */
    fun isAllowedRelayEndpoint(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.length > 512) return false
        val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return false
        if (uri.port != -1 && uri.port != 443) return false
        val host = uri.host?.lowercase() ?: return false
        if (!allowedRelayHostRegex.matches(host)) return false
        val path = uri.rawPath.orEmpty()
        return path.startsWith("/") && path.length > 1 && !path.contains("..")
    }

    fun builtIn(): FirebaseConfig {
        val cfg = FirebaseConfig(
            projectId = BuildConfig.PROJECT_ID.trim(),
            appId = BuildConfig.APP_ID.trim(),
            apiKey = BuildConfig.API_KEY.trim(),
            senderId = BuildConfig.SENDER_ID.trim(),
            webClientId = BuildConfig.WEB_CLIENT.trim(),
            relayUrl = BuildConfig.RELAY_URL.trim(),
            verifyUrl = BuildConfig.VERIFY_URL.trim(),
            source = ConfigSource.BUILT_IN
        )
        return if (cfg.hasFirebaseApp) cfg else FirebaseConfig(source = ConfigSource.NONE)
    }

    fun load(context: Context): FirebaseConfig {
        val prefs = context.config
        if (prefs.getBoolean(KEY_CUSTOM, false)) {
            val custom = FirebaseConfig(
                projectId = prefs.getString(KEY_PROJECT_ID, "").orEmpty().trim(),
                appId = prefs.getString(KEY_APP_ID, "").orEmpty().trim(),
                apiKey = prefs.getString(KEY_API_KEY, "").orEmpty().trim(),
                senderId = prefs.getString(KEY_SENDER_ID, "").orEmpty().trim(),
                webClientId = prefs.getString(KEY_WEB_CLIENT, "").orEmpty().trim(),
                relayUrl = prefs.getString(KEY_RELAY_URL, "").orEmpty().trim(),
                verifyUrl = prefs.getString(KEY_VERIFY_URL, "").orEmpty().trim(),
                source = ConfigSource.USER_CUSTOM
            )
            if (custom.hasFirebaseApp) return custom
        }
        return builtIn()
    }

    fun saveCustom(context: Context, config: FirebaseConfig) {
        context.config.edit()
            .putBoolean(KEY_CUSTOM, true)
            .putString(KEY_PROJECT_ID, config.projectId.trim())
            .putString(KEY_APP_ID, config.appId.trim())
            .putString(KEY_API_KEY, config.apiKey.trim())
            .putString(KEY_SENDER_ID, config.senderId.trim())
            .putString(KEY_WEB_CLIENT, config.webClientId.trim())
            .putString(KEY_RELAY_URL, config.relayUrl.trim())
            .putString(KEY_VERIFY_URL, config.verifyUrl.trim())
            .apply()
    }

    fun clearCustom(context: Context) {
        context.config.edit()
            .remove(KEY_CUSTOM)
            .remove(KEY_PROJECT_ID)
            .remove(KEY_APP_ID)
            .remove(KEY_API_KEY)
            .remove(KEY_SENDER_ID)
            .remove(KEY_WEB_CLIENT)
            .remove(KEY_RELAY_URL)
            .remove(KEY_VERIFY_URL)
            .apply()
    }

    fun defaultRelayUrl(projectId: String): String =
        if (projectId.isBlank()) "" else "https://asia-south1-${projectId.trim()}.cloudfunctions.net/register"

    /**
     * Returns plain-English validation messages suitable for non-technical users.
     * An empty list means the configuration is ready to save.
     */
    fun validate(config: FirebaseConfig): List<String> {
        val errors = mutableListOf<String>()
        if (!projectIdRegex.matches(config.projectId.trim())) {
            errors.add("Project ID looks invalid (example: my-mailalert-app).")
        }
        if (!senderIdRegex.matches(config.senderId.trim())) {
            errors.add("Project number (Sender ID) should contain digits only.")
        }
        if (!appIdRegex.matches(config.appId.trim())) {
            errors.add("Firebase Android App ID should look like 1:123456:android:abcdef.")
        }
        if (config.apiKey.trim().length < 16) {
            errors.add("Firebase Android API key is missing or too short.")
        }
        if (config.webClientId.isNotBlank() && !webClientRegex.matches(config.webClientId.trim())) {
            errors.add("Web Client ID should end with .apps.googleusercontent.com.")
        }
        if (config.relayUrl.isNotBlank() && !isAllowedRelayEndpoint(config.relayUrl)) {
            errors.add("Relay URL must be an https:// Cloud Functions (*.cloudfunctions.net) or Cloud Run (*.run.app) endpoint.")
        }
        if (config.verifyUrl.isNotBlank() && !isAllowedRelayEndpoint(config.verifyUrl)) {
            errors.add("Merchant verify URL must be an https:// Cloud Functions (*.cloudfunctions.net) or Cloud Run (*.run.app) endpoint.")
        }
        return errors
    }

    /**
     * Pure-Kotlin parser for Firebase Console's `google-services.json`.
     * Runs without Android runtime dependencies so it is fully JVM unit-testable.
     */
    fun parseGoogleServicesJson(
        rawJson: String,
        expectedPackage: String = PACKAGE_NAME
    ): Result<FirebaseConfig> = runCatching {
        if (rawJson.length > MAX_JSON_BYTES) {
            throw IllegalArgumentException("That file is too large to be a google-services.json file.")
        }
        val root = SimpleJson.parseObject(rawJson)
            ?: throw IllegalArgumentException("This file does not look like a valid google-services.json file.")

        val projectInfo = root["project_info"] as? Map<*, *>
            ?: throw IllegalArgumentException("Missing project details in google-services.json.")

        val projectId = (projectInfo["project_id"] as? String).orEmpty().trim()
        val senderId = when (val num = projectInfo["project_number"]) {
            is String -> num.trim()
            is Number -> num.toLong().toString()
            else -> ""
        }
        if (projectId.isEmpty() || senderId.isEmpty()) {
            throw IllegalArgumentException("Could not find Project ID or Project Number in google-services.json.")
        }

        val clients = root["client"] as? List<*>
            ?: throw IllegalArgumentException("No Android apps found in google-services.json.")

        val matchingClient = clients.filterIsInstance<Map<*, *>>().firstOrNull { client ->
            val info = client["client_info"] as? Map<*, *>
            val androidInfo = info?.get("android_client_info") as? Map<*, *>
            (androidInfo?.get("package_name") as? String)?.trim() == expectedPackage
        } ?: throw IllegalArgumentException(
            "This file is for another app. In Firebase Console, add an Android app with package name '$expectedPackage' and download google-services.json again."
        )

        val clientInfo = matchingClient["client_info"] as? Map<*, *>
        val appId = (clientInfo?.get("mobilesdk_app_id") as? String).orEmpty().trim()

        val apiKeys = matchingClient["api_key"] as? List<*>
        val apiKey = apiKeys?.filterIsInstance<Map<*, *>>()
            ?.firstNotNullOfOrNull { (it["current_key"] as? String)?.trim()?.takeIf(String::isNotEmpty) }
            .orEmpty()

        val oauthClients = (matchingClient["oauth_client"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
        val webClientId = oauthClients.firstOrNull { client ->
            (client["client_type"] as? Number)?.toInt() == 3
        }?.get("client_id")?.let { it as? String }?.trim().orEmpty()

        val parsed = FirebaseConfig(
            projectId = projectId,
            appId = appId,
            apiKey = apiKey,
            senderId = senderId,
            webClientId = webClientId,
            relayUrl = defaultRelayUrl(projectId),
            source = ConfigSource.USER_CUSTOM
        )
        val errors = validate(parsed)
        if (errors.isNotEmpty()) {
            throw IllegalArgumentException(errors.first())
        }
        parsed
    }
}

/**
 * Minimal RFC 8259 JSON parser used for `google-services.json` without external dependencies.
 */
internal object SimpleJson {
    private const val MAX_DEPTH = 32

    fun parseObject(input: String): Map<String, Any?>? {
        val reader = Reader(input)
        val value = reader.readValue(0)
        reader.skipWhitespace()
        if (!reader.eof()) return null
        @Suppress("UNCHECKED_CAST")
        return value as? Map<String, Any?>
    }

    private class Reader(private val text: String) {
        private var pos = 0

        fun eof(): Boolean = pos >= text.length

        fun skipWhitespace() {
            while (pos < text.length && text[pos] in " \t\r\n") pos++
        }

        fun readValue(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw IllegalArgumentException("JSON nesting too deep")
            skipWhitespace()
            if (eof()) throw IllegalArgumentException("Unexpected end of JSON")
            return when (text[pos]) {
                '{' -> readObject(depth + 1)
                '[' -> readArray(depth + 1)
                '"' -> readString()
                't' -> readLiteral("true", true)
                'f' -> readLiteral("false", false)
                'n' -> readLiteral("null", null)
                '-', in '0'..'9' -> readNumber()
                else -> throw IllegalArgumentException("Invalid JSON character at $pos")
            }
        }

        private fun readObject(depth: Int): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (!eof() && text[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                if (eof() || text[pos] != '"') throw IllegalArgumentException("Expected string key at $pos")
                val key = readString()
                skipWhitespace()
                if (eof() || text[pos] != ':') throw IllegalArgumentException("Expected ':' at $pos")
                pos++
                map[key] = readValue(depth)
                skipWhitespace()
                if (eof()) throw IllegalArgumentException("Unterminated object")
                when (text[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
                }
            }
        }

        private fun readArray(depth: Int): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (!eof() && text[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(readValue(depth))
                skipWhitespace()
                if (eof()) throw IllegalArgumentException("Unterminated array")
                when (text[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
                }
            }
        }

        private fun readString(): String {
            pos++ // '"'
            val out = StringBuilder()
            while (pos < text.length) {
                val ch = text[pos++]
                when (ch) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (pos >= text.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = text[pos++]) {
                            '"', '\\', '/' -> out.append(esc)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) throw IllegalArgumentException("Invalid unicode escape")
                                val hex = text.substring(pos, pos + 4)
                                out.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Invalid escape \\$esc")
                        }
                    }
                    else -> out.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun readLiteral(expected: String, value: Any?): Any? {
            if (!text.startsWith(expected, pos)) throw IllegalArgumentException("Expected $expected at $pos")
            pos += expected.length
            return value
        }

        private fun readNumber(): Number {
            val start = pos
            if (text[pos] == '-') pos++
            while (pos < text.length && text[pos].isDigit()) pos++
            var isFloat = false
            if (pos < text.length && text[pos] == '.') {
                isFloat = true
                pos++
                while (pos < text.length && text[pos].isDigit()) pos++
            }
            if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
                while (pos < text.length && text[pos].isDigit()) pos++
            }
            val raw = text.substring(start, pos)
            return if (isFloat) raw.toDouble() else raw.toLong()
        }
    }
}
