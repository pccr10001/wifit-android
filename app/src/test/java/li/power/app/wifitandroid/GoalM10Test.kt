package li.power.app.wifitandroid

import kotlinx.coroutines.*
import li.power.app.wifitandroid.campaign.*
import li.power.app.wifitandroid.chips.common.WifiDriver
import li.power.app.wifitandroid.crack.WepCrypto
import li.power.app.wifitandroid.dot11.*
import li.power.app.wifitandroid.dot11.wsc.*
import li.power.app.wifitandroid.model.AccessPoint
import li.power.app.wifitandroid.wlan.WlanSink
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

class GoalM10Test {
    // ---- WPS PIN first-half checksum fix ----
    @Test fun wpsFirstHalfSweepProbesAreChecksumValid() {
        assertEquals("00000000", WpsPins.fullPin("0000", "000"))
        assertEquals("12345670", WpsPins.fullPin("1234", "567"))
        for (first in 0..9999) {
            val pin = WpsCampaigns.firstHalfProbePin(first)
            assertEquals(8, pin.length)
            assertEquals("%04d".format(first), pin.take(4))
            assertTrue("checksum invalid for $pin", WscCrypto.pinIsValid(pin))
            assertEquals(WpsPins.fullPin("%04d".format(first), "000"), pin)
        }
    }

    // ---- PixieDust RALINK / RTL819X ----
    @Test fun wpsPrngMatchesPythonVectors() {
        val nonce = hexToBytes("12d0569430fd13d35752ab38c5454bce")
        val pairs = WpsPrng.ralinkRecoverPairs(nonce)!!
        assertEquals(2, pairs.size)
        assertEquals("42d45ffa090dbc265fae119c7361586f", pairs[0].first.hex())
        assertEquals("c5303906f98881a99c388da8d5d9e438", pairs[0].second.hex())
        assertEquals("1ea40bdbf44c85835dfcf5bb9a638d83", pairs[1].first.hex())
        assertEquals("a37e0832d9f84a7ae4ad499bfcbe6a32", pairs[1].second.hex())
        assertEquals("6b8b4567327b23c6643c986966334873", WpsPrng.glibcNonce(1).hex())
        assertEquals("752115c861bc3b1f2a1f26a272d59cd1", WpsPrng.glibcNonce(123456789).hex())
        assertEquals("10b7f5272556150a03e5978e30f77714", WpsPrng.glibcNonce(1700000000).hex())
        assertEquals("5605ef5f625ee4130a6173402a23d579", WpsPrng.glibcNonce(2500000000L).hex())
        assertEquals(1700000000L, WpsPrng.findGlibcNonceSeed(hexToBytes("10b7f5272556150a03e5978e30f77714"), 1700000000L, 1699999990L))
        assertNull(WpsPrng.findGlibcNonceSeed(hexToBytes("10b7f5272556150a03e5978e30f77714"), 1700000010L, 1700000001L))
        assertNull(WpsPrng.ralinkRecoverPairs(ByteArray(3)))
    }

    private fun bundle(authkey: ByteArray, pke: ByteArray, pkr: ByteArray, nonce: ByteArray, s1: ByteArray, s2: ByteArray, pin: String): PixieBundle {
        val (psk1, psk2) = WscCrypto.derivePsk(authkey, pin)
        return PixieBundle(pke, pkr,
            WscCrypto.eOrRHash(authkey, s1, psk1, pke, pkr),
            WscCrypto.eOrRHash(authkey, s2, psk2, pke, pkr), nonce, authkey)
    }

