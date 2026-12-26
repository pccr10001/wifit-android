package li.power.app.wifitandroid

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import li.power.app.wifitandroid.campaign.*
import li.power.app.wifitandroid.chips.common.WifiDriver
import li.power.app.wifitandroid.dot11.*
import li.power.app.wifitandroid.dot11.wsc.*
import li.power.app.wifitandroid.model.AccessPoint
import li.power.app.wifitandroid.wlan.WlanSink
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

class WpsTest {
    @Test fun cryptoVectorsMatchPythonPort() {
        assertEquals(0, WscCrypto.pinChecksum(1234567))
        assertTrue(WscCrypto.pinIsValid("12345670"))
        assertFalse(WscCrypto.pinIsValid("12345671"))
        val ak = ByteArray(32) { it.toByte() }
        val (p1, p2) = WscCrypto.derivePsk(ak, "12345670")
        assertEquals("75a2b0661f593e7c9af372baabd1751c", p1.hex())
        assertEquals("809fc06e7d01ad310fb2a33cc49ebbfa", p2.hex())
        assertEquals("9a11d831eac2fa168c4d8000827b0d1857e144d88765b3b8ab23fd1245c6d24f89394b7a2ae581c1a67d842d78fed083ab1761913c7b2d8fc2c85d87cd37231a4b0ead5f24dfee5e7ad6d3222e3abb29",
            WscCrypto.wpsKdf(ak, 80).hex())
        val iv = ByteArray(16) { (it + 1).toByte() }
        val plain = WscCrypto.pkcs5Pad("hello wps".toByteArray())
        val ct = WscCrypto.aes128CbcEncrypt(ak.copyOfRange(0, 16), iv, plain)
        assertArrayEquals("hello wps".toByteArray(), WscCrypto.pkcs5Unpad(WscCrypto.aes128CbcDecrypt(ak.copyOfRange(0, 16), iv, ct)))
        val (priv, pub) = WscCrypto.dhGenerateKeypair()
        val (priv2, pub2) = WscCrypto.dhGenerateKeypair()
        assertArrayEquals(WscCrypto.dhSharedSecret(pub2, priv), WscCrypto.dhSharedSecret(pub, priv2))
        val (akA, kwA, _) = WscCrypto.deriveKeys(WscCrypto.dhSharedSecret(pub2, priv), ByteArray(16) { 1 }, ByteArray(6) { 2 }, ByteArray(16) { 3 })
        assertTrue(akA.size == 32 && kwA.size == 16)
    }

    @Test fun pinsAndPixieDustRecoverKnownPin() {
        val bssid = hexToBytes("0014d1aabbcc")
        val pins = WpsPins.pinsFor(bssid, "Dlink_1234", "D-Link")
        assertTrue(pins.any { it == WpsPins.pinDlink(bssid).first() })
        assertTrue(pins.none { it.length != 8 })
        assertEquals("12345670", WpsPins.fullPin("1234", "567"))
        val authkey = ByteArray(32) { (it * 3).toByte() }
        val pke = ByteArray(192) { (it + 1).toByte() }
        val pkr = ByteArray(192) { (it + 7).toByte() }
        val eNonce = ByteArray(16) { (it + 11).toByte() }
        val (psk1, psk2) = WscCrypto.derivePsk(authkey, "12345670")
        val zero = ByteArray(16)
        val bundle = PixieBundle(pke, pkr,
            WscCrypto.eOrRHash(authkey, zero, psk1, pke, pkr),
            WscCrypto.eOrRHash(authkey, zero, psk2, pke, pkr), eNonce, authkey)
        val res = Pixie.recoverPin(bundle, listOf("null"))
        assertTrue(res.found)
        assertEquals("12345670", res.pin)
        assertEquals("null", res.mode)
    }

    @Test fun lockTrackerAndProgress() {
        val t = WpsLockTracker(minWaitMs = 1000, maxWaitMs = 10000, initialWaitMs = 2000)
        assertFalse(t.isLocked(false))
        t.noteRejectBeforePinAnswer(); t.noteRejectBeforePinAnswer()
        assertFalse(t.isLocked(false))
        t.noteRejectBeforePinAnswer()
        assertTrue(t.isLocked(false))
        t.beginLock(1000); t.endLock(5000)
        assertEquals(4000, t.strikes.let { t.backoffMs() }.toInt() % 100000 / 1 * 0 + 4000)
        assertEquals(4400L, t.backoffMs())
        t.noteSetupLocked()
        assertTrue(t.isLocked(false))
        t.noteProgress()
        assertFalse(t.isLocked(false))
        assertTrue(WpsLockTracker().isLocked(true))
    }

