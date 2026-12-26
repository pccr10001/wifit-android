package li.power.app.wifitandroid

import li.power.app.wifitandroid.chips.rtl8821cu.*
import li.power.app.wifitandroid.dot11.hexToBytes
import li.power.app.wifitandroid.dot11.hex
import org.junit.Assert.*
import org.junit.Test

class Rtl8821cuCoreTest {
    private class FakeTransport(
        val efusePhys: ByteArray? = null,
        val reads: Map<Int, Int> = emptyMap()
    ) : Rtl8821cuTransport() {
        val mem = HashMap<Int, Byte>()
        val writes = ArrayList<Triple<String, Int, Int>>()
        var efuseAddr = 0
        var fixedReads = false
        override fun read8(addr: Int): Int {
            if (efusePhys != null && addr == 0x30) return 0x80000000.toInt() or (efusePhys[efuseAddr and 0x1FF].toInt() and 0xFF)
            if (!fixedReads) mem[addr]?.let { return it.toInt() and 0xFF }
            return (reads[addr] ?: 0) and 0xFF
        }
        override fun read16(addr: Int): Int {
            if (efusePhys != null && addr == 0x30) return 0x80000000.toInt() or (efusePhys[efuseAddr and 0x1FF].toInt() and 0xFF)
            reads[addr]?.let { return it and 0xFFFF }
            return read8(addr) or (read8(addr + 1) shl 8)
        }
        override fun read32(addr: Int): Int {
            if (efusePhys != null && addr == 0x30) return 0x80000000.toInt() or (efusePhys[efuseAddr and 0x1FF].toInt() and 0xFF)
            reads[addr]?.let { return it }
            return read8(addr) or (read8(addr + 1) shl 8) or (read8(addr + 2) shl 16) or (read8(addr + 3) shl 24)
        }
        override fun write8(addr: Int, v: Int) { mem[addr] = (v and 0xFF).toByte(); writes.add(Triple("W8", addr, v and 0xFF)) }
        override fun write16(addr: Int, v: Int) {
            mem[addr] = (v and 0xFF).toByte(); mem[addr + 1] = ((v ushr 8) and 0xFF).toByte()
            writes.add(Triple("W16", addr, v and 0xFFFF))
        }
        override fun write32(addr: Int, v: Int) {
            if (addr == 0x30) efuseAddr = (v ushr 8) and 0x3FF
            mem[addr] = (v and 0xFF).toByte(); mem[addr + 1] = ((v ushr 8) and 0xFF).toByte()
            mem[addr + 2] = ((v ushr 16) and 0xFF).toByte(); mem[addr + 3] = ((v ushr 24) and 0xFF).toByte()
            writes.add(Triple("W32", addr, v))
        }
        override fun writeN(addr: Int, data: ByteArray) {
            for ((i, b) in data.withIndex()) mem[addr + i] = b
        }
        val bulks = ArrayList<ByteArray>()
        override fun bulkOut(pipeIndex: Int, data: ByteArray) { bulks.add(data) }
        override fun usbWritePort(bulkoutId: Int, data: ByteArray) { bulks.add(data) }
    }

    private fun packBlock(blk: Int, words: Map<Int, Pair<Int, Int>>): ByteArray {
        var wordEn = 0x0F
        for (w in words.keys) wordEn = wordEn and (1 shl w).inv()
        val out = java.io.ByteArrayOutputStream()
        if (blk < 16) out.write((blk shl 4) or wordEn)
        else {
            out.write(((blk and 7) shl 5) or 0x0F)
            out.write(((blk shr 3) shl 4) or wordEn)
        }
        for (w in 0 until 4) {
            val v = words[w] ?: continue
            out.write(v.first); out.write(v.second)
        }
        return out.toByteArray()
    }

    private fun efusePhys(): ByteArray {
        val m = ByteArray(512) { 0xFF.toByte() }
        val body = packBlock(0, mapOf(0 to Pair(0x29, 0x81))) +
            packBlock(24, mapOf(0 to Pair(0xFF, 0x00), 1 to Pair(0xFF, 0x41))) +
            packBlock(25, mapOf(1 to Pair(0x22, 0xFF)))
        body.copyInto(m, 0)
        return m
    }

    private val defaultReads = mapOf(
        0x000A to 0x20, 0x00FC to 0x09, 0x0080 to 0xC078, 0x01A0 to 0x19, 0x00F1 to 0x40,
        0x00F5 to 0x01, 0x0006 to 0x02, 0x0205 to 0x80, 0x1703 to 0x20, 0x041A to 0xFF,
        0x041B to 0x06, 0x8A00 to 0xFF01
    )

