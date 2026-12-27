package li.power.app.wifitandroid

import li.power.app.wifitandroid.crack.HandshakeValidation
import li.power.app.wifitandroid.dot11.*
import li.power.app.wifitandroid.dot11.wsc.WscMessages
import li.power.app.wifitandroid.model.AccessPoint
import li.power.app.wifitandroid.model.Handshake
import li.power.app.wifitandroid.model.HandshakeMessage
import li.power.app.wifitandroid.wlan.WlanSink
import li.power.app.wifitandroid.model.ApIdentity
import li.power.app.wifitandroid.model.IdKey
import li.power.app.wifitandroid.model.IdSource
import li.power.app.wifitandroid.id.OuiDb
import org.junit.Assert.*
import org.junit.Test

class AuditCoreTest {
    private fun beaconRaw(bssid: ByteArray, ssid: String, channel: Int): ByteArray {
        val bss = ApFrames.BssConfig(bssid, ssid.toByteArray(), channel, ApFrames.ENC_WPA2_PSK)
        return ApFrames.buildBeacon(bss, 100)
    }

    private fun dataFrame(fromDs: Boolean, bssid: ByteArray, client: ByteArray, eapol: ByteArray): ByteArray =
        ApFrames.dataHeader(!fromDs, bssid, client) + ApFrames.LLC_SNAP_EAPOL + eapol

    @Test fun pmkidAkmConfirmedFromM2ForFtPskAndNotifiesWhenCrackable() {
        val sink = WlanSink()
        val bssid = strToMac("aa:bb:cc:dd:ee:ff")
        val client = strToMac("02:11:22:33:44:55")
        val rawBeacon = beaconRaw(bssid, "FtNet", 6)
        sink.update(WlanFrameParser.parse80211Frame(rawBeacon, -40)!!, 6, 100.0)
        // Mixed PSK + FT-PSK AP: without an explicit confirmed PMKID AKM, the PMKID is withheld.
        val ap = sink.getAp("aa:bb:cc:dd:ee:ff")!!
        ap.akmSuites = listOf(AKM_PSK, AKM_FT_PSK)
        ap.rsnIe = GENERIC_RSN_IE
        val notifications = ArrayList<Handshake>()
        sink.onPmkidCaptured = { _, hs -> notifications.add(hs) }

        val pmkid = ByteArray(16) { (it + 1).toByte() }
        val pmkidKde = byteArrayOf(0xDD.toByte(), 20) + byteArrayOf(0x00, 0x0F, 0xAC.toByte()) + byteArrayOf(4) + pmkid
        val anonce = ByteArray(32) { (it + 7).toByte() }
        val m1Eapol = ApFrames.eapolKey(0x008B, 16, 1L, anonce, keyData = pmkidKde)
        val m1Raw = dataFrame(fromDs = true, bssid, client, m1Eapol)
        sink.update(WlanFrameParser.parse80211Frame(m1Raw, -40)!!, 6, 101.0)
        val hs: Handshake = ap.handshakes["02:11:22:33:44:55"]!!
        assertTrue(hs.pmkid!!.contentEquals(pmkid))
        assertNull(hs.pmkidAkm)
        assertFalse(HandshakeValidation.pmkidCrackable(hs))
        assertEquals(0, notifications.size) // uncrackable arrival; save deferred until AKM is confirmed

        // M2 answers M1 with FT-PSK, keyver 3, same replay, carrying FT identifiers.
        val rsnFt = hexToBytes("30140100000fac040100000fac040100000fac040000")
        val mdid = byteArrayOf(0x00, 0x01, 0x00)
        val ftSub = ByteArray(82) + byteArrayOf(1, 4) + "r1kh".toByteArray() + byteArrayOf(3, 5) + "r0kh?".toByteArray()
        val ftIe = byteArrayOf(0x37, ftSub.size.toByte()) + ftSub
        val keyData = rsnFt + byteArrayOf(54, 3) + mdid + ftIe
        val snonce = ByteArray(32) { (it + 50).toByte() }
        val m2Eapol = ApFrames.eapolKey(0x010B, 0, 1L, snonce, keyData = keyData, mic = ByteArray(16) { 0x5A })
        val m2Raw = dataFrame(fromDs = false, bssid, client, m2Eapol)
        sink.update(WlanFrameParser.parse80211Frame(m2Raw, -40)!!, 6, 101.1)
        assertEquals(AKM_FT_PSK, hs.pmkidAkm)
        assertTrue(HandshakeValidation.pmkidCrackable(hs))
        assertEquals(1, notifications.size) // notification after M2 confirms FT-PSK
        val line = HandshakeValidation.pmkidHashline("FtNet".toByteArray(), hs)
        assertNotNull(line)
        assertTrue(line!!.startsWith("WPA*03*0102030405060708090a0b0c0d0e0f10*aabbccddeeff*021122334455*46744e6574"))
        assertTrue(line.contains("*0001*72306b683f*72316b68"))
        // Retransmitted M2 does not notify again.
        sink.update(WlanFrameParser.parse80211Frame(m2Raw, -40)!!, 6, 101.2)
        assertEquals(1, notifications.size)
    }