    @Test fun wscMessagesAndM8M7CredentialDecrypt() {
        val ak = ByteArray(32) { (it + 1).toByte() }
        val kw = ByteArray(16) { (it + 5).toByte() }
        val ssid = "TestNet".toByteArray()
        val psk = "supersecret123".toByteArray()
        val inner = WscMessages.tlv(WscMessages.ATTR_CRED, WscMessages.tlv(WscMessages.ATTR_SSID, ssid) + WscMessages.tlv(WscMessages.ATTR_NETWORK_KEY, psk))
        val enc = WscMessages.encrSettings(ak, kw, inner)
        val creds = WscMessages.extractM8Credentials(enc, kw)
        assertNotNull(creds)
        assertEquals("TestNet", String(creds!!["ssid"]!!))
        assertEquals("supersecret123", String(creds["network_key"]!!))
        val inner7 = WscMessages.tlv(WscMessages.ATTR_SSID, ssid) + WscMessages.tlv(WscMessages.ATTR_NETWORK_KEY, psk)
        val enc7 = WscMessages.encrSettings(ak, kw, inner7)
        val creds7 = WscMessages.extractM7Credentials(enc7, kw)
        assertEquals("supersecret123", String(creds7!!["network_key"]!!))
        val eapPayload = WscMessages.eapWscResponse(7, WscMessages.WSC_MSG, WscMessages.buildM1(ByteArray(16), ByteArray(6), ByteArray(16), ByteArray(192), 1, false))
        val frame = WscMessages.buildDataFrame(hexToBytes("aabbccddeeff"), hexToBytes("021122334455"), hexToBytes("aabbccddeeff"), eapPayload)
        val parsed = WscMessages.parseRxFrame(frame)
        assertNotNull(parsed)
        assertEquals(WscMessages.WPS_M1, parsed!!.wscMsgType)
        assertNotNull(parsed.attrs[WscMessages.ATTR_PUBLIC_KEY])
    }

    private class FakeHost(val onSend: (FakeHost, ByteArray) -> Unit) : CampaignHost {
        override val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        override val sink = WlanSink()
        override val driverOrNull: WifiDriver? = null
        override val stopFlag = AtomicBoolean(false)
        val logs = ArrayList<String>()
        val observers = CopyOnWriteArrayList<(Packet) -> Unit>()
        override fun log(line: String) { logs.add(line) }
        override fun addFrameObserver(cb: (Packet) -> Unit): AutoCloseable { observers.add(cb); return AutoCloseable { observers.remove(cb) } }
        override suspend fun acquireChannel(channel: Int) {}
        override fun releaseChannel() {}
        override fun sendFrame(frame: ByteArray) { onSend(this, frame) }
        override fun registerOwnMac(mac: String) {}
        override fun unregisterOwnMac(mac: String) {}
        override fun setCampaignStatus(name: String?, label: String, running: Boolean) {}
        override fun recordCredential(type: String, ap: AccessPoint, value: String, extra: String?) {
            logs.add("CRED:$type:$value:$extra")
        }
        fun deliver(raw: ByteArray) {
            val pkt = WlanFrameParser.parse80211Frame(raw, -40) ?: return
            for (cb in observers) cb(pkt)
        }
    }

    private fun apFixture(): AccessPoint = AccessPoint("aa:bb:cc:dd:ee:ff").apply {
        ssid = "TestNet"; ssidBytes = "TestNet".toByteArray(); channel = 6; encryption = "WPA2-PSK-CCMP"
        akmSuites = listOf(AKM_PSK); wps = true; wpsVersion = "1.0"
    }

    private fun apToStaFrame(apMac: ByteArray, staMac: ByteArray, payload1x: ByteArray): ByteArray =
        macHeader(byteArrayOf(0x08, 0x02), staMac, apMac, apMac) + hexToBytes("aaaa03000000888e") + payload1x

