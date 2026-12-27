package li.power.app.wifitandroid

import kotlinx.coroutines.runBlocking
import li.power.app.wifitandroid.campaign.CampaignHost
import li.power.app.wifitandroid.campaign.Campaigns
import li.power.app.wifitandroid.chips.common.WifiDriver
import li.power.app.wifitandroid.core.CampaignGating
import li.power.app.wifitandroid.core.EngineSettings
import li.power.app.wifitandroid.dot11.*
import li.power.app.wifitandroid.model.*
import li.power.app.wifitandroid.ui.*
import li.power.app.wifitandroid.wlan.ApRowView
import li.power.app.wifitandroid.wlan.WlanSink
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class GoalM3Test {
    private fun ap(bssid: String = "aa:bb:cc:dd:ee:ff"): AccessPoint = AccessPoint(bssid).apply {
        ssid = "Test"; ssidBytes = "Test".toByteArray(); channel = 6; encryption = "WPA2-PSK-CCMP"
        akmSuites = listOf(AKM_PSK); rsnValid = true; lastBeaconFrame = ByteArray(64)
    }

    @Test fun campaignGatingMirrorsWifit3() {
        val a = ap()
        assertTrue(CampaignGating.pmkid(a).ok)
        assertTrue(CampaignGating.sae(a).ok.not())
        assertTrue(CampaignGating.autoDeauth(a).ok)
        val hidden = ap().apply { ssid = null; ssidBytes = null }
        assertFalse(CampaignGating.pmkid(hidden).ok)
        val sae = ap().apply { akmSuites = listOf(AKM_SAE); wpa3 = true }
        assertFalse(CampaignGating.pmkid(sae).ok)
        assertTrue(CampaignGating.sae(sae).ok)
        val psk256 = ap().apply { akmSuites = listOf(AKM_PSK_SHA256) }
        assertFalse(CampaignGating.pmkid(psk256).ok)
        val ft = ap().apply { akmSuites = listOf(AKM_FT_PSK) }
        assertFalse(CampaignGating.pmkid(ft).ok)
        val pmf = ap().apply { pmfRequired = true; pmfCapable = true }
        assertFalse(CampaignGating.pmkid(pmf).ok)
        assertTrue(CampaignGating.autoDeauth(pmf).ok)
        val pmfNoBeacon = ap().apply { pmfRequired = true; pmfCapable = true; lastBeaconFrame = null }
        assertFalse(CampaignGating.autoDeauth(pmfNoBeacon).ok)
    }

    @Test fun csaBeaconInsertsEcsaAndCsaAndStripsOldSwitchTags() {
        assertEquals(81, Csa.channelOperatingClass(6))
        assertEquals(115, Csa.channelOperatingClass(36))
        assertEquals(121, Csa.channelOperatingClass(100))
        assertEquals(125, Csa.channelOperatingClass(149))
        assertEquals(6, Csa.csaTargetChannel(1))
        assertEquals(1, Csa.csaTargetChannel(6))
        assertEquals(40, Csa.csaTargetChannel(36))
        assertEquals(36, Csa.csaTargetChannel(40))
        val hdr = ByteArray(36)
        val oldCsa = byteArrayOf(0x25, 0x03, 0x01, 0x0b, 0x00)
        val ssidIe = byteArrayOf(0x00, 0x05) + "Test".toByteArray()
        val beacon = hdr + ssidIe + oldCsa
        val out = Csa.buildCsaBeacon(beacon, 11, 6)
        assertArrayEquals(hdr, out.copyOfRange(0, 36))
        val tags = iterInformationElements(out, 36)
        assertTrue(tags.any { it.tagId == 0 })
        assertTrue(tags.any { it.tagId == 0x25 && it.body[1].toInt() == 11 })
        assertTrue(tags.any { it.tagId == 0x3C && it.body[2].toInt() == 11 && it.body[1].toInt() == 81 })
        assertTrue(tags.any { it.tagId == 0x3E })
        val crossBand = Csa.buildCsaBeacon(beacon, 36, 6)
        val tags2 = iterInformationElements(crossBand, 36)
        assertFalse(tags2.any { it.tagId == 0x25 })
        assertTrue(tags2.any { it.tagId == 0x3C && it.body[1].toInt() == 115 })
    }

    @Test fun scanFilteringMultiChannelNicknameHideSilencedAndSort() {
        fun row(bssid: String, ssid: String, ch: Int, sig: Int, enc: EncryptionType, type: String = enc.label) = ApRowView(
            bssid, ssid, false, null, ch, channelFrequency(ch), frequencyBand(ch), sig, 5, 0.0, 2,
            type, enc, emptyList(), false, null, false, null, "", false, false, false, false, 0.0, "disabled", 0
        )
        val rows = listOf(
            row("aa:00:00:00:00:01", "Alpha", 1, -70, EncryptionType.WPA2),
            row("aa:00:00:00:00:02", "Beta", 6, -50, EncryptionType.WPA2),
            row("aa:00:00:00:00:03", "Gamma", 36, -60, EncryptionType.WPA3),
            row("aa:00:00:00:00:04", "Hidden", 11, -80, EncryptionType.OPEN)
        )
        val f = ScanFilterState(channels = setOf(1, 6), sortBy = SortColumn.SIGNAL, ascending = false)
        val out = ScanFiltering.apply(rows, f, EngineSettings())
        assertEquals(listOf("Beta", "Alpha"), out.map { it.ssid })
        val nickOut = ScanFiltering.apply(rows, ScanFilterState(text = "office"), EngineSettings(nicknames = mapOf("aa:00:00:00:00:03" to "OfficeAP")))
        assertEquals(listOf("Gamma"), nickOut.map { it.ssid })
        val silOut = ScanFiltering.apply(rows, ScanFilterState(), EngineSettings(hideSilenced = true, silenced = setOf("aa:00:00:00:00:02")))
        assertFalse(silOut.any { it.bssid == "aa:00:00:00:00:02" })
        val band5 = ScanFiltering.apply(rows, ScanFilterState(band = BandFilter.BAND_5), EngineSettings())
        assertEquals(listOf("aa:00:00:00:00:03"), band5.map { it.bssid })
        val encOut = ScanFiltering.apply(rows, ScanFilterState(encryption = EncryptionFilter.WPA3), EngineSettings())
        assertEquals(listOf("Gamma"), encOut.map { it.ssid })
        val sortSsid = ScanFiltering.apply(rows, ScanFilterState(sortBy = SortColumn.SSID, ascending = true), EngineSettings())
        assertEquals(listOf("Alpha", "Beta", "Gamma", "Hidden"), sortSsid.map { it.ssid })
        // default is now Channel ascending with a stable BSSID tie-break
        assertEquals(SortColumn.CHANNEL, ScanFilterState().sortBy)
        assertTrue(ScanFilterState().ascending)
        val defaultOut = ScanFiltering.apply(rows, ScanFilterState(), EngineSettings())
        assertEquals(listOf(1, 6, 11, 36), defaultOut.map { it.channel })
    }

    @Test fun sinkEvictsStaleApsAndClientsAndTracksPerApAndProbedSsids() {
        val sink = WlanSink()
        fun beacon(ch: Int) = BeaconPacket("aa:bb:cc:dd:ee:ff", "aa:bb:cc:dd:ee:ff", "ff:ff:ff:ff:ff:ff", false, false, -50,
            ByteArray(0), "Test", "Test".toByteArray(), parseElements(byteArrayOf(0, 1, 0x41, 1, 1, 0x82.toByte(), 3, 1, ch.toByte(), 48, 0x14, 1, 0, 0, 0x0f, 0xac.toByte(), 4, 1, 0, 0, 0x0f, 0xac.toByte(), 4, 1, 0, 0, 0x0f, 0xac.toByte(), 2, 0, 0), true), "beacon")
        sink.update(beacon(6), 6, 1000.0)
        assertFalse(sink.snapshotRows().first().stale)
        // gray only after the AP's channel has been scanned 3 times without hearing it
        repeat(2) { sink.onChannelScanStart(6); sink.onChannelScanEnd(6) }
        assertFalse(sink.snapshotRows().first().stale)
        sink.onChannelScanStart(6); sink.onChannelScanEnd(6)
        assertTrue(sink.snapshotRows().first().stale)
        // hearing a beacon resets the missed-scan counter
        sink.update(beacon(6), 6, 1000.5)
        assertFalse(sink.snapshotRows().first().stale)
        val probe = ProbeReqPacket("ff:ff:ff:ff:ff:ff", "02:11:22:33:44:55", "ff:ff:ff:ff:ff:ff", false, false, -40,
            ByteArray(24), "TestSSID", "TestSSID".toByteArray())
        sink.update(probe, 6, 1001.0)
        assertTrue(sink.probedSsids.contains("TestSSID"))
        // add client via assoc req
        val assoc = AssocRequestPacket("aa:bb:cc:dd:ee:ff", "02:11:22:33:44:55", "aa:bb:cc:dd:ee:ff", true, false, -45,
            ByteArray(28), "Test", "Test".toByteArray(), AKM_PSK, "assoc_req")
        sink.update(assoc, 6, 1002.0)
        assertEquals(1, sink.clientsForAp("aa:bb:cc:dd:ee:ff").size)
        assertNotNull(sink.clientsForAp("aa:bb:cc:dd:ee:ff")[0].vendor)
        // evict AP after 30s
        assertEquals(2, sink.evictStale(1035.0, 30.0, 60.0))
        assertNull(sink.getAp("aa:bb:cc:dd:ee:ff"))
        assertTrue(sink.clientsForAp("aa:bb:cc:dd:ee:ff").isEmpty())
    }

    private class FakeHost : CampaignHost {
        override val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Unconfined)
        override val sink = WlanSink()
        override val driverOrNull: WifiDriver? = null
        override val stopFlag = AtomicBoolean(false)
        val logs = ArrayList<String>()
        val sent = ArrayList<ByteArray>()
        var leased: Int? = null
        var released = false
        val ackMap = HashMap<String, Int>()
        override fun log(line: String) { logs.add(line) }
        override fun addFrameObserver(cb: (Packet) -> Unit) = AutoCloseable { }
        override suspend fun acquireChannel(channel: Int) { leased = channel }
        override fun releaseChannel() { released = true }
        override fun sendFrame(frame: ByteArray) {
            sent.add(frame)
            val ra = if (frame.size >= 16) macBytesToStr(frame, 4).let { ra -> // fake: ACK the transmitter addr2
                macBytesToStr(frame, 10)
            } else ""
            ackMap[ra] = (ackMap[ra] ?: 0) + 1
        }
        override fun registerOwnMac(mac: String) {}
        override fun unregisterOwnMac(mac: String) {}
        override fun setCampaignStatus(name: String?, label: String, running: Boolean) {}
        override fun ackCountFor(mac: ByteArray): Int = ackMap[macBytesToStr(mac)] ?: 0
    }

    @Test fun deauthClientPacingAndAckTally() = runBlocking {
        val host = FakeHost()
        val target = ap("aa:bb:cc:dd:ee:ff")
        Campaigns.runDeauthClient(host, target, "02:11:22:33:44:55")
        assertEquals(6, host.leased)
        assertTrue(host.released)
        assertEquals(20, host.sent.size) // 10 rounds × 2 directions
        assertTrue(host.logs.any { it.contains("sent 20 deauths") })
        assertTrue(host.logs.any { it.contains("20/20 ACKs") })
    }

    @Test fun deauthBroadcastSendsTwentyFrames() = runBlocking {
        val host = FakeHost()
        val target = ap("aa:bb:cc:dd:ee:ff")
        Campaigns.runDeauthBroadcast(host, target)
        assertEquals(20, host.sent.size)
        assertTrue(host.logs.any { it.contains("sent 20 broadcast deauths") })
        assertEquals(6, host.leased)
    }
}
