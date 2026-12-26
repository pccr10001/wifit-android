package li.power.app.wifitandroid

import kotlinx.coroutines.*
import li.power.app.wifitandroid.campaign.*
import li.power.app.wifitandroid.chips.common.WifiDriver
import li.power.app.wifitandroid.core.CampaignGating
import li.power.app.wifitandroid.crack.HandshakeValidation
import li.power.app.wifitandroid.crack.SaeRecovery
import li.power.app.wifitandroid.dot11.*
import li.power.app.wifitandroid.id.FingerprintDb
import li.power.app.wifitandroid.id.OuiDb
import li.power.app.wifitandroid.id.SsidNames
import li.power.app.wifitandroid.model.AccessPoint
import li.power.app.wifitandroid.persist.CaptureFiles
import li.power.app.wifitandroid.persist.SaePweData
import li.power.app.wifitandroid.wlan.WlanSink
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

class GoalM6Test {
    @Test fun saeRecoveryRecoversRalinkWeakStateAndGeneratesHc49800() {
        val state = 0x12345678L
        val scalar = BigInteger("b64e5ec70af55e4e3bfff4d4c203b60076940a8ebdbb8f68d848b51b04d96218", 16)
        val ex = BigInteger("c032519f017e452809f4635bad32f47970f9462fa8c64cdcf81e9990e6b065ee", 16)
        val ey = BigInteger("8c70ad0991940cdb82ab14c8469fb04686eb6eb330fff6fefd87ad43b3558a6f", 16)
        val apMac = "aabbccddeeff".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val cliMac = "021122334455".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val commit = SaeCommit(apMac, cliMac, PWE_METHOD_HUNT_AND_PECK, GROUP_P256, scalar, ex, ey)
        val rec = SaeRecovery.recover(commit)
        assertNotNull(rec)
        assertEquals(state, rec!!.state)
        assertEquals(BigInteger("5", 16), rec.pweX)
        assertEquals(BigInteger("459243b9aa581806fe913bce99817ade11ca503c64d9a3c533415c083248fbcc", 16), rec.pweY)
        val tmp = File.createTempFile("sae", "").let { it.delete(); it.mkdirs(); it }
        try {
            val ap = AccessPoint("aa:bb:cc:dd:ee:ff").apply { ssid = "Test"; ssidBytes = "Test".toByteArray() }
            val pwe = SaePweData(BigInteger.valueOf(rec.state), rec.mask, rec.pweX, rec.pweY)
            val result = CaptureFiles(tmp).saveSae(ap, commit, "02:11:22:33:44:55", pwe, 1700000000)
            assertNotNull(result)
            val hc = File(tmp, "Test_aa-bb-cc-dd-ee-ff.hc49800")
            assertTrue(hc.isFile)
            val line = hc.readLines().first()
            assertEquals(HandshakeValidation.hc49800Line(rec.pweX, apMac, cliMac, "Test".toByteArray()), line)
            assertTrue(line.startsWith("SAE*01*0000000000000000000000000000000000000000000000000000000000000005*aabbccddeeff*021122334455*54657374"))
            assertEquals(hc, result!!.path)
            val json = File(tmp, (tmp.listFiles()!!.first { it.name.endsWith("_sae.json") }).name).readText()
            assertTrue(json.contains("\"pwe_x\": \"0000000000000000000000000000000000000000000000000000000000000005\""))
            assertTrue(json.contains("\"lfsr_state\": \"12345678\""))
        } finally { tmp.deleteRecursively() }
    }

    @Test fun ouiDbLoadsAssetsAndFingerprintMatchesClients() {
        OuiDb.loadFromLines(listOf(
            "AABBCC\tAcme Devices",
            "AABBCC111\tLonger Vendor",
            "001E64\tApple, Inc.",
            "50E467\tRing LLC"
        ))
        assertEquals("Acme Devices", OuiDb.vendorForMac("aa:bb:cc:22:12:34"))
        assertEquals("Longer Vendor", OuiDb.vendorForMac("aa:bb:cc:11:11:12"))
        assertEquals("Apple", OuiDb.vendorForMac("00:1e:64:00:11:22"))
        assertTrue(FingerprintDb.fingerprint("00:1e:64:00:11:22")!!.emoji == "🍎")
        assertTrue(FingerprintDb.fingerprint("50:e4:67:00:11:22")!!.label.contains("Ring"))
        assertTrue(FingerprintDb.fingerprint("aa:bb:cc:22:12:34")!!.label.contains("Acme"))
        assertNull(FingerprintDb.fingerprint("a0:b1:c2:d3:e4:f5"))
    }

