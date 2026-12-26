package li.power.app.wifitandroid

import li.power.app.wifitandroid.core.*
import li.power.app.wifitandroid.dot11.*
import li.power.app.wifitandroid.persist.SessionState
import li.power.app.wifitandroid.persist.SessionStateCodec
import li.power.app.wifitandroid.wlan.WlanSink
import org.junit.Assert.*
import org.junit.Test

class GoalM7Test {
    @Test fun channelPlanSplitsDisjointAndCoversUnion() {
        val channels = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11)
        val a = ChannelPlan.assign(channels, 0, 3)
        val b = ChannelPlan.assign(channels, 1, 3)
        val c = ChannelPlan.assign(channels, 2, 3)
        assertEquals(channels.toSet(), (a + b + c).toSet())
        assertEquals(11, (a + b + c).size)
        assertTrue(a.intersect(b.toSet()).isEmpty())
        assertTrue(b.intersect(c.toSet()).isEmpty())
        assertEquals(listOf(6), ChannelPlan.assign(channels, 5, 8))
        assertEquals(channels, ChannelPlan.assign(channels, 0, 1))
        // a card with no slice (more cards than channels) falls back to the whole plan
        assertEquals(channels, ChannelPlan.assign(channels, 11, 12))
        assertTrue(ChannelPlan.assign(emptyList(), 0, 3).isEmpty())
    }

    @Test fun frameDeduperDropsDuplicatesWithinWindowAndKeepsLaterFrames() {
        val d = FrameDeduper(windowMs = 75)
        assertFalse(d.isDuplicate("beacon|aabb", "cardA", 1000))
        assertTrue(d.isDuplicate("beacon|aabb", "cardB", 1002)) // same frame heard by second card
        assertTrue(d.isDuplicate("beacon|aabb", "cardA", 1074)) // boundary still inside 75ms
        assertFalse(d.isDuplicate("beacon|aabb", "cardA", 1076)) // window elapsed: fresh
        assertFalse(d.isDuplicate("beacon|ccdd", "cardA", 1077)) // different frame
        assertEquals(2, d.size())
        d.clear()
        assertEquals(0, d.size())
        assertFalse(FrameDeduper(windowMs = 0).isDuplicate("x", "a", 0))
        assertFalse(FrameDeduper(windowMs = 0).isDuplicate("x", "a", 0))
    }

    @Test fun signalMergerKeepsStrongestCardAndSmoothsPerCard() {
        val m = CardSignalMerger(windowSize = 4)
        assertEquals(-70, m.observe("a", -70))
        assertEquals(-45, m.observe("b", -45))
        assertEquals(-45, m.observe("a", -80)) // a sm(new)=-75, b still strongest -45
        assertEquals(mapOf("a" to -75, "b" to -45), m.byCard())
        assertEquals(-45, m.merged())
        // b drops weak: avg of -45 and -85 = -65; a is -75, so merged -65
        assertEquals(-65, m.observe("b", -85))
        m.removeCard("b")
        assertEquals(-75, m.merged())
        assertNull(m.merged()?.takeIf { false })
        assertNull(CardSignalMerger().merged())
    }

    @Test fun txCardResolutionPrefersConfiguredThenPrimaryThenAny() {
        val available = listOf("usb:1", "usb:2", "usb:3")
        assertEquals("usb:2", TxCard.resolve("usb:2", "usb:1", available))
        assertEquals("usb:1", TxCard.resolve("usb:gone", "usb:1", available))
        assertEquals("usb:1", TxCard.resolve(null, "usb:1", available))
        assertEquals("usb:1", TxCard.resolve(null, null, available))
        assertNull(TxCard.resolve("usb:2", "usb:1", emptyList()))
    }

    @Test fun sinkDedupesMultiCardBeaconsAndMergesStrongestRssi() {
        val sink = WlanSink()
        val bssidBytes = strToMac("aa:bb:cc:dd:ee:20")
        val raw = ApFrames.buildBeacon(ApFrames.BssConfig(bssidBytes, "Multi".toByteArray(), 6, ApFrames.ENC_WPA2_PSK), 1000)
        val weak = WlanFrameParser.parse80211Frame(raw, -70) as BeaconPacket
        val strong = WlanFrameParser.parse80211Frame(raw, -45) as BeaconPacket
        sink.update(weak, 6, 1000.0, "cardA")
        sink.update(strong, 6, 1000.02, "cardB")
        val ap = sink.getAp("aa:bb:cc:dd:ee:20")!!
        assertEquals(1, ap.beacons)
        assertEquals(-45, ap.signal)
        val byCard = sink.signalByCard(ap.bssid)
        assertEquals(-70, byCard["cardA"])
        assertEquals(-45, byCard["cardB"])
        assertEquals(byCard, sink.detail(ap.bssid)!!.signalByCard)
        // third card with even stronger copy still deduped but raises merged signal
        val stronger = WlanFrameParser.parse80211Frame(raw, -32) as BeaconPacket
        sink.update(stronger, 6, 1000.05, "cardC")
        assertEquals(1, ap.beacons)
        assertEquals(-32, ap.signal)
        assertEquals(setOf("cardA", "cardB", "cardC"), sink.signalByCard(ap.bssid).keys)
        // after dedupe window the same beacon counts as a fresh beacon
        val later = WlanFrameParser.parse80211Frame(raw, -50) as BeaconPacket
        sink.update(later, 6, 1001.0, "cardA")
        assertEquals(2, ap.beacons)
        assertEquals(-32, ap.signal)
    }

    @Test fun sinkDedupesMultiCardClientFramesAndMergesClientRssi() {
        val sink = WlanSink()
        val bssid = strToMac("aa:bb:cc:dd:ee:21")
        val cli = strToMac("02:11:22:33:44:66")
        val beaconRaw = ApFrames.buildBeacon(ApFrames.BssConfig(bssid, "JoinNet".toByteArray(), 6, ApFrames.ENC_WPA2_PSK), 5)
        sink.update(WlanFrameParser.parse80211Frame(beaconRaw, -55)!!, 6, 1000.0, "cardA")
        val assocRaw = assocReq(bssid, cli, "JoinNet".toByteArray(), GENERIC_RSN_IE, 6, true, beaconRaw)
        val p1 = WlanFrameParser.parse80211Frame(assocRaw, -70) as AssocRequestPacket
        val p2 = WlanFrameParser.parse80211Frame(assocRaw, -41) as AssocRequestPacket
        sink.update(p1, 6, 1000.0, "cardA")
        sink.update(p2, 6, 1000.03, "cardB")
        val cl = sink.clientsForAp("aa:bb:cc:dd:ee:21")
        assertEquals(1, cl.size)
        assertEquals(1, cl[0].packets)
        assertEquals(-41, cl[0].signal)
        assertEquals("02:11:22:33:44:66", cl[0].mac)
    }

    @Test fun settingsPersistTxCardKey() {
        val st = SessionState(settings = EngineSettings(txDeviceKey = "usb:2:0"))
        val back = SessionStateCodec.decode(SessionStateCodec.encode(st))
        assertEquals("usb:2:0", back.settings.txDeviceKey)
        // missing field in old persisted state defaults to null without failing decode
        val old = "WIFITSTATE1\nSET\tdwell\t280\n"
        assertNull(SessionStateCodec.decode(old).settings.txDeviceKey)
    }
}
