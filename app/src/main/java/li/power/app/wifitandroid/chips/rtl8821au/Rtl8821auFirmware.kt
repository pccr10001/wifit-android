package li.power.app.wifitandroid.chips.rtl8821au

import li.power.app.wifitandroid.chips.Rtl8821auConstants as C
import li.power.app.wifitandroid.chips.common.*

fun lltInitData(x: Int): Int = x and 0xFF
fun lltInitAddr(x: Int): Int = (x and 0xFF) shl 8
fun lltOp(x: Int): Int = (x and 0x3) shl 30
fun lltOpValue(x: Int): Int = (x ushr 30) and 0x3

object Rtl8821auFirmware {
    private const val POLL_INTERVAL_MS = 1

    fun powerOn(t: Rtl8821auTransport, chipType: Int) {
        val cut = if (chipType == C.NORMAL_CHIP) Rtl8821auPwrSeq.PWR_CUT_A_MSK else Rtl8821auPwrSeq.PWR_CUT_TESTCHIP_MSK
        if (!Rtl8821auPwrSeq.halPwrSeqCmdParsing(t, cut, Rtl8821auPwrSeq.PWR_FAB_ALL_MSK, Rtl8821auPwrSeq.PWR_INTF_USB_MSK, Rtl8821auPwrSeq.CARD_ENABLE_FLOW)) {
            throw BringUpException("power_on", "run power on flow fail")
        }
        t.write16(C.REG_CR, 0)
        val cr = t.read16(C.REG_CR)
        t.write16(C.REG_CR, cr or C.CR_ENABLE)
        if ((t.read8(C.REG_SYS_CFG + 3) and C.BIT0) != 0) t.write8(0x7C, t.read8(0x7C) or C.BIT6)
    }

    private fun lltWrite(t: Rtl8821auTransport, address: Int, data: Int) {
        val value = lltInitAddr(address) or lltInitData(data) or lltOp(C._LLT_WRITE_ACCESS)
        t.write32(C.REG_LLT_INIT, value)
        repeat(C.POLLING_LLT_THRESHOLD + 2) {
            if (lltOpValue(t.read32(C.REG_LLT_INIT)) == C._LLT_NO_ACTIVE) return
        }
        throw BringUpException("llt", "LLT write timeout @entry $address")
    }

    fun initLlt(t: Rtl8821auTransport, txpktbufBndy: Int = C.TX_PAGE_BOUNDARY_8821) {
        for (i in 0 until txpktbufBndy - 1) lltWrite(t, i, i + 1)
        lltWrite(t, txpktbufBndy - 1, 0xFF)
        for (i in txpktbufBndy until C.LAST_ENTRY_OF_TX_PKT_BUFFER_8812) lltWrite(t, i, i + 1)
        lltWrite(t, C.LAST_ENTRY_OF_TX_PKT_BUFFER_8812, txpktbufBndy)
    }

    fun initDropIncorrectBulkout(t: Rtl8821auTransport) {
        val v = t.read32(C.REG_TXDMA_OFFSET_CHK)
        t.write32(C.REG_TXDMA_OFFSET_CHK, v or C.DROP_DATA_EN)
    }

    private fun reset8051(t: Rtl8821auTransport) {
        t.write8(C.REG_RSV_CTRL, t.read8(C.REG_RSV_CTRL) and C.BIT1.inv())
        t.write8(C.REG_RSV_CTRL + 1, t.read8(C.REG_RSV_CTRL + 1) and C.BIT0.inv())
        val sysfn = t.read8(C.REG_SYS_FUNC_EN + 1)
        t.write8(C.REG_SYS_FUNC_EN + 1, sysfn and C.BIT2.inv())
        t.write8(C.REG_RSV_CTRL, t.read8(C.REG_RSV_CTRL) and C.BIT1.inv())
        t.write8(C.REG_RSV_CTRL + 1, t.read8(C.REG_RSV_CTRL + 1) or C.BIT0)
        t.write8(C.REG_SYS_FUNC_EN + 1, sysfn or C.BIT2)
    }

    private fun fwDownloadEnable(t: Rtl8821auTransport, enable: Boolean) {
        if (enable) {
            t.write8(C.REG_MCUFWDL, t.read8(C.REG_MCUFWDL) or 0x01)
            t.write8(C.REG_MCUFWDL + 2, t.read8(C.REG_MCUFWDL + 2) and 0xF7)
        } else {
            t.write8(C.REG_MCUFWDL, t.read8(C.REG_MCUFWDL) and 0xFE)
        }
    }

