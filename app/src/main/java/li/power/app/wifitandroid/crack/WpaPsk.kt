package li.power.app.wifitandroid.crack

object WpaPsk {
    private val RAW_PMK_RE = Regex("^[0-9a-fA-F]{64}$")
    private const val _MESSAGE_PAIR_AP_LESS = 0x10
    private const val _MESSAGE_PAIR_LE_ROUTER = 0x20
    private const val _MESSAGE_PAIR_BE_ROUTER = 0x40
    private const val _NONCE_CORRECTION_BIT = 0x80
    private const val _NONCE_ERROR_CORRECTIONS = 8
    private const val _KEY_INFO_OFFSET = 5
    private const val _SNONCE_OFFSET = 17
    private const val _NONCE_LEN = 32

    fun micFor(psk: String, ssid: ByteArray, aa: ByteArray, spa: ByteArray, anonce: ByteArray, snonce: ByteArray, eapolZeroMic: ByteArray): ByteArray {
        val kck = WpaCrypto.derivePtk(WpaCrypto.derivePmk(psk, ssid), aa, spa, anonce, snonce, WpaCrypto.KCK_LEN)
        return WpaCrypto.eapolMic(kck, eapolZeroMic)
    }

    private fun keyDescriptorVersion(eapol: ByteArray): Int {
        if (eapol.size < _KEY_INFO_OFFSET + 2) return 0
        val ki = ((eapol[_KEY_INFO_OFFSET].toInt() and 0xFF) shl 8) or (eapol[_KEY_INFO_OFFSET + 1].toInt() and 0xFF)
        return ki and WpaCrypto.KEY_DESCRIPTOR_VERSION_MASK
    }

    private fun anonceCandidates(anonce: ByteArray, messagePair: Int): List<ByteArray> {
        if ((messagePair and _NONCE_CORRECTION_BIT) == 0 || (messagePair and _MESSAGE_PAIR_AP_LESS) != 0) return listOf(anonce)
        if (anonce.size < 4) return listOf(anonce)
        val counter = anonce.copyOfRange(anonce.size - 4, anonce.size)
        val byteOrders = when {
            (messagePair and _MESSAGE_PAIR_LE_ROUTER) != 0 -> listOf("big")
            (messagePair and _MESSAGE_PAIR_BE_ROUTER) != 0 -> listOf("little")
            else -> listOf("big", "little")
        }
        val prefix = anonce.copyOfRange(0, anonce.size - 4)
        val out = ArrayList<ByteArray>()
        out.add(anonce)
        val half = _NONCE_ERROR_CORRECTIONS / 2
        for (order in byteOrders) {
            val origin = if (order == "big") {
                ((counter[0].toLong() and 0xFF) shl 24) or ((counter[1].toLong() and 0xFF) shl 16) or ((counter[2].toLong() and 0xFF) shl 8) or (counter[3].toLong() and 0xFF)
            } else {
                (counter[0].toLong() and 0xFF) or ((counter[1].toLong() and 0xFF) shl 8) or ((counter[2].toLong() and 0xFF) shl 16) or ((counter[3].toLong() and 0xFF) shl 24)
            }
            for (delta in -half..half) {
                if (delta == 0) continue
                val v = (origin + delta) and 0xFFFFFFFFL
                val tail = if (order == "big") byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
                else byteArrayOf(v.toByte(), (v ushr 8).toByte(), (v ushr 16).toByte(), (v ushr 24).toByte())
                out.add(prefix + tail)
            }
        }
        return out
    }