    @Test fun pixieRecoversRalinkAndRtl819xAndFirstHalf() {
        val authkey = ByteArray(32) { it.toByte() }
        val pke = ByteArray(192) { ((it * 7 + 1) and 0xFF).toByte() }
        val pkr = ByteArray(192) { ((it * 11 + 3) and 0xFF).toByte() }
        assertTrue(Pixie.DEFAULT_MODES.containsAll(listOf("null", "static", "ralink", "rtl819x")))

        // RALINK: nonce from state 0x12345678, backward secret pair, PIN 00000000
        val rNonce = hexToBytes("12d0569430fd13d35752ab38c5454bce")
        val rPairs = WpsPrng.ralinkRecoverPairs(rNonce)!!
        val rBundle = bundle(authkey, pke, pkr, rNonce, rPairs[0].first, rPairs[0].second, "00000000")
        val r = Pixie.recoverPin(rBundle, listOf("ralink"))
        assertTrue(r.found); assertEquals("00000000", r.pin); assertEquals("ralink", r.mode)

        // RTL819X: nonce seeded with glibc seed 1700000000; E-S1 seed=seed, E-S2 seed=seed+1
        val seed = 1700000000L
        val gNonce = WpsPrng.glibcNonce(seed)
        val gS1 = WpsPrng.glibcNonce(seed)
        val gS2 = WpsPrng.glibcNonce(seed + 1)
        val gBundle = bundle(authkey, pke, pkr, gNonce, gS1, gS2, "00000000")
        val g = Pixie.recoverPin(gBundle, listOf("rtl819x"), rtlWindow = Pair(seed, seed))
        assertTrue(g.found); assertEquals("00000000", g.pin); assertEquals("rtl819x", g.mode)

        // RTL819X partial: E-S2 seed out of range -> first half returned for online completion
        val wrongS2 = WpsPrng.glibcNonce(seed + 100)
        val partial = Pixie.recoverPin(bundle(authkey, pke, pkr, gNonce, gS1, wrongS2, "00000000"), listOf("rtl819x"), rtlWindow = Pair(seed, seed))
        assertFalse(partial.found)
        assertNull(partial.pin)
        assertEquals("0000", partial.firstHalf)
        assertEquals("rtl819x", partial.mode)

        // default modes still finds null/static first
        val zero = ByteArray(16)
        val nBundle = bundle(authkey, pke, pkr, gNonce, zero, zero, "12345670")
        val n = Pixie.recoverPin(nBundle)
        assertTrue(n.found); assertEquals("12345670", n.pin); assertEquals("null", n.mode)
    }

    // ---- EvilTwin PMF punting ----
    private fun pmfAp(required: Boolean, capable: Boolean = true): AccessPoint {
        val ssid = "TwinPMF".toByteArray()
        val bss = ApFrames.BssConfig(strToMac("aa:bb:cc:dd:ee:10"), ssid, 6, ApFrames.ENC_WPA2_PSK)
        val beacon = ApFrames.buildBeacon(bss, 0)
        val ap = AccessPoint("aa:bb:cc:dd:ee:10")
        ap.ssid = "TwinPMF"; ap.ssidBytes = ssid; ap.channel = 6; ap.encryption = "WPA3-SAE-Transition"
        ap.akmSuites = listOf(AKM_PSK, AKM_SAE); ap.rsnValid = true; ap.wpa3 = true; ap.transitionMode = true
        ap.pmfCapable = capable; ap.pmfRequired = required
        ap.rsnIe = GENERIC_RSN_IE; ap.lastBeaconFrame = beacon
        return ap
    }

    @Test fun evilTwinDefaultPuntModesMatchWifit3PmfRules() {
        val req = pmfAp(true, true)
        val reqModes = EvilTwinPunter.defaultPuntModes(req)
        assertFalse(reqModes.deauth); assertTrue(reqModes.csa); assertFalse(reqModes.btm)
        val inv = pmfAp(true, false)
        val invModes = EvilTwinPunter.defaultPuntModes(inv)
        assertFalse(invModes.deauth); assertTrue(invModes.csa); assertFalse(invModes.btm)
        val openPmf = pmfAp(false, true)
        val allModes = EvilTwinPunter.defaultPuntModes(openPmf)
        assertTrue(allModes.deauth); assertTrue(allModes.csa); assertTrue(allModes.btm)
        val none = pmfAp(false, false)
        assertTrue(EvilTwinPunter.defaultPuntModes(none).deauth)

        val opts = EvilTwinPunter.defaultOptions(req)
        val frames = EvilTwinPunter.framesFor(req, opts, req.lastBeaconFrame!!, listOf("02:11:22:33:44:55"))
        assertTrue(frames.isNotEmpty())
        assertTrue(frames.all { it[0].toInt() and 0xF0 == 0x80 })
        assertTrue(frames.any { f -> iterInformationElements(f, 36).any { it.tagId == 0x25 || it.tagId == 0x3C } })
        val optsAll = EvilTwinPunter.defaultOptions(openPmf)
        val framesAll = EvilTwinPunter.framesFor(openPmf, optsAll, openPmf.lastBeaconFrame!!, listOf("02:11:22:33:44:55"))
        assertEquals(3, framesAll.size)
        assertTrue(framesAll.any { it[0].toInt() and 0xF0 == 0xC0 }) // deauth
        assertTrue(framesAll.any { it[0].toInt() and 0xF0 == 0x80 && iterInformationElements(it, 36).any { ie -> ie.tagId == 0x25 || ie.tagId == 0x3C } }) // CSA
        assertTrue(framesAll.any { it[0].toInt() and 0xF0 == 0xD0 }) // BTM action
    }