    @Test fun m1OnlyDoesNotProduceHandshakeHashOrCompleteEvent() {
        val sink = WlanSink()
        val bssid = strToMac("aa:bb:cc:dd:ee:05")
        val client = strToMac("02:11:22:33:44:99")
        sink.update(WlanFrameParser.parse80211Frame(beaconRaw(bssid, "PskNet", 11), -40)!!, 11, 400.0)
        val complete = ArrayList<Handshake>()
        sink.onHandshakeComplete = { _, hs -> complete.add(hs) }
        val m1 = dataFrame(true, bssid, client, ApFrames.eapolKey(0x008A, 16, 1L, ByteArray(32) { 4 }))
        sink.update(WlanFrameParser.parse80211Frame(m1, -40)!!, 11, 400.1)
        val hs = sink.getHandshake("aa:bb:cc:dd:ee:05", "02:11:22:33:44:99")!!
        assertEquals(1, hs.messages.size)
        assertTrue(complete.isEmpty())
        assertFalse(hs.isComplete)
        assertTrue(HandshakeValidation.crackablePairs(hs).isEmpty())
        assertTrue(HandshakeValidation.eapolHashlines("PskNet".toByteArray(), hs).isEmpty())
    }

    @Test fun pmkidActiveHarvestMixedApAkmSetNotifiesCrackable() {
        val sink = WlanSink()
        val bssid = strToMac("aa:bb:cc:dd:ee:04")
        val client = strToMac("02:11:22:33:44:88")
        sink.update(WlanFrameParser.parse80211Frame(beaconRaw(bssid, "MixedNet", 6), -40)!!, 6, 300.0)
        val ap = sink.getAp("aa:bb:cc:dd:ee:04")!!
        ap.akmSuites = listOf(AKM_PSK, AKM_SAE)
        ap.rsnIe = GENERIC_RSN_IE
        val notifications = ArrayList<Handshake>()
        sink.onPmkidCaptured = { _, hs -> notifications.add(hs) }
        val pmkid = ByteArray(16) { (it * 5 + 2).toByte() }
        val kde = byteArrayOf(0xDD.toByte(), 20) + byteArrayOf(0x00, 0x0F, 0xAC.toByte()) + byteArrayOf(4) + pmkid
        val m1 = dataFrame(true, bssid, client, ApFrames.eapolKey(0x008A, 16, 1L, ByteArray(32) { 3 }, keyData = kde))
        sink.update(WlanFrameParser.parse80211Frame(m1, -40)!!, 6, 300.1)
        val hs = ap.handshakes["02:11:22:33:44:88"]!!
        assertTrue(hs.pmkid!!.contentEquals(pmkid))
        assertNull(hs.pmkidAkm)
        assertFalse(HandshakeValidation.pmkidCrackable(hs))
        assertEquals(0, notifications.size)
        // Active PMKID campaign forced AKM=PSK in its Assoc Req; setting it makes the PMKID crackable.
        sink.setPmkidAkm(ap, hs, AKM_PSK)
        assertTrue(HandshakeValidation.pmkidCrackable(hs))
        assertEquals(1, notifications.size)
        val line = HandshakeValidation.pmkidHashline("MixedNet".toByteArray(), hs)
        assertTrue(line!!.startsWith("WPA*01*"))
        sink.setPmkidAkm(ap, hs, AKM_PSK)
        assertEquals(1, notifications.size)
    }

