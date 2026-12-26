package li.power.app.wifitandroid.dot11

import li.power.app.wifitandroid.dot11.*

object WlanFrameParser {
    const val TYPE_MGMT = 0
    const val TYPE_CTRL = 1
    const val TYPE_DATA = 2
    const val SUBTYPE_ASSOC_REQ = 0x00
    const val SUBTYPE_ASSOC_RESP = 0x01
    const val SUBTYPE_REASSOC_REQ = 0x02
    const val SUBTYPE_REASSOC_RESP = 0x03
    const val SUBTYPE_PROBE_REQ = 0x04
    const val SUBTYPE_PROBE_RESP = 0x05
    const val SUBTYPE_BEACON = 0x08
    const val SUBTYPE_DISASSOC = 0x0a
    const val SUBTYPE_AUTH = 0x0b
    const val SUBTYPE_DEAUTH = 0x0c

    private val LLC_SNAP_EAPOL = hexToBytes("aaaa03000000888e")
    private const val EAPOL_TYPE_EAP = 0
    private const val EAPOL_TYPE_KEY = 3
    private const val EAP_REQUEST = 1
    private const val EAP_RESPONSE = 2
    private const val EAP_SUCCESS = 3
    private const val EAP_FAILURE = 4
    private const val EAP_TYPE_EXPANDED = 254

    fun parse80211Frame(frame: ByteArray, rssi: Int): Packet? {
        if (!isValidFrame(frame)) return null
        val fc0 = frame.u8(0)
        val fc1 = frame.u8(1)
        val ftype = (fc0 and 0x0C) shr 2
        val subtype = (fc0 and 0xF0) shr 4
        val toDs = (fc1 and 0x01) != 0
        val fromDs = (fc1 and 0x02) != 0
        val addr1 = macBytesToStr(frame, 4)
        val addr2 = macBytesToStr(frame, 10)
        val addr3 = macBytesToStr(frame, 16)
        val dest: String; val source: String; val bssid: String
        when {
            !toDs && !fromDs -> { dest = addr1; source = addr2; bssid = addr3 }
            !toDs && fromDs -> { dest = addr1; bssid = addr2; source = addr3 }
            toDs && !fromDs -> { bssid = addr1; source = addr2; dest = addr3 }
            else -> return null
        }
        return when (ftype) {
            TYPE_MGMT -> parseMgmt(frame, subtype, bssid, source, dest, toDs, fromDs, rssi)
            TYPE_DATA -> parseData(frame, fc1, subtype, bssid, source, dest, toDs, fromDs, rssi)
            else -> null
        }
    }

