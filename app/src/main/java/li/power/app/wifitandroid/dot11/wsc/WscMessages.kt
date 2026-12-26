package li.power.app.wifitandroid.dot11.wsc

import li.power.app.wifitandroid.dot11.*

object WscMessages {
    const val ATTR_AP_CHANNEL = 0x1001
    const val ATTR_ASSOC_STATE = 0x1002
    const val ATTR_AUTH_TYPE_FLAGS = 0x1004
    const val ATTR_AUTHENTICATOR = 0x1005
    const val ATTR_CONFIG_METHODS = 0x1008
    const val ATTR_CONFIG_ERROR = 0x1009
    const val ATTR_CONN_TYPE_FLAGS = 0x100D
    const val ATTR_CRED = 0x100E
    const val ATTR_ENCR_TYPE_FLAGS = 0x1010
    const val ATTR_DEV_NAME = 0x1011
    const val ATTR_DEV_PASSWORD_ID = 0x1012
    const val ATTR_E_HASH1 = 0x1014
    const val ATTR_E_HASH2 = 0x1015
    const val ATTR_E_SNONCE1 = 0x1016
    const val ATTR_E_SNONCE2 = 0x1017
    const val ATTR_ENCR_SETTINGS = 0x1018
    const val ATTR_ENROLLEE_NONCE = 0x101A
    const val ATTR_KEY_WRAP_AUTH = 0x101E
    const val ATTR_MAC_ADDR = 0x1020
    const val ATTR_MANUFACTURER = 0x1021
    const val ATTR_MSG_TYPE = 0x1022
    const val ATTR_MODEL_NAME = 0x1023
    const val ATTR_MODEL_NUMBER = 0x1024
    const val ATTR_NETWORK_KEY = 0x1027
    const val ATTR_OS_VERSION = 0x102D
    const val ATTR_PUBLIC_KEY = 0x1032
    const val ATTR_REGISTRAR_NONCE = 0x1039
    const val ATTR_RF_BANDS = 0x103C
    const val ATTR_R_HASH1 = 0x103D
    const val ATTR_R_HASH2 = 0x103E
    const val ATTR_R_SNONCE1 = 0x103F
    const val ATTR_R_SNONCE2 = 0x1040
    const val ATTR_SELECTED_REGISTRAR = 0x1041
    const val ATTR_SERIAL_NUMBER = 0x1042
    const val ATTR_WPS_STATE = 0x1044
    const val ATTR_SSID = 0x1045
    const val ATTR_UUID_E = 0x1047
    const val ATTR_UUID_R = 0x1048
    const val ATTR_VENDOR_EXTENSION = 0x1049
    const val ATTR_VERSION = 0x104A
    const val ATTR_PRIMARY_DEV_TYPE = 0x1054
    const val ATTR_AP_SETUP_LOCKED = 0x1057

