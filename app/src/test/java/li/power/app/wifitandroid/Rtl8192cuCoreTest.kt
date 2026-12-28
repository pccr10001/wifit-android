package li.power.app.wifitandroid

import li.power.app.wifitandroid.chips.rtl8192cu.*
import li.power.app.wifitandroid.dot11.hex
import li.power.app.wifitandroid.dot11.hexToBytes
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

class Rtl8192cuCoreTest {
    private data class Ev(val op: Int, val addr: Int, val value: Int, val chunk: ByteArray?)

    private class FakeIo(
        sysCfg: Int = 0x04400735,
        rfOpt1: Int = 0x02
    ) : Rtl8192cuRegisterIo {
        val mem = ByteArray(0x10000)
        val events = ArrayList<Ev>()
        var efuseLow = 0
        var efuseHigh = 0
        val efuse: ByteArray = buildEfuse(rfOpt1)

        init {
            mem[0x0A] = 0x20
            mem[0xFE66] = 0x01
            mem[0xFE67] = 0x01
            mem[0xF0] = (sysCfg and 0xFF).toByte()
            mem[0xF1] = ((sysCfg ushr 8) and 0xFF).toByte()
            mem[0xF2] = ((sysCfg ushr 16) and 0xFF).toByte()
            mem[0xF3] = ((sysCfg ushr 24) and 0xFF).toByte()
        }

        private fun efuseOff(): Int = efuseLow or (efuseHigh shl 8)

        private fun ev(op: Int, addr: Int, value: Int, chunk: ByteArray? = null) {
            events.add(Ev(op, addr and 0xFFFF, value, chunk))
        }

        override fun read8(addr: Int): Int {
            val a = addr and 0xFFFF
            val v = when (a) {
                0x04 -> 0x02
                0x30 -> efuse[efuseOff() and 0x1FF].toInt() and 0xFF
                0x33 -> 0x80
                0x80 -> 0x44
                else -> mem[a].toInt() and 0xFF
            }
            ev(1, a, v)
            return v and 0xFF
        }

        override fun read16(addr: Int): Int {
            val a = addr and 0xFFFF
            val v = if (a == 0x04) 0x0002
            else (mem[a].toInt() and 0xFF) or ((mem[(a + 1) and 0xFFFF].toInt() and 0xFF) shl 8)
            ev(2, a, v and 0xFFFF)
            return v and 0xFFFF
        }

        override fun read32(addr: Int): Int {
            val a = addr and 0xFFFF
            val v = when (a) {
                0x04 -> 0x00000002
                0x1E0 -> 0
                0x30 -> Int.MIN_VALUE or (efuse[efuseOff() and 0x1FF].toInt() and 0xFF)
                0x80 -> 0x44
                else -> (mem[a].toInt() and 0xFF) or
                    ((mem[(a + 1) and 0xFFFF].toInt() and 0xFF) shl 8) or
                    ((mem[(a + 2) and 0xFFFF].toInt() and 0xFF) shl 16) or
                    ((mem[(a + 3) and 0xFFFF].toInt() and 0xFF) shl 24)
            }
            ev(3, a, v)
            return v
        }

        override fun write8(addr: Int, value: Int) {
            val a = addr and 0xFFFF
            val v = value and 0xFF
            ev(4, a, v)
            if (a == 0x31) efuseLow = v
            else if (a == 0x32) efuseHigh = v and 0x03
            mem[a] = v.toByte()
        }

        override fun write16(addr: Int, value: Int) {
            val a = addr and 0xFFFF
            val v = value and 0xFFFF
            ev(5, a, v)
            mem[a] = (v and 0xFF).toByte()
            mem[(a + 1) and 0xFFFF] = ((v ushr 8) and 0xFF).toByte()
        }

        override fun write32(addr: Int, value: Int) {
            val a = addr and 0xFFFF
            ev(6, a, value)
            for (i in 0 until 4) {
                mem[(a + i) and 0xFFFF] = ((value ushr (8 * i)) and 0xFF).toByte()
            }
        }

        override fun writeChunk(addr: Int, data: ByteArray) {
            val a = addr and 0xFFFF
            val copy = data.copyOf()
            ev(7, a, 0, copy)
            for (i in copy.indices) {
                mem[(a + i) and 0xFFFF] = copy[i]
            }
        }

        fun sha256(): String {
            val out = ByteArrayOutputStream()
            for (e in events) {
                out.write(e.op)
                out.write(e.addr and 0xFF)
                out.write((e.addr ushr 8) and 0xFF)
                if (e.op == 7) {
                    val chunk = e.chunk ?: ByteArray(0)
                    val len = chunk.size
                    for (i in 0 until 4) out.write((len ushr (8 * i)) and 0xFF)
                    out.write(chunk)
                } else {
                    for (i in 0 until 4) out.write((e.value ushr (8 * i)) and 0xFF)
                }
            }
            val md = MessageDigest.getInstance("SHA-256")
            return md.digest(out.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        }
    }

    companion object {
        private fun buildEfuse(rfOpt1: Int = 0x02): ByteArray {
            val logical = ByteArray(128)
            fun w16(off: Int, v: Int) {
                logical[off] = (v and 0xFF).toByte()
                logical[off + 1] = ((v ushr 8) and 0xFF).toByte()
            }
            w16(0x00, 0x8129)
            w16(0x0A, 0x0BDA)
            w16(0x0C, 0x8176)
            w16(0x0E, 0x103C)
            w16(0x10, 0x1629)
            val mac = hexToBytes("0266778899aa")
            for (i in 0 until 6) logical[0x16 + i] = mac[i]
            for (i in 0 until 3) {
                logical[0x5A + i] = 0x1b
                logical[0x5A + 3 + i] = 0x1b
                logical[0x60 + i] = 0x1b
                logical[0x60 + 3 + i] = 0x1b
                logical[0x66 + i] = 0x00
                logical[0x6F + i] = 0x00
                logical[0x6F + 3 + i] = 0x00
                logical[0x69 + i] = 0x00
                logical[0x6C + i] = 0x00
            }
            logical[0x75] = 0x00
            logical[0x76] = 0x00
            logical[0x77] = 0x00
            logical[0x78] = 0x0c
            logical[0x79] = rfOpt1.toByte()
            logical[0x7E] = 0x01
            logical[0x7F] = 0x00
            val phys = ByteArray(512) { 0xFF.toByte() }
            for (s in 0 until 16) {
                phys[s * 9] = ((s shl 4) and 0xFF).toByte()
                for (k in 0 until 8) phys[s * 9 + 1 + k] = logical[s * 8 + k]
            }
            phys[0x1FA] = 0xFE.toByte()
            return phys
        }

        private fun buildFw(): ByteArray {
            val hdr = ByteArray(32)
            hdr[0] = 0xC0.toByte()
            hdr[1] = 0x92.toByte()
            hdr[4] = 0x52
            hdr[5] = 0x00
            hdr[6] = 0x02
            val payload = ByteArray(200) { ((it * 7 + 3) and 0xFF).toByte() }
            return hdr + payload
        }

        private const val BRINGUP_SHA256 = "f42da4cefbed292356c4f688ec39bc365b17a1bd4ce7838b3ada11e10a7cd5f8"
        private const val TWO_PATH_HP_SHA256 = "ca62bae8512177ac7700bf47a7c9434023a3149bcc11e4dd649ed60b107ba2da"
        private const val HIGH_PA_1T_SHA256 = "58b7f2214dcebe8f4b8e9029d74d6f6507180a3b62138d7d2941e4d81b9ec9d6"

        private val AP = hexToBytes("020000000001")
        private val STA = hexToBytes("020000000002")
        private val FCS = hexToBytes("deadbeef")

        private fun beacon(addr1: ByteArray = ByteArray(6) { 0xFF.toByte() }): ByteArray =
            hexToBytes("80000000") + addr1 + AP + AP + hexToBytes("1000") + ByteArray(12) + hexToBytes("000474657374")

        private fun rxDesc(
            pktLen: Int,
            drvinfoUnits: Int = 0,
            shift: Int = 0,
            phystatus: Boolean = false,
            crc: Boolean = false,
            icv: Boolean = false,
            swdec: Boolean = true,
            rxmcs: Int = 0,
            ht: Boolean = false,
            bw40: Boolean = false,
            paggr: Boolean = false,
            faggr: Boolean = false,
            tsfl: Int = 0
        ): ByteArray {
            val d = ByteArray(24)
            var dw0 = pktLen
            if (crc) dw0 = dw0 or (1 shl 14)
            if (icv) dw0 = dw0 or (1 shl 15)
            dw0 = dw0 or (drvinfoUnits shl 16)
            dw0 = dw0 or (shift shl 24)
            if (phystatus) dw0 = dw0 or (1 shl 26)
            if (swdec) dw0 = dw0 or (1 shl 27)
            var dw1 = 0
            if (paggr) dw1 = dw1 or (1 shl 14)
            if (faggr) dw1 = dw1 or (1 shl 15)
            var dw3 = rxmcs
            if (ht) dw3 = dw3 or (1 shl 6)
            if (bw40) dw3 = dw3 or (1 shl 9)
            putU32Le(d, 0, dw0)
            putU32Le(d, 4, dw1)
            putU32Le(d, 12, dw3)
            putU32Le(d, 20, tsfl)
            return d
        }

        private fun ofdmPhyStatus(gainA: Int, gainB: Int, pwdbAll: Int, rxevm0: Int = -20): ByteArray {
            val info = ByteArray(32)
            info[0] = gainA.toByte()
            info[1] = gainB.toByte()
            info[4] = pwdbAll.toByte()
            info[13] = (rxevm0 and 0xFF).toByte()
            info[15] = (-7 and 0xFF).toByte()
            info[16] = 9
            return info
        }

        private fun startedPriv(io: FakeIo = FakeIo()): Rtl8192cuPriv {
            val priv = Rtl8192cuPriv(io)
            priv.rtlhal.version = VERSION_NORMAL_TSMC_CHIP_88C
            priv.usb.state = USB_STATE_START
            priv.status = priv.status or BIT(RTL_STATUS_INTERFACE_START)
            setHalStart(priv.rtlhal)
            return priv
        }

        private fun channelTestPriv(io: FakeIo = FakeIo()): Rtl8192cuPriv {
            val priv = Rtl8192cuPriv(io)
            priv.rtlhal.version = VERSION_NORMAL_TSMC_CHIP_88C
            priv.rtlhal.state = _HAL_STATE_START
            priv.phy.rfMode = RF_OP_BY_SW_3WIRE
            priv.phy.numTotalRfpath = 1
            rtl92cPhyInitBbRfRegisterDefinition(priv)
            return priv
        }
    }

    private fun runReferenceBringUp(io: FakeIo): Rtl8192cuPriv {
        val priv = Rtl8192cuPriv(io)
        val fw = buildFw()
        val endpoints = listOf(
            UsbEndpointDescriptor(0x81, 2),
            UsbEndpointDescriptor(0x02, 2),
            UsbEndpointDescriptor(0x03, 2),
            UsbEndpointDescriptor(0x84, 3)
        )
        val probe = rtlUsbProbe(priv, endpoints, true) { name ->
            if (name == RTL8192CU_FW_TMSC) fw else throw IllegalStateException("missing $name")
        }
        assertEquals("rtl_usb_probe", 0, probe)
        assertEquals("rtl_usb_start", 0, rtlUsbStart(priv) { 0 })
        val flags = FIF_ALLMULTI or FIF_CONTROL or FIF_OTHER_BSS
        assertEquals(flags, rtlOpConfigureFilter(priv, flags, flags))
        fun tune(ch: Int) {
            val chandef = Rtl8192cuChanDef(hwValue = ch, centerFreq = ieee80211ChannelToFrequency(ch))
            priv.confCenterFreq = chandef.centerFreq
            rtlOpConfig(priv, IEEE80211_CONF_CHANGE_CHANNEL, chandef)
        }
        tune(1)
        rtlWatchdogWqCallback(priv)
        rtlWatchdogWqCallback(priv)
        tune(6)
        assertEquals(0, rtlOpAddInterface(priv, NL80211_IFTYPE_STATION, hexToBytes("02aabbccddee")))
        rtlOpRemoveInterface(priv)
        rtlOpStop(priv) { rtlUsbStop(priv) { } }
        return priv
    }

    @Test
    fun bringUpSequenceMatchesPythonReference() {
        val io = FakeIo()
        val priv = runReferenceBringUp(io)
        assertEquals("02:66:77:88:99:aa", priv.efuse.devAddr.hex().chunked(2).joinToString(":"))
        assertEquals(VERSION_NORMAL_TSMC_CHIP_88C, priv.rtlhal.version)
        assertEquals("event count", 2641, io.events.size)
        assertEquals("register trace hash", BRINGUP_SHA256, io.sha256())
        assertEquals(0, priv.efuse.boardType)
        assertEquals(2, priv.efuse.eepromRegulatory)
        assertEquals(0x0c, priv.efuse.eepromThermalmeter)
    }

    @Test
    fun twoPathHighPaBringUpMatchesPythonReference() {
        val io = FakeIo(sysCfg = 0x0C400735, rfOpt1 = 0x22)
        val priv = runReferenceBringUp(io)
        assertEquals(VERSION_NORMAL_TSMC_CHIP_92C, priv.rtlhal.version)
        assertEquals(RF_2T2R, priv.phy.rfType)
        assertEquals(2, priv.phy.numTotalRfpath)
        assertEquals(BOARD_USB_HIGH_PA, priv.efuse.boardType)
        assertEquals(1, priv.efuse.externalPa)
        assertEquals(RT_CID_819X_HP, priv.rtlhal.oemId)
        assertTrue(priv.ledctl.ledOpendrain)
        assertEquals("event count", 2766, io.events.size)
        assertEquals("register trace hash", TWO_PATH_HP_SHA256, io.sha256())
    }

    @Test
    fun firmwareNameSelectionAndHeader() {
        assertEquals(RTL8192CU_FW_TMSC, selectFirmwareName(0x10))
        assertEquals(RTL8192CU_FW_A, selectFirmwareName(0x30))
        assertEquals(RTL8192CU_FW_TMSC, selectFirmwareName(0x31))
        assertEquals(RTL8192CU_FW_A, selectFirmwareName(0x33))
        assertEquals(RTL8192CU_FW_B, selectFirmwareName(0x70))
        assertEquals(RTL8192CU_FW_B, selectFirmwareName(0x71))
        assertTrue(isFwHeaderExist(hexToBytes("c092")))
        assertTrue(isFwHeaderExist(hexToBytes("c588")))
        assertFalse(isFwHeaderExist(hexToBytes("d092")))
        assertFalse(isFwHeaderExist(ByteArray(0)))
    }

    @Test
    fun stampTxSeqAndTxDescriptorMatchPython() {
        val mgmt = hexToBytes(
            "80000000ffffffffffff021122334455021122334455000000000000000000000000000064000104000674657374"
        )
        val (stamped, next) = rtlStampTxSeq(mgmt, 0x123)
        assertEquals(0x124, next)
        // The mgmt frame has fragment 0, so seq_ctrl becomes (0x123 << 4) | 0.
        assertEquals((0x1230 and 0xFF).toByte(), stamped[22])
        assertEquals(((0x1230 ushr 8) and 0xFF).toByte(), stamped[23])
        // Low nibble of the first seq_ctrl byte is the fragment number and is preserved.
        val frag = mgmt.copyOf()
        frag[22] = ((frag[22].toInt() and 0xF0) or 0x05).toByte()
        val (stampedFrag, _) = rtlStampTxSeq(frag, 0x123)
        assertEquals((0x1235 and 0xFF).toByte(), stampedFrag[22])
        assertEquals(0x5, stampedFrag[22].toInt() and 0x0F)
        // Control frames have no sequence number.
        val ack = ByteArray(10) { 0xD4.toByte() }
        val (ctl, sameSeq) = rtlStampTxSeq(ack, 7)
        assertSame(ack, ctl)
        assertEquals(7, sameSeq)

        val io = FakeIo()
        val priv = Rtl8192cuPriv(io)
        priv.rtlhal.version = VERSION_NORMAL_TSMC_CHIP_88C
        priv.dm.useramask = true
        priv.rtlhal.state = _HAL_STATE_START
        priv.usb.state = USB_STATE_START
        priv.status = priv.status or BIT(RTL_STATUS_INTERFACE_START)

        val mgmtQueued = rtlUsbTx(priv, mgmt, Ieee80211TxInfo(rateIdx = 0, queueMapping = ieee80211SelectQueue80211(mgmt)))
        assertNotNull(mgmtQueued)
        assertEquals(RTL_TXQ_MGT, rtl8192cuMqToHwq(u16LeAt(mgmt, 0), 0))
        assertEquals(
            "2e00208d4012070000000000000000000001000000ff01000000000048610000",
            mgmtQueued!!.second.copyOfRange(0, 32).hex()
        )
        assertEquals(mgmt.toList(), mgmtQueued.second.copyOfRange(32, mgmtQueued.second.size).toList())

        val bcast = hexToBytes("08000000ffffffffffff0211223344550211223344990000000000000000000000000000")
        assertEquals(2, ieee80211SelectQueue80211(bcast))
        val bOut = rtlUsbTx(priv, bcast, Ieee80211TxInfo(rateIdx = 0, queueMapping = ieee80211SelectQueue80211(bcast)))!!
        assertEquals(
            "2400208d4000070000000000000000000001000000ff01000000000042730000",
            bOut.second.copyOfRange(0, 32).hex()
        )

        val ucast = hexToBytes("0800000002112233445502112233445502112233445500000000000000000000000000000000")
        val uOut = rtlUsbTx(priv, ucast, Ieee80211TxInfo(rateIdx = 0, queueMapping = ieee80211SelectQueue80211(ucast)))!!
        assertEquals(
            "2600208c4000070000000000000000000001000000ff01000000000040720000",
            uOut.second.copyOfRange(0, 32).hex()
        )

        // Stamped frame sequence lands in word3 bits 27..16.
        val stampedMgmt = stamped.copyOf()
        stampedMgmt[22] = (0x1235 and 0xFF).toByte()
        stampedMgmt[23] = ((0x1235 ushr 8) and 0xFF).toByte()
        val sOut = rtlUsbTx(priv, stampedMgmt, Ieee80211TxInfo(rateIdx = 0, queueMapping = 0))!!
        assertEquals("01230000", String.format("%08x", u32LeAt(sOut.second, 12)))

        // Descriptor checksum: XOR of the 16 little-endian u16 words with the field cleared.
        val desc = mgmtQueued.second.copyOfRange(0, 32)
        var xorAll = 0
        for (i in 0 until 16) xorAll = xorAll xor u16LeAt(desc, i * 2)
        assertEquals(0, xorAll)
        assertEquals((mgmtQueued.second.size - 32).toLong(), u16LeAt(desc, 0).toLong() and 0x3FFFL)
    }

    @Test
    fun rxDecodeMatchesPythonReference() {
        val io = FakeIo()
        val priv = Rtl8192cuPriv(io)
        priv.rtlhal.version = VERSION_NORMAL_TSMC_CHIP_88C
        priv.usb.state = USB_STATE_START
        priv.mac80211.bssid = hexToBytes("021122334455")
        priv.efuse.devAddr = hexToBytes("0266778899aa")
        priv.confCenterFreq = 2412

        val drv = ByteArray(32)
        drv[4] = 34
        drv[5] = 0x10
        val desc = ByteArray(24)
        val w0 = 28 or (4 shl 16) or (1 shl 26)
        putU32Le(desc, 0, w0)
        val frame = ByteArray(24)
        frame[0] = 0x08
        hexToBytes("0266778899aa").copyInto(frame, 4)
        hexToBytes("021122334455").copyInto(frame, 10)
        hexToBytes("021122334455").copyInto(frame, 16)
        val transfer = desc + drv + frame + hexToBytes("deadbeef")

        val skb = rtlRxCompleted(priv, transfer)
        assertNotNull(skb)
        val res = rtlRxWork(priv, skb!!)
        assertNotNull(res)
        val (mpdu, rxStatus) = res!!
        assertEquals(28, mpdu.size)
        assertEquals("080000000266778899aa0211223344550211223344550000deadbeef", mpdu.hex())
        assertEquals(2412, rxStatus.freq)
        assertTrue(rxStatus.decrypted)
        assertFalse(rxStatus.failedFcsCrc)
        assertEquals(RX_ENC_LEGACY, rxStatus.encoding)
        assertEquals(RATE_INFO_BW_20, rxStatus.bw)
        assertEquals(0, rxStatus.rateIdx)
        assertEquals(10, rxStatus.signal)
        assertEquals(28L, priv.stats.rxbytesunicast)
        assertEquals(-45, priv.stats.signalStrength)
        assertEquals(100, priv.stats.signalQuality)
        assertEquals(6, priv.dm.undecSmPwdb)
        assertEquals(0, priv.stats.recvSignalPower)
        assertEquals(1, priv.linkInfo.numRxInperiod)

        // CRC-error frames are freed in _rtl_usb_rx_process_noagg.
        val badDesc = desc.copyOf()
        putU32Le(badDesc, 0, w0 or BIT(14))
        val bad = badDesc + drv + frame + hexToBytes("deadbeef")
        assertNull(rtlRxWork(priv, bad))
        // ACK control frames are accepted (descriptor + 10-byte ACK + FCS), but transfers
        // shorter than descriptor + 10-byte 802.11 header are dropped.
        val ackDesc = ByteArray(24)
        putU32Le(ackDesc, 0, 14 or (1 shl 27))
        val ackTransfer = ackDesc + byteArrayOf(0xD4.toByte(), 0, 0, 0) + hexToBytes("021122334455") + hexToBytes("deadbeef")
        val ackSkb = rtlRxCompleted(priv, ackTransfer)
        assertNotNull(ackSkb)
        val ackRes = rtlRxWork(priv, ackSkb!!)
        assertNotNull(ackRes)
        assertEquals(10, ackRes!!.first.size - 4)
        assertNull(rtlRxCompleted(priv, ByteArray(33)))
    }

    @Test
    fun efuseParseMatchesPythonReference() {
        val io = FakeIo()
        val priv = Rtl8192cuPriv(io)
        priv.rtlhal.version = VERSION_NORMAL_TSMC_CHIP_88C
        rtl92cuReadEepromInfo(priv)
        assertFalse(priv.efuse.autoloadFailflag)
        assertTrue(priv.efuse.txpwrFromeprom)
        assertEquals(0x0BDA, priv.efuse.eepromVid)
        assertEquals(0x8176, priv.efuse.eepromDid)
        assertEquals(0x103C, priv.efuse.eepromSvid)
        assertEquals(0x1629, priv.efuse.eepromSmid)
        assertEquals("02:66:77:88:99:aa", priv.efuse.devAddr.hex().chunked(2).joinToString(":"))
        assertEquals(0, priv.efuse.boardType)
        assertEquals(2, priv.efuse.eepromRegulatory)
        assertEquals(0x0c, priv.efuse.eepromThermalmeter)
        assertEquals(0x0c, priv.efuse.thermalmeter[0])
        assertEquals(RT_CID_819X_HP, priv.rtlhal.oemId)
        assertTrue(priv.ledctl.ledOpendrain)
        assertEquals(0x1b, priv.efuse.txpwrlevelCck[RF90_PATH_A][0])
        assertEquals(0x1b, priv.efuse.txpwrlevelHt40_1s[RF90_PATH_B][13])
        assertEquals(0, priv.efuse.txpwrHt20diff[RF90_PATH_A][0])
        assertEquals(0, priv.efuse.legacyHtTxpowerdiff)
        assertEquals(0, rtl92cGetChnlGroup(0))
        assertEquals(0, rtl92cGetChnlGroup(2))
        assertEquals(1, rtl92cGetChnlGroup(3))
        assertEquals(1, rtl92cGetChnlGroup(8))
        assertEquals(2, rtl92cGetChnlGroup(9))
        assertEquals(2, rtl92cGetChnlGroup(13))

        // No EEPROM_EN -> autoload fail -> shadow map all 0xFF -> rtl_get_hwinfo rejects the map.
        val io2 = FakeIo()
        io2.mem[0x0A] = 0
        val priv2 = Rtl8192cuPriv(io2)
        priv2.rtlhal.version = VERSION_NORMAL_TSMC_CHIP_88C
        rtl92cuReadEepromInfo(priv2)
        assertTrue(priv2.efuse.autoloadFailflag)
        assertFalse(priv2.efuse.txpwrFromeprom)
        assertEquals(0, priv2.efuse.boardType)
        assertFalse(priv2.ledctl.ledOpendrain)
    }

    @Test
    fun channelPlanAndConfigMatchPythonReference() {
        assertEquals((1..14).toList(), Rtl8192cuDriver.SUPPORTED_CHANNELS)
        val io = FakeIo()
        val priv = Rtl8192cuPriv(io)
        priv.rtlhal.version = VERSION_NORMAL_TSMC_CHIP_88C
        priv.rtlhal.state = _HAL_STATE_START
        priv.phy.rfMode = RF_OP_BY_SW_3WIRE
        priv.phy.numTotalRfpath = 1
        rtl92cPhyInitBbRfRegisterDefinition(priv)
        for (ch in intArrayOf(1, 6, 13, 14)) {
            val chandef = Rtl8192cuChanDef(hwValue = ch, centerFreq = ieee80211ChannelToFrequency(ch))
            priv.confCenterFreq = chandef.centerFreq
            assertEquals(0, rtlOpConfig(priv, IEEE80211_CONF_CHANGE_CHANNEL, chandef))
            assertEquals(ch, priv.phy.currentChannel)
            assertEquals(ch, priv.phy.rfregChnlval[0] and 0x3FF)
            assertEquals(HT_CHANNEL_WIDTH_20, priv.phy.currentChanBw)
            assertFalse(priv.phy.swChnlInprogress)
            assertEquals(PRIME_CHNL_OFFSET_DONT_CARE, priv.mac80211.cur40PrimeSc)
            assertEquals(if (ch == 14) 2484 else 2407 + 5 * ch, ieee80211ChannelToFrequency(ch))
        }

        // Monitor filter flags on a freshly-initialised RCR (HW_VAR_RCR round trip through io).
        val rc = Rtl8192cuPriv(FakeIo())
        rc.rtlhal.version = VERSION_NORMAL_TSMC_CHIP_88C
        rc.mac80211.rxConf = 0xF000690E.toInt()
        val flags = FIF_ALLMULTI or FIF_CONTROL or FIF_OTHER_BSS
        assertEquals(flags, rtlOpConfigureFilter(rc, flags, flags))
        assertEquals(0xF000790F.toInt(), rc.mac80211.rxConf)
    }

    @Test
    fun highPaOnePathBringUpMatchesPythonReference() {
        val io = FakeIo(rfOpt1 = 0x22)
        val priv = runReferenceBringUp(io)
        assertEquals(VERSION_NORMAL_TSMC_CHIP_88C, priv.rtlhal.version)
        assertEquals(RF_1T1R, priv.phy.rfType)
        assertEquals(BOARD_USB_HIGH_PA, priv.efuse.boardType)
        assertEquals(1, priv.efuse.externalPa)
        assertEquals("event count", 2643, io.events.size)
        assertEquals("register trace hash", HIGH_PA_1T_SHA256, io.sha256())
    }

    @Test
    fun ofdmRxDecodeAndDescriptorShiftMatchPythonReference() {
        val priv = startedPriv()
        priv.confCenterFreq = 2437
        val mpdu = beacon() + FCS
        assertEquals(46, mpdu.size)
        val phy = ofdmPhyStatus(0x30, 0x20, 0x80)
        val transfer = rxDesc(
            mpdu.size, drvinfoUnits = 4, phystatus = true, rxmcs = DESC_RATE24M, tsfl = 0x12345678
        ) + phy + mpdu
        val res = rtlRxWork(priv, transfer)
        assertNotNull(res)
        val (frame, st) = res!!
        assertArrayEquals(mpdu, frame)
        assertEquals((0x80 shr 1) - 110 + 10, st.signal)
        assertEquals(8, st.rateIdx)
        assertEquals(RX_ENC_LEGACY, st.encoding)
        assertEquals(0x12345678, st.mactime)
        assertEquals(2437, st.freq)
        assertFalse(st.failedFcsCrc)
        assertFalse(st.decrypted)
        assertEquals(-3, priv.stats.rxSnrDb[0])
        assertEquals(4, priv.stats.rxSnrDb[1])
        assertEquals(0L, priv.stats.rxbytesunicast)

        // Descriptor shift skips the pad before the PHY status and frame.
        val io2 = FakeIo()
        val priv2 = startedPriv(io2)
        priv2.confCenterFreq = 2437
        val phy2 = ofdmPhyStatus(0x30, 0x30, 0x90)
        val transfer2 = rxDesc(
            mpdu.size, drvinfoUnits = 4, shift = 2, phystatus = true, rxmcs = DESC_RATE6M
        ) + ByteArray(2) + phy2 + mpdu
        val res2 = rtlRxWork(priv2, transfer2)!!
        assertArrayEquals(mpdu, res2.first)
        assertEquals((0x90 shr 1) - 110 + 10, res2.second.signal)
    }

    @Test
    fun ht40ChannelConfigMatchesPythonReference() {
        val io = channelTestPrivIo()
        val priv = channelTestPriv(io)
        val primary = ieee80211ChannelToFrequency(6)
        rtlOpConfig(
            priv, IEEE80211_CONF_CHANGE_CHANNEL,
            Rtl8192cuChanDef(hwValue = 6, centerFreq = primary, width = NL80211_CHAN_WIDTH_40, centerFreq1 = primary + 10)
        )
        assertEquals(HT_CHANNEL_WIDTH_20_40, priv.phy.currentChanBw)
        assertEquals(8, priv.phy.currentChannel)
        assertEquals(PRIME_CHNL_OFFSET_LOWER, priv.mac80211.cur40PrimeSc)
        assertTrue(priv.mac80211.bw40)
        assertEquals(0, priv.phy.rfregChnlval[0] and 0xC00)
        val bw = io.events.last { it.op == 4 && it.addr == REG_BWOPMODE }.value
        assertEquals(0, bw and BW_OPMODE_20MHZ)
        val rrsr2 = io.events.last { it.op == 4 && it.addr == REG_RRSR + 2 }.value
        assertEquals(PRIME_CHNL_OFFSET_LOWER, rrsr2 shr 5)
        assertTrue(io.events.any { it.op == 6 && it.addr == 0x818 })
        assertNotEquals(0, io.events.last { it.op == 6 && it.addr == RFPGA0_RFMOD }.value and BRFMOD)
        val lssi = io.events.last { it.op == 6 && it.addr == RFPGA0_XA_LSSIPARAMETER }.value
        assertEquals(priv.phy.rfregChnlval[0], lssi and 0xFFFFF)
        assertEquals(RF_CHNLBW, (lssi ushr 20) and 0x3F)

        val io2 = FakeIo()
        val priv2 = channelTestPriv(io2)
        rtlOpConfig(
            priv2, IEEE80211_CONF_CHANGE_CHANNEL,
            Rtl8192cuChanDef(hwValue = 6, centerFreq = primary, width = NL80211_CHAN_WIDTH_40, centerFreq1 = primary - 10)
        )
        assertEquals(4, priv2.phy.currentChannel)
        assertEquals(PRIME_CHNL_OFFSET_UPPER, priv2.mac80211.cur40PrimeSc)
        assertEquals(0, priv2.phy.rfregChnlval[0] and 0xC00)
    }

    private fun channelTestPrivIo(): FakeIo = FakeIo()

    @Test
    fun thermalMeterCallbackTracksCckSwing() {
        val io = FakeIo()
        // PHY_REG_1T seeds RFPGA0_XA_HSSIPARAMETER1 with bit 8 (rfpi_enable), so the serial read
        // returns TRANSCEIVEA_HSPI_READBACK (0x14) as the thermal meter.
        io.mem[0x820] = 0x00
        io.mem[0x821] = 0x01
        io.mem[0x822] = 0x00
        io.mem[0x823] = 0x01
        io.mem[0x8B8] = 0x14
        val priv = Rtl8192cuPriv(io)
        priv.rtlhal.version = VERSION_NORMAL_TSMC_CHIP_88C
        priv.rtlhal.state = _HAL_STATE_START
        priv.phy.rfMode = RF_OP_BY_SW_3WIRE
        rtl92cPhyInitBbRfRegisterDefinition(priv)
        priv.efuse.eepromThermalmeter = 0x0c
        priv.efuse.thermalmeter[0] = 0x0c
        priv.dm.txpowerTracking = true
        priv.dm.txpowerTrackControl = true
        io.events.clear()
        rtl92cDmCheckTxpowerTracking(priv)
        assertEquals(1, priv.dm.tmTrigger)
        val rfWrites = io.events.filter { it.op == 6 && it.addr == RFPGA0_XA_LSSIPARAMETER }.map { it.value }
        assertEquals(listOf((RF_T_METER shl 20) or 0x60), rfWrites)
        io.events.clear()
        rtl92cDmCheckTxpowerTracking(priv)
        assertEquals(0, priv.dm.tmTrigger)
        assertEquals(0x14, priv.dm.thermalvalue)
        val cckAddrs = io.events.filter { it.op == 4 && it.addr in 0xa22..0xa29 }.map { it.addr }
        assertEquals((0xa22..0xa29).toList(), cckAddrs)
    }

    @Test
    fun simularityCompareMatchesPythonReference() {
        val priv = Rtl8192cuPriv(FakeIo())
        priv.rtlhal.version = VERSION_NORMAL_TSMC_CHIP_88C
        fun row(vararg v: Int): IntArray = IntArray(8).also { a -> for (i in v.indices) a[i] = v[i] }
        fun fixture(c1: IntArray, c2: IntArray): Array<IntArray> =
            arrayOf(c1, row(), c2, row())
        val r1 = fixture(row(100, 200, 300, 400), row(100, 200, 300, 404))
        assertTrue(rtl92cPhySimularityCompare(priv, r1, 0, 2))
        assertArrayEquals(intArrayOf(0, 0, 0, 0), r1[3].copyOfRange(0, 4))

        val r2 = fixture(row(100, 200, 0, 0), row(100, 200, 300, 3))
        assertFalse(rtl92cPhySimularityCompare(priv, r2, 0, 2))
        assertArrayEquals(intArrayOf(100, 200, 0, 0), r2[3].copyOfRange(0, 4))

        val r3 = fixture(row(100, 200, 300, 400), row(110, 200, 300, 400))
        assertFalse(rtl92cPhySimularityCompare(priv, r3, 0, 2))
        assertArrayEquals(intArrayOf(0, 0, 0, 0), r3[3].copyOfRange(0, 4))
    }

    @Test
    fun ackFilterAndProbeEndpointVariantsMatchPythonReference() {
        // REG_RXFLTMAP1 bit 13 admits ACK control frames; hw_init clears the map.
        val aio = FakeIo()
        val apriv = Rtl8192cuPriv(aio)
        rtl92cuSetAckFilter(apriv, true)
        assertEquals(
            BIT(IEEE80211_STYPE_ACK shr 4),
            aio.events.last { it.op == 5 && it.addr == REG_RXFLTMAP1 }.value
        )
        aio.mem[REG_RXFLTMAP1] = 0x00
        aio.mem[REG_RXFLTMAP1 + 1] = 0x20
        rtl92cuSetAckFilter(apriv, false)
        assertEquals(
            0,
            aio.events.last { it.op == 5 && it.addr == REG_RXFLTMAP1 }.value
        )

        // Three bulk-OUT endpoints on a normal chip take the WMM mapping (bwificfg = ischipn).
        val io3 = FakeIo()
        io3.mem[0xFE66] = 0x11
        io3.mem[0xFE67] = 0x01
        val p3 = Rtl8192cuPriv(io3)
        val ep3 = listOf(
            UsbEndpointDescriptor(0x81, 2), UsbEndpointDescriptor(0x02, 2),
            UsbEndpointDescriptor(0x03, 2), UsbEndpointDescriptor(0x04, 2),
            UsbEndpointDescriptor(0x85, 3)
        )
        assertEquals(0, rtlUsbProbe(p3, ep3, true) { ByteArray(0) })
        assertEquals(TX_SELE_HQ or TX_SELE_NQ or TX_SELE_LQ, p3.usb.outQueueSel)
        assertEquals(4, p3.usb.epMapping[RTL_TXQ_BE])
        assertEquals(3, p3.usb.epMapping[RTL_TXQ_BK])
        assertEquals(2, p3.usb.epMapping[RTL_TXQ_VO])

        // One bulk-OUT endpoint maps every queue to it.
        val io1 = FakeIo()
        io1.mem[0xFE66] = 0x01
        io1.mem[0xFE67] = 0x00
        val p1 = Rtl8192cuPriv(io1)
        val ep1 = listOf(UsbEndpointDescriptor(0x81, 2), UsbEndpointDescriptor(0x02, 2))
        assertEquals(0, rtlUsbProbe(p1, ep1, true) { ByteArray(0) })
        assertTrue(p1.usb.epMapping.all { it == 2 })

        // Endpoint count disagreement fails the probe.
        val pm = Rtl8192cuPriv(FakeIo())
        assertNotEquals(0, rtlUsbProbe(pm, ep1, true) { ByteArray(0) })
        assertEquals(72, Rtl8192cuDriver.USB_IDS.size)
        assertEquals(72, Rtl8192cuDriver.SUPPORTED_ID_PAIRS.toSet().size)
        assertTrue(Rtl8192cuDriver.SUPPORTED_ID_PAIRS.contains(Pair(0x0BDA, 0x8176)))
    }
}
