package li.power.app.wifitandroid

import kotlinx.coroutines.runBlocking
import li.power.app.wifitandroid.core.EngineSettings
import li.power.app.wifitandroid.crack.*
import li.power.app.wifitandroid.persist.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class GoalM8Test {
    private val hcEapol = "WPA*02*13e6f8c461e996f181a0a6cb3c3bf5c3*aabbccddeeff*021122334455*5465737453534944*000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f*0203007502010a00000000000000000001202122232425262728292a2b2c2d2e2f303132333435363738393a3b3c3d3e3f000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000001630140100000fac040100000fac040100000fac020c00*80"
    private val hcPmkid = "WPA*01*99a4659caeb348451fd18b2ed85c15c3*aabbccddeeff*021122334455*5465737453534944***"
    private val hcPmkid256 = "WPA*01*dba3aee2e4cc7402fefcf987a20ad631*aabbccddeeff*021122334455*5465737453534944***03"
    private val pmkHex = "8a7e12bc50ea563974b65a074bda81f2fc37f262dc312b7f82c91c6d3941d1e2"

    @Test fun wpaCryptoMatchesWifit3Vectors() {
        val pmk = WpaCrypto.derivePmk("password", "TestSSID".toByteArray())
        assertEquals(pmkHex, WpaCrypto.hexEncode(pmk))
        val ap = WpaCrypto.hexDecode("aabbccddeeff")
        val sta = WpaCrypto.hexDecode("021122334455")
        val anonce = ByteArray(32) { it.toByte() }
        val snonce = ByteArray(32) { (it + 32).toByte() }
        val kck = WpaCrypto.derivePtk(pmk, ap, sta, anonce, snonce, 16)
        assertEquals("6fc9d8dad3c5a885bc5b153e64d6a804", WpaCrypto.hexEncode(kck))
        val kck256 = WpaCrypto.derivePtkSha256(WpaCrypto.hexDecode("00".repeat(32)), ap, sta, anonce, snonce, 16)
        assertEquals("7a70a999bbc6a5c022ff7bd01ba406f6", WpaCrypto.hexEncode(kck256))
        assertEquals("5f8996d3b530a19e8ae263dff1aa1c62", WpaCrypto.hexEncode(WpaCrypto.aesCmac(kck, "hello world".toByteArray())))
        assertEquals("70c83c506192695a227b7d030a8f69c0", WpaCrypto.hexEncode(WpaCrypto.pmkid(WpaCrypto.hexDecode("00".repeat(32)), ap, sta)))
        val (r0, r0n) = WpaCrypto.deriveFtPmkR0(WpaCrypto.hexDecode("00".repeat(32)), "TestSSID".toByteArray(), byteArrayOf(0, 1), "r0khid".toByteArray(), sta)
        assertEquals("bab0f7a7dd0e439b70651f41b997a12716f207905a2e499ed7ed242af759b50a", WpaCrypto.hexEncode(r0))
        assertEquals("0d765674b51706176d93c9f6f0063105", WpaCrypto.hexEncode(r0n))
        assertEquals("1801a2d42c273c91363c44c0f0e72d44ce52894f0019570c25d172d1bc6a3eb1", WpaCrypto.hexEncode(WpaCrypto.deriveFtPmkR1(r0, "r1khid".toByteArray(), sta)))
        assertEquals("149a6e84708f66ba4304c1b64c38ae07", WpaCrypto.hexEncode(WpaCrypto.ftPmkR1Name(r0n, "r1khid".toByteArray(), sta)))
        assertTrue(WpaCrypto.isValidPsk("password"))
        assertFalse(WpaCrypto.isValidPsk("short"))
        assertFalse(WpaCrypto.isValidPsk("a".repeat(64)))
        assertTrue(WpaCrypto.isValidPsk("a".repeat(63)))
    }

    @Test fun hc22000ParsesAndPskMatchingWorksForEapolAndPmkids() {
        val eapol = Hc22000.parse(hcEapol)!!
        val pmkid = Hc22000.parse(hcPmkid)!!
        val pmkid256 = Hc22000.parse(hcPmkid256)!!
        assertEquals("02", eapol.kind); assertEquals("M1+M2", eapol.pairLabel); assertFalse(eapol.authorized)
        assertEquals("PMKID", pmkid.pairLabel); assertTrue(pmkid.authorized)
        assertEquals(3, pmkid256.messagePairBits); assertEquals("PMKID", pmkid256.pairLabel)
        assertTrue(eapol.ssidBytes.contentEquals("TestSSID".toByteArray()))
        assertTrue(WpaPsk.pskMatches("password", eapol))
        assertTrue(WpaPsk.pskMatches("password", pmkid))
        assertTrue(WpaPsk.pskMatches("password", pmkid256))
        assertTrue(WpaPsk.pskMatches(pmkHex, eapol))
        assertTrue(WpaPsk.pskMatches(pmkHex, pmkid))
        assertFalse(WpaPsk.pskMatches("wrongpassword", eapol))
        assertFalse(WpaPsk.pskMatches("wrongpassword", pmkid))
        assertNull(Hc22000.parse("WPA*02*bad"))
        assertNull(Hc22000.parse("WPA*01*00*aabbccddeeff*021122334455*00"))
        assertEquals(16, Hc22000.hashId(hcPmkid).length)
        assertEquals(true, WpaPsk.pskVerdict(listOf("password"), listOf(eapol, pmkid)))
        assertEquals(true, WpaPsk.pskVerdict(listOf("password"), listOf(eapol)))
        assertEquals(false, WpaPsk.pskVerdict(listOf("wrongpassword"), listOf(eapol, pmkid)))
    }

    @Test fun passwordSourcesMatchWifit3DefaultsAndSsidVariants() {
        assertEquals(listOf("AABBCCDDEEFF", "aabbccddeeff", "BBCCDDEEFF", "bbccddeeff", "CCDDEEFF", "ccddeeff"),
            DefaultPsks.defaultPsks("Any", "aa:bb:cc:dd:ee:ff"))
        val v = PasswordSources.ssidVariants("Home")
        assertEquals(30120, v.size)
        assertTrue(v.contains("Home1234"))
        assertTrue(v.contains("h0me1234"))
        assertTrue(v.contains("Home2024"))
        assertTrue(v.contains("Home_123"))
        assertFalse(v.contains("Home"))
        val pw = PasswordSources.ssidPasswords(listOf("Office"))
        assertEquals("Office123", pw.first())
        assertTrue(pw.contains("office1234"))
        assertTrue(pw.contains("OFFICE1234"))
        assertTrue(pw.size <= 1500)
        val tmp = Files.createTempDirectory("wl").toFile()
        try {
            File(tmp, "a.txt").writeText("short\npassword\npassword\nabcd1234\n")
            val read = PasswordSources.readPasswords(File(tmp, "a.txt")).toList()
            assertEquals(listOf("password", "password", "abcd1234"), read)
            val expanded = PasswordSources.expandWordlists(listOf(tmp.absolutePath, File(tmp, "missing.txt").absolutePath))
            assertEquals(listOf(File(tmp, "a.txt").absolutePath), expanded)
        } finally { tmp.deleteRecursively() }
    }

    @Test fun cpuCrackerRecoversKeyFromWordlistAndCanStop() = runBlocking {
        val lines = listOf(Hc22000.parse(hcEapol)!!, Hc22000.parse(hcPmkid)!!, Hc22000.parse(hcPmkid256)!!)
        val tmp = Files.createTempDirectory("cpu").toFile()
        try {
            val wl = File(tmp, "wl.txt").apply { writeText("wrongpass\nanotherwrong\npassword\n") }
            var progressCalls = 0
            val result = CpuCracker.crack(lines, CrackerConfig(wordlists = listOf(wl.absolutePath), defaultPasswords = false, ssidVariants = false, probedSsidPasswords = false)) {
                progressCalls++
            }
            assertFalse(result.stopped)
            assertEquals(3, result.cracked.size)
            assertEquals("password", result.cracked[hcEapol])
            assertEquals("password", result.cracked[hcPmkid])
            assertEquals("password", result.cracked[hcPmkid256])
            assertEquals(3, result.tried)
            assertTrue(progressCalls >= 1)

            // raw PMK accepted as an extra password
            val rawPmkResult = CpuCracker.crack(listOf(Hc22000.parse(hcEapol)!!),
                CrackerConfig(extraPasswords = listOf(pmkHex), defaultPasswords = false, ssidVariants = false, probedSsidPasswords = false))
            assertEquals(pmkHex, rawPmkResult.cracked[hcEapol])

            // stop callback ends the job early
            val big = File(tmp, "big.txt").apply { writeText((0 until 200).joinToString("\n") { "wrong$it" } + "\npassword\n") }
            var checked = 0
            val stopped = CpuCracker.crack(lines, CrackerConfig(wordlists = listOf(big.absolutePath), defaultPasswords = false, ssidVariants = false, probedSsidPasswords = false),
                shouldStop = { checked++ > 3 })
            assertTrue(stopped.stopped)
            assertTrue(stopped.cracked.isEmpty())

            val defaults = CpuCracker.crack(listOf(Hc22000.parse(hcEapol)!!),
                CrackerConfig(defaultPasswords = true, ssidVariants = false, probedSsidPasswords = false, defaultPasswordList = listOf("password")))
            assertEquals("password", defaults.cracked[hcEapol])
            assertTrue(defaults.exhausted.not())

            val empty = CpuCracker.crack(emptyList(), CrackerConfig())
            assertNotNull(empty.error)
            assertTrue(AutoCrackPolicy.crossesThreshold(false, 1, true))
            assertFalse(AutoCrackPolicy.crossesThreshold(true, 2, true))
            assertFalse(AutoCrackPolicy.crossesThreshold(false, 0, false))
        } finally { tmp.deleteRecursively() }
    }

    @Test fun hashcatIntegrationBuildsCommandsParsesPotfileAndProgress() {
        val cmd = HashcatTool.buildCommand(HashcatConfig(
            executable = "/data/data/com.termux/files/usr/bin/hashcat",
            args = listOf("-O", "-w", "3"),
            potfilePath = "/tmp/pot", hashFile = "/tmp/caps.hc22000", wordlist = "/tmp/wl.txt"
        ))
        assertEquals(listOf("/data/data/com.termux/files/usr/bin/hashcat", "-m", "22000", "--potfile-path", "/tmp/pot",
            "--status", "--status-json", "--status-timer", "1", "-O", "-w", "3", "/tmp/caps.hc22000", "/tmp/wl.txt"), cmd)
        assertEquals(listOf("-O", "-a", "0"), HashcatTool.shellSplit("-O -a 0"))
        assertEquals(listOf("a b", "c"), HashcatTool.shellSplit("\"a b\" c"))
        val lines = listOf(Hc22000.parse(hcPmkid)!!, Hc22000.parse(hcEapol)!!)
        val pot = "${lines[0].raw}:password\n${lines[1].raw}:\$HEX[70617373776f7264]\n"
        val entries = HashcatTool.parsePotfile(pot)
        assertEquals(2, entries.size)
        assertEquals("password", entries[0].second)
        assertEquals("password", entries[1].second)
        val matches = HashcatTool.potfileMatches(lines, pot)
        assertEquals(2, matches.size)
        assertEquals("password", matches[0].third)
        val prog = HashcatTool.parseProgressLine("{\"status\":3,\"progress\":[123,456]}")
        assertEquals("Running", prog!!.status); assertEquals(123L, prog.progress); assertEquals(456L, prog.total)
        val paused = HashcatTool.parseProgressLine("{\"status\":4}")
        assertEquals("Paused", paused!!.status)
        assertNull(HashcatTool.parseProgressLine("plain line"))
        assertEquals("status...: Running\n", HashcatTool.parseProgressLine("Status...........: Running")!!.let { "status...: ${it.status}\n" })
        assertTrue(HashcatTool.hashFileText(lines).startsWith("WPA*01*"))
    }

    @Test fun vaultPersistsCapturesAndManualCredentialsAcrossReload() {
        val tmp = Files.createTempDirectory("vault").toFile()
        try {
            val captures = CaptureFiles(tmp)
            val ap = li.power.app.wifitandroid.model.AccessPoint("aa:bb:cc:dd:ee:ff").apply {
                ssid = "TestSSID"; ssidBytes = "TestSSID".toByteArray()
            }
            File(tmp, "TestSSID_aa-bb-cc-dd-ee-ff.hc22000").writeText(hcEapol + "\n" + hcPmkid + "\n")
            captures.saveCredential("WPS_PIN", ap, "12345670", "pin")
            val vault = VaultStore(tmp)
            val caps = vault.refresh()
            assertTrue(caps.any { it.kind == "HS" && it.fileName.endsWith(".hc22000") })
            assertTrue(caps.any { it.kind == "WPS_PIN" && it.value == "12345670" })
            assertEquals(2, vault.allHcLines().size)
            assertEquals(1, vault.hc22000Files().size)
            val added = vault.addCredential("WPA_PSK", "TestSSID", "aa:bb:cc:dd:ee:ff", "password", "manual", 1700000000)
            assertNotNull(added)
            assertEquals(1, vault.credentials().size)
            assertEquals("password", vault.findCredential("WPA_PSK", "aa:bb:cc:dd:ee:ff")?.value)
            // reload from disk
            val reloaded = VaultStore(tmp)
            val creds = reloaded.credentials()
            assertEquals(1, creds.size)
            assertEquals("password", creds[0].value)
            assertEquals("manual", creds[0].note)
            assertEquals("TestSSID", creds[0].ssid)
            assertTrue(reloaded.deleteCredential(creds[0].id))
            assertTrue(VaultStore(tmp).credentials().isEmpty())
            // export helper resolves only files inside the vault directory
            val hc = File(tmp, "TestSSID_aa-bb-cc-dd-ee-ff.hc22000")
            val hcItem = caps.first { it.fileName == hc.name }
            assertEquals(hc.canonicalFile, reloaded.fileFor(hcItem)?.canonicalFile)
            assertNull(reloaded.fileFor(hcItem.copy(fileName = "../outside.hc22000")))
            assertNull(reloaded.fileFor(hcItem.copy(fileName = "missing.pcap")))
            // deleting a capture file removes it on refresh
            assertTrue(reloaded.deleteCapture(hcItem))
            assertTrue(VaultStore(tmp).refresh().none { it.fileName == hc.name })
        } finally { tmp.deleteRecursively() }
    }

    @Test fun crackingSettingsPersistInSessionState() {
        val st = SessionState(settings = EngineSettings(
            autoCrackEnabled = true, autoCrackDefaults = false, autoCrackSsidVariants = true,
            autoCrackWordlists = listOf("/sdcard/wl.txt", "/data/wl2.txt"),
            hashcatPath = "/data/local/bin/hashcat", hashcatArgs = "-O -w 3",
            hashcatWordlists = listOf("/sdcard/rockyou.txt")
        ))
        val back = SessionStateCodec.decode(SessionStateCodec.encode(st))
        assertTrue(back.settings.autoCrackEnabled)
        assertFalse(back.settings.autoCrackDefaults)
        assertTrue(back.settings.autoCrackSsidVariants)
        assertEquals(listOf("/sdcard/wl.txt", "/data/wl2.txt"), back.settings.autoCrackWordlists)
        assertEquals("/data/local/bin/hashcat", back.settings.hashcatPath)
        assertEquals("-O -w 3", back.settings.hashcatArgs)
        assertEquals(listOf("/sdcard/rockyou.txt"), back.settings.hashcatWordlists)
    }
}
