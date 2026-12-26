package li.power.app.wifitandroid.dot11

import java.io.ByteArrayOutputStream

object ApFrames {
    const val ENC_OPEN = 0
    const val ENC_WPA2_PSK = 1
    val LLC_SNAP_EAPOL: ByteArray = byteArrayOf(
        0xAA.toByte(), 0xAA.toByte(), 0x03, 0x00, 0x00, 0x00, 0x88.toByte(), 0x8E.toByte()
    )
    private val BROADCAST = ByteArray(6) { 0xFF.toByte() }
    private val WMM_PARAM = hexToBytes("dd180050f2020101800003a4000027a4000042435e0062322f00")
    private val AP_HT_CAP = hexToBytes("2d1aef0903ffff0000000000000000000000000000000000000000")
    private val TIM_IE = hexToBytes("050400010000")
    private val ERP_IE = byteArrayOf(0x2A, 0x01, 0x00)
    private val RSN_WPA2_PSK = hexToBytes("30140100000fac040100000fac040100000fac020c00")

    data class BssConfig(
        val bssid: ByteArray, val ssid: ByteArray, val channel: Int,
        val encryption: Int = ENC_WPA2_PSK, val countryString: ByteArray = ByteArray(0)
    )

    fun probeReq(bssid: ByteArray, ourMac: ByteArray, ssid: String, channel: Int = 1): ByteArray =
        macHeader(byteArrayOf(0x40, 0x00), bssid, ourMac, bssid) +
            ssidIe(ssid.toByteArray(Charsets.UTF_8)) + ratesIe(channel) + extRatesIe(channel)

    fun probeReqBytes(bssid: ByteArray, ourMac: ByteArray, ssid: ByteArray, channel: Int = 1): ByteArray =
        macHeader(byteArrayOf(0x40, 0x00), bssid, ourMac, bssid) + ssidIe(ssid) + ratesIe(channel) + extRatesIe(channel)

    private fun dsIe(channel: Int): ByteArray = byteArrayOf(0x03, 0x01, channel.toByte())
    private fun htOperationIe(channel: Int): ByteArray =
        byteArrayOf(0x3D, 0x16, channel.toByte(), 0x00, 0xFF.toByte(), 0xFF.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
    private fun secondaryChannelIe(offset: Int): ByteArray = byteArrayOf(0x3E, 0x01, offset.toByte())

    private fun capability(bss: BssConfig): Int {
        var cap = 0x0001 // ESS
        if (bss.encryption != ENC_OPEN) cap = cap or 0x0010 // Privacy
        if (bss.channel <= 14) cap = cap or 0x0020 or 0x0400
        if (bss.channel in 52..64 || bss.channel in 100..144) cap = cap or 0x0100
        return cap
    }

    private fun fixedFields(bss: BssConfig, tsf: Long): ByteArray {
        val out = ByteArray(12)
        for (i in 0 until 8) out[i] = ((tsf ushr (8 * i)) and 0xFF).toByte()
        putLe16(out, 8, 100)
        putLe16(out, 10, capability(bss))
        return out
    }

    private fun elements(bss: BssConfig, tim: Boolean, csa: CsaAnnounce? = null): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(ssidIe(bss.ssid))
        out.write(ratesIe(bss.channel))
        if (bss.channel <= 14) out.write(dsIe(bss.channel))
        if (tim) out.write(TIM_IE)
        if (bss.countryString.isNotEmpty()) {
            val c = bss.countryString.copyOfRange(0, minOf(3, bss.countryString.size))
            out.write(byteArrayOf(0x07, c.size.toByte()) + c)
        }
        if (csa != null) {
            out.write(byteArrayOf(0x25, 0x03, (csa.mode and 0xFF).toByte(), (csa.newChannel and 0xFF).toByte(), (csa.count and 0xFF).toByte()))
        }
        if (bss.channel <= 14) out.write(ERP_IE)
        out.write(extRatesIe(bss.channel))
        if (bss.encryption == ENC_WPA2_PSK) out.write(RSN_WPA2_PSK)
        out.write(AP_HT_CAP)
        out.write(htOperationIe(bss.channel))
        if (csa != null) {
            out.write(byteArrayOf(0x3F, 0x04, (csa.mode and 0xFF).toByte(), Csa.channelOperatingClass(csa.newChannel).toByte(), (csa.newChannel and 0xFF).toByte(), (csa.count and 0xFF).toByte()))
            out.write(secondaryChannelIe(0))
        }
        out.write(WMM_PARAM)
        return out.toByteArray()
    }

    data class CsaAnnounce(val newChannel: Int, val count: Int = 0, val mode: Int = 1)

    fun buildBeacon(bss: BssConfig, tsf: Long, csa: CsaAnnounce? = null): ByteArray =
        macHeader(byteArrayOf(0x80.toByte(), 0x00), BROADCAST, bss.bssid, bss.bssid) + fixedFields(bss, tsf) + elements(bss, true, csa)

    fun buildProbeResponse(bss: BssConfig, client: ByteArray, tsf: Long): ByteArray =
        macHeader(byteArrayOf(0x50, 0x00), client, bss.bssid, bss.bssid) + fixedFields(bss, tsf) + elements(bss, false)

