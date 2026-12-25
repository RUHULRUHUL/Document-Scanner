package com.bugbd.pdfocr.share

import com.google.zxing.BarcodeFormat
import java.net.URLDecoder
import java.net.URLEncoder

enum class CodeKind { TEXT, LINK, WIFI, CONTACT, EMAIL, PHONE, SMS, PRODUCT }

/** What a code says, taken apart so each part can be shown and used. */
data class CodeContent(
    val kind: CodeKind,
    val raw: String,
    val name: String = "",
    val phone: String = "",
    val email: String = "",
    val organization: String = "",
    val network: String = "",
    val password: String = "",
    val security: String = "",
    val subject: String = "",
    val body: String = ""
) {
    /** One line for a list. A Wi-Fi password is never part of it. */
    val summary: String
        get() = when (kind) {
            CodeKind.WIFI -> network
            CodeKind.CONTACT -> listOf(name, organization, phone, email).firstOrNull { it.isNotBlank() } ?: raw
            CodeKind.EMAIL -> email
            CodeKind.PHONE, CodeKind.SMS -> phone
            else -> raw
        }.replace(Regex("\\s+"), " ").trim()
}

/** The barcodes that can be made here, with the rule each one has for its content. */
enum class BarcodeKind(val label: String, val format: BarcodeFormat) {
    CODE_128("Code 128", BarcodeFormat.CODE_128),
    EAN_13("EAN-13", BarcodeFormat.EAN_13),
    EAN_8("EAN-8", BarcodeFormat.EAN_8),
    UPC_A("UPC-A", BarcodeFormat.UPC_A),
    CODE_39("Code 39", BarcodeFormat.CODE_39),
    ITF("ITF", BarcodeFormat.ITF);

    /** The exact content to draw, with a missing check digit added; null when it cannot be this barcode. */
    fun accept(text: String): String? {
        val value = text.trim()
        return when (this) {
            CODE_128 -> value.takeIf { it.length in 1..80 && it.all { c -> c in ' '..'~' } }
            CODE_39 -> value.uppercase().takeIf { it.length in 1..40 && it.all { c -> c in CODE_39_LETTERS } }
            ITF -> value.takeIf { it.length in 2..80 && it.length % 2 == 0 && it.all { c -> c in '0'..'9' } }
            EAN_13 -> checked(value, 13)
            EAN_8 -> checked(value, 8)
            UPC_A -> checked(value, 12)
        }
    }

    private fun checked(value: String, length: Int): String? {
        if (value.length !in length - 1..length || value.any { it !in '0'..'9' }) return null
        val digits = value.take(length - 1)
        // Counted from the right, every other digit weighs three.
        val sum = digits.reversed().mapIndexed { i, c -> (c - '0') * if (i % 2 == 0) 3 else 1 }.sum()
        val full = digits + (10 - sum % 10) % 10
        return full.takeIf { value.length < length || value == full }
    }

    private companion object {
        const val CODE_39_LETTERS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ-. $/+%"
    }
}

