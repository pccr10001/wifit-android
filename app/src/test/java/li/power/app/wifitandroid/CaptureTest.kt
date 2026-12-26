package li.power.app.wifitandroid

import li.power.app.wifitandroid.crack.HandshakeValidation
import li.power.app.wifitandroid.dot11.*
import li.power.app.wifitandroid.model.AccessPoint
import li.power.app.wifitandroid.model.Handshake
import li.power.app.wifitandroid.model.HandshakeMessage
import li.power.app.wifitandroid.persist.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.nio.file.Files

class CaptureTest {
    private val bssid = "aa:bb:cc:dd:ee:ff"
    private val cli = "02:11:22:33:44:55"
    private val ssidBytes = "Test1".toByteArray()

    private fun handshake(withM2: Boolean = true): Handshake {
        val hs = Handshake(bssid, cli)
        hs.beaconFrame = byteArrayOf(0x80.toByte(), 0x00, 1, 2, 3)
        val payload = ByteArray(100).also {
            it[0] = 2; it[1] = 3; it[3] = 95; it[5] = 0x01; it[6] = 0x03
            for (i in 81 until 97) it[i] = 0x33
        }
        hs.addMessage(HandshakeMessage(byteArrayOf(1), 1, "0102030405060708", ByteArray(32) { 0x11 },
            ByteArray(0), ByteArray(0), 1.0, 2, false))
        if (withM2) hs.addMessage(HandshakeMessage(byteArrayOf(2), 2, "0102030405060708", ByteArray(32) { 0x22 },
            ByteArray(16) { 0x33 }, payload, 1.05, 2, false))
        hs.pmkid = ByteArray(16) { it.toByte() }
        hs.pmkidAkm = 2
        hs.pmkidKeyDescriptorVersion = 2
        hs.akmOffered = listOf(2)
        hs.rsnIeSeen = true
        return hs
    }

    @Test fun handshakeValidatorMatchesWifit3Hashlines() {
        val hs = handshake()
        val pairs = HandshakeValidation.crackablePairs(hs)
        assertEquals(1, pairs.size)
        assertEquals(0, pairs[0].pairByte)
        val line = HandshakeValidation.hc22000Line(ssidBytes, hs, pairs[0])
        assertEquals("WPA*02*33333333333333333333333333333333*aabbccddeeff*021122334455*5465737431*1111111111111111111111111111111111111111111111111111111111111111*0203005f000103000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000*80", line)
        val pmkidLine = HandshakeValidation.pmkidHashline(ssidBytes, hs)
        assertEquals("WPA*01*000102030405060708090a0b0c0d0e0f*aabbccddeeff*021122334455*5465737431***", pmkidLine)
        assertTrue(HandshakeValidation.pmkidCrackable(hs))
        assertEquals(2, HandshakeValidation.crackablePmkidAkm(hs))
        assertTrue(hs.isComplete)
        assertTrue(HandshakeValidation.eapolHashlines(ssidBytes, hs).contains(line))
    }

    @Test fun validatorRejectsIncompleteOrUncrackableHandshake() {
        val m1Only = handshake(withM2 = false)
        assertTrue(HandshakeValidation.crackablePairs(m1Only).isEmpty())
        assertFalse(m1Only.isComplete)
        val eapHs = Handshake(bssid, cli)
        eapHs.beaconFrame = byteArrayOf(1)
        eapHs.addMessage(HandshakeMessage(byteArrayOf(1), 1, "0102030405060708", ByteArray(32) { 0x11 }, ByteArray(0), ByteArray(0), 1.0, 1, false))
        eapHs.addMessage(HandshakeMessage(byteArrayOf(2), 2, "0102030405060708", ByteArray(32) { 0x22 },
            ByteArray(16) { 0x33 }, ByteArray(100).also { it[81] = 1 }, 1.05, 1, false))
        assertTrue(HandshakeValidation.crackablePairs(eapHs).isEmpty())
        assertEquals("EAP/Enterprise", HandshakeValidation.handshakeUncrackableLabel(eapHs))
    }

