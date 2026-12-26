package li.power.app.wifitandroid.dot11

import li.power.app.wifitandroid.dot11.*

import java.math.BigInteger
import java.security.SecureRandom

private val CAP_ESS = 0x0001
private val CAP_PRIVACY = 0x0010
private val CAP_SHORT_PREAMBLE = 0x0020
private val CAP_SHORT_SLOT = 0x0400

val STATUS_CODES = mapOf(
    0 to "success", 1 to "unspecified-failure", 10 to "caps-unsupported",
    12 to "assoc-denied-outside-standard", 13 to "auth-algorithm-unsupported",
    14 to "unknown-auth-transaction", 15 to "challenge-failure", 16 to "auth-timeout",
    17 to "assoc-denied-ap-busy", 18 to "basic-rates-unsupported", 19 to "short-preamble-unsupported",
    25 to "short-slot-unsupported", 27 to "ht-caps-required", 30 to "assoc-rejected-temporarily",
    31 to "pmf-policy-violation", 34 to "poor-channel-conditions", 40 to "invalid-ie",
    41 to "group-cipher-invalid", 42 to "pairwise-cipher-invalid", 43 to "akm-invalid",
    44 to "rsne-version-unsupported", 45 to "rsne-caps-invalid", 46 to "cipher-suite-rejected",
    51 to "listen-interval-too-large", 53 to "invalid-pmkid", 54 to "invalid-mde",
    72 to "invalid-rsne", 76 to "anti-clogging-token-required", 77 to "finite-cyclic-group-unsupported",
    104 to "vht-caps-required", 123 to "unknown-password-identifier",
    126 to "sae-hash-to-element", 127 to "sae-pk"
)

fun statusDescription(code: Int?): String = code?.let { STATUS_CODES[it] ?: "unknown(0x%02x)".format(it) } ?: "none"

val REASON_CODES = mapOf(
    1 to "unspecified", 2 to "prev-auth-invalid", 3 to "deauth-leaving", 4 to "disassoc-inactivity",
    5 to "ap-overloaded", 6 to "class2-from-nonauth", 7 to "class3-from-nonassoc", 8 to "disassoc-leaving",
    9 to "not-authenticated", 10 to "power-cap-unacceptable", 11 to "supported-channels-unacceptable",
    13 to "invalid-ie", 14 to "mic-failure", 15 to "4way-timeout", 16 to "group-key-timeout",
    17 to "handshake-ie-mismatch", 18 to "group-cipher-invalid", 19 to "pairwise-cipher-invalid",
    20 to "akm-invalid", 21 to "unsupported-rsne-version", 22 to "invalid-rsne-caps",
    23 to "802.1X-auth-failed", 24 to "cipher-suite-rejected", 31 to "pmf-policy-violation"
)
const val REASON_DEAUTH_LEAVING = 3
const val REASON_4WAY_HANDSHAKE_TIMEOUT = 15

fun reasonDescription(code: Int?): String = code?.let { REASON_CODES[it] ?: "unknown(0x%02x)".format(it) } ?: "none"

private fun hdr(fc: ByteArray, bssid: ByteArray, ourMac: ByteArray): ByteArray = macHeader(fc, bssid, ourMac, bssid)

fun authReq(bssid: ByteArray, ourMac: ByteArray): ByteArray =
    hdr(byteArrayOf(0xB0.toByte(), 0x00), bssid, ourMac) + byteArrayOf(0, 0, 1, 0, 0, 0)

fun ssidIe(ssid: ByteArray): ByteArray {
    val s = if (ssid.size > 32) ssid.copyOfRange(0, 32) else ssid
    return byteArrayOf(0x00, s.size.toByte()) + s
}

fun ratesIe(channel: Int): ByteArray {
    val rates = if (channel > 14) byteArrayOf(0x8C.toByte(), 0x12, 0x98.toByte(), 0x24, 0xB0.toByte(), 0x48, 0x60, 0x6C)
    else byteArrayOf(0x82.toByte(), 0x84.toByte(), 0x8B.toByte(), 0x96.toByte(), 0x0C, 0x12, 0x18, 0x24)
    return byteArrayOf(0x01, rates.size.toByte()) + rates
}