    @Test fun pmkidSavesOnM1WhenAkmAlreadyKnownAndLogsOnce() {
        val sink = WlanSink()
        val bssid = strToMac("aa:bb:cc:dd:ee:01")
        val client = strToMac("02:11:22:33:44:66")
        val rawBeacon = beaconRaw(bssid, "PskNet", 11)
        sink.update(WlanFrameParser.parse80211Frame(rawBeacon, -40)!!, 11, 200.0)
        val ap = sink.getAp("aa:bb:cc:dd:ee:01")!!
        val notifications = ArrayList<Handshake>()
        sink.onPmkidCaptured = { _, hs -> notifications.add(hs) }
        val pmkid = ByteArray(16) { (it * 3 + 1).toByte() }
        val kde = byteArrayOf(0xDD.toByte(), 20) + byteArrayOf(0x00, 0x0F, 0xAC.toByte()) + byteArrayOf(4) + pmkid
        val m1 = dataFrame(true, bssid, client, ApFrames.eapolKey(0x008A, 16, 1L, ByteArray(32) { 1 }, keyData = kde))
        sink.update(WlanFrameParser.parse80211Frame(m1, -40)!!, 11, 200.1)
        val hs = ap.handshakes["02:11:22:33:44:66"]!!
        assertTrue(HandshakeValidation.pmkidCrackable(hs))
        assertEquals(1, notifications.size)
        // Duplicate delivery / later M2 does not fire PMKID save event again.
        sink.update(WlanFrameParser.parse80211Frame(m1, -40)!!, 11, 200.2)
        assertEquals(1, notifications.size)
    }

    @Test fun assocRequestOnlyDecloaksAfterSuccessfulAssocRespWithinWindow() {
        val sink = WlanSink()
        val bssid = strToMac("aa:bb:cc:dd:ee:02")
        val hidden = AccessPoint("aa:bb:cc:dd:ee:02")
        hidden.channel = 1
        sink.accessPoints[hidden.bssid] = hidden
        val client = strToMac("02:11:22:33:44:77")
        val reqRaw = assocReq(bssid, client, "SecretSSID".toByteArray(), GENERIC_RSN_IE, 1, true)
        // rejected assoc response must not reveal the SSID
        val badResp = macHeader(byteArrayOf(0x10, 0x00), client, bssid, bssid) + byteArrayOf(0, 0, 1, 0, 0, 0)
        sink.update(WlanFrameParser.parse80211Frame(reqRaw, -40)!!, 1, 500.0)
        assertTrue(hidden.isHidden)
        sink.update(WlanFrameParser.parse80211Frame(badResp, -40)!!, 1, 500.05)
        assertTrue(hidden.isHidden)
        // success response within 0.1s reveals the SSID
        val req2 = assocReq(bssid, client, "SecretSSID".toByteArray(), GENERIC_RSN_IE, 1, true)
        val okResp = macHeader(byteArrayOf(0x10, 0x00), client, bssid, bssid) + byteArrayOf(0, 0, 0, 0, 0, 0)
        sink.update(WlanFrameParser.parse80211Frame(req2, -40)!!, 1, 600.0)
        sink.update(WlanFrameParser.parse80211Frame(okResp, -40)!!, 1, 600.05)
        assertFalse(hidden.isHidden)
        assertEquals("SecretSSID", hidden.ssid)
        assertEquals("assoc_req", hidden.decloakMethod)
        // late response (>0.1s) does not decloak another hidden AP
        val hidden2 = AccessPoint("aa:bb:cc:dd:ee:03").apply { channel = 1 }
        sink.accessPoints[hidden2.bssid] = hidden2
        val b3 = strToMac("aa:bb:cc:dd:ee:03")
        val req3 = assocReq(b3, client, "LateSSID".toByteArray(), GENERIC_RSN_IE, 1, true)
        val lateResp = macHeader(byteArrayOf(0x10, 0x00), client, b3, b3) + byteArrayOf(0, 0, 0, 0, 0, 0)
        sink.update(WlanFrameParser.parse80211Frame(req3, -40)!!, 1, 700.0)
        sink.update(WlanFrameParser.parse80211Frame(lateResp, -40)!!, 1, 700.2)
        assertTrue(hidden2.isHidden)
    }

