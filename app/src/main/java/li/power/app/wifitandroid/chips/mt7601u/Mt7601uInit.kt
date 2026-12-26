package li.power.app.wifitandroid.chips.mt7601u

import li.power.app.wifitandroid.chips.Mt7601uConstants as C
import li.power.app.wifitandroid.chips.Mt7601uInitvals as IV
import li.power.app.wifitandroid.chips.common.*

class Mt7601uInit(val tp: Mt7601uTransport, val mcu: Mt7601uMcu, val phy: Mt7601uPhy) {
    var wlanRunning = false

    companion object {
        private const val MT_USB_AGGR_TIMEOUT = 0x80
        private const val MT_USB_AGGR_SIZE_LIMIT = 28
        private const val USB_DMA_AGG_EN_MAX_PACKET = 512
        private val BEACON_OFFSETS = intArrayOf(
            0xC000, 0xC200, 0xC400, 0xC600, 0xC800, 0xCA00, 0xCC00, 0xCE00,
            0xD000, 0xD200, 0xD400, 0xD600, 0xD800, 0xDA00, 0xDC00, 0xDE00
        )
        private const val RX_FILTER_MONITOR = C.MT_RX_FILTR_CFG_CRC_ERR or C.MT_RX_FILTR_CFG_PHY_ERR or
            C.MT_RX_FILTR_CFG_VER_ERR or C.MT_RX_FILTR_CFG_DUP or C.MT_RX_FILTR_CFG_RTS
        private const val DMA_BUSY = C.MT_WPDMA_GLO_CFG_TX_DMA_BUSY or C.MT_WPDMA_GLO_CFG_RX_DMA_BUSY
        private const val MAC_BUSY = C.MT_MAC_STATUS_TX or C.MT_MAC_STATUS_RX
        private const val ASIC_READY_ATTEMPTS = 101
        private const val XTAL_POLL_ATTEMPTS = 200
        private const val QUEUE_DRAIN_PASSES = 200
    }

    private fun sleepUs(us: Int) {
        try {
            val ms = us / 1000
            if (ms > 0) Thread.sleep(ms.toLong()) else Thread.sleep(0, us * 1000)
        } catch (_: InterruptedException) { }
    }

    fun chipOnOff(enable: Boolean, reset: Boolean = false) {
        var v = tp.rr(C.MT_WLAN_FUN_CTRL)
        if (reset) {
            v = v or C.MT_WLAN_FUN_CTRL_GPIO_OUT_EN
            v = v and C.MT_WLAN_FUN_CTRL_FRC_WL_ANT_SEL.inv()
            if ((v and C.MT_WLAN_FUN_CTRL_WLAN_EN) != 0) {
                v = v or C.MT_WLAN_FUN_CTRL_WLAN_RESET or C.MT_WLAN_FUN_CTRL_WLAN_RESET_RF
                tp.wr(C.MT_WLAN_FUN_CTRL, v)
                sleepUs(20)
                v = v and (C.MT_WLAN_FUN_CTRL_WLAN_RESET or C.MT_WLAN_FUN_CTRL_WLAN_RESET_RF).inv()
            }
        }
        tp.wr(C.MT_WLAN_FUN_CTRL, v)
        sleepUs(20)
        setWlanState(v, enable)
    }

    private fun setWlanState(valueIn: Int, enable: Boolean) {
        var v = valueIn
        v = if (enable) v or C.MT_WLAN_FUN_CTRL_WLAN_EN or C.MT_WLAN_FUN_CTRL_WLAN_CLK_EN
        else v and C.MT_WLAN_FUN_CTRL_WLAN_EN.inv()
        tp.wr(C.MT_WLAN_FUN_CTRL, v)
        sleepUs(20)
        wlanRunning = enable
        if (!enable) return
        repeat(XTAL_POLL_ATTEMPTS) {
            v = tp.rr(C.MT_CMB_CTRL)
            if ((v and C.MT_CMB_CTRL_XTAL_RDY) != 0 && (v and C.MT_CMB_CTRL_PLL_LD) != 0) return
            sleepUs(20)
        }
    }

    fun resetCsrBbp() {
        tp.wr(C.MT_MAC_SYS_CTRL, C.MT_MAC_SYS_CTRL_RESET_CSR or C.MT_MAC_SYS_CTRL_RESET_BBP)
        tp.wr(C.MT_USB_DMA_CFG, 0)
        try { Thread.sleep(1) } catch (_: InterruptedException) { }
        tp.wr(C.MT_MAC_SYS_CTRL, 0)
    }

