package li.power.app.wifitandroid

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import li.power.app.wifitandroid.campaign.CampaignHost
import li.power.app.wifitandroid.campaign.WepCampaigns
import li.power.app.wifitandroid.chips.common.WifiDriver
import li.power.app.wifitandroid.crack.WepCrypto
import li.power.app.wifitandroid.dot11.*
import li.power.app.wifitandroid.model.AccessPoint
import li.power.app.wifitandroid.wlan.WepStore
import li.power.app.wifitandroid.wlan.WlanSink
import org.junit.Assert.*
import org.junit.Test
import java.util.Random
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

class WepTest {
    @Test fun rc4KnownVectorAndChopFixup() {
        val ks = WepCrypto.rc4Keystream("Key".toByteArray(), 9)
        assertEquals("eb9f7781b734ca72a7", ks.hex())
        val rnd = Random(7)
        val stream = ByteArray(64).also { rnd.nextBytes(it) }
        val plain = ByteArray(40) { (it * 7 + 3).toByte() }
        val cipher = WepCrypto.wepEncrypt(stream, plain)
        val fullPlain = plain + WepCrypto.icv(plain)
        val trueLast = fullPlain.last().toInt() and 0xFF
        val chopped = WepCrypto.chopLastByteAndFixup(cipher, trueLast)
        assertEquals(cipher.size - 1, chopped.size)
        val plain2 = ByteArray(chopped.size) { (chopped[it].toInt() xor stream[it].toInt()).toByte() }
        assertEquals(WepCrypto.CRC32_RESIDUE, WepCrypto.crc32(plain2))
        // wrong guess should not yield valid ICV
        val wrong = WepCrypto.chopLastByteAndFixup(cipher, (trueLast + 1) and 0xFF)
        val plainW = ByteArray(wrong.size) { (wrong[it].toInt() xor stream[it].toInt()).toByte() }
        assertNotEquals(WepCrypto.CRC32_RESIDUE, WepCrypto.crc32(plainW))
        val forged = WepCrypto.forgeArpRequest(stream, ByteArray(6) { 1 }, byteArrayOf(192.toByte(), 168.toByte(), 1, 2), byteArrayOf(192.toByte(), 168.toByte(), 1, 1))
        assertEquals(40, forged.size)
        val dec = ByteArray(40) { (forged[it].toInt() xor stream[it].toInt()).toByte() }
        assertTrue(dec.copyOfRange(0, 16).contentEquals(WepCrypto.ARP_REQUEST_PLAINTEXT))
    }

    @Test fun ptwRecoversFiveByteKeyFromSyntheticIvs() {
        val key = "abcde".toByteArray()
        val rnd = Random(42)
        val cracker = WepCrypto.PtwCracker(readyThreshold = 40000)
        val seen = HashSet<Int>()
        var count = 0
        while (count < 40000) {
            val ivVal = rnd.nextInt(0x1000000)
            if (!seen.add(ivVal)) continue
            val iv = byteArrayOf((ivVal and 0xFF).toByte(), ((ivVal ushr 8) and 0xFF).toByte(), ((ivVal ushr 16) and 0xFF).toByte())
            val ks = WepCrypto.rc4Keystream(iv + key, 16)
            cracker.feed(iv, ks)
            count++
        }
        assertTrue(cracker.sampleCount >= 40000)
        val recovered = cracker.recover()
        assertNotNull("PTW did not recover key from ${cracker.sampleCount} samples", recovered)
        assertArrayEquals(key, recovered)
    }