fun extRatesIe(channel: Int): ByteArray {
    if (channel > 14) return ByteArray(0)
    val rates = byteArrayOf(0x30, 0x48, 0x60, 0x6C)
    return byteArrayOf(0x32, rates.size.toByte()) + rates
}

val STATION_HT_CAP_IE: ByteArray = hexToBytes("2d1a2d011bff" + "00".repeat(22))

fun assocReq(
    bssid: ByteArray, ourMac: ByteArray, ssidBytes: ByteArray,
    trailerIes: ByteArray = ByteArray(0), channel: Int = 1,
    privacy: Boolean? = null, beaconFrame: ByteArray? = null
): ByteArray {
    var beaconCapability: Int? = null
    if (beaconFrame != null && beaconFrame.size >= 36) beaconCapability = beaconFrame.le16(34)
    var priv = privacy
    if (priv == null) {
        val hasRsn = trailerIes.contains(0x30.toByte()) || containsSub(trailerIes, byteArrayOf(0x00, 0x50, 0xf2.toByte(), 0x01))
        val hasWps = containsSub(trailerIes, byteArrayOf(0x00, 0x50, 0xf2.toByte(), 0x04))
        priv = when {
            hasWps && !hasRsn -> false
            beaconCapability != null -> (beaconCapability and CAP_PRIVACY) != 0
            else -> true
        }
    }
    var capVal = CAP_ESS
    if (priv) capVal = capVal or CAP_PRIVACY
    if (beaconCapability != null) capVal = capVal or (beaconCapability and (CAP_SHORT_PREAMBLE or CAP_SHORT_SLOT))
    else if (channel <= 14) capVal = capVal or CAP_SHORT_PREAMBLE
    val cap = byteArrayOf((capVal and 0xFF).toByte(), ((capVal ushr 8) and 0xFF).toByte())
    val listen = byteArrayOf(0x01, 0x00)
    val ies = ssidIe(ssidBytes) + ratesIe(channel) + extRatesIe(channel) + STATION_HT_CAP_IE + trailerIes
    return hdr(byteArrayOf(0x00, 0x00), bssid, ourMac) + cap + listen + ies
}

private fun containsSub(hay: ByteArray, needle: ByteArray): Boolean {
    if (needle.isEmpty() || hay.size < needle.size) return false
    outer@ for (i in 0..(hay.size - needle.size)) {
        for (j in needle.indices) if (hay[i + j] != needle[j]) continue@outer
        return true
    }
    return false
}

fun buildDeauth(
    a1: ByteArray, a2: ByteArray, a3: ByteArray, reason: Int,
    disassoc: Boolean = false, duration: ByteArray = byteArrayOf(0, 0)
): ByteArray {
    val subtype = if (disassoc) 0x0A else 0x0C
    return macHeader(byteArrayOf((subtype shl 4).toByte(), 0x00), a1, a2, a3, duration) +
        byteArrayOf((reason and 0xFF).toByte(), ((reason ushr 8) and 0xFF).toByte())
}

// ---- SAE ----
const val AUTH_SAE = 3
const val AUTH_TR_SEQ_SAE_COMMIT = 1
const val STATUS_ANTI_CLOGGING_TOKEN_REQUIRED = 76
const val STATUS_FINITE_CYCLIC_GROUP_UNSUPPORTED = 77
const val GROUP_P256 = 19
const val PWE_METHOD_HUNT_AND_PECK = 0
const val PWE_METHOD_HASH_TO_ELEMENT = 126

val P256_PRIME: BigInteger = BigInteger("ffffffff00000001000000000000000000000000ffffffffffffffffffffffff", 16)
val P256_ORDER: BigInteger = BigInteger("ffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551", 16)
private val P256_A: BigInteger = P256_PRIME.subtract(BigInteger.valueOf(3))
private val P256_B: BigInteger = BigInteger("5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604b", 16)

fun curveYSquared(x: BigInteger): BigInteger =
    (x.multiply(x).multiply(x) + P256_A.multiply(x) + P256_B).mod(P256_PRIME)

fun isQuadraticResidue(v: BigInteger): Boolean {
    val r = v.modPow(P256_PRIME.subtract(BigInteger.ONE).divide(BigInteger.TWO), P256_PRIME)
    return r == BigInteger.ZERO || r == BigInteger.ONE
}

fun sqrtP256(v: BigInteger): BigInteger =
    v.modPow(P256_PRIME.add(BigInteger.ONE).divide(BigInteger.valueOf(4)), P256_PRIME)

