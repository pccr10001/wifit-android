package li.power.app.wifitandroid

import li.power.app.wifitandroid.core.EngineSettings
import li.power.app.wifitandroid.core.RecoveryBackoff
import li.power.app.wifitandroid.persist.*
import org.junit.Assert.*
import org.junit.Test

class PlatformTest {
    @Test fun recoveryBackoffIsBoundedAndIncreasing() {
        assertEquals(1_000L, RecoveryBackoff.delayForAttempt(0))
        assertEquals(2_000L, RecoveryBackoff.delayForAttempt(1))
        assertEquals(4_000L, RecoveryBackoff.delayForAttempt(2))
        assertEquals(8_000L, RecoveryBackoff.delayForAttempt(3))
        assertEquals(30_000L, RecoveryBackoff.delayForAttempt(5))
        assertEquals(30_000L, RecoveryBackoff.delayForAttempt(99))
        assertFalse(RecoveryBackoff.isExhausted(0))
        assertFalse(RecoveryBackoff.isExhausted(7))
        assertTrue(RecoveryBackoff.isExhausted(8))
        assertTrue(RecoveryBackoff.isExhausted(20))
    }

    @Test fun sessionStateRoundTripPreservesData() {
        val st = SessionState(
            logs = listOf("hello\tworld", "✓ PMKID"),
            focusBssid = "aa:bb:cc:dd:ee:ff",
            settings = EngineSettings(
                dwellMs = 500, dfsEnabled = true, paused = true, hideSilenced = true,
                disabledChannels = setOf(1, 6), nicknames = mapOf("aa:bb:cc:dd:ee:ff" to "Home AP"),
                silenced = setOf("11:22:33:44:55:66"), filterText = "home", filterEncryption = "WPA",
                filterBand = "BAND_2_4", filterChannels = setOf(1, 6), filterMinSignal = -80, sortBy = "CHANNEL",
                ascending = true, preferredVidPid = "0bda:0811"
            ),
            aps = listOf(PersistedAp(
                "aa:bb:cc:dd:ee:ff", "TestAP", "TestAP".toByteArray(), 6, "WPA2-PSK-CCMP",
                listOf("PSK"), listOf(2), true, false, "CCMP", 12, 1234.5, false, false, true, false, false,
                "Realtek", true, false, "2.0", 0x188, 4, true, byteArrayOf(1, 2, 3), byteArrayOf(0x30, 0x14),
                2, "beacon", -42, "Acme", "ModelX", "DevName", 7, 100.0, 30, 4
            )),
            handshakes = listOf(PersistedHandshake("aa:bb:cc:dd:ee:ff", "02:11:22:33:44:55", byteArrayOf(9), byteArrayOf(0xaa.toByte()),
                2, 2, listOf(2), false, true, listOf(PersistedHandshakeMsg(1, "0102030405060708", ByteArray(32) { 1 }, ByteArray(16),
                    byteArrayOf(5, 6), 55.5, 2, false, byteArrayOf(7, 8, 9))))),
            saeCommits = listOf(PersistedSae("aa:bb:cc:dd:ee:ff", "12345678901234567890", "111", "222", 0, 19,
                byteArrayOf(1, 2, 3, 4, 5, 6), byteArrayOf(7, 8, 9, 10, 11, 12))),
            clients = listOf(PersistedClient("02:11:22:33:44:55", "aa:bb:cc:dd:ee:ff", -48, 9, 2, 88.0)),
            scanChannels = listOf(1, 6, 36, 40)
        )
        val encoded = SessionStateCodec.encode(st)
        val back = SessionStateCodec.decode(encoded)
        assertEquals(st.logs, back.logs)
        assertEquals(st.focusBssid, back.focusBssid)
        assertEquals(st.settings, back.settings)
        assertEquals(st.scanChannels, back.scanChannels)
        assertEquals(1, back.aps.size)
        val ap = back.aps[0]
        assertEquals("TestAP", ap.ssid)
        assertTrue(ap.ssidBytes!!.contentEquals("TestAP".toByteArray()))
        assertEquals("WPA2-PSK-CCMP", ap.encryption)
        assertEquals(listOf(2), ap.akmSuites)
        assertEquals(6, ap.channel)
        assertEquals(-42, ap.signal)
        assertEquals(1, back.handshakes.size)
        assertEquals(1, back.handshakes[0].messages.size)
        assertEquals(1, back.handshakes[0].messages[0].msgNum)
        assertTrue(back.handshakes[0].messages[0].raw.contentEquals(byteArrayOf(7, 8, 9)))
        assertTrue(back.handshakes[0].pmkid!!.contentEquals(byteArrayOf(0xaa.toByte())))
        assertEquals(1, back.saeCommits.size)
        assertEquals("12345678901234567890", back.saeCommits[0].scalar)
        assertEquals(1, back.clients.size)
        assertEquals(-48, back.clients[0].signal)
    }

    @Test fun legacyV1StateMigratesDefaultSortToChannel() {
        val legacy = "WIFITSTATE1\nSET\tsortBy\tSIGNAL\nSET\tascending\t0\n"
        val st = SessionStateCodec.decode(legacy)
        assertEquals("CHANNEL", st.settings.sortBy)
        assertTrue(st.settings.ascending)
    }

    @Test fun corruptedStateDecodesToEmpty() {
        assertTrue(SessionStateCodec.decode("garbage").aps.isEmpty())
        assertTrue(SessionStateCodec.decode("").logs.isEmpty())
    }
}
