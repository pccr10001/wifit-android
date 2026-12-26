package li.power.app.wifitandroid.dot11

import li.power.app.wifitandroid.dot11.*

import java.security.SecureRandom

fun ByteArray.u8(i: Int): Int = this[i].toInt() and 0xFF

fun ByteArray.le16(i: Int): Int = u8(i) or (u8(i + 1) shl 8)

fun ByteArray.le32(i: Int): Int = u8(i) or (u8(i + 1) shl 8) or (u8(i + 2) shl 16) or (u8(i + 3) shl 24)

fun ByteArray.be16(i: Int): Int = (u8(i) shl 8) or u8(i + 1)

fun ByteArray.be32(i: Int): Long =
    (u8(i).toLong() shl 24) or (u8(i + 1).toLong() shl 16) or (u8(i + 2).toLong() shl 8) or u8(i + 3).toLong()

fun ByteArray.hex(): String {
    val sb = StringBuilder(size * 2)
    for (b in this) {
        val v = b.toInt() and 0xFF
        sb.append("0123456789abcdef"[v ushr 4])
        sb.append("0123456789abcdef"[v and 0xF])
    }
    return sb.toString()
}

fun hexToBytes(s: String): ByteArray {
    val clean = s.replace(":", "").replace(" ", "").replace("-", "")
    require(clean.length % 2 == 0) { "odd hex length" }
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}

fun ByteArray.macToStr(): String {
    if (size < 6) return "Unknown"
    return (0 until 6).joinToString(":") { "%02x".format(this[it].toInt() and 0xFF) }
}

fun macBytesToStr(b: ByteArray, off: Int = 0): String {
    if (b.size < off + 6) return "Unknown"
    return (0 until 6).joinToString(":") { "%02x".format(b[off + it].toInt() and 0xFF) }
}

fun strToMac(s: String): ByteArray = hexToBytes(s)

fun isGroupMac(mac: String): Boolean {
    return try {
        (mac.substringBefore(":").toInt(16) and 1) != 0
    } catch (e: Exception) {
        true
    }
}

fun macHeader(fc: ByteArray, a1: ByteArray, a2: ByteArray, a3: ByteArray, duration: ByteArray = ByteArray(2)): ByteArray {
    val out = ByteArray(24)
    out[0] = fc[0]; out[1] = fc[1]
    duration.copyInto(out, 2, 0, minOf(2, duration.size))
    a1.copyInto(out, 4, 0, minOf(6, a1.size))
    a2.copyInto(out, 10, 0, minOf(6, a2.size))
    a3.copyInto(out, 16, 0, minOf(6, a3.size))
    return out
}

fun randomClientMac(): ByteArray {
    val r = SecureRandom()
    val b = ByteArray(6)
    r.nextBytes(b)
    b[0] = ((b[0].toInt() and 0xFE) or 0x02).toByte()
    return b
}

fun putLe16(buf: ByteArray, off: Int, v: Int) {
    buf[off] = (v and 0xFF).toByte()
    buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
}

fun putLe32(buf: ByteArray, off: Int, v: Int) {
    buf[off] = (v and 0xFF).toByte()
    buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
    buf[off + 2] = ((v ushr 16) and 0xFF).toByte()
    buf[off + 3] = ((v ushr 24) and 0xFF).toByte()
}