    @Test fun wepStoreCollectsIvsArpCandidatesAndCrackSamples() {
        val store = WepStore()
        val bssid = "aa:bb:cc:dd:ee:ff"
        val raw = ByteArray(68)
        val pkt = WepDataPacket(bssid, "02:11:22:33:44:55", "ff:ff:ff:ff:ff:ff", true, false, -45, raw,
            byteArrayOf(1, 2, 3), ByteArray(16) { (it + 1).toByte() })
        store.observe(bssid, pkt)
        assertEquals(1, store.uniqueCount(bssid))
        assertEquals(1, store.arpCandidates(bssid).size)
        assertEquals(1, store.chopCandidates(bssid).size)
        assertEquals(1, store.crackSampleCount(bssid))
        assertEquals(1, store.samples(bssid).size)
        // duplicate IV doesn't add sample
        store.observe(bssid, pkt)
        assertEquals(1, store.crackSampleCount(bssid))
        assertEquals(1, store.uniqueCount(bssid))
        val forged = ByteArray(68) { 0x55 }
        store.addArpCandidate(bssid, forged)
        assertEquals(3, store.arpCandidates(bssid).size)
        store.remove(bssid)
        assertEquals(0, store.uniqueCount(bssid))
    }

    private class FakeDriver : WifiDriver {
        override val chipset = "TEST"
        override val supportedChannels = (1..14).toList()
        override val macAddress: String? = null
        override val supports5G = false
        override fun setFrameSink(cb: (Packet) -> Unit) {}
        override fun setDisconnectListener(cb: (Throwable) -> Unit) {}
        override fun connect(progress: (Float, String) -> Unit) {}
        override fun setChannel(channel: Int, scan: Boolean) {}
        override fun injectFrame(frame: ByteArray) {}
        override fun enableActiveMonitor(mac: ByteArray, bssid: ByteArray?): ByteArray = mac
        override fun exitActiveMonitor() {}
        override fun close() {}
    }

    @Test fun arpReplayAuthorizesAndInjects() = runBlocking {
        val ap = AccessPoint("aa:bb:cc:dd:ee:ff").apply {
            ssid = "WepNet"; ssidBytes = "WepNet".toByteArray(); channel = 6; encryption = "WEP"
            lastBeaconFrame = ByteArray(0)
        }
        val raw = ByteArray(68) { (it and 0xFF).toByte() }
        raw[0] = 0x08; raw[1] = 0x42; raw[4] = 0xAA.toByte() // FromDS protected broadcast
        val host = object : CampaignHost {
            override val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            override val sink = WlanSink().also { it.wepStore.addArpCandidate("aa:bb:cc:dd:ee:ff", raw) }
            override val driverOrNull: WifiDriver = FakeDriver()
            override val stopFlag = AtomicBoolean(false)
            val logs = ArrayList<String>()
            val observers = CopyOnWriteArrayList<(Packet) -> Unit>()
            var sent = 0
            override fun log(line: String) { logs.add(line) }
            override fun addFrameObserver(cb: (Packet) -> Unit): AutoCloseable { observers.add(cb); return AutoCloseable { observers.remove(cb) } }
            override suspend fun acquireChannel(channel: Int) {}
            override fun releaseChannel() {}
            override fun sendFrame(frame: ByteArray) {
                sent++
                val fc0 = frame[0].toInt() and 0xFF
                if (fc0 == 0xB0) { // AuthReq -> reply AuthResp status 0
                    val bssid = frame.copyOfRange(4, 10); val sta = frame.copyOfRange(10, 16)
                    val resp = macHeader(byteArrayOf(0xB0.toByte(), 0x00), sta, bssid, bssid) + byteArrayOf(0, 0, 2, 0, 0, 0)
                    WlanFrameParser.parse80211Frame(resp, -40)?.let { p -> for (cb in observers) cb(p) }
                } else if (fc0 == 0x00) { // AssocReq -> AssocResp status 0
                    val bssid = frame.copyOfRange(4, 10); val sta = frame.copyOfRange(10, 16)
                    val resp = macHeader(byteArrayOf(0x10, 0x00), sta, bssid, bssid) + byteArrayOf(0, 0, 0, 0, 1, 0)
                    WlanFrameParser.parse80211Frame(resp, -40)?.let { p -> for (cb in observers) cb(p) }
                } else if (sent > 5) stopFlag.set(true)
            }
            override fun registerOwnMac(mac: String) {}
            override fun unregisterOwnMac(mac: String) {}
            override fun setCampaignStatus(name: String?, label: String, running: Boolean) {}
        }
        WepCampaigns.runArpReplay(host, ap)
        assertTrue(host.logs.any { it.contains("replay started") })
        assertTrue(host.sent > 5)
    }
}
