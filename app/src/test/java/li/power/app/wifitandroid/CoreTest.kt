package li.power.app.wifitandroid

import li.power.app.wifitandroid.dot11.*
import li.power.app.wifitandroid.wlan.WlanSink
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger

class CoreTest {
    private val apMac = hexToBytes("aabbccddeeff")
    private val staMac = hexToBytes("021122334455")

    private fun beaconFrame(channel: Int = 6): ByteArray {
        val hdr = macHeader(byteArrayOf(0x80.toByte(), 0x00), byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()), apMac, apMac)
        val fixed = ByteArray(12)
        fixed[8] = 0x64; fixed[9] = 0x00
        fixed[10] = 0x11; fixed[11] = 0x04 // privacy
        val ssid = byteArrayOf(0x00, 0x05) + "Test1".toByteArray()
        val rates = byteArrayOf(0x01, 0x04, 0x82.toByte(), 0x84.toByte(), 0x8b.toByte(), 0x96.toByte())
        val ds = byteArrayOf(0x03, 0x01, channel.toByte())
        val rsnBody = hexToBytes("0100" + "000fac04" + "0100" + "000fac04" + "0200" + "000fac02" + "000fac08" + "8000")
        val rsn = byteArrayOf(0x30, rsnBody.size.toByte()) + rsnBody
        val wps = byteArrayOf(0xdd.toByte(), 0x0e, 0x00, 0x50, 0xf2.toByte(), 0x04, 0x10, 0x4a, 0x00, 0x01, 0x10, 0x10, 0x44, 0x00, 0x01, 0x02)
        return hdr + fixed + ssid + rates + ds + rsn + wps
    }

    private fun eapolM1Frame(pmkid: ByteArray): ByteArray {
        val hdr = ByteArray(24)
        hdr[0] = 0x08; hdr[1] = 0x02 // data, fromDS
        staMac.copyInto(hdr, 4)
        apMac.copyInto(hdr, 10)
        apMac.copyInto(hdr, 16)
        val llc = hexToBytes("aaaa03000000888e")
        val keyData = byteArrayOf(0xdd.toByte(), 0x14, 0x00, 0x0f, 0xac.toByte(), 0x04) + pmkid
        val bodyLen = 95 + keyData.size
        val eapol = ByteArray(4 + bodyLen)
        eapol[0] = 2; eapol[1] = 3
        eapol[2] = ((bodyLen ushr 8) and 0xFF).toByte(); eapol[3] = (bodyLen and 0xFF).toByte()
        eapol[4] = 2 // key desc type RSN
        eapol[5] = 0x00; eapol[6] = 0x82.toByte() // key info: ACK + desc version 2? 0x0082 => ACK=1, mic=0, install=0 -> M1
        for (i in 0 until 8) eapol[9 + i] = (i + 1).toByte()
        for (i in 0 until 32) eapol[17 + i] = (i + 1).toByte() // nonce nonzero
        eapol[97] = ((keyData.size ushr 8) and 0xFF).toByte(); eapol[98] = (keyData.size and 0xFF).toByte()
        keyData.copyInto(eapol, 99)
        return hdr + llc + eapol
    }

    @Test fun parsesBeaconElements() {
        val pkt = WlanFrameParser.parse80211Frame(beaconFrame(), -42)
        assertTrue(pkt is BeaconPacket)
        val b = pkt as BeaconPacket
        assertEquals("Test1", b.ssid)
        assertEquals(6, b.elements.channel)
        assertEquals("WPA2/WPA3-PSK+SAE-CCMP", b.elements.encryption)
        assertTrue(b.elements.wpa3)
        assertTrue(b.elements.transitionMode)
        assertTrue(b.elements.pmfCapable)
        assertEquals("1.0", b.elements.wps?.version)
        assertEquals(2, b.elements.wps?.state)
    }

    @Test fun sinkTracksApAndPmkid() {
        val sink = WlanSink()
        val captured = ArrayList<String>()
        sink.logSink = { captured.add(it) }
        var pmkidSeen: ByteArray? = null
        sink.onPmkidCaptured = { _, hs -> pmkidSeen = hs.pmkid }
        val beacon = WlanFrameParser.parse80211Frame(beaconFrame(), -42)!!
        sink.update(beacon, 6)
        val ap = sink.getAp("aa:bb:cc:dd:ee:ff")
        assertNotNull(ap)
        assertEquals(6, ap!!.channel)
        assertEquals("Test1", ap.ssid)
        // Use a plain-PSK AP so the M1 PMKID is immediately crackable (mixed AKMs confirm via M2).
        ap.akmSuites = listOf(AKM_PSK)
        ap.vendorAkmOffered = false
        val pmkid = hexToBytes("00112233445566778899aabbccddeeff")
        val m1 = WlanFrameParser.parse80211Frame(eapolM1Frame(pmkid), -40)
        assertTrue(m1 is EapolPacket)
        assertEquals(1, (m1 as EapolPacket).msgNum)
        assertTrue(pmkid.contentEquals(m1.pmkid))
        sink.update(m1, 6)
        assertTrue(pmkidSeen != null && pmkid.contentEquals(pmkidSeen!!))
        val hs = sink.getHandshake("aa:bb:cc:dd:ee:ff", "02:11:22:33:44:55")
        assertNotNull(hs)
        assertTrue(hs!!.pmkid != null)
        assertTrue(captured.any { it.contains("PMKID") })
    }

    @Test fun deauthAndSaeRoundTrip() {
        val deauth = buildDeauth(staMac, apMac, apMac, 7)
        val parsed = WlanFrameParser.parse80211Frame(deauth, -50)
        assertTrue(parsed is DeauthPacket)
        assertEquals(7, (parsed as DeauthPacket).reason)
        val commit = SaeCommit(staMac, apMac, PWE_METHOD_HUNT_AND_PECK, GROUP_P256,
            BigInteger.valueOf(12345), BigInteger.ONE, BigInteger.TWO)
        val frame = buildSaeCommit(commit)
        val auth = WlanFrameParser.parse80211Frame(frame, -45)
        assertTrue(auth is AuthPacket)
        val apkt = auth as AuthPacket
        assertEquals(AUTH_SAE, apkt.algorithm)
        assertEquals(1, apkt.transactionSequence)
        val back = parseSaeCommit(apkt)
        assertNotNull(back)
        assertEquals(BigInteger.valueOf(12345), back!!.scalar)
        val ac = AuthPacket(apMac.macToStr(), apMac.macToStr(), staMac.macToStr(), true, false, -40,
            frame.copyOf().also { putLe16(it, 28, 76) }, 3, 1, 76)
        val tokenFrame = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte())
        val withTok = buildSaeCommit(commit, tokenFrame)
        val tokenOnly = withTok.copyOf() + ByteArray(0)
        // strip the 96-byte commit body to emulate an AP token-only refusal
        val refusal = withTok.copyOf().let { arr ->
            val hdr24 = arr.copyOfRange(0, 24)
            val fields = byteArrayOf(0x03, 0x00, 0x01, 0x00, 76, 0x00, 0x13, 0x00)
            hdr24 + fields + tokenFrame
        }
        assertEquals(3, antiCloggingToken(AuthPacket(apMac.macToStr(), apMac.macToStr(), staMac.macToStr(), true, false, -40,
            refusal, 3, 1, 76)).size)
    }
}

