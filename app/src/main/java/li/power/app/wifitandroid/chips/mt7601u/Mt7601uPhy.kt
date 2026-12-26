package li.power.app.wifitandroid.chips.mt7601u

import li.power.app.wifitandroid.chips.Mt7601uConstants as C
import li.power.app.wifitandroid.chips.Mt7601uInitvals as IV
import li.power.app.wifitandroid.chips.common.*

class Mt7601uPhy(val tp: Mt7601uTransport, val mcu: Mt7601uMcu, val ee: Mt7601uEepromParams) {
    var bw = C.MT_BW_20
    var chanExtBelow = false
    val rfPaMode = IntArray(2)
    var agcSaved: Int? = null
    var rawTemp = 0
    var currTemp = 0
    var dpdTemp = 0
    var tempMode = C.MT_TEMP_MODE_NORMAL
    var pllLockProtect = false

    companion object {
        const val FREQ_PLAN_BASE_REG = 17
        val FREQ_PLAN = arrayOf(
            intArrayOf(0x99, 0x99, 0x09, 0x50), intArrayOf(0x46, 0x44, 0x0A, 0x50), intArrayOf(0xEC, 0xEE, 0x0A, 0x50),
            intArrayOf(0x99, 0x99, 0x0B, 0x50), intArrayOf(0x46, 0x44, 0x08, 0x51), intArrayOf(0xEC, 0xEE, 0x08, 0x51),
            intArrayOf(0x99, 0x99, 0x09, 0x51), intArrayOf(0x46, 0x44, 0x0A, 0x51), intArrayOf(0xEC, 0xEE, 0x0A, 0x51),
            intArrayOf(0x99, 0x99, 0x0B, 0x51), intArrayOf(0x46, 0x44, 0x08, 0x52), intArrayOf(0xEC, 0xEE, 0x08, 0x52),
            intArrayOf(0x99, 0x99, 0x09, 0x52), intArrayOf(0x33, 0x33, 0x0B, 0x52)
        )
        val BBP_LNA_REGS = intArrayOf(62, 63, 64)
        const val BBP_CH14_REG = 178
        const val BBP_CH14_OBW_VALUE = 0x60
    }

    private fun poll(offset: Int, mask: Int, want: Int, timeoutUs: Int = 1000): Boolean {
        var budget = timeoutUs / 10
        while (true) {
            if ((tp.rr(offset) and mask) == want) return true
            if (budget <= 0) return false
            budget -= 1
            try { Thread.sleep(0, 10_000) } catch (_: InterruptedException) { }
        }
    }

    fun rfWr(bank: Int, offset: Int, value: Int) {
        if (offset > 63) throw IllegalArgumentException("RF offset out of range")
        if (!poll(C.MT_RF_CSR_CFG, C.MT_RF_CSR_CFG_KICK, 0, 100)) throw McuTimeoutException("RF write timeout")
        tp.wr(C.MT_RF_CSR_CFG, fieldPrep(C.MT_RF_CSR_CFG_DATA, value) or
            fieldPrep(C.MT_RF_CSR_CFG_REG_BANK, bank) or
            fieldPrep(C.MT_RF_CSR_CFG_REG_ID, offset) or C.MT_RF_CSR_CFG_WR or C.MT_RF_CSR_CFG_KICK)
    }

    fun rfRr(bank: Int, offset: Int): Int {
        if (offset > 63) throw IllegalArgumentException("RF offset out of range")
        if (!poll(C.MT_RF_CSR_CFG, C.MT_RF_CSR_CFG_KICK, 0, 100)) throw McuTimeoutException("RF read timeout")
        tp.wr(C.MT_RF_CSR_CFG, fieldPrep(C.MT_RF_CSR_CFG_REG_BANK, bank) or
            fieldPrep(C.MT_RF_CSR_CFG_REG_ID, offset) or C.MT_RF_CSR_CFG_KICK)
        if (!poll(C.MT_RF_CSR_CFG, C.MT_RF_CSR_CFG_KICK, 0, 100)) throw McuTimeoutException("RF read timeout")
        val v = tp.rr(C.MT_RF_CSR_CFG)
        if (fieldGet(C.MT_RF_CSR_CFG_REG_ID, v) == offset && fieldGet(C.MT_RF_CSR_CFG_REG_BANK, v) == bank) {
            return fieldGet(C.MT_RF_CSR_CFG_DATA, v)
        }
        throw McuTimeoutException("RF read returned different register")
    }