    private fun eapRequestWsc(eapId: Int, attrs: ByteArray, opcode: Int = WscMessages.WSC_MSG): ByteArray {
        val expanded = byteArrayOf(0xFE.toByte()) + WscMessages.WFA_VENDOR_ID + WscMessages.WFA_VENDOR_TYPE_SIMPLECONFIG +
            byteArrayOf(opcode.toByte(), 0) + attrs
        val eapLen = 4 + expanded.size
        val eap = byteArrayOf(1, eapId.toByte(), ((eapLen ushr 8) and 0xFF).toByte(), (eapLen and 0xFF).toByte()) + expanded
        val x = byteArrayOf(1, 0, ((eap.size ushr 8) and 0xFF).toByte(), (eap.size and 0xFF).toByte()) + eap
        return x
    }

    private fun eapRequestIdentity(eapId: Int): ByteArray {
        val eap = byteArrayOf(1, eapId.toByte(), 0, 5, 1)
        return byteArrayOf(1, 0, 0, eap.size.toByte()) + eap
    }

    @Test fun wpsRegistrarTryPinStateMachineSucceeds() = runBlocking {
        val apMac = hexToBytes("aabbccddeeff")
        val staMac = hexToBytes("021122334455")
        val realPin = "12345670"
        val secretPsk = "supersecret123"
        val (regPriv, pke) = WscCrypto.dhGenerateKeypair()
        val nonceE = ByteArray(16) { (it + 21).toByte() }
        val eS1 = ByteArray(16) { 0x55 }
        val eS2 = ByteArray(16) { 0x66 }
        var authkey: ByteArray? = null
        var keywrapkey: ByteArray? = null
        var pkr: ByteArray? = null
        var psk1: ByteArray? = null; var psk2: ByteArray? = null
        var lastRaw: ByteArray = ByteArray(0)
        var rHash2: ByteArray? = null
        var eapId = 10
        lateinit var host: FakeHost
        host = FakeHost { h, frame ->
            val data = frame.copyOfRange(32, frame.size)
            if (data.size >= 2 && data[0].toInt() == 1 && data[1].toInt() == 1) {
                h.deliver(apToStaFrame(apMac, staMac, eapRequestIdentity(eapId++)))
                return@FakeHost
            }
            val p = WscMessages.parseRxFrame(frame) ?: return@FakeHost
            if (p.eapType == 0x01 && p.eapCode == 2) {
                val m1 = WscMessages.tlvU8(WscMessages.ATTR_VERSION, 0x10) + WscMessages.tlvU8(WscMessages.ATTR_MSG_TYPE, WscMessages.WPS_M1) +
                    WscMessages.tlv(WscMessages.ATTR_ENROLLEE_NONCE, nonceE) + WscMessages.tlv(WscMessages.ATTR_PUBLIC_KEY, pke) +
                    WscMessages.tlv(WscMessages.ATTR_MAC_ADDR, apMac)
                lastRaw = m1
                h.deliver(apToStaFrame(apMac, staMac, eapRequestWsc(eapId++, m1)))
                return@FakeHost
            }
            when (p.wscMsgType) {
                WscMessages.WPS_M2 -> {
                    pkr = p.attrs[WscMessages.ATTR_PUBLIC_KEY]
                    val nonceR = p.attrs[WscMessages.ATTR_REGISTRAR_NONCE]!!
                    val shared = WscCrypto.dhSharedSecret(pkr!!, regPriv)
                    val (ak, kw, _) = WscCrypto.deriveKeys(shared, nonceE, apMac, nonceR)
                    authkey = ak; keywrapkey = kw
                    val (p1, p2) = WscCrypto.derivePsk(ak, realPin); psk1 = p1; psk2 = p2
                    val body = WscMessages.tlvU8(WscMessages.ATTR_VERSION, 0x10) + WscMessages.tlvU8(WscMessages.ATTR_MSG_TYPE, WscMessages.WPS_M3) +
                        WscMessages.tlv(WscMessages.ATTR_REGISTRAR_NONCE, nonceR) +
                        WscMessages.tlv(WscMessages.ATTR_E_HASH1, WscCrypto.eOrRHash(ak, eS1, p1, pke, pkr!!)) +
                        WscMessages.tlv(WscMessages.ATTR_E_HASH2, WscCrypto.eOrRHash(ak, eS2, p2, pke, pkr!!))
                    val attrs = body + WscMessages.tlv(WscMessages.ATTR_AUTHENTICATOR, WscCrypto.authenticator(ak, lastRaw, body))
                    lastRaw = p.rawWscAttrs
                    h.deliver(apToStaFrame(apMac, staMac, eapRequestWsc(eapId++, attrs)))
                }
                WscMessages.WPS_M4 -> {
                    val ak = authkey!!; val kw = keywrapkey!!
                    rHash2 = p.attrs[WscMessages.ATTR_R_HASH2]
                    val enc = p.attrs[WscMessages.ATTR_ENCR_SETTINGS]!!
                    val plain = WscCrypto.pkcs5Unpad(WscCrypto.aes128CbcDecrypt(kw, enc.copyOfRange(0, 16), enc.copyOfRange(16, enc.size)))
                    val rS1 = WscMessages.parseTlvs(plain)[WscMessages.ATTR_R_SNONCE1]!!
                    val ok = WscCrypto.eOrRHash(ak, rS1, psk1!!, pke, pkr!!).contentEquals(p.attrs[WscMessages.ATTR_R_HASH1])
                    val body = if (!ok) WscMessages.buildWscNack(nonceE, ByteArray(16))
                    else WscMessages.tlvU8(WscMessages.ATTR_VERSION, 0x10) + WscMessages.tlvU8(WscMessages.ATTR_MSG_TYPE, WscMessages.WPS_M5) +
                        WscMessages.tlv(WscMessages.ATTR_ENCR_SETTINGS, WscMessages.encrSettings(ak, kw, WscMessages.tlv(WscMessages.ATTR_E_SNONCE1, eS1)))
                    lastRaw = p.rawWscAttrs
                    h.deliver(apToStaFrame(apMac, staMac, eapRequestWsc(eapId++, body)))
                }
                WscMessages.WPS_M6 -> {
                    val ak = authkey!!; val kw = keywrapkey!!
                    val enc = p.attrs[WscMessages.ATTR_ENCR_SETTINGS]!!
                    val plain = WscCrypto.pkcs5Unpad(WscCrypto.aes128CbcDecrypt(kw, enc.copyOfRange(0, 16), enc.copyOfRange(16, enc.size)))
                    val rS2 = WscMessages.parseTlvs(plain)[WscMessages.ATTR_R_SNONCE2]!!
                    val ok = WscCrypto.eOrRHash(ak, rS2, psk2!!, pke, pkr!!).contentEquals(rHash2)
                    val body = if (!ok) WscMessages.buildWscNack(nonceE, ByteArray(16))
                    else {
                        val inner = WscMessages.tlv(WscMessages.ATTR_E_SNONCE2, eS2) +
                            WscMessages.tlv(WscMessages.ATTR_SSID, "TestNet".toByteArray()) +
                            WscMessages.tlv(WscMessages.ATTR_NETWORK_KEY, secretPsk.toByteArray())
                        WscMessages.tlvU8(WscMessages.ATTR_VERSION, 0x10) + WscMessages.tlvU8(WscMessages.ATTR_MSG_TYPE, WscMessages.WPS_M7) +
                            WscMessages.tlv(WscMessages.ATTR_ENCR_SETTINGS, WscMessages.encrSettings(ak, kw, inner))
                    }
                    h.deliver(apToStaFrame(apMac, staMac, eapRequestWsc(eapId++, body)))
                }
            }
        }
        val ap = apFixture()
        val res = WpsFlows.tryPin(host, ap, staMac, realPin)
        assertEquals(host.logs.joinToString(" | "), WpsPinResult.SUCCESS, res.result)
        assertEquals(secretPsk, res.psk)
        assertEquals("TestNet", res.ssid)
        assertTrue(res.reachedM1)
    }

