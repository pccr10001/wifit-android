package li.power.app.wifitandroid.crack

import java.io.File

data class Hc22000Line(
    val raw: String,
    val kind: String,
    val pmkidOrMic: String,
    val macAp: String,
    val macSta: String,
    val essid: String,
    val anonce: String = "",
    val eapol: String = "",
    val messagePair: String = "",
    val mdid: String = "",
    val r0khid: String = "",
    val r1khid: String = ""
) {
    val isPmkid: Boolean get() = kind == "01" || kind == "03"
    val ssidBytes: ByteArray get() = WpaCrypto.hexDecode(essid)
    val bssid: String get() = macAp.chunked(2).joinToString(":")
    val messagePairBits: Int get() = if (messagePair.isEmpty()) 0 else messagePair.toInt(16)
    val eapolMessagePair: Int? get() = if (isPmkid) null else messagePairBits and 0x07
    val pairLabel: String get() = if (isPmkid) "PMKID" else when (eapolMessagePair) {
        0 -> "M1+M2"; 1 -> "M1+M4"; 2, 3 -> "M2+M3"; 4, 5 -> "M3+M4"; else -> "M??"
    }
    val authorized: Boolean get() = isPmkid || eapolMessagePair != 0
    val apMacBytes: ByteArray get() = WpaCrypto.hexDecode(macAp)
    val staMacBytes: ByteArray get() = WpaCrypto.hexDecode(macSta)
    val targetBytes: ByteArray get() = WpaCrypto.hexDecode(pmkidOrMic)
}

object Hc22000 {
    private fun isHex(value: String, exact: Int? = null, maximum: Int? = null): Boolean {
        if (value.length % 2 != 0 || !value.all { it in "0123456789abcdefABCDEF" }) return false
        if (exact != null && value.length != exact) return false
        return maximum == null || value.length <= maximum
    }

    fun parse(line: String): Hc22000Line? {
        val parts = line.trim().split("*")
        if (parts.size != 9 && parts.size != 12) return null
        if (parts[0] != "WPA" || parts[1] !in setOf("01", "02", "03", "04")) return null
        val kind = parts[1]
        if ((kind in setOf("01", "02")) != (parts.size == 9)) return null
        if (!isHex(parts[2], exact = 32) || !isHex(parts[3], exact = 12) ||
            !isHex(parts[4], exact = 12) || !isHex(parts[5], maximum = 64)) return null
        if (kind in setOf("01", "03")) {
            if (parts[6].isNotEmpty() || parts[7].isNotEmpty() || (parts[8].isNotEmpty() && !isHex(parts[8], exact = 2))) return null
        } else {
            if (!isHex(parts[6], exact = 64) || !isHex(parts[7]) || !isHex(parts[8], exact = 2)) return null
        }
        if (kind in setOf("03", "04") && (!(isHex(parts[9], exact = 4) && parts[10].isNotEmpty() && parts[10].length <= 96 && isHex(parts[10]) &&
                parts[11].isNotEmpty() && parts[11].length <= 96 && isHex(parts[11])))) return null
        val isFt = parts.size == 12
        return Hc22000Line(
            raw = line.trim(), kind = kind, pmkidOrMic = parts[2].lowercase(),
            macAp = parts[3].lowercase(), macSta = parts[4].lowercase(), essid = parts[5].lowercase(),
            anonce = parts[6].lowercase(), eapol = parts[7].lowercase(), messagePair = parts[8].lowercase(),
            mdid = if (isFt) parts[9].lowercase() else "",
            r0khid = if (isFt) parts[10].lowercase() else "",
            r1khid = if (isFt) parts[11].lowercase() else ""
        )
    }

    fun readFile(file: File): List<Hc22000Line> = try {
        file.readLines(Charsets.UTF_8).mapNotNull { parse(it) }
    } catch (_: Exception) { emptyList() }

    fun hashId(line: String): String =
        WpaCrypto.sha256(line.trim().lowercase().toByteArray()).copyOfRange(0, 8).let { WpaCrypto.hexEncode(it) }
}