    @Test fun evictStaleCleansPacketStatsSiblingsAndAwaitingState() {
        val sink = WlanSink()
        val b1 = strToMac("aa:bb:cc:dd:ee:10")
        val b2 = strToMac("aa:bb:cc:dd:ee:11") // sibling (one bit diff) same channel
        sink.update(WlanFrameParser.parse80211Frame(beaconRaw(b1, "Net1", 6), -40)!!, 6, 1000.0)
        sink.update(WlanFrameParser.parse80211Frame(beaconRaw(b2, "Net2", 6), -40)!!, 6, 1000.0)
        val ap1 = sink.getAp("aa:bb:cc:dd:ee:10")!!
        val ap2 = sink.getAp("aa:bb:cc:dd:ee:11")!!
        assertTrue(ap1.siblingBssids.contains(ap2.bssid))
        sink.recordTx(beaconRaw(b1, "Net1", 6))
        assertTrue(sink.packetSnapshot(ap1.bssid).beacon > 0)
        assertTrue(sink.packetSnapshot(ap1.bssid).inject > 0)
        sink.evictStale(1035.0, 30.0, 60.0)
        assertNull(sink.getAp(ap1.bssid))
        assertTrue(ap2.siblingBssids.isEmpty())
        assertEquals(0L, sink.packetSnapshot(ap1.bssid).beacon)
        assertEquals(0L, sink.packetSnapshot(ap1.bssid).inject)
    }
    @Test fun ieTextDeviceTypeAndPassiveWpsM1IdentityMatchWifit3() {
        assertEquals("Test\\x01SSID", ssidText("Test\u0001SSID".toByteArray()))
        assertEquals("\\xff\\xfe", ssidText(byteArrayOf(0xFF.toByte(), 0xFE.toByte())))
        assertEquals("😀", ssidText("😀".toByteArray()))
        assertEquals("A\\x7fB", ssidText(byteArrayOf('A'.code.toByte(), 0x7F, 'B'.code.toByte())))
        assertEquals("A\\x09B", ssidText(byteArrayOf('A'.code.toByte(), 0x09, 'B'.code.toByte())))
        assertEquals("café", ssidText("café".toByteArray()))
        assertEquals("Acme", wpsText("Acme\u0000\u0000".toByteArray()))
        assertEquals("Ac\u0000me", wpsText("Ac\u0000me  ".toByteArray()))
        assertEquals("computer", deviceTypeLabel(byteArrayOf(0, 1) + ByteArray(6)))
        assertEquals("printer", deviceTypeLabel(byteArrayOf(0, 3) + ByteArray(6)))
        assertEquals("telephone", deviceTypeLabel(byteArrayOf(0, 10) + ByteArray(6)))
        assertNull(deviceTypeLabel(byteArrayOf(0, 6) + ByteArray(6)))
        assertNull(deviceTypeLabel(byteArrayOf(0, 99) + ByteArray(6)))
        assertNull(deviceTypeLabel(byteArrayOf(0)))

        fun tlv(id: Int, v: ByteArray) = byteArrayOf((id ushr 8).toByte(), (id and 0xFF).toByte(), (v.size ushr 8).toByte(), (v.size and 0xFF).toByte()) + v
        val attrs = tlv(0x104A, byteArrayOf(0x10)) + tlv(0x1044, byteArrayOf(2)) +
            tlv(0x1057, byteArrayOf(1)) + tlv(0x1008, byteArrayOf(0x18, 0x08)) +
            tlv(0x1012, byteArrayOf(0, 4)) + tlv(0x1041, byteArrayOf(1)) +
            tlv(0x1021, "Acme\u0000".toByteArray()) + tlv(0x1023, "M1".toByteArray()) +
            tlv(0x1054, byteArrayOf(0, 3) + ByteArray(6)) +
            tlv(0x1049, byteArrayOf(0x00, 0x37, 0x2a, 0x00, 0x01, 0x20))
        val wps = parseWpsElement(attrs)
        assertTrue(wps.locked); assertEquals(2, wps.state); assertEquals("2.0", wps.version)
        assertEquals(0x1808, wps.configMethods); assertEquals(4, wps.devicePasswordId)
        assertTrue(wps.selectedRegistrar); assertEquals("Acme", wps.manufacturer)
        assertEquals("printer", wps.deviceType)

        val sink = WlanSink()
        val bssid = strToMac("aa:bb:cc:dd:ee:40")
        val client = strToMac("02:11:22:33:44:55")
        sink.update(WlanFrameParser.parse80211Frame(ApFrames.buildBeacon(ApFrames.BssConfig(bssid, "WpsNet".toByteArray(), 6), 1), -40)!!, 6, 100.0)
        // build WSC M1 message type attr inside the attrs
        val m1 = tlv(0x104A, byteArrayOf(0x10)) + tlv(0x1022, byteArrayOf(0x04)) +
            tlv(0x103A, byteArrayOf(0x10)) + tlv(0x1047, "Enrollee".toByteArray()) +
            tlv(0x1021, "Acme\u0000".toByteArray()) + tlv(0x1023, "Model9".toByteArray()) +
            tlv(0x1011, "DevName".toByteArray()) + tlv(0x1054, byteArrayOf(0, 3) + ByteArray(6)) +
            tlv(0x1049, byteArrayOf(0x00, 0x37, 0x2a, 0x00, 0x01, 0x20))
        val eap = WscMessages.eapWscResponse(5, WscMessages.WSC_MSG, m1)
        val frame = ApFrames.dataHeader(false, bssid, client) + ApFrames.LLC_SNAP_EAPOL + eap
        sink.update(WlanFrameParser.parse80211Frame(frame, -40)!!, 6, 101.0)
        val ap = sink.getAp("aa:bb:cc:dd:ee:40")!!
        assertTrue(ap.wps)
        assertEquals("Acme", ap.identity.manufacturer)
        assertEquals("Model9", ap.identity.modelName)
        assertEquals("DevName", ap.identity.deviceName)
        assertEquals("printer", ap.identity.deviceType)
    }