    @Test fun efuseParserAndReadEfuseMatchPython() {
        val phys = efusePhys()
        val log = Rtl8821cuEfuse.eepromParser(phys)
        assertEquals("2981ffff", log.copyOfRange(0, 4).hex())
        val t = FakeTransport(phys, defaultReads)
        val info = Rtl8821cuEfuse.readEfuse(t)
        assertFalse(info.bautoloadFailFlag)
        assertFalse(info.btCoexist)
        assertEquals(0x22, info.rfeType)
        assertEquals(1, info.singleAntPath)
        assertEquals(1, info.antNum)
        assertEquals(0, info.crystalCap)
        assertEquals(0x12, info.eepromThermal)
        assertEquals(0, info.txBbswing2g)
        assertEquals(0, info.txBbswing5g)
        assertEquals("ffffffffffff", Rtl8821cuEfuse.macAddress(info).hex())
        // chip-id & chip-version decode
        assertEquals(Pair(0x09, 4), Rtl8821cuChipId.mountGetChipInfo(FakeTransport(reads = defaultReads)))
        Rtl8821cuChipId.phyCfgUsb8821c(4)
        val tcv = FakeTransport(reads = mapOf(0x00F0 to 0x4000, 0x00F4 to 0x10000000, 0x0068 to 0, 0x00F1 to 0x40))
        val cv = Rtl8821cuChipId.readChipVersion(tcv)
        assertEquals(4, cv.cut)
        assertEquals(1, cv.romVer)
        // kfree thermal trim sample: 0xE9 -> +4; 2g gain 0
        val info2 = info.copy(physMap = ByteArray(512).also { it[0x1EF] = 0xE9.toByte(); it[0x1EE] = 0 })
        assertEquals(4, Rtl8821cuEfuse.thermalOffset(info2))
        assertEquals(0, Rtl8821cuEfuse.kfree2gGain(info2))
        assertThrows(li.power.app.wifitandroid.chips.common.BringUpException::class.java) { Rtl8821cuChipId.mountGetChipInfo(FakeTransport(reads = mapOf(0xFC to 0x0A))) }
        assertThrows(li.power.app.wifitandroid.chips.common.BringUpException::class.java) { Rtl8821cuChipId.phyCfgUsb8821c(6) }
    }

    @Test fun txPowerAndTxDescriptorMatchPythonGroundTruth() {
        val info = Rtl8821cuEfuse.readEfuse(FakeTransport(efusePhys(), defaultReads))
        assertEquals(45, Rtl8821cuTxPower.phyGetTxPowerIndex(info, 1, "cck", 1))
        assertEquals(44, Rtl8821cuTxPower.phyGetTxPowerIndex(info, 1, "ofdm", 1))
        assertEquals(44, Rtl8821cuTxPower.phyGetTxPowerIndex(info, 1, "ht", 1))
        assertEquals(44, Rtl8821cuTxPower.phyGetTxPowerIndex(info, 1, "vht", 1))
        assertEquals(39, Rtl8821cuTxPower.phyGetTxPowerIndex(info, 0, "ofdm", 36))
        assertEquals(39, Rtl8821cuTxPower.phyGetTxPowerIndex(info, 0, "ht", 36))
        assertEquals(39, Rtl8821cuTxPower.phyGetTxPowerIndex(info, 0, "vht", 165))
        val t = FakeTransport(efusePhys(), defaultReads)
        t.usbBulkOutSize = 512
        Rtl8821cuTxPower.setTxPowerLevel(t, info, 1)
        assertEquals(0x2D2D2D2D, t.read32(0x1D00))
        assertEquals(0x2C2C2C2C, t.read32(0x1D04))
        assertEquals(0x2C2C2C2C, t.read32(0x1D08))
        assertEquals(0x2C2C2C2C, t.read32(0x1D0C))
        assertEquals(0x2C2C2C2C, t.read32(0x1D10))
        val payload = hexToBytes("c0003a01ffffffffffff021122334455aabbccddeeff0000") + byteArrayOf(0x07, 0x00)
        val desc = Rtl8821cuTx.buildMgntTxdesc(t, payload, qsel = Rtl8821cuTx.QSEL_MGNT)
        assertEquals(
            "1a00308501120800000000000001000000001a0000000000010000003896000000800000000000000000000000000000c0003a01ffffffffffff021122334455aabbccddeeff00000700",
            desc.hex()
        )
    }

