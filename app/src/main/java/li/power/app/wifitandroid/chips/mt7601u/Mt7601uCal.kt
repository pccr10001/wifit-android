package li.power.app.wifitandroid.chips.mt7601u

import li.power.app.wifitandroid.chips.Mt7601uBbpMode
import li.power.app.wifitandroid.chips.Mt7601uConstants as C
import li.power.app.wifitandroid.chips.common.*

object Mt7601uCal {
    private const val DPD_TEMP_TOLERANCE = 450
    private const val TEMP_HI_MILLIDEG = 400
    private const val TEMP_LO_MILLIDEG = -200
    private const val PLL_LOCK_COLD_MILLIDEG = -50
    private const val PLL_LOCK_WARM_MILLIDEG = 50
    private const val BBP_TEMP_BUSY = 0x10
    private const val BBP_TEMP_POLL_LIMIT = 100
    private const val TSSI_MEASURE_POLL_LIMIT = 20
    private const val RXDC_POLL_LIMIT = 20

    fun lin2dbd(linearIn: Int): Int {
        val linear = linearIn.toLong() and 0xFFFFFFFFL
        if (linear == 0L) return -10000
        val bl = 64 - java.lang.Long.numberOfLeadingZeros(linear)
        val exp = bl - 16
        var mantissa = if (exp > 0) (linear ushr exp) else (linear shl -exp)
        var app: Long = if (mantissa <= 0xB800) {
            mantissa + (mantissa ushr 3) + (mantissa ushr 4) - 0x9600
        } else {
            mantissa - (mantissa ushr 3) - (mantissa ushr 6) - 0x5A00
        }
        if (app < 0) app = 0
        var dbd = (((15 + exp).toLong() shl 15) + app)
        dbd = (dbd shl 2) + (dbd shl 1) + (dbd shr 6) + (dbd shr 7)
        return (dbd shr 10).toInt()
    }

    private fun bbpR47Get(phy: Mt7601uPhy, reg: Int, flag: Int): Int {
        phy.bbpWr(47, flag or (reg and C.BBP_R47_FLAG.inv()))
        try { Thread.sleep(0, 600_000) } catch (_: InterruptedException) { }
        return phy.bbpRr(49)
    }

    fun readBootupTemp(phy: Mt7601uPhy): Int {
        val rfSet = phy.tp.rr(C.MT_RF_SETTING_0)
        val rfBp = phy.tp.rr(C.MT_RF_BYPASS_0)
        phy.tp.wr(C.MT_RF_BYPASS_0, 0)
        phy.tp.wr(C.MT_RF_SETTING_0, 0x00000010)
        phy.tp.wr(C.MT_RF_BYPASS_0, 0x00000010)
        var bbpVal = phy.bbpRmw(47, 0, 0x10)
        phy.bbpWr(22, 0x40)
        for (i in 0 until BBP_TEMP_POLL_LIMIT) {
            if ((bbpVal and BBP_TEMP_BUSY) == 0) break
            bbpVal = phy.bbpRr(47)
        }
        val temp = bbpR47Get(phy, bbpVal, C.BBP_R47_F_TEMP)
        phy.bbpWr(22, 0)
        bbpVal = phy.bbpRr(21) or 0x02
        phy.bbpWr(21, bbpVal)
        bbpVal = bbpVal and 0x02.inv()
        phy.bbpWr(21, bbpVal)
        phy.tp.wr(C.MT_RF_BYPASS_0, 0)
        phy.tp.wr(C.MT_RF_SETTING_0, rfSet)
        phy.tp.wr(C.MT_RF_BYPASS_0, rfBp)
        return if ((temp and 0x80) != 0) temp - 0x100 else temp
    }

    fun readTemp(phy: Mt7601uPhy): Int {
        var v = phy.bbpRmw(47, 0x7F, BBP_TEMP_BUSY)
        for (i in 0 until BBP_TEMP_POLL_LIMIT) {
            if ((v and BBP_TEMP_BUSY) == 0) break
            v = phy.bbpRr(47)
        }
        return Mt7601uEepromUtil.s8(bbpR47Get(phy, v, C.BBP_R47_F_TEMP))
    }