    @Test fun apIdentityMatchesWifit3CleaningPriorityModelFallbackAndSummary() {
        val id = ApIdentity()
        id.set(IdSource.OUI, IdKey.MANUFACTURER, "ASUSTek Computer Inc.")
        assertEquals("ASUS", id.manufacturer)
        id.update(IdSource.WSC_BEACON, manufacturer = "WPS Router", modelName = "0", deviceName = "unknown")
        assertEquals("ASUS", id.manufacturer)
        assertNull(id.modelName); assertNull(id.deviceName); assertNull(id.model)
        id.update(IdSource.WSC_M1, manufacturer = "Acme", modelName = "Model9", deviceName = "DevName", deviceType = "printer")
        assertEquals("Acme Model9 (printer)", id.summary())
        id.update(IdSource.WSC_M1, modelName = "Acme")
        assertEquals("DevName", id.model) // invalid modelName falls back to deviceName
        id.set(IdSource.WSC_M1, IdKey.MODEL_NUMBER, "MN-42")
        assertEquals("MN-42", id.model) // modelNumber fallback order matches wifit3
        id.update(IdSource.WSC_M1, modelName = "Model9")
        assertEquals("Acme Model9 (printer)", id.summary())
        id.update(IdSource.WSC_M1, modelName = "Acme Model9")
        assertEquals("Acme Model9 (printer)", id.summary()) // manufacturer included in model -> model only
        id.update(IdSource.WSC_M1, manufacturer = "???", deviceType = "gateway")
        assertEquals("Acme Model9 (gateway)", id.summary()) // dummy manufacturer ignored, previous kept

        val id2 = ApIdentity()
        id2.set(IdSource.OUI, IdKey.MANUFACTURER, "Netgear")
        id2.update(IdSource.WSC_BEACON, manufacturer = "Ralink", modelName = "Model9", deviceType = "printer")
        assertEquals("Netgear", id2.manufacturer) // Ralink is silicon ODM -> OUI manufacturer fallback
        id2.update(IdSource.WSC_M1, manufacturer = "Ralink", modelName = "Model9")
        assertEquals("Netgear", id2.manufacturer)
    }

    @Test fun ouiVendorLookupCanonicalizesLikeWifit3() {
        OuiDb.loadFromLines(listOf("000048\tSeiko Epson", "00040F\tAsus Network Technologies", "001E64\tApple, Inc."))
        assertEquals("Epson", OuiDb.vendorForMac("00:00:48:00:00:01"))
        assertEquals("ASUS", OuiDb.vendorForMac("00:04:0f:00:00:01"))
        assertEquals("Apple", OuiDb.vendorForMac("00:1e:64:00:00:01"))
    }

}