    fun rfRmw(bank: Int, offset: Int, mask: Int, value: Int): Int {
        val v = value or (rfRr(bank, offset) and mask.inv() and 0xFF)
        rfWr(bank, offset, v)
        return v
    }

    fun rfSet(bank: Int, offset: Int, value: Int): Int = rfRmw(bank, offset, 0, value)
    fun rfClear(bank: Int, offset: Int, mask: Int): Int = rfRmw(bank, offset, mask, 0)

    fun bbpWr(offset: Int, value: Int) {
        if (!poll(C.MT_BBP_CSR_CFG, C.MT_BBP_CSR_CFG_BUSY, 0)) throw McuTimeoutException("BBP write timeout")
        tp.wr(C.MT_BBP_CSR_CFG, fieldPrep(C.MT_BBP_CSR_CFG_VAL, value) or
            fieldPrep(C.MT_BBP_CSR_CFG_REG_NUM, offset) or C.MT_BBP_CSR_CFG_RW_MODE or C.MT_BBP_CSR_CFG_BUSY)
    }

    fun bbpRr(offset: Int): Int {
        if (!poll(C.MT_BBP_CSR_CFG, C.MT_BBP_CSR_CFG_BUSY, 0)) throw McuTimeoutException("BBP read timeout")
        tp.wr(C.MT_BBP_CSR_CFG, fieldPrep(C.MT_BBP_CSR_CFG_REG_NUM, offset) or
            C.MT_BBP_CSR_CFG_RW_MODE or C.MT_BBP_CSR_CFG_BUSY or C.MT_BBP_CSR_CFG_READ)
        if (!poll(C.MT_BBP_CSR_CFG, C.MT_BBP_CSR_CFG_BUSY, 0)) throw McuTimeoutException("BBP read timeout")
        val v = tp.rr(C.MT_BBP_CSR_CFG)
        if (fieldGet(C.MT_BBP_CSR_CFG_REG_NUM, v) == offset) return fieldGet(C.MT_BBP_CSR_CFG_VAL, v)
        throw McuTimeoutException("BBP read returned different register")
    }

    fun bbpRmw(offset: Int, mask: Int, value: Int): Int {
        val v = value or (bbpRr(offset) and mask.inv() and 0xFF)
        bbpWr(offset, v)
        return v
    }

    fun bbpRmc(offset: Int, mask: Int, value: Int): Int {
        val cur = bbpRr(offset)
        val v = value or (cur and mask.inv() and 0xFF)
        if (cur != v) bbpWr(offset, v)
        return v
    }

    fun waitBbpReady() {
        repeat(20) {
            val v = bbpRr(C.MT_BBP_REG_VERSION)
            if (v != 0 && v != 0xFF) return
        }
        throw McuTimeoutException("BBP is not ready")
    }

    fun vcoCal() {
        rfWr(0, 4, 0x0A)
        rfWr(0, 5, 0x20)
        rfSet(0, 4, 1 shl 7)
        try { Thread.sleep(2) } catch (_: InterruptedException) { }
    }

    fun setBwFilter(cal: Boolean) {
        var filt = 0
        if (!cal) filt = filt or 0x10000
        if (bw != C.MT_BW_20) filt = filt or 0x00100
        mcu.calibrate(C.MCU_CAL_BW, filt or 1)
        mcu.calibrate(C.MCU_CAL_BW, filt)
    }

    fun bbpSetBw(bw: Int) { bbpRmc(4, 0x18, if (bw == C.MT_BW_20) 0 else 0x10) }
    fun bbpSetCtrlch(below: Boolean) { bbpRmc(3, 0x20, if (below) 0x20 else 0) }

