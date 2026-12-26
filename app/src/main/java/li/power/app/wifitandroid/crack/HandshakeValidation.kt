package li.power.app.wifitandroid.crack

import li.power.app.wifitandroid.dot11.*
import li.power.app.wifitandroid.model.Handshake
import li.power.app.wifitandroid.model.HandshakeMessage
import java.math.BigInteger

data class MessageInfo(val msgNum: Int, val hasNonce: Boolean, val hasMic: Boolean, val eapolComplete: Boolean) {
    val useful: Boolean
        get() = when (msgNum) {
            1 -> hasNonce
            2 -> hasNonce && hasMic && eapolComplete
            3 -> hasNonce
            4 -> hasMic && eapolComplete && hasNonce
            else -> false
        }
}

data class CrackablePair(val anonceFrame: HandshakeMessage, val micFrame: HandshakeMessage, val pairByte: Int) {
    val instanceKey: ByteArray get() = anonceFrame.nonce
}

object HandshakeValidation {
    const val NONCE_ERROR_CORRECTIONS = 8
    const val NONCE_CORRECTION_BIT = 0x80
    private const val EAPOL_PAIR_WINDOW_S = 5.0
    private const val MIC_OFFSET = 81
    private const val MIC_LEN = 16
    private const val FULL_EAPOL = MIC_OFFSET + MIC_LEN
    private const val NONCE_LEN = 32
    private val ZERO_NONCE = ByteArray(32)
    private val ZERO_MIC = ByteArray(16)
    private const val KEY_INFO_OFFSET = 5
    private const val FT_KEY_DESCRIPTOR_VERSION = 6
    private const val FT_KEY_HOLDER_ID_MAX_LEN = 48
    private const val PAIR_M1M2_E2 = 0x00
    private const val PAIR_M1M4_E4 = 0x01
    private const val PAIR_M2M3_E2 = 0x02
    private const val PAIR_M3M4_E4 = 0x05
    private const val PMKID_SHA256_MESSAGE_PAIR = "03"

    private val FT_PSK_AKMS = setOf(AKM_FT_PSK, AKM_FT_PSK_SHA384)
    private val WPA2_PSK_AKMS = setOf(AKM_PSK, AKM_PSK_SHA256)

    fun describe(f: HandshakeMessage): MessageInfo = MessageInfo(
        f.msgNum,
        f.nonce.size == NONCE_LEN && !f.nonce.contentEquals(ZERO_NONCE),
        f.mic.size == MIC_LEN && !f.mic.contentEquals(ZERO_MIC),
        f.eapolPayload.size >= FULL_EAPOL
    )

    fun eapolVerdict(akm: Int?, hs: Handshake): String {
        if (akm != null) return if (akm in PSK_CAPTURE_AKMS) "crackable" else "uncrackable"
        val off = hs.akmOffered.toSet()
        if (off.isEmpty() && !hs.vendorAkmOffered && !hs.rsnIeSeen) return "crackable"
        if (off.intersect(WPA2_PSK_AKMS).isEmpty()) return "uncrackable"
        if (off.all { it in WPA2_PSK_AKMS } && !hs.vendorAkmOffered) return "crackable"
        return "unknown"
    }

    private fun micFrameUsable(f: HandshakeMessage): Boolean {
        val i = describe(f)
        return i.hasMic && i.eapolComplete && i.hasNonce
    }

    private fun ftIdentifiersComplete(f: HandshakeMessage): Boolean =
        f.mdid.size == 2 && f.r0khid.isNotEmpty() && f.r0khid.size <= FT_KEY_HOLDER_ID_MAX_LEN &&
            f.r1khid.isNotEmpty() && f.r1khid.size <= FT_KEY_HOLDER_ID_MAX_LEN

    fun ftIdentifiersFrame(hs: Handshake): HandshakeMessage? = hs.messages.firstOrNull { ftIdentifiersComplete(it) }

    fun crackablePmkidAkm(hs: Handshake): Int? {
        if (hs.pmkidAkm == AKM_FT_PSK) return if (ftIdentifiersFrame(hs) != null) AKM_FT_PSK else null
        if (hs.pmkidAkm != null) return if (hs.pmkidAkm in WPA2_PSK_AKMS) hs.pmkidAkm else null
        val offered = hs.akmOffered.toSet()
        if (hs.vendorAkmOffered || !offered.all { it in WPA2_PSK_AKMS }) return null
        if (offered.isEmpty() && hs.rsnIeSeen) return null
        val pskOffered = if (offered.isEmpty()) WPA2_PSK_AKMS else offered
        val m1Akm = when (hs.pmkidKeyDescriptorVersion) {
            3 -> AKM_PSK_SHA256
            2 -> AKM_PSK
            else -> null
        }
        if (m1Akm != null && m1Akm in pskOffered) return m1Akm
        return if (AKM_PSK in pskOffered) AKM_PSK else AKM_PSK_SHA256
    }