    @Test fun pcapFormatHeaderAndRecords() {
        val bytes = PcapFormat.write(listOf(Pair(byteArrayOf(1, 2, 3, 4), 1700000000.5)), 1700000000.0)
        assertEquals(0xD4.toByte(), bytes[0]); assertEquals(0xC3.toByte(), bytes[1]); assertEquals(0xB2.toByte(), bytes[2]); assertEquals(0xA1.toByte(), bytes[3])
        // version 2.4, snaplen 65535, linktype 105
        assertEquals(2, bytes[4].toInt()); assertEquals(0, bytes[5].toInt()); assertEquals(4, bytes[6].toInt()); assertEquals(0, bytes[7].toInt())
        assertEquals(0x69, bytes[20].toInt()); assertEquals(0, bytes[21].toInt())
        assertEquals(24 + 16 + 4, bytes.size)
        val tsSec = (bytes[24].toInt() and 0xFF) or ((bytes[25].toInt() and 0xFF) shl 8) or ((bytes[26].toInt() and 0xFF) shl 16) or (bytes[27].toInt() shl 24)
        assertEquals(1700000000, tsSec)
        assertEquals(4, bytes[32].toInt())
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), bytes.copyOfRange(40, 44))
    }

    @Test fun captureFilesWriteHc22000PcapAndSaeJson() {
        val tmp = Files.createTempDirectory("wifitcap").toFile()
        val store = CaptureFiles(tmp)
        val ssidB = "Test1".toByteArray()
        val ap = AccessPoint(bssid).apply { ssid = "Test1"; this.ssidBytes = ssidB; channel = 6 }
        val hs = handshake()
        val saved = store.saveHandshake(ap, hs)
        assertNotNull(saved)
        assertTrue(saved!!.path.isFile)
        assertTrue(saved.path.readText().startsWith("WPA*02*3333"))
        val pcap = tmp.listFiles()!!.first { it.name.endsWith("_handshake.pcap") }
        assertTrue(pcap.length() > 24)
        val pm = store.savePmkid(ap, hs)
        assertNotNull(pm)
        assertTrue(pm!!.path.readText().contains("WPA*01*0001020304050607"))
        // dedupe second save should not add duplicate line
        val pm2 = store.savePmkid(ap, hs)
        assertNotNull(pm2)
        assertFalse(pm2!!.wasNew)
        assertEquals(1, pm2.path.readLines().count { it.startsWith("WPA*01*") })
        val commit = SaeCommit(hexToBytes("aabbccddeeff"), hexToBytes("021122334455"), 126, 19,
            BigInteger("1234567890abcdef", 16), BigInteger.ONE, BigInteger.TWO)
        val pwe = SaePweData(BigInteger.valueOf(7), BigInteger.ONE,
            BigInteger("00000000000000000000000000000000000000000000000000000000000000aa", 16), BigInteger.TEN)
        val sae = store.saveSae(ap, commit, cli, pwe, 1700000000)
        assertNotNull(sae)
        val jsonFile = tmp.listFiles()!!.first { it.name.endsWith("_sae.json") }
        val json = jsonFile.readText()
        assertTrue(json.contains("\"status\": 126"))
        assertTrue(json.contains("\"pwe_x\": \"00000000000000000000000000000000000000000000000000000000000000aa\""))
        val hc49800 = tmp.listFiles()!!.first { it.name.endsWith(".hc49800") }
        val expected = "SAE*01*" + "0".repeat(62) + "aa" + "*" + "aabbccddeeff" + "*" + "021122334455" + "*" + ssidBytes.hex()
        assertEquals(expected, hc49800.readLines().first())
        assertEquals(hc49800, sae!!.path)
        // no PWE => no .hc49800 => nothing persisted
        val failedDir = Files.createTempDirectory("wifitsae").toFile()
        try {
            assertNull(CaptureFiles(failedDir).saveSae(ap, commit, cli, null, 1700000001))
            assertTrue(failedDir.listFiles()!!.isEmpty())
        } finally { failedDir.deleteRecursively() }
        val index = File(tmp, "index.tsv")
        assertTrue(index.isFile && index.readLines().size >= 3)
    }
}