    private fun blockWrite(t: Rtl8821auTransport, buf: ByteArray): Boolean {
        val p1 = 196; val p2 = 8
        var off = 0
        val n1 = buf.size / p1; val rem1 = buf.size % p1
        for (i in 0 until n1) {
            if (!t.writeN(C.FW_START_ADDRESS + off, buf.copyOfRange(off, off + p1))) return false
            off += p1
        }
        if (rem1 > 0) {
            val n2 = rem1 / p2; val rem2 = rem1 % p2
            for (i in 0 until n2) {
                if (!t.writeN(C.FW_START_ADDRESS + off, buf.copyOfRange(off, off + p2))) return false
                off += p2
            }
            for (i in 0 until rem2) {
                if (!t.write8(C.FW_START_ADDRESS + off, buf[off].toInt() and 0xFF)) return false
                off += 1
            }
        }
        return true
    }

    private fun pageWrite(t: Rtl8821auTransport, page: Int, buf: ByteArray): Boolean {
        val v = (t.read8(C.REG_MCUFWDL + 2) and 0xF8) or (page and 0x07)
        t.write8(C.REG_MCUFWDL + 2, v)
        return blockWrite(t, buf)
    }

    private fun writeFw(t: Rtl8821auTransport, body: ByteArray): Boolean {
        val pageSize = C.MAX_DLFW_PAGE_SIZE
        val pages = body.size / pageSize; val remain = body.size % pageSize
        for (page in 0 until pages) {
            val off = page * pageSize
            if (!pageWrite(t, page, body.copyOfRange(off, off + pageSize))) return false
        }
        if (remain > 0) {
            val off = pages * pageSize
            return pageWrite(t, pages, body.copyOfRange(off, off + remain))
        }
        return true
    }

    private fun pollingFwdlChksum(t: Rtl8821auTransport, minCnt: Int, timeoutMs: Int): Boolean {
        val start = System.currentTimeMillis()
        var cnt = 0
        var value32: Int
        while (true) {
            cnt++
            value32 = t.read32(C.REG_MCUFWDL)
            if ((value32 and C.FWDL_ChkSum_rpt) != 0) break
            if (System.currentTimeMillis() - start >= timeoutMs && cnt >= minCnt) break
            try { Thread.sleep(POLL_INTERVAL_MS.toLong()) } catch (_: InterruptedException) { }
        }
        return (value32 and C.FWDL_ChkSum_rpt) != 0
    }

    private fun fwFreeToGo(t: Rtl8821auTransport, minCnt: Int, timeoutMs: Int): Boolean {
        var v = t.read32(C.REG_MCUFWDL)
        v = (v or C.MCUFWDL_RDY) and C.WINTINI_RDY.inv()
        t.write32(C.REG_MCUFWDL, v)
        reset8051(t)
        val start = System.currentTimeMillis()
        var cnt = 0
        var value32: Int
        while (true) {
            cnt++
            value32 = t.read32(C.REG_MCUFWDL)
            if ((value32 and C.WINTINI_RDY) != 0) break
            if (System.currentTimeMillis() - start >= timeoutMs && cnt >= minCnt) break
            try { Thread.sleep(POLL_INTERVAL_MS.toLong()) } catch (_: InterruptedException) { }
        }
        return (value32 and C.WINTINI_RDY) != 0
    }

    fun downloadFirmware(t: Rtl8821auTransport, fwBlob: ByteArray): Boolean {
        val body = fwBlob.copyOfRange(C.FW_HEADER_SIZE, fwBlob.size)
        if ((t.read8(C.REG_MCUFWDL) and C.RAM_DL_SEL) != 0) {
            t.write8(C.REG_MCUFWDL, 0x00)
            reset8051(t)
        }
        fwDownloadEnable(t, true)
        var ok = false
        var writeFwCount = 0
        val start = System.currentTimeMillis()
        while (true) {
            writeFwCount++
            if (!(writeFwCount <= 3 || System.currentTimeMillis() - start < 500)) break
            t.write8(C.REG_MCUFWDL, t.read8(C.REG_MCUFWDL) or C.FWDL_ChkSum_rpt)
            if (!writeFw(t, body)) continue
            if (pollingFwdlChksum(t, 5, 50)) { ok = true; break }
        }
        fwDownloadEnable(t, false)
        val ready = if (ok) fwFreeToGo(t, 10, 200) else false
        t.write8(C.REG_HMETFR, 0x0F)
        return ready
    }