    const val WPS_M1 = 0x04
    const val WPS_M2 = 0x05
    const val WPS_M2D = 0x06
    const val WPS_M3 = 0x07
    const val WPS_M4 = 0x08
    const val WPS_M5 = 0x09
    const val WPS_M6 = 0x0A
    const val WPS_M7 = 0x0B
    const val WPS_M8 = 0x0C
    const val WPS_WSC_ACK = 0x0D
    const val WPS_WSC_NACK = 0x0E
    const val WPS_WSC_DONE = 0x0F
    const val WSC_START = 0x01
    const val WSC_ACK = 0x02
    const val WSC_NACK = 0x03
    const val WSC_MSG = 0x04
    const val WSC_DONE = 0x05
    const val WSC_FLAG_MORE_FRAGMENTS = 0x01
    const val WSC_FLAG_LENGTH_FIELD = 0x02
    const val DEV_PW_DEFAULT = 0x0000
    const val DEV_PW_PUSHBUTTON = 0x0004
    const val PBC_PASSWORD = "00000000"
    const val WPS_VERSION = 0x10
    const val WSC_VERSION2 = 0x20
    const val RF_BAND_24GHZ = 0x01
    const val RF_BAND_5GHZ = 0x02
    const val WFA_SUBELEM_VERSION2 = 0x00
    val WFA_VENDOR_ID = byteArrayOf(0x00, 0x37, 0x2A)
    val WFA_VENDOR_TYPE_SIMPLECONFIG = byteArrayOf(0x00, 0x00, 0x00, 0x01)
    val REGISTRAR_IDENTITY = "WFA-SimpleConfig-Registrar-1-0".toByteArray(Charsets.US_ASCII)
    val ENROLLEE_IDENTITY = "WFA-SimpleConfig-Enrollee-1-0".toByteArray(Charsets.US_ASCII)
    private val LLC_SNAP_EAPOL = hexToBytes("aaaa03000000888e")
    private val MANUFACTURER = "Microsoft".toByteArray(Charsets.US_ASCII)
    private val MODEL_NAME = "Windows".toByteArray(Charsets.US_ASCII)
    private val MODEL_NUMBER = "10.0".toByteArray(Charsets.US_ASCII)
    private val SERIAL_NUMBER = "12345678".toByteArray(Charsets.US_ASCII)
    private val DEVICE_NAME = "DESKTOP-7H2K9P3".toByteArray(Charsets.US_ASCII)
    private val PRIMARY_DEV_TYPE = hexToBytes("00010050f2040001")
    private const val AUTH_TYPE_FLAGS = 0x003F
    private const val ENCR_TYPE_FLAGS = 0x000F
    private const val CONN_TYPE_ESS = 0x01
    private const val CONFIG_METHODS = 0x008C
    private const val OS_VERSION = 0x80000000.toInt()

    fun tlv(attrId: Int, value: ByteArray): ByteArray {
        val out = ByteArray(4 + value.size)
        out[0] = ((attrId ushr 8) and 0xFF).toByte(); out[1] = (attrId and 0xFF).toByte()
        out[2] = ((value.size ushr 8) and 0xFF).toByte(); out[3] = (value.size and 0xFF).toByte()
        value.copyInto(out, 4)
        return out
    }
    fun tlvU8(attrId: Int, value: Int): ByteArray = tlv(attrId, byteArrayOf((value and 0xFF).toByte()))
    fun tlvU16(attrId: Int, value: Int): ByteArray = tlv(attrId, byteArrayOf(((value ushr 8) and 0xFF).toByte(), (value and 0xFF).toByte()))

    fun iterWscTlvs(data: ByteArray, start: Int = 0): List<Pair<Int, ByteArray>> {
        val out = ArrayList<Pair<Int, ByteArray>>()
        var i = start; val n = data.size
        while (i + 4 <= n) {
            val attr = (data.u8(i) shl 8) or data.u8(i + 1)
            val ln = (data.u8(i + 2) shl 8) or data.u8(i + 3)
            i += 4
            if (i + ln > n) break
            out.add(Pair(attr, data.copyOfRange(i, i + ln)))
            i += ln
        }
        return out
    }

    fun parseTlvs(data: ByteArray): Map<Int, ByteArray> {
        val m = LinkedHashMap<Int, ByteArray>()
        for ((k, v) in iterWscTlvs(data)) m[k] = v
        return m
    }

    private fun deviceAttrs(): ByteArray = tlv(ATTR_MANUFACTURER, MANUFACTURER) + tlv(ATTR_MODEL_NAME, MODEL_NAME) +
        tlv(ATTR_MODEL_NUMBER, MODEL_NUMBER) + tlv(ATTR_SERIAL_NUMBER, SERIAL_NUMBER) +
        tlv(ATTR_PRIMARY_DEV_TYPE, PRIMARY_DEV_TYPE) + tlv(ATTR_DEV_NAME, DEVICE_NAME)

    fun rfBandForChannel(channel: Int): Int = if (channel > 14) RF_BAND_5GHZ else RF_BAND_24GHZ