    fun initUsbDma() {
        var v = fieldPrep(C.MT_USB_DMA_CFG_RX_BULK_AGG_TOUT, MT_USB_AGGR_TIMEOUT) or
            fieldPrep(C.MT_USB_DMA_CFG_RX_BULK_AGG_LMT, MT_USB_AGGR_SIZE_LIMIT) or
            C.MT_USB_DMA_CFG_RX_BULK_EN or C.MT_USB_DMA_CFG_TX_BULK_EN
        if (tp.inMaxPacket == USB_DMA_AGG_EN_MAX_PACKET) v = v or C.MT_USB_DMA_CFG_RX_BULK_AGG_EN
        tp.wr(C.MT_USB_DMA_CFG, v)
        v = v or C.MT_USB_DMA_CFG_UDMA_RX_WL_DROP
        tp.wr(C.MT_USB_DMA_CFG, v)
        v = v and C.MT_USB_DMA_CFG_UDMA_RX_WL_DROP.inv()
        tp.wr(C.MT_USB_DMA_CFG, v)
    }

    fun waitAsicReady() {
        repeat(ASIC_READY_ATTEMPTS) {
            val v = tp.rr(C.MT_MAC_CSR0)
            if (v != 0 && (v.inv() != 0)) return
            sleepUs(10)
        }
        throw BringUpException("asic_ready", "MT_MAC_CSR0 never settled")
    }

    fun mcuCmdInit() { mcu.functionSelect(C.Q_SELECT, 1) }

    fun writeMacInitvals() {
        mcu.writeRegPairs(C.MT_MCU_MEMMAP_WLAN, IV.mac_common_vals.map { intArrayOf(it[0], it[1]) })
        mcu.writeRegPairs(C.MT_MCU_MEMMAP_WLAN, IV.mac_chip_vals.map { intArrayOf(it[0], it[1]) })
        initBeaconOffsets()
        tp.wr(C.MT_AUX_CLK_CFG, 0)
    }

    private fun initBeaconOffsets() {
        val regs = IntArray(4)
        for (i in BEACON_OFFSETS.indices) {
            val addr = BEACON_OFFSETS[i]
            regs[i / 4] = regs[i / 4] or (((addr - C.MT_BEACON_BASE) / 64) shl (8 * (i % 4)))
        }
        for (i in 0 until 4) tp.wr(C.MT_BCN_OFFSET(i), regs[i])
    }

    fun initBbp() {
        phy.waitBbpReady()
        mcu.writeRegPairs(C.MT_MCU_MEMMAP_BBP, IV.bbp_common_vals.map { intArrayOf(it[0], it[1]) })
        mcu.writeRegPairs(C.MT_MCU_MEMMAP_BBP, IV.bbp_chip_vals.map { intArrayOf(it[0], it[1]) })
    }

    fun resetCounters() {
        for (reg in intArrayOf(C.MT_RX_STA_CNT0, C.MT_RX_STA_CNT1, C.MT_RX_STA_CNT2, C.MT_TX_STA_CNT0, C.MT_TX_STA_CNT1, C.MT_TX_STA_CNT2)) tp.rr(reg)
    }

    fun macStart() {
        tp.wr(C.MT_MAC_SYS_CTRL, C.MT_MAC_SYS_CTRL_ENABLE_TX)
        if (!pollReg(C.MT_WPDMA_GLO_CFG, DMA_BUSY, 0, 200_000)) throw BringUpException("mac_start", "DMA still busy before the filter write")
        tp.wr(C.MT_RX_FILTR_CFG, RX_FILTER_MONITOR)
        tp.wr(C.MT_MAC_SYS_CTRL, C.MT_MAC_SYS_CTRL_ENABLE_TX or C.MT_MAC_SYS_CTRL_ENABLE_RX)
        if (!pollReg(C.MT_WPDMA_GLO_CFG, DMA_BUSY, 0, 50)) throw BringUpException("mac_start", "DMA still busy after RX was enabled")
    }