    @Test fun siblingSuffixStripAndCandidatesMatchWifit3() {
        assertEquals("MyRouter", SsidNames.stripSuffix("MyRouter-Guest"))
        assertEquals("MyRouter", SsidNames.stripSuffix("MyRouter-5G"))
        assertEquals("MyRouter", SsidNames.stripSuffix("MyRouter 2.4G"))
        assertEquals("Office", SsidNames.stripSuffix("Office-IoT"))
        val cands = SsidNames.candidatesFromSibling("MyRouter-Guest")
        assertTrue(cands.first() == "MyRouter-Guest")
        assertTrue(cands.contains("MyRouter"))
        assertTrue(cands.contains("MyRouter-2.4G"))
        assertTrue(cands.contains("MyRouter 5G"))
        assertTrue(cands.all { it.toByteArray().size <= 32 })
        assertTrue(SsidNames.candidatesFromSibling("").isEmpty())
    }

    private fun hiddenAp(channel: Int = 6): AccessPoint = AccessPoint("aa:bb:cc:dd:ee:01").apply {
        ssid = null; ssidBytes = null; this.channel = channel; encryption = "WPA2-PSK-CCMP"; akmSuites = listOf(AKM_PSK); rsnValid = true
    }

    private class FakeHost(val onSend: ((ByteArray) -> Unit)? = null) : CampaignHost {
        override val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        override val sink = WlanSink()
        override val driverOrNull: WifiDriver? = null
        override val stopFlag = AtomicBoolean(false)
        val logs = ArrayList<String>()
        val sent = CopyOnWriteArrayList<ByteArray>()
        val observers = CopyOnWriteArrayList<(Packet) -> Unit>()
        var leased: Int? = null
        var released = false
        val own = HashSet<String>()
        override fun log(line: String) { logs.add(line) }
        override fun addFrameObserver(cb: (Packet) -> Unit): AutoCloseable {
            observers.add(cb); return AutoCloseable { observers.remove(cb) }
        }
        override suspend fun acquireChannel(channel: Int) { leased = channel }
        override fun releaseChannel() { released = true; leased = null }
        override fun sendFrame(frame: ByteArray) {
            sent.add(frame)
            onSend?.invoke(frame)
        }
        override fun registerOwnMac(mac: String) { own.add(mac.lowercase()) }
        override fun unregisterOwnMac(mac: String) { own.remove(mac.lowercase()) }
        override fun setCampaignStatus(name: String?, label: String, running: Boolean) {}
        override fun recordInjectedFrame(frame: ByteArray) {
            val p = WlanFramework.parse(frame) ?: return
            sink.update(p, leased ?: 1)
        }
        fun deliverIncoming(frame: ByteArray) {
            val p = WlanFramework.parse(frame) ?: return
            sink.update(p, leased ?: 1)
            for (cb in observers) cb(p)
        }
    }

    private object WlanFramework {
        fun parse(raw: ByteArray): Packet? = li.power.app.wifitandroid.dot11.WlanFrameParser.parse80211Frame(raw, -40)
    }

    @Test fun decloakDirectedProbeRevealsHiddenSsid() = runBlocking {
        val sinkAp = hiddenAp()
        val bssCfg = ApFrames.BssConfig(strToMac(sinkAp.bssid), "Home".toByteArray(), 6, ApFrames.ENC_OPEN)
        lateinit var host: FakeHost
        host = FakeHost { frame ->
            val p = WlanFramework.parse(frame) ?: return@FakeHost
            if (p is ProbeReqPacket && p.ssid == "Home") {
                val client = frame.copyOfRange(10, 16).let { macBytesToStr(it, 0) }
                val clientBytes = strToMac(client)
                host.deliverIncoming(ApFrames.buildProbeResponse(bssCfg, clientBytes, 1234L))
            }
        }
        host.sink.accessPoints[sinkAp.bssid] = sinkAp
        val input = DecloakInput(listOf("Home-Guest", "Home"), useDirectedProbe = true, useBroadcastProbe = false, useAuthAssocProbe = false)
        val revealed = DecloakCampaign.run(host, sinkAp, input)
        assertEquals("Home", revealed)
        assertEquals("Home", sinkAp.ssid)
        assertEquals("probe_resp", sinkAp.decloakMethod)
        assertTrue(host.logs.any { it.contains("directed probe hit") })
        assertTrue(host.sent.any { hostFrame -> WlanFramework.parse(hostFrame).let { it is ProbeReqPacket && it.ssid == "Home" } })
        assertTrue(host.released)
    }

