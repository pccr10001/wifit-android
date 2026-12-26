package li.power.app.wifitandroid

import li.power.app.wifitandroid.core.ChipKind
import li.power.app.wifitandroid.core.SupportedDevices
import li.power.app.wifitandroid.core.ZeroCd
import li.power.app.wifitandroid.core.ZeroCdEjector
import org.junit.Assert.*
import org.junit.Test
import li.power.app.wifitandroid.chips.rtl8821cu.*
import li.power.app.wifitandroid.dot11.hexToBytes

class Rtl8821cuIntegrationTest {
    @Test fun rtl8821cuSupportedIdsAndZeroCdMatchWifit3() {
        val expected = listOf(
            Pair(0x0BDA, 0xC820), Pair(0x0BDA, 0xB82B), Pair(0x0BDA, 0xB820), Pair(0x0BDA, 0xC821),
            Pair(0x0BDA, 0xC82A), Pair(0x0BDA, 0xC82B), Pair(0x0BDA, 0xC811), Pair(0x0BDA, 0x8811),
            Pair(0x0BDA, 0x2006), Pair(0x0BDA, 0x8731), Pair(0x0BDA, 0xC80C), Pair(0x7392, 0xC811),
            Pair(0x7392, 0xD811), Pair(0x2001, 0x331D), Pair(0x2C4E, 0x0105)
        )
        for ((vid, pid) in expected) {
            val sup = SupportedDevices.lookup(vid, pid)
            assertNotNull("missing %04x:%04x".format(vid, pid), sup)
            assertEquals(ChipKind.RTL8821CU, sup!!.chip)
            assertTrue(sup.chip.supports5G)
        }
        assertTrue(SupportedDevices.isZeroCd(0x0BDA, 0x1A2B))
        assertFalse(SupportedDevices.isZeroCd(0x0BDA, 0xC820))
        assertEquals(ChipKind.RTL8821AU, SupportedDevices.lookup(0x0BDA, 0xA811)!!.chip)
        assertEquals(ChipKind.RTL8821CU, SupportedDevices.lookup(0x0BDA, 0x8811)!!.chip)
        assertTrue(SupportedDevices.ZEROCD_IDS.contains(Pair(0x0BDA, 0x1A2B)))
    }

    @Test fun zeroCdCbwAndRateLimiterMatchPython() {
        val cbw = ZeroCd.startStopUnitCbw()
        assertEquals(31, cbw.size)
        assertEquals("USBC", String(cbw.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals(0x69, cbw[4].toInt() and 0xFF)
        assertEquals(0x66, cbw[5].toInt() and 0xFF)
        assertEquals(0x69, cbw[6].toInt() and 0xFF)
        assertEquals(0x77, cbw[7].toInt() and 0xFF)
        assertEquals(6, cbw[14].toInt() and 0xFF) // bCBLength at offset 14
        assertArrayEquals(ZeroCd.SCSI_START_STOP_UNIT, cbw.copyOfRange(15, 21))
        assertTrue(cbw.copyOfRange(21, 31).all { it.toInt() == 0 })

        var now = 0.0
        val ej = ZeroCdEjector { now }
        assertTrue(ej.allow("portA"))
        assertTrue(ej.allow("portA"))
        assertTrue(ej.allow("portA"))
        assertFalse(ej.allow("portA"))
        assertTrue(ej.allow("portB"))
        now = 30.0
        assertFalse(ej.allow("portA"))
        now = 61.0
        assertTrue(ej.allow("portA")) // attempts older than 60s pruned
    }
    private fun validateFirmwareAndTables() {
        val fw = listOf(java.io.File("src/main/assets/firmware/rtl8821cu_fw_nic.bin"), java.io.File("app/src/main/assets/firmware/rtl8821cu_fw_nic.bin")).firstOrNull { it.isFile }!!
        val bytes = fw.readBytes()
        assertEquals(138984, bytes.size)
        assertEquals("e9f5168408b6ba80fd1ffa2450c82f694e50b8c741f640dbf5b9da8051e34665",
            java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        fun digestLong(name: String, rows: Array<LongArray>, expected: String) {
            val md = java.security.MessageDigest.getInstance("SHA-256")
            rows.forEachIndexed { i, r -> if (i > 0) md.update(10); md.update("${r[0]}:${r[1]}".toByteArray()) }
            assertEquals(name, expected, md.digest().joinToString("") { "%02x".format(it) })
        }
        fun digestInt(name: String, rows: Array<IntArray>, expected: String) {
            val md = java.security.MessageDigest.getInstance("SHA-256")
            rows.forEachIndexed { i, r -> if (i > 0) md.update(10); md.update("${r[0]}:${r[1]}".toByteArray()) }
            assertEquals(name, expected, md.digest().joinToString("") { "%02x".format(it) })
        }
        digestLong("AGC_TAB_DIFF_BTG", Rtl8821cuTables.AGC_TAB_DIFF_BTG, "a95652efc79acbe47e99ea2266add529129b2ed38df3f2e208ee86aa30d05263")
        digestLong("AGC_TAB", Rtl8821cuTables.AGC_TAB, "5106fe79a5d7d027814b3cc08f8c1af6ed72c4456e04f92151c72fb357298e72")
        digestLong("PHY_REG_TBL", Rtl8821cuTables.PHY_REG_TBL, "9ddf896a7612ba327323a85bd5d8ee4cc82d7825dbc22bed827f4269567d6605")
        digestLong("RADIOA_TBL", Rtl8821cuTables.RADIOA_TBL, "5f427beca489a849ff42062922aec4c75135c1d648a121517e3394b00a050432")
        digestInt("MAC_REG_TBL", Rtl8821cuTables.MAC_REG_TBL, "4e5ddcd0e87f39602a73dd67eebc9cd616734969a50aa37369aa7c995554dfac")
    }

    @Test fun rtl8821cuTablesAndFirmwareMatchWifit3() = validateFirmwareAndTables()

    @Test fun rtl8821cuDriverChannelPlanMatchesWifit3Union() {
        val chans = Rtl8821cuDriver.SUPPORTED_CHANNELS
        assertEquals(39, chans.size)
        val expected = (1..14).toList() + listOf(36, 40, 44, 48) + (52..64 step 4).toList() +
            (100..144 step 4).toList() + listOf(149, 153, 157, 161, 165)
        assertEquals(expected.toSet(), chans.toSet())
        assertEquals("RTL8821CU", Rtl8821cuDriver.CHIPSET)
    }

}