    @Test fun rxDecodeRssiAndConditionalTableWalkMatchPython() {
        assertEquals(-78, Rtl8821cuRx.decodeRssi(byteArrayOf(0x01, 0x20) + ByteArray(22), false, 1))
        assertEquals(-80, Rtl8821cuRx.decodeRssi(byteArrayOf(0x02, 0x1E) + ByteArray(22), false, 1))
        assertEquals(-110, Rtl8821cuRx.decodeRssi(byteArrayOf(0x03, 0x20) + ByteArray(22), false, 1))
        val cck = ByteArray(24).also { it[0] = 0; it[1] = 0x10; it[13] = 0x25; it[14] = 0x80.toByte() }
        assertEquals(-34, Rtl8821cuRx.decodeRssi(cck, false, 1))
        assertEquals(-84, Rtl8821cuRx.decodeRssi(cck, true, 1))
        assertFalse(Rtl8821cuPhyCond.checkPositive(PhyCondConfig(cut = 4, rfe = 4, packageType = 1), 0))
        assertTrue(Rtl8821cuPhyCond.checkPositive(PhyCondConfig(cut = 0, rfe = 0, packageType = 0), 0))
        assertFalse(Rtl8821cuPhyCond.checkPositive(PhyCondConfig(cut = 4, rfe = 4, packageType = 0), 0x04040F00))
        // conditional walker: IF matched row, ELSE/ENDIF gating
        val table = arrayOf(
            longArrayOf(0x80000000L, 0L), // IF cond 0 (matches cut0/rfe0/pkg0)
            longArrayOf(0x40000000L, 0L), // negative-condition marker -> checkPositive true
            longArrayOf(0x0100L, 0x11L),
            longArrayOf(0x90000055L, 0L), // ELSEIF with rfe 0x55 (doesn't match current rfe 0)
            longArrayOf(0x40000000L, 0L),
            longArrayOf(0x0200L, 0x22L),
            longArrayOf(0xA0000000L, 0L), // ELSE (IF already matched)
            longArrayOf(0x0200L, 0x22L),
            longArrayOf(0xB0000000L, 0L), // ENDIF
            longArrayOf(0x0300L, 0x33L)
        )
        val applied = ArrayList<Pair<Long, Long>>()
        Rtl8821cuPhyCond.walk(table, PhyCondConfig(cut = 0, rfe = 0, packageType = 0)) { a, v -> applied.add(Pair(a, v)) }
        assertEquals(listOf(Pair(0x100L, 0x11L), Pair(0x300L, 0x33L)), applied)
    }

    @Test fun macActiveMonitorWritesAndRestoresEfuseMac() {
        val info = Rtl8821cuEfuse.readEfuse(FakeTransport(efusePhys(), defaultReads))
        val t = FakeTransport(efusePhys(), defaultReads)
        val forged = hexToBytes("021122334455")
        Rtl8821cuMac.setMacAddr(t, forged)
        assertArrayEquals(forged, ByteArray(6) { t.read8(Rtl8821cuMac.REG_MACID + it).toByte() })
        val real = Rtl8821cuEfuse.macAddress(info)
        Rtl8821cuMac.setMacAddr(t, real)
        assertArrayEquals(real, ByteArray(6) { t.read8(Rtl8821cuMac.REG_MACID + it).toByte() })
    }

    @Test fun channelTune2gAnd5gRunsThroughTransport() {
        val info = Rtl8821cuEfuse.readEfuse(FakeTransport(efusePhys(), defaultReads))
        val t = FakeTransport(efusePhys(), defaultReads)
        t.currentChannel = 0
        t.currentBand = Rtl8821cuChan.BAND_MAX
        Rtl8821cuChan.setChannel(t, info, 1)
        assertEquals(1, t.currentChannel)
        assertEquals(0, t.currentBand)
        assertEquals(1, t.CurrentCenterFrequencyIndex1)
        assertTrue(t.writes.any { it.first == "W32" && it.second == 0x0C90 })
        Rtl8821cuChan.setChannel(t, info, 36)
        assertEquals(36, t.currentChannel)
        assertEquals(1, t.currentBand)
        assertTrue(t.writes.any { it.first == "W32" && it.second == 0x0860 && (it.third and 0x1FFE0000) != 0 })
        assertThrows(li.power.app.wifitandroid.chips.common.SetChannelException::class.java) { Rtl8821cuChan.validateChannel(999) }
    }
    @Test fun coldBringupPhasesRunToCompletionOnFakeTransport() {
        val t = FakeTransport(efusePhys(), defaultReads)
        t.fixedReads = true
        t.usbSpeed = Rtl8821cuTransport.RTW_USB_SPEED_2
        t.usbBulkOutSize = 512
        t.rtOutPipe = mutableListOf(0x05, 0x06, 0x08)
        val fwFile = listOf(java.io.File("src/main/assets/firmware/rtl8821cu_fw_nic.bin"), java.io.File("app/src/main/assets/firmware/rtl8821cu_fw_nic.bin")).firstOrNull { it.isFile }
            ?: throw AssertionError("firmware asset not found")
        val fw = fwFile.readBytes()
        assertEquals(138984, fw.size)
        val info = Rtl8821cuBringup.phaseChipInfo(t)
        assertEquals(0x22, info.rfeType)
        assertEquals(4, info.chipVer)
        Rtl8821cuBringup.phaseFwCaps(t, info, fw)
        assertEquals(4, info.phydmRfeType)
        assertEquals(1, info.phydmPackageType)
        assertEquals(0, info.defaultRfSet)
        val dm = Rtl8821cuBringup.phaseHalInit(t, info, fw)
        assertTrue(dm.cckNRx >= 1)
        Rtl8821cuBringup.phaseIface(t, info)
        assertEquals(1, t.currentChannel)
        Rtl8821cuBringup.phaseMonitor(t, info)
        assertTrue(t.bulks.isNotEmpty())
        assertTrue(t.writes.any { it.first == "W32" && it.second == 0x06C0 && it.third == 0xAAAAAAAA.toInt() })
    }