    @Test fun decloakAssocMethodRefusesAnySsidAndRevealsOnMatch() = runBlocking {
        val ap = hiddenAp()
        val bssCfg = ApFrames.BssConfig(strToMac(ap.bssid), "Home".toByteArray(), 6, ApFrames.ENC_OPEN)
        lateinit var host: FakeHost
        host = FakeHost { frame ->
            val p = WlanFramework.parse(frame) ?: return@FakeHost
            if (p is AuthPacket && p.raw[0].toInt() and 0xF0 == 0xB0 && p.raw[0].toInt() and 0x0C == 0) {
                val to = frame.copyOfRange(10, 16)
                val bssid = frame.copyOfRange(4, 10)
                if (frame.size >= 26 && frame.le16(24) == 0 && p.source != macBytesToStr(bssid, 0)) {
                    host.deliverIncoming(ApFrames.authResp(bssid, to, 0, 0))
                }
            } else if (p is AssocRequestPacket) {
                val to = frame.copyOfRange(10, 16)
                val bssid = frame.copyOfRange(4, 10)
                val ok = p.ssid == "Home"
                host.deliverIncoming(ApFrames.assocResp(bssCfg, to, status = if (ok) 0 else 1))
            }
        }
        host.sink.accessPoints[ap.bssid] = ap
        val input = DecloakInput(listOf("Other", "Home"), useDirectedProbe = false, useBroadcastProbe = false, useAuthAssocProbe = true)
        val revealed = DecloakCampaign.run(host, ap, input)
        assertEquals("Home", revealed)
        assertEquals("assoc", ap.decloakMethod)
        assertEquals("Home", ap.ssid)
        assertTrue(host.logs.any { it.contains("assoc accepted") })
    }

    private fun targetAp(): AccessPoint {
        val ssid = "TwinNet".toByteArray()
        val bss = ApFrames.BssConfig(strToMac("aa:bb:cc:dd:ee:10"), ssid, 6, ApFrames.ENC_WPA2_PSK)
        val beacon = ApFrames.buildBeacon(bss, 0)
        val ap = AccessPoint("aa:bb:cc:dd:ee:10")
        ap.ssid = "TwinNet"; ap.ssidBytes = ssid; ap.channel = 6; ap.encryption = "WPA3-SAE-Transition"
        ap.akmSuites = listOf(AKM_PSK, AKM_SAE); ap.akms = listOf("PSK", "SAE"); ap.rsnValid = true; ap.wpa3 = true; ap.transitionMode = true
        ap.rsnIe = GENERIC_RSN_IE; ap.lastBeaconFrame = beacon
        return ap
    }