    fun wfaVersion2Ext(wsc20: Boolean): ByteArray {
        if (!wsc20) return ByteArray(0)
        return tlv(ATTR_VENDOR_EXTENSION, WFA_VENDOR_ID + byteArrayOf(WFA_SUBELEM_VERSION2.toByte(), 1, WSC_VERSION2.toByte()))
    }

    private fun versionAndType(msgType: Int): ByteArray = tlvU8(ATTR_VERSION, WPS_VERSION) + tlvU8(ATTR_MSG_TYPE, msgType)

    fun buildM2(nonceE: ByteArray, nonceR: ByteArray, uuidR: ByteArray, pkr: ByteArray, authkey: ByteArray,
                 m1Attrs: ByteArray, rfBands: Int, wsc20: Boolean, devPwId: Int = DEV_PW_DEFAULT): ByteArray {
        val body = versionAndType(WPS_M2) + tlv(ATTR_ENROLLEE_NONCE, nonceE) + tlv(ATTR_REGISTRAR_NONCE, nonceR) +
            tlv(ATTR_UUID_R, uuidR) + tlv(ATTR_PUBLIC_KEY, pkr) + tlvU16(ATTR_AUTH_TYPE_FLAGS, AUTH_TYPE_FLAGS) +
            tlvU16(ATTR_ENCR_TYPE_FLAGS, ENCR_TYPE_FLAGS) + tlvU8(ATTR_CONN_TYPE_FLAGS, CONN_TYPE_ESS) +
            tlvU16(ATTR_CONFIG_METHODS, CONFIG_METHODS) + deviceAttrs() + tlvU8(ATTR_RF_BANDS, rfBands) +
            tlvU16(ATTR_ASSOC_STATE, 0) + tlvU16(ATTR_CONFIG_ERROR, 0) + tlvU16(ATTR_DEV_PASSWORD_ID, devPwId) +
            tlv(ATTR_OS_VERSION, byteArrayOf(0x80.toByte(), 0, 0, 0)) + wfaVersion2Ext(wsc20)
        val auth = WscCrypto.authenticator(authkey, m1Attrs, body)
        return body + tlv(ATTR_AUTHENTICATOR, auth)
    }

    fun encrSettings(authkey: ByteArray, keywrapkey: ByteArray, inner: ByteArray): ByteArray {
        val kwa = WscCrypto.keyWrapAuthenticator(authkey, inner)
        val plain = WscCrypto.pkcs5Pad(inner + tlv(ATTR_KEY_WRAP_AUTH, kwa))
        val iv = WscCrypto.randomBytes(16)
        return iv + WscCrypto.aes128CbcEncrypt(keywrapkey, iv, plain)
    }

    fun buildM4(nonceE: ByteArray, rS1: ByteArray, rS2: ByteArray, psk1: ByteArray, psk2: ByteArray,
                pke: ByteArray, pkr: ByteArray, authkey: ByteArray, keywrapkey: ByteArray,
                m3Attrs: ByteArray, wsc20: Boolean): ByteArray {
        val rHash1 = WscCrypto.eOrRHash(authkey, rS1, psk1, pke, pkr)
        val rHash2 = WscCrypto.eOrRHash(authkey, rS2, psk2, pke, pkr)
        val body = versionAndType(WPS_M4) + tlv(ATTR_ENROLLEE_NONCE, nonceE) + tlv(ATTR_R_HASH1, rHash1) +
            tlv(ATTR_R_HASH2, rHash2) + tlv(ATTR_ENCR_SETTINGS, encrSettings(authkey, keywrapkey, tlv(ATTR_R_SNONCE1, rS1))) +
            wfaVersion2Ext(wsc20)
        val auth = WscCrypto.authenticator(authkey, m3Attrs, body)
        return body + tlv(ATTR_AUTHENTICATOR, auth)
    }