    fun applyCh14Fixup(hwChan: Int) {
        if (hwChan != 14 || bw != C.MT_BW_20) {
            bbpRmw(4, 0x20, 0)
            bbpWr(BBP_CH14_REG, 0xFF)
            ee.powerRateTable.cck[0].bw20 = ee.realCckBw20[0]
            ee.powerRateTable.cck[1].bw20 = ee.realCckBw20[1]
        } else {
            bbpWr(4, BBP_CH14_OBW_VALUE)
            bbpWr(BBP_CH14_REG, 0)
            ee.powerRateTable.cck[0].bw20 = ee.realCckBw20[0] - 2
            ee.powerRateTable.cck[1].bw20 = ee.realCckBw20[1] - 2
        }
    }

    fun macSetCtrlch(below: Boolean) { tp.rmc(C.MT_TX_BAND_CFG, C.MT_TX_BAND_CFG_UPPER_40M, if (below) 1 else 0) }

    fun setChannel(channel: Int, bw: Int = C.MT_BW_20, scan: Boolean = false) {
        if (channel !in 1..14) throw IllegalArgumentException("MT7601U has no channel $channel")
        var chanIdx = channel - 1
        val below = bw != C.MT_BW_20
        if (bw == C.MT_BW_40) {
            if (chanIdx > 1 && below) chanIdx -= 2
            else if (chanIdx < 12) chanIdx += 2
        }
        if (bw != this.bw || below != chanExtBelow) {
            bbpSetBw(bw)
            bbpSetCtrlch(below)
            macSetCtrlch(below)
            chanExtBelow = below
        }
        this.bw = bw
        val plan = FREQ_PLAN[chanIdx]
        val pairs = (0 until 4).map { intArrayOf(FREQ_PLAN_BASE_REG + it, plan[it]) }
        mcu.writeRegPairs(C.MT_MCU_MEMMAP_RF, pairs)
        tp.rmw(C.MT_TX_ALC_CFG_0, 0x3F3F, ee.chanPwr[chanIdx] and 0x3F)
        val gain = 0x37 - ee.lnaGain
        mcu.writeRegPairs(C.MT_MCU_MEMMAP_BBP, BBP_LNA_REGS.map { intArrayOf(it, gain) })
        vcoCal()
        bbpSetBw(bw)
        setBwFilter(false)
        applyCh14Fixup(channel)
        packTxPwrCfg()
        if (scan) agcReset()
    }

    fun agcDefault(): Int = (((ee.lnaGain - 8) * 2 + 0x34) and 0xFF)
    fun agcReset() { bbpWr(66, agcDefault()) }
    fun agcSave() { if (agcSaved == null) agcSaved = bbpRr(66) }
    fun agcRestore() {
        agcSaved?.let { bbpWr(66, it); agcSaved = null }
    }

    fun packTxPwrCfg() {
        val t = ee.powerRateTable
        val v = (Mt7601uEepromUtil.intToS6(t.ofdm[1].bw20) shl 24) or
            (Mt7601uEepromUtil.intToS6(t.ofdm[0].bw20) shl 16) or
            (Mt7601uEepromUtil.intToS6(t.cck[1].bw20) shl 8) or
            Mt7601uEepromUtil.intToS6(t.cck[0].bw20)
        tp.wr(C.MT_TX_PWR_CFG_0, v)
    }

    fun setRxPath(path: Int) { bbpRmw(3, 0x18, (path and 3) shl 3) }
    fun setTxDac(dac: Int) { bbpRmc(1, 0x18, (dac and 3) shl 3) }

    fun phyInit() {
        rfPaMode[0] = tp.rr(C.MT_RF_PA_MODE_CFG0)
        rfPaMode[1] = tp.rr(C.MT_RF_PA_MODE_CFG1)
        rfWr(0, 12, ee.rfFreqOff)
        mcu.writeRegPairs(0, IV.rf_central.map { intArrayOf(it[0], it[1]) })
        mcu.writeRegPairs(0, IV.rf_channel.map { intArrayOf(it[0], it[1]) })
        mcu.writeRegPairs(0, IV.rf_vga.map { intArrayOf(it[0], it[1]) })
        Mt7601uCal.initCal(this)
    }
}