    @Test fun rxDescriptorAndIterFramesMatchPythonFixture() {
        fun rxPkt(dw0: Int, body: ByteArray, c2h: Boolean = false): ByteArray {
            val desc = ByteArray(24)
            desc[0] = (dw0 and 0xFF).toByte(); desc[1] = ((dw0 ushr 8) and 0xFF).toByte()
            desc[2] = ((dw0 ushr 16) and 0xFF).toByte(); desc[3] = ((dw0 ushr 24) and 0xFF).toByte()
            if (c2h) { desc[11] = 0x10 } else { desc[8] = 0 }
            val pkt = desc + body
            val pad = (8 - (pkt.size % 8)) % 8
            return pkt + ByteArray(pad)
        }
        val mpdu = byteArrayOf(0x80.toByte(), 0x00) + ByteArray(22) + ByteArray(4)
        val normal = rxPkt(mpdu.size, mpdu)
        val frames = Rtl8821cuRx.iterFrames(normal, false, 1)
        assertEquals(1, frames.size)
        assertArrayEquals(mpdu.copyOfRange(0, 24), frames[0].first)
        assertEquals(0, frames[0].second)
        val descN = Rtl8821cuRx.queryRxDesc(normal.copyOfRange(0, 24))
        assertEquals(mpdu.size, descN.pktLen)
        assertEquals(0, descN.pktRptType)
        assertFalse(descN.crcErr)
        assertEquals(0, descN.drvinfoSz)
        assertFalse(descN.physt)
        val c2hDesc = rxPkt((1 shl 14) or (3 shl 16) or (1 shl 24) or 8, ByteArray(8), c2h = true)
        val d = Rtl8821cuRx.queryRxDesc(c2hDesc.copyOfRange(0, 24))
        assertEquals(4, d.pktRptType)
        assertFalse(d.crcErr)
        assertEquals(0, d.drvinfoSz)
        // CRC-error packet ends the buffer walk (matches wifit3 test_rx.py)
        val bad = rxPkt((1 shl 14) or mpdu.size, mpdu) + rxPkt(mpdu.size, mpdu)
        assertTrue(Rtl8821cuRx.iterFrames(bad, false, 1).isEmpty())
    }

    @Test fun bulkoutIdMappingFollowsQueueSelectAndPqMap() {
        val t = FakeTransport()
        t.usbBulkOutSize = 512
        val payload = ByteArray(24)
        val descMg = Rtl8821cuTx.buildMgntTxdesc(t, payload, qsel = Rtl8821cuTx.QSEL_MGNT)
        // default pqMap entries are EXTRA -> bulkout id 3 for MGNT
        t.pqMap[Rtl8821cuTransport.HALMAC_PQ_MAP_MG] = Rtl8821cuTransport.HALMAC_DMA_MAPPING_EXTRA
        assertEquals(3, t.rtwHalMacUsbGetBulkoutId(descMg))
        t.pqMap[Rtl8821cuTransport.HALMAC_PQ_MAP_MG] = Rtl8821cuTransport.HALMAC_DMA_MAPPING_HIGH
        assertEquals(0, t.rtwHalMacUsbGetBulkoutId(descMg))
        t.pqMap[Rtl8821cuTransport.HALMAC_PQ_MAP_MG] = Rtl8821cuTransport.HALMAC_DMA_MAPPING_NORMAL
        assertEquals(1, t.rtwHalMacUsbGetBulkoutId(descMg))
        t.pqMap[Rtl8821cuTransport.HALMAC_PQ_MAP_BE] = Rtl8821cuTransport.HALMAC_DMA_MAPPING_LOW
        val descBe = Rtl8821cuTx.buildMgntTxdesc(t, payload, qsel = Rtl8821cuTransport.HALMAC_QSEL_BE)
        assertEquals(2, t.rtwHalMacUsbGetBulkoutId(descBe))
    }

}