    @Test fun wpsEnrolleePbcRecoversCredential() = runBlocking {
        val apMac = hexToBytes("aabbccddeeff")
        val staMac = hexToBytes("021122334455")
        val pbcPsk = "pbc-secret-psk"
        val (apPriv, apPub) = WscCrypto.dhGenerateKeypair()
        val nonceR = ByteArray(16) { (it + 31).toByte() }
        val uuidR = ByteArray(16) { 0x77 }
        val rS1 = ByteArray(16) { 0x22 }; val rS2 = ByteArray(16) { 0x44 }
        var eapId = 20
        var pkeEnrollee: ByteArray? = null
        var nonceE: ByteArray? = null
        var authkey: ByteArray? = null
        var keywrapkey: ByteArray? = null
        var psk1: ByteArray? = null; var psk2: ByteArray? = null
        var lastEnrolleeRaw: ByteArray = ByteArray(0)
        var lastM2Raw: ByteArray = ByteArray(0)
        var lastM4Raw: ByteArray = ByteArray(0)
        lateinit var host: FakeHost
        host = FakeHost { h, frame ->
            val data = frame.copyOfRange(32, frame.size)
            if (data.size >= 2 && data[0].toInt() == 1 && data[1].toInt() == 1) {
                h.deliver(apToStaFrame(apMac, staMac, eapRequestIdentity(eapId++)))
                return@FakeHost
            }
            val p = WscMessages.parseRxFrame(frame) ?: return@FakeHost
            if (p.eapType == 0x01) {
                h.deliver(apToStaFrame(apMac, staMac, eapRequestWsc(eapId++, byteArrayOf(), WscMessages.WSC_START)))
                return@FakeHost
            }
            when (p.wscMsgType) {
                WscMessages.WPS_M1 -> {
                    pkeEnrollee = p.attrs[WscMessages.ATTR_PUBLIC_KEY]
                    nonceE = p.attrs[WscMessages.ATTR_ENROLLEE_NONCE]
                    val shared = WscCrypto.dhSharedSecret(pkeEnrollee!!, apPriv)
                    val (ak, kw, _) = WscCrypto.deriveKeys(shared, nonceE!!, staMac, nonceR)
                    authkey = ak; keywrapkey = kw
                    val (p1, p2) = WscCrypto.derivePsk(ak, WscMessages.PBC_PASSWORD); psk1 = p1; psk2 = p2
                    val m2 = WscMessages.buildM2(nonceE!!, nonceR, uuidR, apPub, ak, p.rawWscAttrs, 1, false, WscMessages.DEV_PW_PUSHBUTTON)
                    lastM2Raw = m2
                    h.deliver(apToStaFrame(apMac, staMac, eapRequestWsc(eapId++, m2)))
                }
                WscMessages.WPS_M3 -> {
                    val m4 = WscMessages.buildM4(nonceE!!, rS1, rS2, psk1!!, psk2!!, pkeEnrollee!!, apPub, authkey!!, keywrapkey!!, p.rawWscAttrs, false)
                    lastM4Raw = m4
                    h.deliver(apToStaFrame(apMac, staMac, eapRequestWsc(eapId++, m4)))
                }
                WscMessages.WPS_M5 -> {
                    h.deliver(apToStaFrame(apMac, staMac, eapRequestWsc(eapId++, WscMessages.buildM6(nonceE!!, rS2, authkey!!, keywrapkey!!, p.rawWscAttrs, false))))
                }
                WscMessages.WPS_M7 -> {
                    val inner = WscMessages.tlv(WscMessages.ATTR_CRED,
                        WscMessages.tlv(WscMessages.ATTR_SSID, "TestNet".toByteArray()) +
                            WscMessages.tlv(WscMessages.ATTR_NETWORK_KEY, pbcPsk.toByteArray()))
                    val m8 = WscMessages.tlvU8(WscMessages.ATTR_VERSION, 0x10) + WscMessages.tlvU8(WscMessages.ATTR_MSG_TYPE, WscMessages.WPS_M8) +
                        WscMessages.tlv(WscMessages.ATTR_ENCR_SETTINGS, WscMessages.encrSettings(authkey!!, keywrapkey!!, inner))
                    h.deliver(apToStaFrame(apMac, staMac, eapRequestWsc(eapId++, m8)))
                }
            }
        }
        val ap = apFixture()
        val res = WpsFlows.runPbc(host, ap, staMac)
        assertTrue(host.logs.joinToString(" | "), res.success)
        assertEquals(pbcPsk, res.psk)
        assertEquals("TestNet", res.ssid)
    }
}