    private fun parseMgmt(
        frame: ByteArray, subtype: Int, bssid: String, source: String, dest: String,
        toDs: Boolean, fromDs: Boolean, rssi: Int
    ): Packet? {
        when (subtype) {
            SUBTYPE_BEACON, SUBTYPE_PROBE_RESP -> {
                val elements = parseTags(frame, subtype) ?: return null
                val label = if (subtype == SUBTYPE_BEACON) "beacon" else "probe_resp"
                return BeaconPacket(bssid, source, dest, toDs, fromDs, rssi, frame,
                    elements.ssid, elements.ssidBytes, elements, label)
            }
            SUBTYPE_PROBE_REQ -> {
                val elements = parseTags(frame, subtype) ?: return null
                return ProbeReqPacket(bssid, source, dest, toDs, fromDs, rssi, frame, elements.ssid, elements.ssidBytes)
            }
            SUBTYPE_ASSOC_REQ, SUBTYPE_REASSOC_REQ -> {
                val elements = parseTags(frame, subtype) ?: return null
                val off = if (subtype == SUBTYPE_ASSOC_REQ) 28 else 34
                val label = if (subtype == SUBTYPE_ASSOC_REQ) "assoc_req" else "reassoc_req"
                return AssocRequestPacket(bssid, source, dest, toDs, fromDs, rssi, frame,
                    elements.ssid, elements.ssidBytes, rsnAkmSelection(frame, off).first, label)
            }
            SUBTYPE_ASSOC_RESP, SUBTYPE_REASSOC_RESP -> {
                val status = if (frame.size >= 28) frame.le16(26) else null
                val label = if (subtype == SUBTYPE_ASSOC_RESP) "assoc_resp" else "reassoc_resp"
                return AssocRespPacket(bssid, source, dest, toDs, fromDs, rssi, frame, status, label)
            }
            SUBTYPE_AUTH -> {
                if (frame.size < 30) return AuthPacket(bssid, source, dest, toDs, fromDs, rssi, frame, null, null, null)
                return AuthPacket(bssid, source, dest, toDs, fromDs, rssi, frame,
                    frame.le16(24), frame.le16(26), frame.le16(28))
            }
            SUBTYPE_DEAUTH, SUBTYPE_DISASSOC -> {
                val reason = if (frame.size >= 26) frame.le16(24) else null
                val label = if (subtype == SUBTYPE_DEAUTH) "deauth" else "disassoc"
                return DeauthPacket(bssid, source, dest, toDs, fromDs, rssi, frame, reason, label)
            }
            else -> return Packet("mgmt_$subtype", 0, subtype, bssid, source, dest, toDs, fromDs, rssi, frame)
        }
    }

    private fun parseData(
        frame: ByteArray, fc1: Int, subtype: Int, bssid: String, source: String, dest: String,
        toDs: Boolean, fromDs: Boolean, rssi: Int
    ): Packet {
        var headerLen = 24
        if ((subtype and 0x08) != 0) headerLen += 2
        if ((fc1 and 0x80) != 0) headerLen += 4
        if ((fc1 and 0x40) != 0 && frame.size >= headerLen + 4) {
            val keyId = frame.u8(headerLen + 3)
            if ((keyId and 0x20) == 0) {
                val cipherStart = headerLen + 4
                return WepDataPacket(bssid, source, dest, toDs, fromDs, rssi, frame,
                    frame.copyOfRange(headerLen, headerLen + 3),
                    frame.copyOfRange(cipherStart, minOf(cipherStart + 16, frame.size)))
            }
            return Packet("data", 2, subtype, bssid, source, dest, toDs, fromDs, rssi, frame)
        }
        return parseEapol(frame, headerLen, bssid, source, dest, toDs, fromDs, rssi, subtype)
            ?: Packet("data", 2, subtype, bssid, source, dest, toDs, fromDs, rssi, frame)
    }