data class SaeCommit(
    val sender: ByteArray, val receiver: ByteArray, val method: Int,
    val group: Int, val scalar: BigInteger, val elementX: BigInteger, val elementY: BigInteger
)

fun saeCommitGroup(pkt: AuthPacket): Int? {
    if (pkt.raw.size < 32) return null
    if (pkt.algorithm != AUTH_SAE || pkt.transactionSequence != AUTH_TR_SEQ_SAE_COMMIT) return null
    if (pkt.status != PWE_METHOD_HUNT_AND_PECK && pkt.status != PWE_METHOD_HASH_TO_ELEMENT) return null
    return pkt.raw.le16(30)
}

fun parseSaeCommit(pkt: AuthPacket): SaeCommit? {
    val raw = pkt.raw
    if (raw.size < 30 + 2 + 3 * 32) return null
    val group = saeCommitGroup(pkt)
    if (group != GROUP_P256) return null
    val start = 32
    val scalar = BigInteger(1, raw.copyOfRange(start, start + 32))
    val ex = BigInteger(1, raw.copyOfRange(start + 32, start + 64))
    val ey = BigInteger(1, raw.copyOfRange(start + 64, start + 96))
    return SaeCommit(raw.copyOfRange(10, 16), raw.copyOfRange(4, 10), pkt.status!!, group, scalar, ex, ey)
}

fun buildSaeCommit(commit: SaeCommit, token: ByteArray = ByteArray(0)): ByteArray {
    val frame = macHeader(byteArrayOf(0xB0.toByte(), 0x00), commit.receiver, commit.sender, commit.receiver) +
        byteArrayOf(
            (AUTH_SAE and 0xFF).toByte(), ((AUTH_SAE ushr 8) and 0xFF).toByte(),
            (AUTH_TR_SEQ_SAE_COMMIT and 0xFF).toByte(), 0x00,
            (commit.method and 0xFF).toByte(), ((commit.method ushr 8) and 0xFF).toByte(),
            (commit.group and 0xFF).toByte(), ((commit.group ushr 8) and 0xFF).toByte()
        )
    fun fixed32(v: BigInteger): ByteArray {
        val b = v.toByteArray()
        val out = ByteArray(32)
        if (b.size <= 32) {
            System.arraycopy(b, 0, out, 32 - b.size, b.size)
        } else {
            System.arraycopy(b, b.size - 32, out, 0, 32)
        }
        return out
    }
    val body = fixed32(commit.scalar) + fixed32(commit.elementX) + fixed32(commit.elementY)
    if (token.isEmpty()) return frame + body
    if (commit.method == PWE_METHOD_HASH_TO_ELEMENT) {
        val container = byteArrayOf(0xFF.toByte(), ((token.size + 1) and 0xFF).toByte(), 93)
        return frame + body + container + token
    }
    return frame + token + body
}

fun antiCloggingToken(pkt: AuthPacket): ByteArray {
    if (pkt.status != STATUS_ANTI_CLOGGING_TOKEN_REQUIRED) return ByteArray(0)
    val raw = pkt.raw
    if (raw.size <= 32) return ByteArray(0)
    val token = raw.copyOfRange(32, raw.size)
    if (token.size > 3 && (token.u8(0)) == 0xFF) {
        if (token.u8(2) != 93) return ByteArray(0)
        val end = minOf(2 + token.u8(1), token.size)
        return token.copyOfRange(3, end)
    }
    return token
}

object SaeMath {
    private val random = SecureRandom()
    fun generateCommit(sender: ByteArray, receiver: ByteArray, method: Int): SaeCommit {
        val orderMinus2 = P256_ORDER.subtract(BigInteger.TWO)
        var scalar: BigInteger
        do { scalar = BigInteger(orderMinus2.bitLength(), random) } while (scalar < BigInteger.TWO || scalar > orderMinus2)
        var ex: BigInteger
        while (true) {
            ex = BigInteger(P256_PRIME.bitLength(), random)
            if (ex < P256_PRIME && isQuadraticResidue(curveYSquared(ex))) break
        }
        val ey = sqrtP256(curveYSquared(ex))
        return SaeCommit(sender, receiver, method, GROUP_P256, scalar, ex, ey)
    }
}