    fun buildM6(nonceE: ByteArray, rS2: ByteArray, authkey: ByteArray, keywrapkey: ByteArray,
                m5Attrs: ByteArray, wsc20: Boolean): ByteArray {
        val body = versionAndType(WPS_M6) + tlv(ATTR_ENROLLEE_NONCE, nonceE) +
            tlv(ATTR_ENCR_SETTINGS, encrSettings(authkey, keywrapkey, tlv(ATTR_R_SNONCE2, rS2))) + wfaVersion2Ext(wsc20)
        val auth = WscCrypto.authenticator(authkey, m5Attrs, body)
        return body + tlv(ATTR_AUTHENTICATOR, auth)
    }

    fun buildWscNack(nonceE: ByteArray, nonceR: ByteArray, configError: Int = 0): ByteArray =
        versionAndType(WPS_WSC_NACK) + tlv(ATTR_ENROLLEE_NONCE, nonceE) + tlv(ATTR_REGISTRAR_NONCE, nonceR) +
            tlvU16(ATTR_CONFIG_ERROR, configError)

    fun buildM1(uuidE: ByteArray, macE: ByteArray, nonceE: ByteArray, pke: ByteArray, rfBands: Int,
                wsc20: Boolean, devPwId: Int = DEV_PW_PUSHBUTTON): ByteArray =
        versionAndType(WPS_M1) + tlv(ATTR_UUID_E, uuidE) + tlv(ATTR_MAC_ADDR, macE) + tlv(ATTR_ENROLLEE_NONCE, nonceE) +
            tlv(ATTR_PUBLIC_KEY, pke) + tlvU16(ATTR_AUTH_TYPE_FLAGS, AUTH_TYPE_FLAGS) +
            tlvU16(ATTR_ENCR_TYPE_FLAGS, ENCR_TYPE_FLAGS) + tlvU8(ATTR_CONN_TYPE_FLAGS, CONN_TYPE_ESS) +
            tlvU16(ATTR_CONFIG_METHODS, CONFIG_METHODS) + tlvU8(ATTR_WPS_STATE, 1) + deviceAttrs() +
            tlvU8(ATTR_RF_BANDS, rfBands) + tlvU16(ATTR_ASSOC_STATE, 0) + tlvU16(ATTR_DEV_PASSWORD_ID, devPwId) +
            tlvU16(ATTR_CONFIG_ERROR, 0) + tlv(ATTR_OS_VERSION, byteArrayOf(0x80.toByte(), 0, 0, 0)) +
            wfaVersion2Ext(wsc20)

    fun buildM3Enrollee(nonceR: ByteArray, eS1: ByteArray, eS2: ByteArray, psk1: ByteArray, psk2: ByteArray,
                        pke: ByteArray, pkr: ByteArray, authkey: ByteArray, m2Attrs: ByteArray): ByteArray {
        val body = versionAndType(WPS_M3) + tlv(ATTR_REGISTRAR_NONCE, nonceR) +
            tlv(ATTR_E_HASH1, WscCrypto.eOrRHash(authkey, eS1, psk1, pke, pkr)) +
            tlv(ATTR_E_HASH2, WscCrypto.eOrRHash(authkey, eS2, psk2, pke, pkr))
        return body + tlv(ATTR_AUTHENTICATOR, WscCrypto.authenticator(authkey, m2Attrs, body))
    }

    fun buildM5Enrollee(nonceR: ByteArray, eS1: ByteArray, authkey: ByteArray, keywrapkey: ByteArray, m4Attrs: ByteArray): ByteArray {
        val body = versionAndType(WPS_M5) + tlv(ATTR_REGISTRAR_NONCE, nonceR) +
            tlv(ATTR_ENCR_SETTINGS, encrSettings(authkey, keywrapkey, tlv(ATTR_E_SNONCE1, eS1)))
        return body + tlv(ATTR_AUTHENTICATOR, WscCrypto.authenticator(authkey, m4Attrs, body))
    }