    private fun parseEapol(
        frame: ByteArray, headerLen: Int, bssid: String, source: String, dest: String,
        toDs: Boolean, fromDs: Boolean, rssi: Int, subtype: Int
    ): Packet? {
        if (frame.size < headerLen + 8) return null
        var sigIdx = -1
        val winStart = headerLen
        val winEnd = minOf(headerLen + 16, frame.size)
        outer@ for (i in winStart..(winEnd - LLC_SNAP_EAPOL.size)) {
            var ok = true
            for (j in LLC_SNAP_EAPOL.indices) if (frame[i + j] != LLC_SNAP_EAPOL[j]) { ok = false; break }
            if (ok) { sigIdx = i; break@outer }
        }
        if (sigIdx == -1) return null
        val eapolStart = headerLen + (sigIdx - headerLen) + 8
        if (frame.size < eapolStart + 2) return EapolPacket(bssid, source, dest, toDs, fromDs, rssi, frame)
        if (frame.u8(eapolStart + 1) == EAPOL_TYPE_EAP) {
            if (frame.size < eapolStart + 4) return null
            val bodyLen = frame.be16(eapolStart + 2)
            val bodyStart = eapolStart + 4
            val bodyEnd = bodyStart + bodyLen
            if (bodyEnd > frame.size) return null
            return parseEap(frame, frame.copyOfRange(bodyStart, bodyEnd), bssid, source, dest, toDs, fromDs, rssi, subtype)
        }
        var msgNum = 0
        var replay: ByteArray? = null
        var nonce: ByteArray? = null
        var mic: ByteArray? = null
        var payload = ByteArray(0)
        var pmkid: ByteArray? = null
        var akm: Int? = null
        var akmRejected = false
        var keyInfo: Int? = null
        var mdid = ByteArray(0); var r0 = ByteArray(0); var r1 = ByteArray(0)
        if (frame.size >= eapolStart + 99 && frame.u8(eapolStart + 1) == EAPOL_TYPE_KEY) {
            val bodyLen = frame.be16(eapolStart + 2)
            val pduEnd = eapolStart + 4 + bodyLen
            val keyDataLen = frame.be16(eapolStart + 97)
            val structuredEnd = eapolStart + 99 + keyDataLen
            if (pduEnd >= eapolStart + 99 && structuredEnd <= pduEnd) {
                val readableEnd = minOf(pduEnd, frame.size)
                keyInfo = frame.be16(eapolStart + 5)
                msgNum = classifyEapolMsg(keyInfo, keyDataLen)
                replay = frame.copyOfRange(eapolStart + 9, eapolStart + 17)
                nonce = frame.copyOfRange(eapolStart + 17, eapolStart + 49)
                mic = frame.copyOfRange(eapolStart + 81, eapolStart + 97)
                if (pduEnd == structuredEnd && frame.size >= structuredEnd) {
                    payload = frame.copyOfRange(eapolStart, structuredEnd)
                }
                if (keyDataLen > 0) {
                    val keyData = frame.copyOfRange(eapolStart + 99, minOf(structuredEnd, readableEnd))
                    if (keyData.isNotEmpty()) {
                        extractPmkidKde(keyData)?.let { pmkid = it }
                        if (msgNum == 2) {
                            val sel = rsnAkmSelection(keyData)
                            akm = sel.first; akmRejected = sel.second
                            val ft = ftIdentifiers(keyData)
                            mdid = ft[0]; r0 = ft[1]; r1 = ft[2]
                        }
                    }
                }
            }
        }
        return EapolPacket(bssid, source, dest, toDs, fromDs, rssi, frame, msgNum, replay, nonce, mic,
            payload, pmkid, akm, akmRejected, keyInfo, mdid, r0, r1)
    }

    private fun parseEap(
        fullFrame: ByteArray, eapolBody: ByteArray, bssid: String, source: String, dest: String,
        toDs: Boolean, fromDs: Boolean, rssi: Int, subtype: Int
    ): Packet? {
        if (eapolBody.size < 4) return null
        val code = eapolBody.u8(0)
        val eapLen = eapolBody.be16(2)
        if (code !in listOf(EAP_REQUEST, EAP_RESPONSE, EAP_SUCCESS, EAP_FAILURE)) return null
        if (eapLen < 4 || eapLen > eapolBody.size) return null
        val eap = eapolBody.copyOfRange(0, eapLen)
        if (code == EAP_SUCCESS || code == EAP_FAILURE) {
            if (eapLen != 4) return null
            return EapPacket(bssid, source, dest, toDs, fromDs, rssi, fullFrame, null)
        }
        if (eapLen < 5) return null
        val eapType = eap.u8(4)
        if (eapType == EAP_TYPE_EXPANDED) {
            if (eapLen < 12) return null
            val wfaVendor = eap.copyOfRange(5, 8).contentEquals(byteArrayOf(0x00, 0x37, 0x2a))
            val wfaType = eap.copyOfRange(8, 12).contentEquals(byteArrayOf(0x00, 0x00, 0x00, 0x01))
            if (wfaVendor && wfaType) {
                if (eapLen < 14) return null
                return EapolPacket(bssid, source, dest, toDs, fromDs, rssi, fullFrame)
            }
        }
        return EapPacket(bssid, source, dest, toDs, fromDs, rssi, fullFrame, eapType)
    }

