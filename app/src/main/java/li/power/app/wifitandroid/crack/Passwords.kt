package li.power.app.wifitandroid.crack

import java.io.File

object DefaultPsks {
    fun bssidAsPsk(ssid: String, bssid: String): List<String> {
        val compact = bssid.replace(":", "")
        val out = ArrayList<String>()
        for (tail in listOf(compact, compact.takeLast(10), compact.takeLast(8))) {
            out.add(tail.uppercase()); out.add(tail.lowercase())
        }
        return out
    }

    fun defaultPsks(ssid: String, bssid: String): List<String> {
        val seen = LinkedHashSet<String>()
        for (s in bssidAsPsk(ssid, bssid)) if (WpaCrypto.isValidPsk(s)) seen.add(s)
        return seen.toList()
    }
}

object PasswordSources {
    private val SSID_SUFFIXES = listOf("123", "1234", "12345678", "!")
    private const val MAX_SSID_PASSWORDS = 1500
    private val COMMON_SSID_SUFFIXES = listOf(
        "1", "12", "12345", "123456", "1234567", "0", "00", "000", "0000",
        "1111", "111111", "11111111", "66666666", "88888888", "password",
        "wifi", "admin", "home", "@", "#", "!!", "!123", "@123"
    )
    private val RECENT_YEAR_SUFFIXES = listOf("2026", "2025", "2024")
    private val SEPARATORS = listOf("_", "-", "@")
    private val SEPARATOR_SUFFIXES = SSID_SUFFIXES + listOf("123456") + RECENT_YEAR_SUFFIXES
    private val LEET_SUFFIXES = listOf("1") + SSID_SUFFIXES
    private val LEET_REPLACEMENTS = mapOf('a' to '4', 'e' to '3', 'i' to '1', 'o' to '0', 's' to '5')
    private const val MAX_NUMBER_DIGITS = 4

    private fun leetVariants(value: String): List<String> {
        val seen = LinkedHashSet<String>()
        val replaced = value.toCharArray()
        for ((index, ch) in value.withIndex()) {
            val rep = LEET_REPLACEMENTS[ch.lowercaseChar()] ?: continue
            seen.add(value.substring(0, index) + rep + value.substring(index + 1))
            replaced[index] = rep
        }
        val combined = String(replaced)
        if (combined != value) seen.add(combined)
        return seen.take(16)
    }

    private fun decodeSurrogateEscape(bytes: ByteArray): String {
        val sb = StringBuilder()
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            if (b0 < 0x80) { sb.append(b0.toChar()); i++; continue }
            var need = 0; var cp = 0
            when {
                b0 in 0xC2..0xDF -> { need = 1; cp = b0 and 0x1F }
                b0 in 0xE0..0xEF -> { need = 2; cp = b0 and 0x0F }
                b0 in 0xF0..0xF4 -> { need = 3; cp = b0 and 0x07 }
                else -> { sb.append((0xDC00 + b0).toChar()); i++; continue }
            }
            if (i + need >= bytes.size) { sb.append((0xDC00 + b0).toChar()); i++; continue }
            var ok = true
            for (k in 1..need) {
                val b = bytes[i + k].toInt() and 0xFF
                if ((b and 0xC0) != 0x80) { ok = false; break }
                cp = (cp shl 6) or (b and 0x3F)
            }
            if (!ok || cp > 0x10FFFF || (cp in 0xD800..0xDFFF)) {
                sb.append((0xDC00 + b0).toChar()); i++; continue
            }
            sb.appendCodePoint(cp); i += need + 1
        }
        return sb.toString()
    }

    private fun needsHex(psk: String): Boolean = psk.any { it.code in 0xDC80..0xDCFF }

    private fun withNumber(base: String, number: Int): String {
        val baseLen = WpaCrypto.pskBytes(base).size
        val width = minOf(maxOf(1, 8 - baseLen), MAX_NUMBER_DIGITS)
        return base + number.toString().padStart(width, '0')
    }

    fun ssidVariants(ssid: String): List<String> {
        val bases = listOf(ssid, ssid.lowercase(), ssid.uppercase()).distinct()
        val candidates = LinkedHashSet<String>()
        candidates.addAll(bases)
        for (base in bases) for (suffix in SSID_SUFFIXES) candidates.add(base + suffix)
        for (base in bases) for (leetBase in leetVariants(base)) {
            candidates.add(leetBase)
            for (suffix in LEET_SUFFIXES) candidates.add(leetBase + suffix)
        }
        for (suffix in SEPARATOR_SUFFIXES) for (base in bases) for (sep in SEPARATORS) candidates.add(base + sep + suffix)
        for (suffix in COMMON_SSID_SUFFIXES + RECENT_YEAR_SUFFIXES) for (base in bases) candidates.add(base + suffix)
        for (number in 0..9999) for (base in bases) candidates.add(withNumber(base, number))
        return candidates.filter { WpaCrypto.isValidPsk(it) }
    }

    fun allSsidVariants(networks: List<Pair<ByteArray, String>>): List<String> {
        val seenNetworks = HashSet<String>()
        val unique = networks.filter { seenNetworks.add(WpaCrypto.hexEncode(it.first) + "|" + it.second) }
        val out = LinkedHashSet<String>()
        for ((ssidBytes, bssid) in unique) {
            val ssid = decodeSurrogateEscape(ssidBytes)
            for (psk in DefaultPsks.defaultPsks(ssid, bssid)) out.add(psk)
        }
        for ((ssidBytes, _) in unique) {
            val ssid = decodeSurrogateEscape(ssidBytes)
            for (psk in ssidVariants(ssid)) {
                out.add(if (needsHex(psk)) "\$HEX[" + WpaCrypto.hexEncode(WpaCrypto.pskBytes(psk)) + "]" else psk)
            }
        }
        return out.toList()
    }

    fun ssidPasswords(ssids: List<String>): List<String> {
        val unique = ssids.distinct()
        val candidates = ArrayList<String>(unique)
        for (ssid in unique) {
            val bases = listOf(ssid, ssid.lowercase(), ssid.uppercase())
            candidates.addAll(bases)
            for (base in bases) for (suffix in SSID_SUFFIXES) candidates.add(base + suffix)
        }
        val out = LinkedHashSet<String>()
        for (psk in candidates) {
            if (out.size >= MAX_SSID_PASSWORDS) break
            if (WpaCrypto.isValidPsk(psk)) out.add(psk)
        }
        return out.toList()
    }

    fun readPasswords(file: File): Sequence<String> = sequence {
        try {
            val data = file.readBytes()
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.IGNORE)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.IGNORE)
            val text = decoder.decode(java.nio.ByteBuffer.wrap(data)).toString()
            for (line in text.split('\n')) {
                val psk = line.trimEnd('\r')
                if (WpaCrypto.isValidPsk(psk)) yield(psk)
            }
        } catch (_: Exception) { }
    }

    fun expandWordlists(paths: List<String>): List<String> {
        val out = ArrayList<String>()
        for (raw in paths) {
            val p = File(raw.trim())
            if (p.isDirectory) p.listFiles()?.filter { it.isFile }?.sortedBy { it.name }?.forEach { out.add(it.absolutePath) }
            else if (p.isFile) out.add(p.absolutePath)
        }
        return out
    }
}