    fun buildM7Enrollee(nonceR: ByteArray, eS2: ByteArray, authkey: ByteArray, keywrapkey: ByteArray, m6Attrs: ByteArray): ByteArray {
        val body = versionAndType(WPS_M7) + tlv(ATTR_REGISTRAR_NONCE, nonceR) +
            tlv(ATTR_ENCR_SETTINGS, encrSettings(authkey, keywrapkey, tlv(ATTR_E_SNONCE2, eS2)))
        return body + tlv(ATTR_AUTHENTICATOR, WscCrypto.authenticator(authkey, m6Attrs, body))
    }

    fun buildWscDone(nonceE: ByteArray, nonceR: ByteArray): ByteArray =
        versionAndType(WPS_WSC_DONE) + tlv(ATTR_ENROLLEE_NONCE, nonceE) + tlv(ATTR_REGISTRAR_NONCE, nonceR)

    fun extractM8Credentials(encrSettingsValue: ByteArray, keywrapkey: ByteArray): Map<String, ByteArray>? {
        if (encrSettingsValue.size < 32 || encrSettingsValue.size % 16 != 0) return null
        val iv = encrSettingsValue.copyOfRange(0, 16)
        val ct = encrSettingsValue.copyOfRange(16, encrSettingsValue.size)
        val plain = try { WscCrypto.pkcs5Unpad(WscCrypto.aes128CbcDecrypt(keywrapkey, iv, ct)) } catch (_: Exception) { return null }
        val cred = parseTlvs(plain)[ATTR_CRED] ?: return null
        val inner = parseTlvs(cred)
        val out = LinkedHashMap<String, ByteArray>()
        inner[ATTR_SSID]?.let { out["ssid"] = it }
        inner[ATTR_NETWORK_KEY]?.let { out["network_key"] = it }
        return out
    }

    fun extractM7Credentials(encrSettingsValue: ByteArray, keywrapkey: ByteArray): Map<String, ByteArray>? {
        if (encrSettingsValue.size < 32 || encrSettingsValue.size % 16 != 0) return null
        val iv = encrSettingsValue.copyOfRange(0, 16)
        val ct = encrSettingsValue.copyOfRange(16, encrSettingsValue.size)
        val plain = try { WscCrypto.pkcs5Unpad(WscCrypto.aes128CbcDecrypt(keywrapkey, iv, ct)) } catch (_: Exception) { return null }
        val attrs = parseTlvs(plain)
        val out = LinkedHashMap<String, ByteArray>()
        attrs[ATTR_SSID]?.let { out["ssid"] = it }
        attrs[ATTR_NETWORK_KEY]?.let { out["network_key"] = it }
        attrs[ATTR_MAC_ADDR]?.let { out["mac_addr"] = it }
        return out
    }

    fun eapolStart(): ByteArray = byteArrayOf(0x01, 0x01, 0x00, 0x00)

    private fun eapolEap(eapCode: Int, eapId: Int, eapBody: ByteArray): ByteArray {
        val eapLen = 4 + eapBody.size
        val eap = ByteArray(4 + eapBody.size)
        eap[0] = eapCode.toByte(); eap[1] = eapId.toByte()
        eap[2] = ((eapLen ushr 8) and 0xFF).toByte(); eap[3] = (eapLen and 0xFF).toByte()
        eapBody.copyInto(eap, 4)
        val out = ByteArray(4 + eap.size)
        out[0] = 0x01; out[1] = 0x00
        out[2] = ((eap.size ushr 8) and 0xFF).toByte(); out[3] = (eap.size and 0xFF).toByte()
        eap.copyInto(out, 4)
        return out
    }

    fun eapIdentityResponse(eapId: Int, identity: ByteArray = REGISTRAR_IDENTITY): ByteArray =
        eapolEap(2, eapId, byteArrayOf(0x01) + identity)