class DriverFramingTest {
    private val bssid = hexToBytes("aabbccddeeff")
    private val cli = hexToBytes("021122334455")
    private val deauth = buildDeauth(cli, bssid, bssid, 7, duration = byteArrayOf(0x3a, 0x01))

    @Test fun mt7601uTxDescriptorMatchesPythonPort() {
        val out = li.power.app.wifitandroid.chips.mt7601u.Mt7601uTx.buildTxDma(deauth, ack = true, queue = 4)
        assertEquals("300008050000000001ff1a10000000000000000000000000c0003a01021122334455aabbccddeeffaabbccddeeff00000700000000000000", out.hex())
    }

    @Test fun ar9271TxFramingMatchesPythonPort() {
        val mgmt = li.power.app.wifitandroid.chips.ar9271.Ar9271Tx.buildMgmtTx(5, deauth, 7)
        assertEquals("2a007e6905000022000000000000000000ff0700c0003a01021122334455aabbccddeeffaabbccddeeff00000700", mgmt.hex())
        // wifit3 test_host_rx_init.test_cap_target_payload: TX chainmask must be at byte 6 (1), not 0.
        assertEquals("0000ffffff000100", li.power.app.wifitandroid.chips.ar9271.Ar9271Wmi.capTargetPayload(1).hex())
    }

    @Test fun rtl8821auTxDescriptorMatchesPythonPort() {
        val d = li.power.app.wifitandroid.chips.rtl8821au.Rtl8821auTx.buildMgmtTxdesc(deauth.size, hwRate = 0, rateId = 8, bmc = false)
        assertEquals("1a00288c0012080000000000000100000000000000000000000000003a9f00000080000000000000", d.hex())
        val d2 = li.power.app.wifitandroid.chips.rtl8821au.Rtl8821auTx.buildMgmtTxdesc(deauth.size, hwRate = 4, rateId = 7, bmc = true)
        assertEquals("1a00288d001207000000000000010000040000000000000000000000319e00000080000000000000", d2.hex())
    }
}