    fun pmkidCrackable(hs: Handshake): Boolean = crackablePmkidAkm(hs) != null

    fun uncrackableLabel(akm: Int?, hs: Handshake): String? {
        if (eapolVerdict(akm, hs) != "uncrackable") return null
        if (akm != null) {
            if (akm in ENTERPRISE_AKM_SUITES) return "EAP/Enterprise"
            if (akm == AKM_OWE) return "OWE"
            if (akm == AKM_PSK_SHA384) return "PSK-SHA384"
            if (akm in FT_PSK_AKMS) return "FT"
            if (akm in SAE_AKM_SUITES) return "SAE"
            return "Unsupported AKM"
        }
        val off = hs.akmOffered.toSet()
        val hasEap = off.any { it in ENTERPRISE_AKM_SUITES }
        val hasOwe = AKM_OWE in off
        val hasFt = off.any { it in FT_PSK_AKMS }
        val hasSae = off.any { it in SAE_AKM_SUITES }
        if (hasEap && !(hasSae || hasFt || hasOwe)) return "EAP/Enterprise"
        if (hasOwe && !(hasSae || hasFt || hasEap)) return "OWE"
        if (hasFt && !hasSae) return "FT"
        if (AKM_PSK_SHA384 in off && !(hasSae || hasFt)) return "PSK-SHA384"
        if (hasSae) return "SAE"
        return "Unsupported AKM"
    }

    private fun replay(f: HandshakeMessage): Long {
        val s = f.replayHex
        if (s.isEmpty()) return 0
        return try { java.math.BigInteger(s, 16).toLong() } catch (_: Exception) { 0L }
    }

    private fun withinWindow(a: HandshakeMessage, b: HandshakeMessage): Boolean {
        if (a.timestamp <= 0 || b.timestamp <= 0) return true
        return kotlin.math.abs(a.timestamp - b.timestamp) <= EAPOL_PAIR_WINDOW_S
    }

    private fun ftPairIncomplete(pair: CrackablePair): Boolean {
        val f = pair.micFrame
        if (f.akm != AKM_FT_PSK) return false
        val keyInfo = if (f.eapolPayload.size >= KEY_INFO_OFFSET + 2) f.eapolPayload.be16(KEY_INFO_OFFSET) else 0
        return !(f.msgNum == 2 && (keyInfo and 0x0007) == FT_KEY_DESCRIPTOR_VERSION && ftIdentifiersComplete(f))
    }

    fun crackablePairs(hs: Handshake): List<CrackablePair> =
        pairsIgnoringAkm(hs).filter { p ->
            !p.micFrame.akmSelectionRejected &&
                eapolVerdict(p.micFrame.akm, hs) == "crackable" &&
                !ftPairIncomplete(p)
        }

    fun pairsIgnoringAkm(hs: Handshake): List<CrackablePair> {
        val pos = HashMap<Int, Int>()
        hs.messages.forEachIndexed { i, f -> pos[System.identityHashCode(f)] = i }
        val byMsg = HashMap<Int, MutableList<HandshakeMessage>>()
        for (n in 1..4) byMsg[n] = ArrayList()
        for (f in hs.messages) byMsg[f.msgNum]?.add(f)
        data class Cand(
            val rejected: Boolean, val rcGap: Long, val confidence: Int, val dist: Int,
            val donor: HandshakeMessage, val mic: HandshakeMessage, val pairByte: Int
        )
        val cands = ArrayList<Cand>()
        for (mic in (byMsg[2] ?: emptyList()) + (byMsg[4] ?: emptyList())) {
            if (!micFrameUsable(mic)) continue
            val rc = replay(mic)
            val options: List<Triple<List<HandshakeMessage>, Long, Pair<Int, Int>>> = if (mic.msgNum == 2) listOf(
                Triple(byMsg[3] ?: emptyList(), rc + 1, Pair(PAIR_M2M3_E2, 0)),
                Triple(byMsg[1] ?: emptyList(), rc, Pair(PAIR_M1M2_E2, 1))
            ) else listOf(
                Triple(byMsg[3] ?: emptyList(), rc, Pair(PAIR_M3M4_E4, 2)),
                Triple(byMsg[1] ?: emptyList(), rc - 1, Pair(PAIR_M1M4_E4, 3))
            )
            for ((donors, expRc, pc) in options) {
                for (d in donors) {
                    if (d.nonce.size != NONCE_LEN || d.nonce.contentEquals(ZERO_NONCE)) continue
                    val ipD = pos[System.identityHashCode(d)] ?: -1
                    val ipM = pos[System.identityHashCode(mic)] ?: -1
                    val lo = if (d.msgNum < mic.msgNum) d else mic
                    val hi = if (d.msgNum < mic.msgNum) mic else d
                    if ((pos[System.identityHashCode(lo)] ?: 0) > (pos[System.identityHashCode(hi)] ?: 0)) continue
                    if (!withinWindow(d, mic)) continue
                    val rcGap = kotlin.math.abs(replay(d) - expRc)
                    if (rcGap > NONCE_ERROR_CORRECTIONS) continue
                    val dist = kotlin.math.abs(ipD - ipM)
                    cands.add(Cand(mic.akmSelectionRejected, rcGap, pc.second, dist, d, mic, pc.first))
                }
            }
        }
        cands.sortWith(compareBy<Cand>({ it.rejected }, { it.rcGap }, { it.confidence }, { it.dist }))
        val out = ArrayList<CrackablePair>()
        val usedKeystones = HashSet<Int>()
        val seenAnonce = ArrayList<ByteArray>()
        for (c in cands) {
            val key = System.identityHashCode(c.mic)
            if (key in usedKeystones) continue
            if (seenAnonce.any { it.contentEquals(c.donor.nonce) }) continue
            usedKeystones.add(key)
            seenAnonce.add(c.donor.nonce)
            out.add(CrackablePair(c.donor, c.mic, c.pairByte))
        }
        return out
    }

