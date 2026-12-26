package li.power.app.wifitandroid.chips.ar9271

import li.power.app.wifitandroid.chips.Ar9271Reg as R

object Ar9271Calib {
    private val NF_REGS = intArrayOf(R.AR_PHY_CCA, 0xA864, 0xB864, R.AR_PHY_EXT_CCA0, 0xA9BC, 0xB9BC)

    fun clCal(hw: AthHw, chan: Channel): Boolean {
        hw.rmw(R.AR_PHY_CL_CAL_CTL, R.AR_PHY_CL_CAL_ENABLE, 0)
        if (chan.isHt20()) {
            hw.rmw(R.AR_PHY_CL_CAL_CTL, R.AR_PHY_PARALLEL_CAL_ENABLE, 0)
            hw.rmw(R.AR_PHY_TURBO, R.AR_PHY_FC_DYN2040_EN, 0)
            hw.rmw(R.AR_PHY_AGC_CONTROL, 0, R.AR_PHY_AGC_CONTROL_FLTR_CAL)
            hw.rmw(R.AR_PHY_TPCRG1, 0, R.AR_PHY_TPCRG1_PD_CAL_ENABLE)
            hw.rmw(R.AR_PHY_AGC_CONTROL, R.AR_PHY_AGC_CONTROL_CAL, 0)
            if (!hw.wait(R.AR_PHY_AGC_CONTROL, R.AR_PHY_AGC_CONTROL_CAL, 0)) return false
            hw.rmw(R.AR_PHY_TURBO, 0, R.AR_PHY_FC_DYN2040_EN)
            hw.rmw(R.AR_PHY_CL_CAL_CTL, 0, R.AR_PHY_PARALLEL_CAL_ENABLE)
            hw.rmw(R.AR_PHY_CL_CAL_CTL, 0, R.AR_PHY_CL_CAL_ENABLE)
        }
        hw.rmw(R.AR_PHY_ADC_CTL, 0, R.AR_PHY_ADC_CTL_OFF_PWDADC)
        hw.rmw(R.AR_PHY_AGC_CONTROL, R.AR_PHY_AGC_CONTROL_FLTR_CAL, 0)
        hw.rmw(R.AR_PHY_TPCRG1, R.AR_PHY_TPCRG1_PD_CAL_ENABLE, 0)
        hw.rmw(R.AR_PHY_AGC_CONTROL, R.AR_PHY_AGC_CONTROL_CAL, 0)
        if (!hw.wait(R.AR_PHY_AGC_CONTROL, R.AR_PHY_AGC_CONTROL_CAL, 0)) return false
        hw.rmw(R.AR_PHY_ADC_CTL, R.AR_PHY_ADC_CTL_OFF_PWDADC, 0)
        hw.rmw(R.AR_PHY_CL_CAL_CTL, 0, R.AR_PHY_CL_CAL_ENABLE)
        hw.rmw(R.AR_PHY_AGC_CONTROL, 0, R.AR_PHY_AGC_CONTROL_FLTR_CAL)
        return true
    }

    fun paCal(hw: AthHw) {
        val regList = listOf(R.AR9285_AN_TOP3, R.AR9285_AN_RXTXBB1, R.AR9285_AN_RF2G1, R.AR9285_AN_RF2G2,
            R.AR9285_AN_TOP2, R.AR9285_AN_RF2G8, R.AR9285_AN_RF2G7, R.AR9285_AN_RF2G3)
        val saved = hw.multiRead(regList)
        hw.enableRmwBuffer()
        hw.rmw(R.AR9285_AN_RF2G6, 0, 1 shl 0)
        hw.rmw(0x9808, 1 shl 27, 0)
        hw.rmw(R.AR9285_AN_TOP3, R.AR9285_AN_TOP3_PWDDAC, 0)
        hw.rmw(R.AR9285_AN_RXTXBB1, R.AR9285_AN_RXTXBB1_PDRXTXBB1, 0)
        hw.rmw(R.AR9285_AN_RXTXBB1, R.AR9285_AN_RXTXBB1_PDV2I, 0)
        hw.rmw(R.AR9285_AN_RXTXBB1, R.AR9285_AN_RXTXBB1_PDDACIF, 0)
        hw.rmw(R.AR9285_AN_RF2G2, 0, R.AR9285_AN_RF2G2_OFFCAL)
        hw.rmw(R.AR9285_AN_RF2G7, 0, R.AR9285_AN_RF2G7_PWDDB)
        hw.rmw(R.AR9285_AN_RF2G1, 0, R.AR9285_AN_RF2G1_ENPACAL)
        hw.rmw(R.AR9285_AN_RF2G1, 0, R.AR9285_AN_RF2G1_PDPADRV1)
        hw.rmwBufferFlush()
        hw.write(R.AR9285_AN_TOP2, 0xCA0358A0.toInt())
        hw.rmwField(R.AR9285_AN_RF2G6, R.AR9271_AN_RF2G6_OFFS, 0)
        var regVal: Int
        for (i in 6 downTo 1) {
            regVal = hw.read(R.AR9285_AN_RF2G6)
            regVal = regVal or (1 shl (20 + i))
            hw.write(R.AR9285_AN_RF2G6, regVal)
            regVal = regVal and (1 shl (20 + i)).inv()
            regVal = regVal or (ms(hw.read(R.AR9285_AN_RF2G9), R.AR9285_AN_RXTXBB1_SPARE9) shl (20 + i))
            hw.write(R.AR9285_AN_RF2G6, regVal)
        }
        hw.enableRmwBuffer()
        hw.rmw(R.AR9285_AN_RF2G6, 1 shl 0, 0)
        hw.rmw(0x9808, 0, 1 shl 27)
        hw.rmwBufferFlush()
        hw.enableWriteBuffer()
        for (i in regList.indices) hw.write(regList[i], saved[i])
        hw.writeFlush()
    }