    @Test fun evilTwinWpa3DowngradeCapturesM2() {
        val ap = targetAp()
        val client = "02:aa:bb:cc:dd:01"
        val clientBytes = strToMac(client)
        val bssid = strToMac(ap.bssid)
        lateinit var host: FakeHost
        var probeResp: ByteArray? = null
        var authResp: ByteArray? = null
        var assocResp: ByteArray? = null
        var m1Frame: ByteArray? = null
        host = FakeHost { frame ->
            if (frame.size < 2) return@FakeHost
            val fc0 = frame[0].toInt() and 0xFF
            when {
                fc0 == 0x50 -> probeResp = frame
                fc0 == 0xB0 && (frame[2].toInt() and 0xFF) != 0 || fc0 == 0xB0 -> {
                    if (authResp == null) authResp = frame
                }
                fc0 == 0x10 -> assocResp = frame
            }
            if (fc0 == 0x08 && frame.size > 40) {
                val p = WlanFramework.parse(frame) as? EapolPacket
                if (p != null && p.msgNum == 1 && m1Frame == null) {
                    m1Frame = frame
                    // Client answers M1 with M2
                    val m1 = p
                    val snonce = ByteArray(32) { (it + 7).toByte() }
                    val mic = ByteArray(16) { (it + 1).toByte() }
                    val m2Eapol = ApFrames.eapolKey(0x010A, 16, 1L, snonce, keyData = GENERIC_RSN_IE, mic = mic)
                    val m2 = ApFrames.dataHeader(true, bssid, clientBytes) + ApFrames.LLC_SNAP_EAPOL + m2Eapol
                    host.deliverIncoming(m2)
                }
            }
        }
        host.sink.accessPoints[ap.bssid] = ap
        val job = EvilTwinCampaign.start(host, ap)
        runBlocking {
            delay(60)
            // probe request from client
            val probeReq = ApFrames.probeReq(bssid, clientBytes, "TwinNet", 6)
            host.deliverIncoming(probeReq)
            // auth request
            val authReqFrame = macHeader(byteArrayOf(0xB0.toByte(), 0x00), bssid, clientBytes, bssid) +
                byteArrayOf(0, 0, 1, 0, 0, 0)
            host.deliverIncoming(authReqFrame)
            // assoc request
            val assocFrame = assocReq(bssid, clientBytes, ap.ssidBytes!!, GENERIC_RSN_IE, 6, true, ap.lastBeaconFrame)
            host.deliverIncoming(assocFrame)
            withTimeout(5_000) { while (probeResp == null || authResp == null || assocResp == null || m1Frame == null || job.isActive) delay(10) }
        }
        assertNotNull(probeResp)
        assertNotNull(authResp)
        assertNotNull(assocResp)
        assertNotNull(m1Frame)
        val pr = WlanFramework.parse(probeResp!!) as? BeaconPacket
        assertEquals("probe_resp", pr?.type); assertEquals("TwinNet", pr?.ssid)
        assertEquals(0, WlanFramework.parse(authResp!!)?.let { (it as? AuthPacket)?.status })
        assertEquals(0, WlanFramework.parse(assocResp!!)?.let { (it as? AssocRespPacket)?.status })
        val m1 = WlanFramework.parse(m1Frame!!) as EapolPacket
        assertEquals(1, m1.msgNum)
        val a = host.sink.getAp(ap.bssid)!!
        assertTrue(a.handshakes.isNotEmpty())
        val hs = a.handshakes[client]!!
        assertTrue(HandshakeValidation.crackablePairs(hs).isNotEmpty())
        assertTrue(host.logs.any { it.contains("EvilTwin captured crackable handshake") })
        assertTrue(host.released)
        host.scope.cancel()
    }

    @Test fun evilTwinRefusesSaeAuthAndAssoc() {
        val ap = targetAp()
        val client = "02:aa:bb:cc:dd:02"
        val clientBytes = strToMac(client)
        val bssid = strToMac(ap.bssid)
        val host = FakeHost()
        host.sink.accessPoints[ap.bssid] = ap
        val authResp = ApFrames.authResp(bssid, clientBytes, AUTH_SAE, 13)
        val ar = WlanFramework.parse(authResp) as AuthPacket
        assertEquals(13, ar.status); assertEquals(AUTH_SAE, ar.algorithm)
        val bssCfg = ApFrames.BssConfig(bssid, ap.ssidBytes!!, 6, ApFrames.ENC_WPA2_PSK)
        val resp = ApFrames.assocResp(bssCfg, clientBytes, status = 53)
        assertEquals(53, (WlanFramework.parse(resp) as AssocRespPacket).status)
        assertTrue(CampaignGating.evilTwin(ap).ok)
        val hidden = AccessPoint(ap.bssid).apply { ssid = null; ssidBytes = null; channel = 6; lastBeaconFrame = ap.lastBeaconFrame; akmSuites = listOf(AKM_SAE); wpa3 = true }
        assertFalse(CampaignGating.evilTwin(hidden).ok)
        val open = AccessPoint(ap.bssid).apply { ssid = "Open"; ssidBytes = "Open".toByteArray(); encryption = "OPEN"; lastBeaconFrame = ap.lastBeaconFrame }
        assertFalse(CampaignGating.evilTwin(open).ok)
        val noBeacon = AccessPoint(ap.bssid).apply { ssid = "X"; ssidBytes = "X".toByteArray(); encryption = "WPA2-PSK-CCMP"; akmSuites = listOf(AKM_PSK); lastBeaconFrame = null }
        assertFalse(CampaignGating.evilTwin(noBeacon).ok)
        assertTrue(CampaignGating.decloak(hidden).ok)
        assertFalse(CampaignGating.decloak(ap).ok)
        host.scope.cancel()
    }
}