    private fun ftPmkMatches(pmk: ByteArray, line: Hc22000Line): Boolean {
        val expected = line.targetBytes
        val r1khid = WpaCrypto.hexDecode(line.r1khid)
        val (pmkR0, pmkR0Name) = WpaCrypto.deriveFtPmkR0(pmk, line.ssidBytes, WpaCrypto.hexDecode(line.mdid), WpaCrypto.hexDecode(line.r0khid), line.staMacBytes)
        if (line.kind == "03") return WpaCrypto.ftPmkR1Name(pmkR0Name, r1khid, line.staMacBytes).contentEquals(expected)
        val eapol = WpaCrypto.hexDecode(line.eapol)
        if (keyDescriptorVersion(eapol) != WpaCrypto.AES_128_CMAC) return false
        if (eapol.size < _SNONCE_OFFSET + _NONCE_LEN) return false
        val frameNonce = eapol.copyOfRange(_SNONCE_OFFSET, _SNONCE_OFFSET + _NONCE_LEN)
        val fieldNonce = WpaCrypto.hexDecode(line.anonce)
        val snonce: ByteArray; val anonce: ByteArray
        if ((line.eapolMessagePair ?: 0) in setOf(3, 4)) { snonce = fieldNonce; anonce = frameNonce } else { snonce = frameNonce; anonce = fieldNonce }
        val pmkR1 = WpaCrypto.deriveFtPmkR1(pmkR0, r1khid, line.staMacBytes)
        for (corrected in anonceCandidates(anonce, line.messagePairBits)) {
            val kck = WpaCrypto.deriveFtPtk(pmkR1, snonce, corrected, line.apMacBytes, line.staMacBytes, WpaCrypto.KCK_LEN)
            if (WpaCrypto.eapolMicAesCmac(kck, eapol).contentEquals(expected)) return true
        }
        return false
    }

    fun pmkMatches(pmk: ByteArray, line: Hc22000Line): Boolean {
        if (line.kind == "03" || line.kind == "04") return ftPmkMatches(pmk, line)
        val expected = line.targetBytes
        if (line.kind == "01") {
            return if ((line.messagePairBits and 0x02) != 0) WpaCrypto.sha256Pmkid(pmk, line.apMacBytes, line.staMacBytes).contentEquals(expected)
            else WpaCrypto.pmkid(pmk, line.apMacBytes, line.staMacBytes).contentEquals(expected)
        }
        if (line.kind != "02") return false
        val eapol = WpaCrypto.hexDecode(line.eapol)
        if (eapol.size < _SNONCE_OFFSET + _NONCE_LEN) return false
        val kdv = keyDescriptorVersion(eapol)
        val snonce = eapol.copyOfRange(_SNONCE_OFFSET, _SNONCE_OFFSET + _NONCE_LEN)
        val anonce = WpaCrypto.hexDecode(line.anonce)
        for (corrected in anonceCandidates(anonce, line.messagePairBits)) {
            when (kdv) {
                WpaCrypto.HMAC_MD5_RC4 -> {
                    val kck = WpaCrypto.derivePtk(pmk, line.apMacBytes, line.staMacBytes, corrected, snonce, WpaCrypto.KCK_LEN)
                    if (WpaCrypto.eapolMicHmacMd5(kck, eapol).contentEquals(expected)) return true
                }
                WpaCrypto.HMAC_SHA1_AES -> {
                    val kck = WpaCrypto.derivePtk(pmk, line.apMacBytes, line.staMacBytes, corrected, snonce, WpaCrypto.KCK_LEN)
                    if (WpaCrypto.eapolMic(kck, eapol).contentEquals(expected)) return true
                }
                WpaCrypto.AES_128_CMAC -> {
                    val kck = WpaCrypto.derivePtkSha256(pmk, line.apMacBytes, line.staMacBytes, corrected, snonce, WpaCrypto.KCK_LEN)
                    if (WpaCrypto.eapolMicAesCmac(kck, eapol).contentEquals(expected)) return true
                }
                else -> return false
            }
        }
        return false
    }

    fun hashcatPlain(plain: String): String {
        if (plain.startsWith("\$HEX[") && plain.endsWith("]")) {
            return try { String(WpaCrypto.hexDecode(plain.substring(5, plain.length - 1)), Charsets.UTF_8) } catch (_: Exception) { plain }
        }
        return plain
    }

    fun pskMatches(psk: String, line: Hc22000Line): Boolean {
        if (RAW_PMK_RE.matches(psk)) return pmkMatches(WpaCrypto.hexDecode(psk), line)
        return pmkMatches(WpaCrypto.derivePmk(psk, line.ssidBytes), line)
    }

    fun pskVerdict(psks: Iterable<String>, lines: Iterable<Hc22000Line>): Boolean? {
        val pskList = psks.toList(); val lineList = lines.toList()
        val authorized = lineList.filter { it.authorized }.ifEmpty { lineList }
        if (pskList.any { psk -> authorized.any { pskMatches(psk, it) } }) return true
        return if (pskList.isNotEmpty() && lineList.any { it.authorized }) false else null
    }
}