    fun macStopHw() {
        val timers = C.MT_BEACON_TIME_CFG_TIMER_EN or C.MT_BEACON_TIME_CFG_SYNC_MODE or
            C.MT_BEACON_TIME_CFG_TBTT_EN or C.MT_BEACON_TIME_CFG_BEACON_TX
        tp.rmw(C.MT_BEACON_TIME_CFG, timers, 0)
        if (!pollReg(C.MT_USB_DMA_CFG, C.MT_USB_DMA_CFG_TX_BUSY, 0, 1000)) { }
        drainTxPageCounts()
        if (!pollReg(C.MT_MAC_STATUS, C.MT_MAC_STATUS_TX, 0, 1000)) { }
        tp.rmw(C.MT_MAC_SYS_CTRL, C.MT_MAC_SYS_CTRL_ENABLE_RX or C.MT_MAC_SYS_CTRL_ENABLE_TX, 0)
        drainRxPageCounts()
        if (!pollReg(C.MT_MAC_STATUS, C.MT_MAC_STATUS_RX, 0, 1000)) { }
        if (!pollReg(C.MT_USB_DMA_CFG, C.MT_USB_DMA_CFG_RX_BUSY, 0, 1000)) { }
    }

    private fun drainTxPageCounts() {
        repeat(QUEUE_DRAIN_PASSES) {
            if ((tp.rr(C.MT_PCNT_0438) and -1) == 0 &&
                (tp.rr(C.MT_PCNT_0A30) and 0x000000FF) == 0 &&
                (tp.rr(C.MT_PCNT_0A34) and 0x00FF00FF) == 0) return
            try { Thread.sleep(10) } catch (_: InterruptedException) { }
        }
    }

    private fun drainRxPageCounts() {
        var clean = 0
        repeat(QUEUE_DRAIN_PASSES) {
            if ((tp.rr(C.MT_RXQ_STA) and 0x00FF0000) == 0 &&
                tp.rr(C.MT_PCNT_0A30) == 0 && tp.rr(C.MT_PCNT_0A34) == 0) {
                if (clean > 5) return
                clean++
                return@repeat
            }
            try { Thread.sleep(1) } catch (_: InterruptedException) { }
        }
    }

    private fun pollReg(reg: Int, mask: Int, want: Int, timeoutUs: Int): Boolean = pollInternal(reg, mask, want, timeoutUs, 0L)
    fun pollMsec(reg: Int, mask: Int, want: Int, timeoutMs: Int): Boolean = pollInternal(reg, mask, want, timeoutMs * 1000, 10L)

    private fun pollInternal(reg: Int, mask: Int, want: Int, timeout: Int, delayMs: Long): Boolean {
        repeat(timeout / 10 + 1) {
            if ((tp.rr(reg) and mask) == want) return true
            if (delayMs > 0) try { Thread.sleep(delayMs) } catch (_: InterruptedException) { }
        }
        return false
    }

    fun pollDmaIdle(timeoutMs: Int) {
        if (!pollMsec(C.MT_WPDMA_GLO_CFG, DMA_BUSY, 0, timeoutMs)) throw BringUpException("wpdma", "DMA still busy after ${timeoutMs}ms")
    }

    fun pollMacIdle() {
        if (!pollMsec(C.MT_MAC_STATUS, MAC_BUSY, 0, 100)) throw BringUpException("mac_status", "MAC_STATUS TX|RX never cleared")
    }

    fun prePhyFinalise() {
        val mask = C.MT_BEACON_TIME_CFG_TIMER_EN or C.MT_BEACON_TIME_CFG_SYNC_MODE or
            C.MT_BEACON_TIME_CFG_TBTT_EN or C.MT_BEACON_TIME_CFG_BEACON_TX
        tp.wr(C.MT_BEACON_TIME_CFG, tp.rr(C.MT_BEACON_TIME_CFG) and mask.inv())
        resetCounters()
        tp.rmw(C.MT_US_CYC_CFG, C.MT_US_CYC_CNT, 0x1E)
        tp.wr(C.MT_TXOP_CTRL_CFG, fieldPrep(C.MT_TXOP_TRUN_EN, 0x3F) or fieldPrep(C.MT_TXOP_EXT_CCA_DLY, 0x58))
    }

    fun finalise() {
        phy.setRxPath(0)
        phy.setTxDac(0)
        phy.macSetCtrlch(false)
        phy.bbpSetCtrlch(false)
        phy.bbpSetBw(C.MT_BW_20)
    }
}