    fun withheldCaptureLabel(hs: Handshake): String? {
        for (p in pairsIgnoringAkm(hs)) {
            if (p.micFrame.akmSelectionRejected) return "Unsupported AKM"
            if (ftPairIncomplete(p)) return "FT"
            val label = uncrackableLabel(p.micFrame.akm, hs)
            if (label != null) return label
        }
        return null
    }

    fun handshakeUncrackableLabel(hs: Handshake): String? {
        val selection = hs.messages.lastOrNull { it.akm != null || it.akmSelectionRejected }
        if (selection == null) return uncrackableLabel(null, hs)
        if (selection.akmSelectionRejected) return "Unsupported AKM"
        return uncrackableLabel(selection.akm, hs)
    }

    fun macCompact(mac: String): String = mac.replace(":", "").replace("-", "").lowercase()

    fun hc22000Line(ssidBytes: ByteArray, hs: Handshake, pair: CrackablePair): String {
        val payload = pair.micFrame.eapolPayload.copyOf()
        if (payload.size < MIC_OFFSET + MIC_LEN) return ""
        for (i in 0 until MIC_LEN) payload[MIC_OFFSET + i] = 0
        val f = pair.micFrame
        val isFt = f.akm == AKM_FT_PSK
        val sb = StringBuilder()
        sb.append("WPA*").append(if (isFt) "04" else "02")
        sb.append('*').append(f.mic.hex())
        sb.append('*').append(macCompact(hs.bssid))
        sb.append('*').append(macCompact(hs.clientMac))
        sb.append('*').append(ssidBytes.hex())
        sb.append('*').append(pair.anonceFrame.nonce.hex())
        sb.append('*').append(payload.hex())
        sb.append('*').append("%02x".format(pair.pairByte or NONCE_CORRECTION_BIT))
        if (isFt) sb.append('*').append(f.mdid.hex()).append('*').append(f.r0khid.hex()).append('*').append(f.r1khid.hex())
        return sb.toString()
    }

    fun eapolHashlines(ssidBytes: ByteArray, hs: Handshake): List<String> {
        if (ssidBytes.isEmpty()) return emptyList()
        return crackablePairs(hs).map { hc22000Line(ssidBytes, hs, it) }.filter { it.isNotEmpty() }
    }

    fun pmkidHashline(ssidBytes: ByteArray, hs: Handshake): String? {
        val pmkid = hs.pmkid ?: return null
        if (ssidBytes.isEmpty() || pmkid.size != 16) return null
        val akm = crackablePmkidAkm(hs) ?: return null
        val prefix = "*${pmkid.hex()}*${macCompact(hs.bssid)}*${macCompact(hs.clientMac)}*${ssidBytes.hex()}"
        if (akm == AKM_FT_PSK) {
            val ft = ftIdentifiersFrame(hs) ?: return null
            return "WPA*03$prefix***" + "*${ft.mdid.hex()}*${ft.r0khid.hex()}*${ft.r1khid.hex()}"
        }
        val mp = if (akm == AKM_PSK_SHA256) PMKID_SHA256_MESSAGE_PAIR else ""
        return "WPA*01$prefix***$mp"
    }

    fun hc49800Line(pweX: BigInteger, apMac: ByteArray, clientMac: ByteArray, ssidBytes: ByteArray): String {
        return "SAE*01*" + pweX.toString(16).padStart(64, '0') + "*" + apMac.hex() + "*" + clientMac.hex() + "*" + ssidBytes.hex()
    }
}