    fun eapWscResponse(eapId: Int, opcode: Int, wscAttrs: ByteArray): ByteArray {
        val expanded = byteArrayOf(0xFE.toByte()) + WFA_VENDOR_ID + WFA_VENDOR_TYPE_SIMPLECONFIG +
            byteArrayOf(opcode.toByte(), 0x00) + wscAttrs
        return eapolEap(2, eapId, expanded)
    }

    fun buildDataFrame(bssid: ByteArray, src: ByteArray, dst: ByteArray, payload1x: ByteArray): ByteArray =
        macHeader(byteArrayOf(0x08, 0x01), bssid, src, dst) + LLC_SNAP_EAPOL + payload1x

    fun wpsAssocIe(requestType: Int, wsc20: Boolean): ByteArray {
        val prefix = hexToBytes("0050f204104a000110103a0001")
        val body = prefix + byteArrayOf(requestType.toByte()) + wfaVersion2Ext(wsc20)
        return byteArrayOf(0xDD.toByte(), body.size.toByte()) + body
    }

    data class ParsedEap(
        val eapCode: Int, val eapId: Int, val eapType: Int = 0,
        val isIdentityRequest: Boolean = false, val isEapFailure: Boolean = false,
        val wscOpcode: Int = 0, val wscMsgType: Int = 0,
        val attrs: Map<Int, ByteArray> = emptyMap(), val rawWscAttrs: ByteArray = ByteArray(0)
    )

    private fun findEapol(frame: ByteArray): Int? {
        val end = minOf(40, frame.size)
        for (i in 22 until end) {
            if (i + 8 <= frame.size) {
                var ok = true
                for (j in 0 until 8) if (frame[i + j] != LLC_SNAP_EAPOL[j]) { ok = false; break }
                if (ok) return i + 8
            }
        }
        return null
    }

    fun parseRxFrame(frame: ByteArray): ParsedEap? {
        val pos = findEapol(frame) ?: return null
        if (pos + 4 > frame.size) return null
        val xType = frame.u8(pos + 1)
        if (xType != 0x00) return null
        val e = pos + 4
        if (e + 4 > frame.size) return null
        val code = frame.u8(e); val eapId = frame.u8(e + 1)
        val eapLen = frame.be16(e + 2)
        if (code == 3 || code == 4) return ParsedEap(code, eapId, isEapFailure = (code == 4))
        if (e + 5 > frame.size) return ParsedEap(code, eapId)
        val eapType = frame.u8(e + 4)
        if (eapType == 0x01) return ParsedEap(code, eapId, eapType, isIdentityRequest = (code == 1))
        if (eapType != 0xFE) return ParsedEap(code, eapId, eapType)
        val exp = e + 5
        if (exp + 9 > frame.size) return null
        val vendorId = frame.copyOfRange(exp, exp + 3)
        val vendorType = frame.copyOfRange(exp + 3, exp + 7)
        val opcode = frame.u8(exp + 7)
        val flags = frame.u8(exp + 8)
        if (!vendorId.contentEquals(WFA_VENDOR_ID) || !vendorType.contentEquals(WFA_VENDOR_TYPE_SIMPLECONFIG)) return null
        var attrsStart = exp + 9
        if ((flags and WSC_FLAG_LENGTH_FIELD) != 0) attrsStart += 2
        var attrsEnd = e + eapLen
        if (!(attrsStart <= attrsEnd && attrsEnd <= frame.size)) attrsEnd = frame.size
        if (attrsStart > attrsEnd) return null
        val rawAttrs = frame.copyOfRange(attrsStart, attrsEnd)
        val attrs = parseTlvs(rawAttrs)
        val msgType = attrs[ATTR_MSG_TYPE]?.let { if (it.isNotEmpty()) it.u8(0) else 0 } ?: 0
        return ParsedEap(code, eapId, eapType, wscOpcode = opcode, wscMsgType = msgType, attrs = attrs, rawWscAttrs = rawAttrs)
    }
}
