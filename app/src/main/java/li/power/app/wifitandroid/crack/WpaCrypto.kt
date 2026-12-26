package li.power.app.wifitandroid.crack

import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object WpaCrypto {
    const val KCK_LEN = 16
    const val KEY_DESCRIPTOR_VERSION_MASK = 0x0007
    const val HMAC_MD5_RC4 = 1
    const val HMAC_SHA1_AES = 2
    const val AES_128_CMAC = 3

    fun pskBytes(psk: String): ByteArray {
        if (psk.startsWith("\$HEX[") && psk.endsWith("]")) {
            try { return hexDecode(psk.substring(5, psk.length - 1)) } catch (_: Exception) { }
        }
        // Python psk_bytes encodes with errors="surrogateescape": U+DC80..U+DCFF -> raw bytes.
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < psk.length) {
            val c = psk[i]
            if (c.code in 0xDC80..0xDCFF) {
                out.write(c.code - 0xDC00); i++; continue
            }
            val cp = psk.codePointAt(i)
            val bytes = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8)
            out.write(bytes)
            i += Character.charCount(cp)
        }
        return out.toByteArray()
    }

    fun isValidPsk(psk: String): Boolean {
        if (psk.byteSizeUtf8() == 64 && psk.all { it in "0123456789abcdefABCDEF" }) return false
        val len = pskBytes(psk).size
        return len in 8..63
    }

    private fun String.byteSizeUtf8(): Int = toByteArray(Charsets.UTF_8).size

    fun hexDecode(s: String): ByteArray {
        if (s.length % 2 != 0) throw IllegalArgumentException("odd hex")
        return ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    fun hexEncode(b: ByteArray): String = buildString(b.size * 2) { for (x in b) append("%02x".format(x.toInt() and 0xFF)) }

    fun isHex(s: String): Boolean = s.all { it in "0123456789abcdefABCDEF" }

    private fun pbkdf2Sha1Block(key: ByteArray, salt: ByteArray, block: Int): ByteArray {
        val idx = byteArrayOf((block ushr 24).toByte(), (block ushr 16).toByte(), (block ushr 8).toByte(), block.toByte())
        var u = hmac("HmacSHA1", key, salt, idx)
        val out = u.copyOf()
        for (i in 1 until 4096) {
            u = hmac("HmacSHA1", key, u)
            for (j in out.indices) out[j] = (out[j].toInt() xor u[j].toInt()).toByte()
        }
        return out
    }

    fun derivePmk(psk: String, ssid: ByteArray): ByteArray {
        if (psk.length == 64 && isHex(psk)) return hexDecode(psk)
        val key = pskBytes(psk)
        val b1 = pbkdf2Sha1Block(key, ssid, 1)
        val b2 = pbkdf2Sha1Block(key, ssid, 2)
        return (b1 + b2).copyOfRange(0, 32)
    }

    fun hmac(alg: String, key: ByteArray, vararg data: ByteArray): ByteArray {
        val mac = Mac.getInstance(alg)
        mac.init(SecretKeySpec(key, alg))
        for (d in data) mac.update(d)
        return mac.doFinal()
    }

    fun prf(key: ByteArray, label: ByteArray, data: ByteArray, nbytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (out.size() < nbytes) {
            out.write(hmac("HmacSHA1", key, label, byteArrayOf(0), data, byteArrayOf((i and 0xFF).toByte())))
            i++
        }
        return out.toByteArray().copyOfRange(0, nbytes)
    }

    fun derivePtk(pmk: ByteArray, apMac: ByteArray, staMac: ByteArray, anonce: ByteArray, snonce: ByteArray, nbytes: Int): ByteArray {
        val mac = if (apMac.lexLess(staMac)) apMac + staMac else staMac + apMac
        val nonce = if (anonce.lexLess(snonce)) anonce + snonce else snonce + anonce
        return prf(pmk, "Pairwise key expansion".toByteArray(), mac + nonce, nbytes)
    }

    fun kdfSha256(key: ByteArray, label: ByteArray, context: ByteArray, lengthBits: Int): ByteArray {
        val length = byteArrayOf((lengthBits and 0xFF).toByte(), ((lengthBits ushr 8) and 0xFF).toByte())
        val out = java.io.ByteArrayOutputStream()
        var i = 1
        while (out.size() * 8 < lengthBits) {
            val iBytes = byteArrayOf((i and 0xFF).toByte(), ((i ushr 8) and 0xFF).toByte())
            out.write(hmac("HmacSHA256", key, iBytes, label, context, length))
            i++
        }
        return out.toByteArray().copyOfRange(0, lengthBits / 8)
    }

    fun derivePtkSha256(pmk: ByteArray, apMac: ByteArray, staMac: ByteArray, anonce: ByteArray, snonce: ByteArray, nbytes: Int): ByteArray {
        val mac = if (apMac.lexLess(staMac)) apMac + staMac else staMac + apMac
        val nonce = if (anonce.lexLess(snonce)) anonce + snonce else snonce + anonce
        return kdfSha256(pmk, "Pairwise key expansion".toByteArray(), mac + nonce, 384).copyOfRange(0, nbytes)
    }

    fun deriveFtPmkR0(pmk: ByteArray, ssid: ByteArray, mdid: ByteArray, r0khid: ByteArray, staMac: ByteArray): Pair<ByteArray, ByteArray> {
        val ctx = byteArrayOf(ssid.size.toByte()) + ssid + mdid + byteArrayOf(r0khid.size.toByte()) + r0khid + staMac
        val data = kdfSha256(pmk, "FT-R0".toByteArray(), ctx, 384)
        // PMKR0Name = SHA256("FT-R0N" || salt128)[:16]
        val md = java.security.MessageDigest.getInstance("SHA-256")
        md.update("FT-R0N".toByteArray()); md.update(data.copyOfRange(32, 48))
        return Pair(data.copyOfRange(0, 32), md.digest().copyOfRange(0, 16))
    }

    fun deriveFtPmkR1(pmkR0: ByteArray, r1khid: ByteArray, staMac: ByteArray): ByteArray =
        kdfSha256(pmkR0, "FT-R1".toByteArray(), r1khid + staMac, 256)

    fun ftPmkR1Name(pmkR0Name: ByteArray, r1khid: ByteArray, staMac: ByteArray): ByteArray {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        md.update("FT-R1N".toByteArray()); md.update(pmkR0Name); md.update(r1khid); md.update(staMac)
        return md.digest().copyOfRange(0, 16)
    }

    fun deriveFtPtk(pmkR1: ByteArray, snonce: ByteArray, anonce: ByteArray, apMac: ByteArray, staMac: ByteArray, nbytes: Int): ByteArray =
        kdfSha256(pmkR1, "FT-PTK".toByteArray(), snonce + anonce + apMac + staMac, 384).copyOfRange(0, nbytes)

    fun eapolMic(kck: ByteArray, eapolZeroMic: ByteArray): ByteArray =
        hmac("HmacSHA1", kck, eapolZeroMic).copyOfRange(0, 16)

    fun eapolMicHmacMd5(kck: ByteArray, eapolZeroMic: ByteArray): ByteArray =
        hmac("HmacMD5", kck, eapolZeroMic)

    fun pmkid(pmk: ByteArray, aa: ByteArray, spa: ByteArray): ByteArray =
        hmac("HmacSHA1", pmk, "PMK Name".toByteArray(), aa, spa).copyOfRange(0, 16)

    fun sha256Pmkid(pmk: ByteArray, aa: ByteArray, spa: ByteArray): ByteArray =
        hmac("HmacSHA256", pmk, "PMK Name".toByteArray(), aa, spa).copyOfRange(0, 16)

    fun sha256(vararg data: ByteArray): ByteArray {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        for (d in data) md.update(d)
        return md.digest()
    }

    // --- AES-CMAC (RFC 4493) ---
    private fun aesEcbEncrypt(key: ByteArray, block: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return cipher.doFinal(block)
    }

    private fun xor(a: ByteArray, b: ByteArray): ByteArray = ByteArray(a.size) { (a[it].toInt() xor b[it].toInt()).toByte() }

    private fun shiftLeft(b: ByteArray): ByteArray {
        val out = ByteArray(16)
        var carry = 0
        for (i in 15 downTo 0) {
            val v = b[i].toInt() and 0xFF
            out[i] = ((v shl 1) or carry).toByte()
            carry = (v ushr 7) and 1
        }
        return out
    }

    fun aesCmac(key: ByteArray, msg: ByteArray): ByteArray {
        val zero = ByteArray(16)
        val l = aesEcbEncrypt(key, zero)
        val k1 = shiftLeft(l); if ((l[0].toInt() and 0x80) != 0) k1[15] = (k1[15].toInt() xor 0x87).toByte()
        val k2 = shiftLeft(k1); if ((k1[0].toInt() and 0x80) != 0) k2[15] = (k2[15].toInt() xor 0x87).toByte()
        val n = if (msg.isEmpty()) 1 else (msg.size + 15) / 16
        val complete = msg.isNotEmpty() && msg.size % 16 == 0
        val last = ByteArray(16)
        if (complete) {
            System.arraycopy(msg, (n - 1) * 16, last, 0, 16)
            for (i in 0 until 16) last[i] = (last[i].toInt() xor k1[i].toInt()).toByte()
        } else {
            val rem = msg.size - (n - 1) * 16
            System.arraycopy(msg, (n - 1) * 16, last, 0, rem)
            last[rem] = 0x80.toByte()
            for (i in 0 until 16) last[i] = (last[i].toInt() xor k2[i].toInt()).toByte()
        }
        var x = ByteArray(16)
        for (i in 0 until n - 1) {
            x = aesEcbEncrypt(key, xor(x, msg.copyOfRange(i * 16, i * 16 + 16)))
        }
        return aesEcbEncrypt(key, xor(x, last))
    }

    fun eapolMicAesCmac(kck: ByteArray, eapolZeroMic: ByteArray): ByteArray =
        aesCmac(kck.copyOfRange(0, 16), eapolZeroMic)

    private fun ByteArray.lexLess(other: ByteArray): Boolean {
        for (i in 0 until minOf(size, other.size)) {
            val a = this[i].toInt() and 0xFF; val b = other[i].toInt() and 0xFF
            if (a != b) return a < b
        }
        return size < other.size
    }
}