    fun phyCalibrate(phy: Mt7601uPhy) {
        phy.rawTemp = readTemp(phy)
        tempComp(phy, true)
    }

    fun rxdcCal(phy: Mt7601uPhy) {
        val intro = listOf(intArrayOf(158, 0x8D), intArrayOf(159, 0xFC), intArrayOf(158, 0x8C), intArrayOf(159, 0x4C))
        val outro = listOf(intArrayOf(158, 0x8D), intArrayOf(159, 0xE0))
        val macCtrl = phy.tp.rr(C.MT_MAC_SYS_CTRL)
        phy.tp.wr(C.MT_MAC_SYS_CTRL, C.MT_MAC_SYS_CTRL_ENABLE_RX)
        phy.mcu.writeRegPairs(C.MT_MCU_MEMMAP_BBP, intro)
        for (i in 0 until RXDC_POLL_LIMIT) {
            try { Thread.sleep(0, 400_000) } catch (_: InterruptedException) { }
            phy.bbpWr(158, 0x8C)
            if (phy.bbpRr(159) == 0x0C) break
        }
        phy.tp.wr(C.MT_MAC_SYS_CTRL, 0)
        phy.mcu.writeRegPairs(C.MT_MCU_MEMMAP_BBP, outro)
        phy.tp.wr(C.MT_MAC_SYS_CTRL, macCtrl)
    }

    fun tssiDcGainCal(phy: Mt7601uPhy) {
        phy.tp.wr(C.MT_RF_SETTING_0, 0x00000030)
        phy.tp.wr(C.MT_RF_BYPASS_0, 0x000C0030)
        phy.tp.wr(C.MT_MAC_SYS_CTRL, 0)
        phy.bbpWr(58, 0); phy.bbpWr(241, 0x2); phy.bbpWr(23, 0x8)
        val bbpR47 = phy.bbpRr(47)
        val rfVga = phy.rfRr(5, 3); phy.rfWr(5, 3, 8)
        val rfMixer = phy.rfRr(4, 39); phy.rfWr(4, 39, 0)
        val res = IntArray(4)
        for (i in 0 until 4) {
            phy.rfWr(4, 39, if ((i and 1) != 0) rfMixer else 0)
            phy.bbpWr(23, if (i < 2) 0x08 else 0x02)
            phy.rfWr(5, 3, if (i < 2) 0x08 else 0x11)
            phy.bbpWr(22, 0); phy.bbpWr(244, 0); phy.bbpWr(21, 1)
            try { Thread.sleep(0, 1_000) } catch (_: InterruptedException) { }
            phy.bbpWr(21, 0)
            phy.bbpWr(47, 0x50)
            phy.bbpWr(if ((i and 1) != 0) 244 else 22, if ((i and 1) != 0) 0x31 else 0x40)
            for (k in 0 until TSSI_MEASURE_POLL_LIMIT) { if ((phy.bbpRr(47) and BBP_TEMP_BUSY) == 0) break }
            phy.bbpWr(47, 0x40)
            res[i] = Mt7601uEepromUtil.s8(phy.bbpRr(49))
        }
        val tssiInitDb = lin2dbd((res[1] - res[0]) and 0xFFFF)
        val tssiInitHvgaDb = lin2dbd(((res[3] - res[2]) * 4) and 0xFFFF)
        phy.ee.tssiDataInit = res[0]
        phy.ee.tssiDataInitHvga = res[2]
        phy.ee.tssiInitHvgaOffsetDb = tssiInitHvgaDb - tssiInitDb
        phy.bbpWr(22, 0); phy.bbpWr(244, 0); phy.bbpWr(21, 1)
        try { Thread.sleep(0, 1_000) } catch (_: InterruptedException) { }
        phy.bbpWr(21, 0)
        phy.tp.wr(C.MT_RF_BYPASS_0, 0)
        phy.tp.wr(C.MT_RF_SETTING_0, 0)
        phy.rfWr(5, 3, rfVga); phy.rfWr(4, 39, rfMixer)
        phy.bbpWr(47, bbpR47)
        setInitialTssi(phy, tssiInitDb, tssiInitHvgaDb)
    }