    fun authResp(bssid: ByteArray, client: ByteArray, algorithm: Int = 0, status: Int = 0): ByteArray {
        val out = ByteArray(6)
        putLe16(out, 0, algorithm); putLe16(out, 2, 2); putLe16(out, 4, status)
        return macHeader(byteArrayOf(0xB0.toByte(), 0x00), client, bssid, bssid) + out
    }

    fun assocResp(bss: BssConfig, client: ByteArray, aid: Int = 1, status: Int = 0, reassoc: Boolean = false): ByteArray {
        val body = ByteArrayOutputStream()
        val fixed = ByteArray(6)
        putLe16(fixed, 0, capability(bss)); putLe16(fixed, 2, status); putLe16(fixed, 4, aid or 0xC000)
        body.write(fixed)
        body.write(ratesIe(bss.channel)); body.write(extRatesIe(bss.channel))
        body.write(AP_HT_CAP); body.write(htOperationIe(bss.channel)); body.write(WMM_PARAM)
        return macHeader(byteArrayOf(if (reassoc) 0x30 else 0x10, 0x00), client, bss.bssid, bss.bssid) + body.toByteArray()
    }

    fun dataHeader(toDs: Boolean, bssid: ByteArray, client: ByteArray): ByteArray =
        if (toDs) macHeader(byteArrayOf(0x08, 0x01), bssid, client, bssid)
        else macHeader(byteArrayOf(0x08, 0x02), client, bssid, bssid)

    fun eapolKey(keyInfo: Int, keyLen: Int, replay: Long, nonce: ByteArray, keyData: ByteArray = ByteArray(0), mic: ByteArray = ByteArray(16)): ByteArray {
        require(nonce.size == 32); require(mic.size == 16)
        val body = ByteArrayOutputStream()
        body.write(2) // key descriptor RSN
        body.write((keyInfo ushr 8) and 0xFF); body.write(keyInfo and 0xFF)
        body.write((keyLen ushr 8) and 0xFF); body.write(keyLen and 0xFF)
        for (i in 7 downTo 0) body.write(((replay ushr (8 * i)) and 0xFF).toInt())
        body.write(nonce)
        body.write(ByteArray(16)); body.write(ByteArray(8)); body.write(ByteArray(8))
        body.write(mic)
        body.write((keyData.size ushr 8) and 0xFF); body.write(keyData.size and 0xFF)
        body.write(keyData)
        val b = body.toByteArray()
        val out = ByteArrayOutputStream()
        out.write(2) // EAPOL version
        out.write(3) // EAPOL-Key
        out.write((b.size ushr 8) and 0xFF); out.write(b.size and 0xFF)
        out.write(b)
        return out.toByteArray()
    }

    fun eapolM1(bssid: ByteArray, client: ByteArray, anonce: ByteArray, replay: Long = 1L): ByteArray =
        dataHeader(false, bssid, client) + LLC_SNAP_EAPOL + eapolKey(0x008A, 16, replay, anonce)

    fun buildBtmRequest(
        a1: ByteArray, a2: ByteArray, a3: ByteArray,
        candidateBssid: ByteArray, candidateChannel: Int,
        operatingClass: Int = Csa.channelOperatingClass(candidateChannel),
        dialogToken: Int = 1, disassocImminent: Boolean = true, abridged: Boolean = true,
        disassocTimer: Int = 0, validityInterval: Int = 255, preference: Int = 255, phyType: Int = 7
    ): ByteArray {
        var mode = 0x01
        if (abridged) mode = mode or 0x02
        if (disassocImminent) mode = mode or 0x04
        val body = ByteArrayOutputStream()
        body.write(0x0A); body.write(0x07); body.write(dialogToken and 0xFF); body.write(mode)
        body.write(disassocTimer and 0xFF); body.write((disassocTimer ushr 8) and 0xFF)
        body.write(validityInterval and 0xFF)
        val nr = ByteArray(13)
        candidateBssid.copyInto(nr, 0, 0, 6)
        putLe32(nr, 6, 3) // reachable
        nr[10] = (operatingClass and 0xFF).toByte(); nr[11] = (candidateChannel and 0xFF).toByte(); nr[12] = (phyType and 0xFF).toByte()
        body.write(0x34); body.write(15)
        body.write(nr)
        body.write(0x03); body.write(0x01); body.write(preference and 0xFF)
        return macHeader(byteArrayOf(0xD0.toByte(), 0x00), a1, a2, a3) + body.toByteArray()
    }

    fun parseBssConfig(frame: ByteArray, channel: Int, bssid: ByteArray? = null, encryption: Int = ENC_WPA2_PSK, ssidOverride: ByteArray? = null): BssConfig {
        if (frame.size < 36) return BssConfig(bssid ?: ByteArray(6), ssidOverride ?: ByteArray(0), channel, encryption)
        var ssid = ByteArray(0)
        var country = ByteArray(0)
        var targetBssid = bssid ?: frame.copyOfRange(16, 22)
        for (ie in iterInformationElements(frame.copyOfRange(36, frame.size))) {
            if (ie.tagId == 0) ssid = ie.body
            if (ie.tagId == 7 && ie.body.size >= 3) country = ie.body.copyOfRange(0, 3)
        }
        return BssConfig(targetBssid, ssidOverride ?: ssid, channel, encryption, country)
    }
}