/** Writes and reads the text formats that phones understand inside a QR code. Pure, so it is tested on the PC. */
object Codes {
    fun link(address: String): String {
        val value = address.trim()
        return if (value.isEmpty() || Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:.*").matches(value) && !hasPort(value)) value
        else "https://$value"
    }

    /** "example.com:8080" has a colon but no scheme. */
    private fun hasPort(value: String) = Regex("^[^/:]+:\\d+(/.*)?$").matches(value)

    /** [security] is WPA, WEP or nopass. */
    fun wifi(network: String, password: String, security: String): String {
        fun safe(text: String) = text.replace(Regex("([\\\\;,:\"])"), "\\\\$1")
        val key = if (security == OPEN) "" else "P:${safe(password)};"
        return "WIFI:T:$security;S:${safe(network)};$key;"
    }

    fun contact(name: String, phone: String, email: String, organization: String): String {
        fun safe(text: String) = text.trim().replace(Regex("([\\\\;,])"), "\\\\$1").replace("\n", "\\n")
        return buildString {
            append("BEGIN:VCARD\nVERSION:3.0\n")
            append("N:;${safe(name)};;;\nFN:${safe(name)}\n")
            if (organization.isNotBlank()) append("ORG:${safe(organization)}\n")
            if (phone.isNotBlank()) append("TEL:${phone.trim()}\n")
            if (email.isNotBlank()) append("EMAIL:${email.trim()}\n")
            append("END:VCARD")
        }
    }

    fun email(address: String, subject: String, body: String): String {
        fun safe(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        val extra = listOf("subject" to subject, "body" to body).filter { it.second.isNotBlank() }
            .joinToString("&") { (key, value) -> "$key=${safe(value)}" }
        return "mailto:${address.trim()}" + if (extra.isEmpty()) "" else "?$extra"
    }

    fun phone(number: String) = "tel:${number.trim()}"

    fun parse(raw: String, product: Boolean = false): CodeContent {
        val text = raw.trim()
        fun starts(prefix: String) = text.startsWith(prefix, true)
        return when {
            starts("http://") || starts("https://") -> CodeContent(CodeKind.LINK, text)
            starts("WIFI:") -> parts(text.drop(5)).let {
                CodeContent(
                    CodeKind.WIFI, raw, network = it["S"].orEmpty(), password = it["P"].orEmpty(),
                    security = it["T"].orEmpty()
                )
            }
            starts("BEGIN:VCARD") -> card(raw)
            starts("MECARD:") -> parts(text.drop(7)).let {
                // Written as "last,first".
                val name = it["N"].orEmpty().split(',').reversed().joinToString(" ").trim()
                CodeContent(
                    CodeKind.CONTACT, raw, name = name, phone = it["TEL"].orEmpty(), email = it["EMAIL"].orEmpty(),
                    organization = it["ORG"].orEmpty()
                )
            }
            starts("MATMSG:") -> parts(text.drop(7)).let {
                CodeContent(
                    CodeKind.EMAIL, raw, email = it["TO"].orEmpty(), subject = it["SUB"].orEmpty(), body = it["BODY"].orEmpty()
                )
            }
            starts("mailto:") -> {
                val query = text.substringAfter('?', "").split('&').associate {
                    it.substringBefore('=').lowercase() to decode(it.substringAfter('=', ""))
                }
                CodeContent(
                    CodeKind.EMAIL, raw, email = decode(text.drop(7).substringBefore('?')),
                    subject = query["subject"].orEmpty(), body = query["body"].orEmpty()
                )
            }
            starts("tel:") -> CodeContent(CodeKind.PHONE, raw, phone = decode(text.drop(4)))
            starts("smsto:") || starts("sms:") -> {
                val rest = text.substringAfter(':')
                CodeContent(
                    CodeKind.SMS, raw, phone = rest.substringBefore(':').substringBefore('?'),
                    body = if (':' in rest) rest.substringAfter(':') else decode(rest.substringAfter("body=", ""))
                )
            }
            product -> CodeContent(CodeKind.PRODUCT, text)
            else -> CodeContent(CodeKind.TEXT, raw)
        }
    }

    /** Older versions stored a sentence such as "URL: address, Title: words" instead of the code itself. */
    fun fromHistory(description: String): String {
        Regex("^URL: (.*), Title: .*$", RegexOption.DOT_MATCHES_ALL).find(description)?.let { return it.groupValues[1] }
        Regex("^Phone: (.*), Type: \\d*$").find(description)?.let { return "tel:" + it.groupValues[1] }
        Regex("^Wi-Fi SSID: (.*), Password: (.*), Encryption: (\\d*)$").find(description)?.let {
            val (network, password, type) = it.destructured
            return wifi(network, password, if (type == "1") OPEN else if (type == "3") "WEP" else "WPA")
        }
        return listOf("Text: ", "Product Code: ", "ISBN: ", "Other type: ")
            .firstOrNull(description::startsWith)?.let(description::removePrefix) ?: description
    }

    // A plus sign is a real plus in these addresses, not a space.
    private fun decode(text: String) =
        runCatching { URLDecoder.decode(text.replace("+", "%2B"), "UTF-8") }.getOrDefault(text)

    /** Reads "KEY:value;KEY:value;;" where a backslash protects the next letter. */
    private fun parts(text: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val current = StringBuilder()
        var key: String? = null
        var protected = false
        fun finish() {
            key?.let { result.putIfAbsent(it, current.toString()) }
            key = null
            current.setLength(0)
        }
        for (letter in text) when {
            protected -> { current.append(letter); protected = false }
            letter == '\\' -> protected = true
            letter == ';' -> finish()
            letter == ':' && key == null -> { key = current.toString().uppercase(); current.setLength(0) }
            else -> current.append(letter)
        }
        finish()
        return result
    }

    private fun card(raw: String): CodeContent {
        // A line that starts with a space continues the one before it.
        val lines = raw.replace("\r\n", "\n").replace(Regex("\n[ \t]"), "").split('\n')
        fun plain(text: String) = text.replace("\\n", "\n", true).replace(Regex("\\\\(.)"), "$1")
        fun value(name: String) = lines.firstOrNull {
            it.substringBefore(':').substringBefore(';').substringAfterLast('.').equals(name, true) && ':' in it
        }?.substringAfter(':').orEmpty()
        val structured = value("N").split(Regex("(?<!\\\\);"))
        val name = plain(value("FN")).ifBlank {
            listOfNotNull(structured.getOrNull(1), structured.getOrNull(0)).joinToString(" ") { plain(it) }.trim()
        }
        return CodeContent(
            CodeKind.CONTACT, raw, name = name, phone = value("TEL").removePrefix("tel:"), email = plain(value("EMAIL")),
            organization = plain(value("ORG")).trimEnd(';')
        )
    }

    const val OPEN = "nopass"
}
