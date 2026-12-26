package li.power.app.wifitandroid

import li.power.app.wifitandroid.dot11.hexToBytes
import li.power.app.wifitandroid.dot11.wsc.WpsPins
import li.power.app.wifitandroid.crack.PasswordSources
import li.power.app.wifitandroid.crack.DefaultPsks
import li.power.app.wifitandroid.crack.WpaCrypto
import li.power.app.wifitandroid.crack.WpaPsk
import li.power.app.wifitandroid.id.OuiDb
import org.junit.Assert.*
import org.junit.Test

class AuditAttacksTest {
    @Test fun wpsPinCandidatesMatchWifit3PinsFor() {
        // Expected lists produced by wifit3 campaigns/wps/wps_algos.py pins_for()
        assertEquals(
            listOf("26848185", "86986304", "57243368", "75099992", "24065999", "28773551", "58184862", "96416659",
                "15537782", "99956042", "95661469", "17189040", "78379763", "67194971", "20172527", "21464065",
                "46264848", "68175542", "76229909", "11891963", "09971400"),
            WpsPins.pinsFor(hexToBytes("0014d1aabbcc"), "Dlink_1234", "D-Link", null)
        )
        assertEquals(
            listOf("12345670", "68175542", "26848185", "86986304", "57243368", "75099992", "24065999", "28773551",
                "58184862", "96416659", "15537782", "99956042", "95661469", "17189040", "78379763", "67194971",
                "20172527", "21464065", "46264848", "76229909", "11891963", "09971400"),
            WpsPins.pinsFor(hexToBytes("0014d1aabbcc"), "Dlink_1234", "D-Link", "DIR-615")
        )
        assertEquals(
            listOf("18625790", "10847138", "12345670", "45233661", "16633254", "86570756", "11228677", "75515171"),
            WpsPins.pinsFor(hexToBytes("000726112233"), null, null, null)
        )
        assertEquals(
            listOf("50922600", "00622905", "78379763", "67194971", "46264848", "20172527", "21464065", "68175542",
                "76229909", "11891963", "08871404"),
            WpsPins.pinsFor(hexToBytes("001e58aabbcc"), "Test", "D-Link", null)
        )
        assertEquals(
            listOf("12345670", "11866428", "18836486", "88478760", "11891963", "90171499"),
            WpsPins.pinsFor(hexToBytes("0009bfaabbcc"), "WLAN_1234", null, null)
        )
        assertEquals(
            listOf("40770765", "94683622", "56095524", "68158163", "11228677", "20172527", "21464065", "12885381",
                "25751118", "14989346", "53704825", "81015184"),
            WpsPins.pinsFor(hexToBytes("001cdf112233"), "Dlink_ABCD", null, null)
        )
        assertEquals(
            listOf("89425671", "38686191", "37449858", "12345670", "20859978", "51327330", "23659391", "11891963", "64871462"),
            WpsPins.pinsFor(hexToBytes("0024b2aabbcc"), "Test", "Askey", null)
        )
        assertEquals(
            listOf("15624697", "16495265", "88478760", "77775078", "51340865", "21143892", "18836486", "12454389",
                "01234567", "06787488", "29834112", "56259461", "56804315", "76543210", "79642651", "87057777",
                "67958146", "59762454", "74673841", "83712630", "11891963", "69371462"),
            WpsPins.pinsFor(hexToBytes("001a2baabbcc"), "Test", "Thomson", null)
        )
    }
    @Test fun passwordSourcesMatchWifit3EdgeCases() {
        val home = PasswordSources.ssidVariants("HomeNet")
        assertEquals(listOf("HomeNet123", "HomeNet1234", "HomeNet12345678", "HomeNet!",
            "homenet123", "homenet1234", "homenet12345678", "homenet!",
            "HOMENET123", "HOMENET1234", "HOMENET12345678", "HOMENET!"), home.take(12))
        assertEquals(listOf("lowercase", "LOWERCASE", "lowercase123", "lowercase1234", "lowercase12345678",
            "lowercase!", "LOWERCASE123", "LOWERCASE1234", "LOWERCASE12345678", "LOWERCASE!"),
            PasswordSources.ssidVariants("lowercase").take(10))
        assertTrue(home.containsAll(listOf("H0meNet1", "Hom3Net1", "H0m3N3t1", "HomeNet_123", "HomeNet-1234", "HomeNet@2026", "HomeNetpassword")))
        assertEquals(home.size, home.toSet().size)
        assertTrue(home.all { WpaCrypto.isValidPsk(it) })
        val ducky = PasswordSources.ssidVariants("ducky").toSet()
        assertTrue(ducky.containsAll(listOf("ducky012", "ducky001", "ducky1234")))
        assertTrue(ducky.none { it == "ducky12" || it == "ducky0012" })
        val longname = PasswordSources.ssidVariants("longname").toSet()
        assertTrue(longname.containsAll(listOf("longname12", "longname9999")))
        assertFalse(longname.contains("longname012"))
        assertTrue(PasswordSources.ssidVariants("ab").size < 100)
        val all = PasswordSources.allSsidVariants(listOf(Pair("HomeNet".toByteArray(), "02:ab:cd:00:00:01"), Pair("CafeWifi".toByteArray(), "02:ab:cd:00:00:02")))
        val defs = DefaultPsks.defaultPsks("HomeNet", "02:ab:cd:00:00:01") + DefaultPsks.defaultPsks("CafeWifi", "02:ab:cd:00:00:02")
        assertEquals(defs, all.take(defs.size))
        fun bytes(vararg s: Int) = ByteArray(s.size) { s[it].toByte() }
        assertTrue(PasswordSources.allSsidVariants(listOf(Pair("Café".toByteArray(), "02:ab:cd:00:00:01"))).contains("Café1234"))
        assertTrue(PasswordSources.allSsidVariants(listOf(Pair(bytes(0x43, 0x61, 0x66, 0xE9), "02:ab:cd:00:00:01"))).contains("\$HEX[436166e93132333435363738]"))
        assertTrue(PasswordSources.allSsidVariants(listOf(Pair(bytes(0xD6, 0xD0, 0xCE, 0xC4), "02:ab:cd:00:00:01"))).contains("\$HEX[d6d0cec43132333435363738]"))
        val p = PasswordSources.ssidPasswords(listOf("HomeNet1", "CafeWifi"))
        assertEquals(listOf("HomeNet1", "CafeWifi"), p.take(2))
        assertTrue(p.contains("homenet1123"))
        val many = PasswordSources.ssidPasswords((0 until 2000).map { "network%05d".format(it) })
        assertEquals(1500, many.size)
        assertEquals((0 until 1500).map { "network%05d".format(it) }, many)

        val tmp = java.nio.file.Files.createTempDirectory("pw").toFile()
        try {
            val wl = java.io.File(tmp, "words.txt")
            wl.writeBytes("password1\r\nshort\nhashcat!\n".toByteArray() + byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "validpass\n".toByteArray() + ByteArray(64) { 'x'.code.toByte() } + "\n".toByteArray())
            assertEquals(listOf("password1", "hashcat!", "validpass"), PasswordSources.readPasswords(wl).toList())
            val dir = java.io.File(tmp, "dictionary folder").apply { mkdirs() }
            java.io.File(dir, "second.txt").writeText("two\n")
            java.io.File(dir, "first.txt").writeText("one\n")
            java.io.File(dir, "nested").mkdir()
            assertEquals(listOf(java.io.File(dir, "first.txt").absolutePath, java.io.File(dir, "second.txt").absolutePath),
                PasswordSources.expandWordlists(listOf(dir.absolutePath)))
        } finally { tmp.deleteRecursively() }
    }

    @Test fun wpsPinsEmptyVendorFallsBackToOuiVendor() {
        OuiDb.loadFromLines(listOf("0014D1\tD-Link"))
        val pins = WpsPins.pinsFor(hexToBytes("0014d1aabbcc"), null, "")
        assertTrue(pins.contains("46264848")) // D-Link vendor fallback applied despite empty-string vendor
        assertTrue(pins.contains("20172527"))
    }

}