    fun loadnf(hw: AthHw, chan: Channel) {
        val chainmask = (hw.rxchainmask shl 3) or hw.rxchainmask
        val defaultNf = R.AR_PHY_CCA_NOM_VAL_9271_2GHZ
        val bbAgcCtl = hw.read(R.AR_PHY_AGC_CONTROL)
        hw.enableRmwBuffer()
        for (i in 0 until R.NUM_NF_READINGS) {
            if ((chainmask and (1 shl i)) != 0) {
                if (i >= R.AR5416_MAX_CHAINS && !chan.isHt40()) continue
                hw.rmw(NF_REGS[i], ((defaultNf shl 1) and 0x1FF), 0x1FF)
            }
        }
        if ((bbAgcCtl and R.AR_PHY_AGC_CONTROL_NF) != 0) {
            hw.rmw(R.AR_PHY_AGC_CONTROL, 0, R.AR_PHY_AGC_CONTROL_NF)
            hw.rmwBufferFlush()
            hw.enableRmwBuffer()
        }
        hw.rmw(R.AR_PHY_AGC_CONTROL, 0, R.AR_PHY_AGC_CONTROL_ENABLE_NF)
        hw.rmw(R.AR_PHY_AGC_CONTROL, 0, R.AR_PHY_AGC_CONTROL_NO_UPDATE_NF)
        hw.rmw(R.AR_PHY_AGC_CONTROL, R.AR_PHY_AGC_CONTROL_NF, 0)
        hw.rmwBufferFlush()
        for (i in 0 until 22200) { if ((hw.read(R.AR_PHY_AGC_CONTROL) and R.AR_PHY_AGC_CONTROL_NF) == 0) break }
        if ((bbAgcCtl and R.AR_PHY_AGC_CONTROL_NF) != 0) {
            hw.enableRmwBuffer()
            if ((bbAgcCtl and R.AR_PHY_AGC_CONTROL_ENABLE_NF) != 0) hw.rmw(R.AR_PHY_AGC_CONTROL, R.AR_PHY_AGC_CONTROL_ENABLE_NF, 0)
            if ((bbAgcCtl and R.AR_PHY_AGC_CONTROL_NO_UPDATE_NF) != 0) hw.rmw(R.AR_PHY_AGC_CONTROL, R.AR_PHY_AGC_CONTROL_NO_UPDATE_NF, 0)
            hw.rmw(R.AR_PHY_AGC_CONTROL, R.AR_PHY_AGC_CONTROL_NF, 0)
            hw.rmwBufferFlush()
        }
        hw.enableRmwBuffer()
        for (i in 0 until R.NUM_NF_READINGS) {
            if ((chainmask and (1 shl i)) != 0) {
                if (i >= R.AR5416_MAX_CHAINS && !chan.isHt40()) continue
                hw.rmw(NF_REGS[i], (((-50) shl 1) and 0x1FF), 0x1FF)
            }
        }
        hw.rmwBufferFlush()
    }

    fun startNfcal(hw: AthHw, update: Boolean = true) {
        hw.rmw(R.AR_PHY_AGC_CONTROL, R.AR_PHY_AGC_CONTROL_ENABLE_NF, 0)
        if (update) hw.rmw(R.AR_PHY_AGC_CONTROL, 0, R.AR_PHY_AGC_CONTROL_NO_UPDATE_NF)
        else hw.rmw(R.AR_PHY_AGC_CONTROL, R.AR_PHY_AGC_CONTROL_NO_UPDATE_NF, 0)
        hw.rmw(R.AR_PHY_AGC_CONTROL, R.AR_PHY_AGC_CONTROL_NF, 0)
    }

    private fun setupIqCalibration(hw: AthHw) {
        hw.rmwField(R.AR_PHY_TIMING_CTRL4_0, R.AR_PHY_TIMING_CTRL4_IQCAL_LOG_COUNT_MAX, R.PER_MAX_LOG_COUNT)
        hw.write(R.AR_PHY_CALMODE, R.AR_PHY_CALMODE_IQ)
        hw.rmw(R.AR_PHY_TIMING_CTRL4_0, R.AR_PHY_TIMING_CTRL4_DO_CAL, 0)
    }

    fun initCal(hw: AthHw, chan: Channel): Boolean {
        if (!clCal(hw, chan)) return false
        paCal(hw)
        loadnf(hw, chan)
        startNfcal(hw, true)
        setupIqCalibration(hw)
        return true
    }
}