    fun classifyEapolMsg(keyInfo: Int, keyDataLen: Int): Int {
        val install = (keyInfo and 0x0040) != 0
        val ack = (keyInfo and 0x0080) != 0
        val mic = (keyInfo and 0x0100) != 0
        if (ack && !mic && !install) return 1
        if (ack && mic && install) return 3
        if (!ack && mic && !install) return if (keyDataLen > 0) 2 else 4
        return 0
    }

    fun extractPmkidKde(keyData: ByteArray): ByteArray? {
        for (ie in iterInformationElements(keyData)) {
            if (ie.tagId == 0xDD && ie.body.size >= 20) {
                if (ie.body.copyOfRange(0, 3).contentEquals(RSN_OUI) && ie.body.u8(3) == 4) {
                    val pmkid = ie.body.copyOfRange(4, 20)
                    if (!pmkid.all { it.toInt() == 0 }) return pmkid
                }
            }
        }
        return null
    }

    private fun ftIdentifiers(keyData: ByteArray): Array<ByteArray> {
        var mdid = ByteArray(0); var r0 = ByteArray(0); var r1 = ByteArray(0)
        for (ie in iterInformationElements(keyData)) {
            if (ie.tagId == 54 && ie.body.size == 3) mdid = ie.body.copyOfRange(0, 2)
            else if (ie.tagId == 55 && ie.body.size >= 82) {
                var off = 82
                val v = ie.body
                while (off + 2 <= v.size) {
                    val id = v.u8(off)
                    val end = off + 2 + v.u8(off + 1)
                    if (end > v.size) break
                    if (id == 1) r1 = v.copyOfRange(off + 2, end)
                    else if (id == 3) r0 = v.copyOfRange(off + 2, end)
                    off = end
                }
            }
        }
        return arrayOf(mdid, r0, r1)
    }

    private fun ieOffset(subtype: Int): Int? = when (subtype) {
        SUBTYPE_BEACON, SUBTYPE_PROBE_RESP -> 36
        SUBTYPE_PROBE_REQ -> 24
        SUBTYPE_ASSOC_REQ -> 28
        SUBTYPE_REASSOC_REQ -> 34
        else -> null
    }

    private fun isValidFrame(frame: ByteArray): Boolean {
        if (frame.size < 24) return false
        val fc0 = frame.u8(0)
        if ((fc0 and 0x03) != 0) return false
        val ftype = (fc0 and 0x0C) shr 2
        val subtype = (fc0 and 0xF0) shr 4
        if (ftype == TYPE_MGMT) {
            if (subtype == SUBTYPE_DEAUTH) return frame.size >= 26
            if (subtype == SUBTYPE_ASSOC_REQ || subtype == SUBTYPE_REASSOC_REQ) return true
            var ptr = ieOffset(subtype) ?: return true
            if (frame.size <= ptr + 2) return false
            if (frame.u8(ptr) != 0) return false
            val t0len = frame.u8(ptr + 1)
            ptr += 2 + t0len
            if (frame.size > ptr + 2) {
                if (frame.u8(ptr) != 1) return false
            }
            return true
        }
        if (ftype == TYPE_DATA) {
            val addr2 = frame.copyOfRange(10, 16)
            val addr3 = frame.copyOfRange(16, 22)
            if (addr2.all { it.toInt() == 0 } || addr2.all { it.toInt() == 0xFF }) return false
            if (addr3.all { it.toInt() == 0 }) return false
            return true
        }
        return false
    }

    private fun parseTags(frame: ByteArray, subtype: Int): Elements? {
        val ptr = ieOffset(subtype) ?: return null
        if (frame.size < ptr + 2) return null
        if (frame.u8(ptr) != 0) return null
        val privacy = frame.size >= 36 && (frame.le16(34) and 0x0010) != 0
        return parseElements(frame.copyOfRange(ptr, frame.size), privacy)
    }
}
