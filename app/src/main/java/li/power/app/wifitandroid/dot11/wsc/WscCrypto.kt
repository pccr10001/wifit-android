package li.power.app.wifitandroid.dot11.wsc

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

object WscCrypto {
    const val NONCE_LEN = 16
    const val SECRET_NONCE_LEN = 16
    const val PSK_LEN = 16
    const val AUTHKEY_LEN = 32
    const val KEYWRAPKEY_LEN = 16
    const val EMSK_LEN = 32
    const val AUTHENTICATOR_LEN = 8
    const val KWA_LEN = 8
    const val PUBKEY_LEN = 192
    private const val DH_GENERATOR = 2
    private val DH_PRIME = BigInteger(
        "FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD1" +
            "29024E088A67CC74020BBEA63B139B22514A08798E3404DD" +
            "EF9519B3CD3A431B302B0A6DF25F14374FE1356D6D51C245" +
            "E485B576625E7EC6F44C42E9A637ED6B0BFF5CB6F406B7ED" +
            "EE386BFB5A899FA5AE9F24117C4B1FE649286651ECE45B3D" +
            "C2007CB8A163BF0598DA48361C55D39A69163FA8FD24CF5F" +
            "83655D23DCA3AD961C62F356208552BB9ED529077096966D" +
            "670C354E4ABC9804F1746C08CA237327FFFFFFFFFFFFFFFF", 16)
    private val KDF_LABEL = "Wi-Fi Easy and Secure Key Derivation".toByteArray(Charsets.US_ASCII)
    private val random = SecureRandom()

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

    fun sha256(vararg chunks: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        for (c in chunks) md.update(c)
        return md.digest()
    }

    fun hmacSha256(key: ByteArray, vararg chunks: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        for (c in chunks) mac.update(c)
        return mac.doFinal()
    }

    private fun intToBytes(n: BigInteger, length: Int): ByteArray {
        val raw = n.toByteArray()
        val out = ByteArray(length)
        if (raw.size >= length) System.arraycopy(raw, raw.size - length, out, 0, length)
        else System.arraycopy(raw, 0, out, length - raw.size, raw.size)
        return out
    }

    fun dhGenerateKeypair(): Pair<BigInteger, ByteArray> {
        val range = DH_PRIME.subtract(BigInteger.TWO)
        var priv: BigInteger
        do {
            priv = BigInteger(1, randomBytes(PUBKEY_LEN)).mod(range).add(BigInteger.TWO)
        } while (priv >= DH_PRIME)
        val pub = BigInteger.valueOf(DH_GENERATOR.toLong()).modPow(priv, DH_PRIME)
        return Pair(priv, intToBytes(pub, PUBKEY_LEN))
    }

    fun dhSharedSecret(peerPubkey: ByteArray, ourPriv: BigInteger): ByteArray {
        val peer = BigInteger(1, peerPubkey)
        val shared = peer.modPow(ourPriv, DH_PRIME)
        return intToBytes(shared, PUBKEY_LEN)
    }

    fun wpsKdf(key: ByteArray, outLen: Int): ByteArray {
        val keyBits = byteArrayOf(((outLen * 8) ushr 24).toByte(), ((outLen * 8) ushr 16).toByte(), ((outLen * 8) ushr 8).toByte(), (outLen * 8).toByte())
        val out = java.io.ByteArrayOutputStream()
        var i = 1
        while (out.size() < outLen) {
            val counter = byteArrayOf((i ushr 24).toByte(), (i ushr 16).toByte(), (i ushr 8).toByte(), i.toByte())
            out.write(hmacSha256(key, counter, KDF_LABEL, keyBits))
            i++
        }
        return out.toByteArray().copyOf(outLen)
    }

    fun deriveKeys(dhShared: ByteArray, nonceE: ByteArray, enrolleeMac: ByteArray, nonceR: ByteArray): Triple<ByteArray, ByteArray, ByteArray> {
        val dhkey = sha256(dhShared)
        val kdk = hmacSha256(dhkey, nonceE, enrolleeMac, nonceR)
        val keys = wpsKdf(kdk, AUTHKEY_LEN + KEYWRAPKEY_LEN + EMSK_LEN)
        return Triple(keys.copyOfRange(0, AUTHKEY_LEN), keys.copyOfRange(AUTHKEY_LEN, AUTHKEY_LEN + KEYWRAPKEY_LEN),
            keys.copyOfRange(AUTHKEY_LEN + KEYWRAPKEY_LEN, keys.size))
    }

    fun derivePsk(authkey: ByteArray, pin: String): Pair<ByteArray, ByteArray> {
        val pw = pin.toByteArray(Charsets.US_ASCII)
        val half = (pw.size + 1) / 2
        val psk1 = hmacSha256(authkey, pw.copyOfRange(0, half)).copyOfRange(0, PSK_LEN)
        val psk2 = hmacSha256(authkey, pw.copyOfRange(half, pw.size)).copyOfRange(0, PSK_LEN)
        return Pair(psk1, psk2)
    }

    fun eOrRHash(authkey: ByteArray, secretNonce: ByteArray, psk: ByteArray, pke: ByteArray, pkr: ByteArray): ByteArray =
        hmacSha256(authkey, secretNonce, psk, pke, pkr)

    fun authenticator(authkey: ByteArray, lastMsg: ByteArray, currentMsg: ByteArray): ByteArray =
        hmacSha256(authkey, lastMsg, currentMsg).copyOfRange(0, AUTHENTICATOR_LEN)

    fun keyWrapAuthenticator(authkey: ByteArray, plaintext: ByteArray): ByteArray =
        hmacSha256(authkey, plaintext).copyOfRange(0, KWA_LEN)

    fun aes128CbcEncrypt(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    fun aes128CbcDecrypt(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    fun pkcs5Pad(data: ByteArray, block: Int = 16): ByteArray {
        val pad = block - (data.size % block)
        val out = data.copyOf(data.size + pad)
        for (i in data.size until out.size) out[i] = pad.toByte()
        return out
    }

    fun pkcs5Unpad(data: ByteArray): ByteArray {
        if (data.isEmpty()) return data
        val pad = data.last().toInt() and 0xFF
        if (pad < 1 || pad > 16 || pad > data.size) return data
        return data.copyOfRange(0, data.size - pad)
    }

    fun pinChecksum(pin7: Int): Int {
        var accum = 0
        var t = pin7
        while (t > 0) {
            accum += 3 * (t % 10); t /= 10
            accum += t % 10; t /= 10
        }
        return (10 - accum % 10) % 10
    }

    fun pinIsValid(pin: String): Boolean =
        pin.length == 8 && pin.all { it.isDigit() } && pinChecksum(pin.substring(0, 7).toInt()) == pin[7].digitToInt()
}
