package app.mailalert

/**
 * Pure-Kotlin helpers for extracting text from email HTML, choosing between plain-text stubs and
 * HTML bodies, detecting forwarded/replied threads, parsing RFC 5322 `From` headers, and
 * verifying Gmail's `Authentication-Results` DMARC pass alignment.
 */
object MailExtractor {
    private val styleBlock = Regex("""<style\b[^>]*>.*?</style>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val scriptBlock = Regex("""<script\b[^>]*>.*?</script>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val headBlock = Regex("""<head\b[^>]*>.*?</head>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val commentBlock = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
    private val blockTag = Regex("""</?(?:br|p|div|tr|td|th|li|h[1-6]|table|section|article)\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val anyTag = Regex("""<[^>]+>""")
    private val numericEntity = Regex("""&#(x?[0-9a-fA-F]+);""")
    private val angleBracketAddress = Regex("""<([^<>\s]+@[^<>\s]+)>""")
    private val validHost = Regex("""^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+$""")
    private val dmarcPass = Regex("""(?i)\bdmarc=pass\b[^;]*\bheader\.from=([a-z0-9.-]+)(?=[;\s]|$)""")
    private val htmlStubHint = Regex(
        """(?i)(?:view this email in|html[- ]?compatible|enable html|view in (?:your )?browser|does not support html)"""
    )
    private val forwardedSubject = Regex("""(?i)^\s*(?:fwd?|re)\s*:""")
    private val forwardedBody = Regex(
        """(?i)(?:-{3,}\s*forwarded message\s*-{3,}|begin forwarded message|-{3,}\s*original message\s*-{3,})"""
    )

    // Multi-label public suffixes relevant to Indian banking domains that must never act as an org root.
    private val disallowedRoots = setOf("co.in", "bank.in", "org.in", "net.in", "com.in", "gov.in", "ac.in", "co.uk")

    /**
     * Strips `<head>`, `<style>`, `<script>`, and HTML comments before removing tags and decoding
     * entities so CSS rules and invisible metadata never leak into transaction parsing.
     */
    fun stripHtml(html: String): String {
        val cleaned = html
            .replace(headBlock, " ")
            .replace(styleBlock, " ")
            .replace(scriptBlock, " ")
            .replace(commentBlock, " ")
            .replace(blockTag, " ")
            .replace(anyTag, " ")

        return decodeEntities(cleaned)
            .replace(Regex("""[\s\u00a0]+"""), " ")
            .trim()
    }

    /**
     * Chooses plain text when it carries meaningful content, but falls back to stripped HTML
     * when the `text/plain` part is empty or just an HTML-only viewer stub (common in bank emails).
     */
    fun selectBestBody(plain: String, html: String): String {
        val cleanPlain = plain.replace(Regex("""[\s\u00a0]+"""), " ").trim()
        val cleanHtml = if (html.isBlank()) "" else stripHtml(html)
        if (cleanPlain.isEmpty()) return cleanHtml
        if (cleanHtml.isEmpty()) return cleanPlain
        val plainIsStub = htmlStubHint.containsMatchIn(cleanPlain) || cleanPlain.length < 20
        return if (plainIsStub && cleanHtml.length > cleanPlain.length) cleanHtml else cleanPlain
    }

    /**
     * Bank transaction and OTP alerts are never forwarded or replied threads.
     */
    fun isForwardedOrReply(subject: String, body: String = ""): Boolean =
        forwardedSubject.containsMatchIn(subject) || forwardedBody.containsMatchIn(body)

    private fun decodeEntities(input: String): String {
        val named = input
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&apos;", "'", ignoreCase = true)
            .replace("&#39;", "'")
        return numericEntity.replace(named) { match ->
            val raw = match.groupValues[1]
            val codePoint = if (raw.startsWith("x", ignoreCase = true)) {
                raw.substring(1).toIntOrNull(16)
            } else {
                raw.toIntOrNull(10)
            }
            if (codePoint != null && codePoint in 32..0x10FFFF) {
                String(Character.toChars(codePoint))
            } else {
                " "
            }
        }
    }

    /**
     * Extracts a single sender email address from an RFC 5322 `From` header, tolerating
     * display names and trailing comments while rejecting multiple addresses.
     */
    fun extractFromAddress(rawFrom: String): String? {
        val trimmed = rawFrom.trim()
        if (trimmed.isEmpty()) return null

        val angleMatches = angleBracketAddress.findAll(trimmed).toList()
        val candidate = when {
            angleMatches.size > 1 -> return null
            angleMatches.size == 1 -> angleMatches.first().groupValues[1].trim()
            else -> {
                if (trimmed.contains('<') || trimmed.contains('>') || trimmed.contains(',')) return null
                trimmed.substringBefore('(').trim()
            }
        }

        if (candidate.count { it == '@' } != 1) return null
        val local = candidate.substringBefore('@')
        val host = candidate.substringAfter('@').lowercase()
        if (local.isEmpty() || local.any(Char::isWhitespace) || !validHost.matches(host)) return null
        return "$local@$host"
    }

    /**
     * Validates that the message has exactly one `From` header and that Gmail's topmost
     * `Authentication-Results` header (`mx.google.com;`) reports `dmarc=pass` with a
     * `header.from` matching [host] or a valid parent organizational domain of [host].
     */
    fun isAuthenticatedSender(headers: List<Pair<String, String>>, host: String): Boolean {
        val normalizedHost = host.lowercase()
        if (!validHost.matches(normalizedHost)) return false
        if (headers.count { it.first.equals("From", ignoreCase = true) } != 1) return false

        val topAuth = headers
            .firstOrNull { it.first.equals("Authentication-Results", ignoreCase = true) }
            ?.second
            ?.trim()
            .orEmpty()

        if (!topAuth.startsWith("mx.google.com;", ignoreCase = true)) return false

        val dmarcDomain = dmarcPass.find(topAuth)?.groupValues?.get(1)?.lowercase() ?: return false
        if (!validHost.matches(dmarcDomain) || dmarcDomain in disallowedRoots) return false

        return normalizedHost == dmarcDomain || normalizedHost.endsWith(".$dmarcDomain")
    }
}