    @Test fun evilTwinPmfRequiredSendsOnlyCsaPunterFrames() = runBlocking {
        val ap = pmfAp(true, true)
        val host = FakeEvilHost()
        host.sink.accessPoints[ap.bssid] = ap
        val opts = EvilTwinPunter.defaultOptions(ap, puntPeriodMs = 80L, maxRunMs = 350L)
        val job = EvilTwinCampaign.start(host, ap, opts)
        withTimeout(3_000) { job.join() }
        val frames = host.sent
        val csa = frames.count { f -> f.size >= 2 && (f[0].toInt() and 0xF0) == 0x80 && iterInformationElements(f, 36).any { it.tagId == 0x25 || it.tagId == 0x3C } }
        val deauth = frames.count { f -> f.size >= 2 && (f[0].toInt() and 0xF0) == 0xC0 }
        val btm = frames.count { f -> f.size >= 2 && (f[0].toInt() and 0xF0) == 0xD0 }
        assertTrue("expected CSA frames sent under PMF, got $csa", csa > 0)
        assertEquals(0, deauth)
        assertEquals(0, btm)
        assertTrue(host.logs.any { it.contains("CSA-only punter") })
        assertTrue(host.released)
        host.scope.cancel()
    }

    private class FakeEvilHost : CampaignHost {
        override val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        override val sink = WlanSink()
        override val driverOrNull: WifiDriver? = null
        override val stopFlag = AtomicBoolean(false)
        val logs = ArrayList<String>()
        val sent = CopyOnWriteArrayList<ByteArray>()
        val observers = CopyOnWriteArrayList<(Packet) -> Unit>()
        var released = false
        override fun log(line: String) { logs.add(line) }
        override fun addFrameObserver(cb: (Packet) -> Unit): AutoCloseable { observers.add(cb); return AutoCloseable { observers.remove(cb) } }
        override suspend fun acquireChannel(channel: Int) {}
        override fun releaseChannel() { released = true }
        override fun sendFrame(frame: ByteArray) { sent.add(frame) }
        override fun registerOwnMac(mac: String) {}
        override fun unregisterOwnMac(mac: String) {}
        override fun setCampaignStatus(name: String?, label: String, running: Boolean) {}
    }

    // ---- WEP ChopChop IP seed reconstruction + multi-seed retry ----
    private fun xorBytes(a: ByteArray, b: ByteArray): ByteArray = ByteArray(minOf(a.size, b.size)) { (a[it].toInt() xor b[it].toInt()).toByte() }
    private fun withIcv(data: ByteArray): ByteArray = data + WepCrypto.icv(data)