    private fun setInitialTssi(phy: Mt7601uPhy, tssiDb: Int, tssiHvgaDb: Int) {
        val data = phy.ee.tssiData
        val initOffset = -((tssiDb * data.slope + data.offset[1]) / 4096) + 10
        phy.tp.rmw(C.MT_TX_ALC_CFG_1, C.MT_TX_ALC_CFG_1_TEMP_COMP,
            Mt7601uEepromUtil.intToS6(initOffset) and C.MT_TX_ALC_CFG_1_TEMP_COMP)
    }

    private fun modeTable(mode: Int): Array<Array<IntArray>> = when (mode) {
        0 -> Mt7601uBbpMode.MODE0
        1 -> Mt7601uBbpMode.MODE1
        else -> Mt7601uBbpMode.MODE2
    }

    fun bbpTemp(phy: Mt7601uPhy, mode: Int) {
        if (phy.tempMode == mode) return
        phy.tempMode = mode
        val row = modeTable(mode)
        phy.mcu.writeRegPairs(C.MT_MCU_MEMMAP_BBP, row[2].map { intArrayOf(it[0], it[1]) })
        phy.mcu.writeRegPairs(C.MT_MCU_MEMMAP_BBP, row[phy.bw].map { intArrayOf(it[0], it[1]) })
    }

    fun tempComp(phy: Mt7601uPhy, on: Boolean = true) {
        val temp = (phy.rawTemp - phy.ee.refTemp) * C.MT_EE_TEMPERATURE_SLOPE
        phy.currTemp = temp
        if (!(-DPD_TEMP_TOLERANCE <= temp - phy.dpdTemp && temp - phy.dpdTemp <= DPD_TEMP_TOLERANCE)) {
            phy.dpdTemp = temp
            phy.mcu.calibrate(C.MCU_CAL_DPD, phy.dpdTemp)
            phy.vcoCal()
        }
        if (temp < PLL_LOCK_COLD_MILLIDEG && !phy.pllLockProtect) {
            phy.pllLockProtect = true
            phy.rfWr(4, 4, 6)
            phy.rfClear(4, 10, 0x30)
        } else if (temp > PLL_LOCK_WARM_MILLIDEG && phy.pllLockProtect) {
            phy.pllLockProtect = false
            phy.rfWr(4, 4, 0)
            phy.rfRmw(4, 10, 0x30, 0x10)
        }
        var hi = TEMP_HI_MILLIDEG
        var lo = TEMP_LO_MILLIDEG
        if (on) { hi -= 50; lo -= 50 }
        when {
            temp > hi -> bbpTemp(phy, C.MT_TEMP_MODE_HIGH)
            temp > lo -> bbpTemp(phy, C.MT_TEMP_MODE_NORMAL)
            else -> bbpTemp(phy, C.MT_TEMP_MODE_LOW)
        }
    }

    fun initCal(phy: Mt7601uPhy) {
        phy.rawTemp = readBootupTemp(phy)
        phy.currTemp = (phy.rawTemp - phy.ee.refTemp) * C.MT_EE_TEMPERATURE_SLOPE
        phy.dpdTemp = phy.currTemp
        val macCtrl = phy.tp.rr(C.MT_MAC_SYS_CTRL)
        phy.mcu.calibrate(C.MCU_CAL_R, 0)
        phy.rfSet(0, 4, 0x80)
        try { Thread.sleep(2) } catch (_: InterruptedException) { }
        phy.mcu.calibrate(C.MCU_CAL_TXDCOC, 0)
        rxdcCal(phy)
        phy.setBwFilter(true)
        phy.mcu.calibrate(C.MCU_CAL_LOFT, 0)
        phy.mcu.calibrate(C.MCU_CAL_TXIQ, 0)
        phy.mcu.calibrate(C.MCU_CAL_RXIQ, 0)
        phy.mcu.calibrate(C.MCU_CAL_DPD, phy.dpdTemp)
        rxdcCal(phy)
        tssiDcGainCal(phy)
        phy.tp.wr(C.MT_MAC_SYS_CTRL, macCtrl)
        tempComp(phy, true)
    }
}