    fun hwReset(t: Rtl8821auTransport) {
        if ((t.read8(C.REG_MCUFWDL) and C.BIT7) != 0) {
            reset8051(t)
            t.write8(C.REG_MCUFWDL, 0x00)
            t.write32(C.rFPGA0_XCD_RFPara, t.read32(C.rFPGA0_XCD_RFPara) or C.BIT6)
            var regVal = t.read8(C.REG_SYS_FUNC_EN)
            regVal = regVal and (C.BIT0 or C.BIT1).inv()
            t.write8(C.REG_SYS_FUNC_EN, regVal)
            t.write8(C.REG_RF_CTRL, 0)
            t.write16(C.REG_CR, 0)
            regVal = t.read8(C.REG_APS_FSMCO + 1) or C.BIT1
            t.write8(C.REG_APS_FSMCO + 1, regVal)
            regVal = t.read8(C.REG_APS_FSMCO + 1)
            while ((regVal and C.BIT1) != 0) regVal = t.read8(C.REG_APS_FSMCO + 1)
            regVal = regVal or C.BIT0
            t.write8(C.REG_APS_FSMCO + 1, regVal)
            regVal = t.read8(C.REG_SYS_FUNC_EN + 1) and (C.BIT4 or C.BIT7).inv()
            t.write8(C.REG_SYS_FUNC_EN + 1, regVal)
            regVal = t.read8(C.REG_SYS_FUNC_EN + 1) or C.BIT4 or C.BIT7
            t.write8(C.REG_SYS_FUNC_EN + 1, regVal)
        }
    }

    fun bringUp(t: Rtl8821auTransport, fwBlob: ByteArray, chipType: Int): Boolean {
        hwReset(t)
        powerOn(t, chipType)
        initLlt(t)
        initDropIncorrectBulkout(t)
        return downloadFirmware(t, fwBlob)
    }

    fun halPoweroff8812au(t: Rtl8821auTransport, fwReady: Boolean) {
        val oriFsmc0 = t.read16(C.REG_APS_FSMCO)
        t.write16(C.REG_APS_FSMCO, oriFsmc0 and 0x8000.inv())
        val u1bTmp = t.read8(C.REG_TX_RPT_CTRL)
        t.write8(C.REG_TX_RPT_CTRL, u1bTmp and C.BIT1.inv())
        t.write8(C.REG_CR, 0)
        Rtl8821auPwrSeq.halPwrSeqCmdParsing(t, Rtl8821auPwrSeq.PWR_CUT_ALL_MSK, Rtl8821auPwrSeq.PWR_FAB_ALL_MSK, Rtl8821auPwrSeq.PWR_INTF_USB_MSK, Rtl8821auPwrSeq.LPS_ENTER_FLOW)
        if ((t.read8(C.REG_MCUFWDL) and C.RAM_DL_SEL) != 0 && fwReady) reset8051(t)
        val u2 = t.read8(C.REG_SYS_FUNC_EN + 1)
        t.write8(C.REG_SYS_FUNC_EN + 1, u2 and C.BIT2.inv())
        t.write8(C.REG_MCUFWDL, 0x00)
        Rtl8821auPwrSeq.halPwrSeqCmdParsing(t, Rtl8821auPwrSeq.PWR_CUT_ALL_MSK, Rtl8821auPwrSeq.PWR_FAB_ALL_MSK, Rtl8821auPwrSeq.PWR_INTF_USB_MSK, Rtl8821auPwrSeq.CARD_DISABLE_FLOW)
        if ((oriFsmc0 and 0x8000) != 0) {
            val utemp = t.read16(C.REG_APS_FSMCO)
            t.write16(C.REG_APS_FSMCO, utemp or 0x8000)
        }
    }

    fun halDeinit(t: Rtl8821auTransport, btExist: Boolean, fwReady: Boolean) {
        if (!btExist) t.write16(C.REG_GPIO_MUXCFG, t.read16(C.REG_GPIO_MUXCFG) and C.BIT12.inv())
        t.write32(C.REG_HISR0_8812, -1)
        t.write32(C.REG_HISR1_8812, -1)
        t.write32(C.REG_HIMR0_8812, C.IMR_DISABLED_8812)
        t.write32(C.REG_HIMR1_8812, C.IMR_DISABLED_8812)
        halPoweroff8812au(t, fwReady)
    }
}