    @Test fun chopChopRecoversKnownArpAndIpSeedsFromWalls() = runBlocking {
        val ks = ByteArray(64) { ((it * 37 + 11) and 0xFF).toByte() }

        // ARP seed: full 40-byte cipher (ARP request 36B + ICV), chop to floor 8
        val arpPlainData = WepCrypto.arpRequestPlaintext(strToMac("02:11:22:33:44:55"), byteArrayOf(192.toByte(), 168.toByte(), 1, 123), byteArrayOf(192.toByte(), 168.toByte(), 1, 1))
        val arpData = withIcv(arpPlainData)
        val arpCipher = xorBytes(arpData, ks)
        val arpProbe: suspend (ByteArray) -> Int? = { body ->
            if (body.size <= 8) null else ((body.last().toInt() and 0xFF) xor (ks[body.size - 1].toInt() and 0xFF))
        }
        val arpRes = WepCrypto.chopWithProbe(arpCipher, arpProbe)
        assertTrue(arpRes is WepCrypto.ChopResult.Recovered)
        val arpKs = (arpRes as WepCrypto.ChopResult.Recovered).keystream
        assertArrayEquals(ks.copyOfRange(0, arpCipher.size), arpKs)
        assertArrayEquals(arpPlainData, xorBytes(arpCipher, arpKs).copyOfRange(0, arpPlainData.size))

        // IP seed: SNAP + IPv4 header (vihl 0x45, tos 0, total length = cipherLen-12) + 10B payload
        val payload = ByteArray(10) { (0xA0 + it).toByte() }
        val totalLen = 20 + payload.size
        val ipHeader = ByteArray(20).also {
            it[0] = 0x45; it[1] = 0x00; it[2] = ((totalLen ushr 8) and 0xFF).toByte(); it[3] = (totalLen and 0xFF).toByte()
            for (i in 4 until 20) it[i] = (0x30 + i).toByte()
        }
        val ipPlainData = hexToBytes("aaaa030000000800") + ipHeader + payload
        val ipData = withIcv(ipPlainData)
        assertEquals(totalLen, ipData.size - 12)
        val ipCipher = xorBytes(ipData, ks)
        val ipProbe: suspend (ByteArray) -> Int? = { body ->
            if (body.size <= 12) null else ((body.last().toInt() and 0xFF) xor (ks[body.size - 1].toInt() and 0xFF))
        }
        val ipRes = WepCrypto.chopWithProbe(ipCipher, ipProbe)
        assertTrue("expected IP head reconstruction, got $ipRes", ipRes is WepCrypto.ChopResult.Recovered)
        val ipKs = (ipRes as WepCrypto.ChopResult.Recovered).keystream
        assertArrayEquals(ks.copyOfRange(0, ipCipher.size), ipKs)

        // direct recoverChopHead failure when ICV corrupted
        assertNull(WepCrypto.recoverChopHead(arpCipher.copyOf().also { it[5] = (it[5].toInt() xor 0x55).toByte() }, emptyMap(), arpCipher.size, null))

        // ARP wall at 17 B (one unknown sender-MAC byte): brute boundary keystream byte via probe callback
        val boundaryProbe: suspend (ByteArray) -> Int? = { body ->
            if (body.size <= 17) null else ((body.last().toInt() and 0xFF) xor (ks[body.size - 1].toInt() and 0xFF))
        }
        val boundaryRes = WepCrypto.chopWithProbe(arpCipher, boundaryProbe, { false }) { _, p ->
            assertEquals(16, p)
            ks[16].toInt() and 0xFF
        }
        assertTrue(boundaryRes is WepCrypto.ChopResult.Recovered)
        assertArrayEquals(ks.copyOfRange(0, arpCipher.size), (boundaryRes as WepCrypto.ChopResult.Recovered).keystream)
    }

    private fun broadcastWepFrame(iv: ByteArray, cipher: ByteArray): ByteArray {
        val bssid = strToMac("aa:bb:cc:dd:ee:ff")
        val our = strToMac("02:11:22:33:44:55")
        val bc = ByteArray(6) { 0xFF.toByte() }
        return macHeader(byteArrayOf(0x08, 0x41), bssid, our, bc) + iv + byteArrayOf(0) + cipher
    }

    @Test fun chopChopRetriesNextSeedWhenFirstFails() = runBlocking {
        val ks1 = ByteArray(64) { ((it * 13 + 5) and 0xFF).toByte() }
        val ks2 = ByteArray(64) { ((it * 29 + 7) and 0xFF).toByte() }
        val data = withIcv(WepCrypto.arpRequestPlaintext(strToMac("02:11:22:33:44:55"), byteArrayOf(192.toByte(), 168.toByte(), 1, 123), byteArrayOf(192.toByte(), 168.toByte(), 1, 1)))
        val goodCipher = xorBytes(data, ks2)
        val badCipher = ByteArray(goodCipher.size) { (goodCipher[it].toInt() xor 0x33).toByte() }
        val seeds = WepCampaigns.chopSeedCandidates(listOf(
            broadcastWepFrame(byteArrayOf(1, 2, 3), badCipher),
            broadcastWepFrame(byteArrayOf(4, 5, 6), goodCipher)
        ))
        assertEquals(2, seeds.size)
        assertEquals("040506", seeds[0].iv.hex()) // newest seed tried first
        val failedSeeds = ArrayList<String>()
        val winner = WepCampaigns.recoverChopSeeds(
            seeds,
            shouldStop = { false },
            probeFor = { seed, body ->
                if (seed.iv[0].toInt() == 4) {
                    if (body.size <= 8) null else ((body.last().toInt() and 0xFF) xor (ks2[body.size - 1].toInt() and 0xFF))
                } else null // first seed yields no relay (wall at full length -> failed)
            },
            onOutcome = { seed, res -> if (res !is WepCrypto.ChopResult.Recovered) failedSeeds.add(seed.iv.hex()) }
        )
        assertNotNull(winner)
        assertEquals("040506", winner!!.first.iv.hex())
        assertArrayEquals(ks2.copyOfRange(0, goodCipher.size), winner.second)
        // failed newest seed first, then older good seed wins
        assertTrue(failedSeeds.isEmpty())
        val winner2 = WepCampaigns.recoverChopSeeds(
            listOf(seeds[0]),
            shouldStop = { false },
            probeFor = { _, _ -> null }
        )
        assertNull(winner2)
    }
}
