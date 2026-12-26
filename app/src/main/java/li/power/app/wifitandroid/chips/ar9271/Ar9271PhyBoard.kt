package li.power.app.wifitandroid.chips.ar9271

import li.power.app.wifitandroid.dot11.*

import li.power.app.wifitandroid.chips.Ar9271Reg as R

object Ar9271PhyBoard {
    private const val TXRXATTEN_DEFAULT = 23

    private fun setGain(hw: AthHw, eep: Map4k) {
        val blk1 = R.CHAIN_BLOCK1_OFFSET
        hw.enableRmwBuffer()
        hw.rmw(R.AR_PHY_SWITCH_CHAIN_0, eep.antCtrlChain0, 0)
        hw.rmw(R.AR_PHY_TIMING_CTRL4_0,
            sm(eep.iqCalICh0, R.AR_PHY_TIMING_CTRL4_IQCORR_Q_I_COFF) or sm(eep.iqCalQCh0, R.AR_PHY_TIMING_CTRL4_IQCORR_Q_Q_COFF),
            R.AR_PHY_TIMING_CTRL4_IQCORR_Q_Q_COFF or R.AR_PHY_TIMING_CTRL4_IQCORR_Q_I_COFF)
        var txrxatten = TXRXATTEN_DEFAULT
        if (eep.eepromRev >= R.AR5416_EEP_MINOR_VER_3) {
            txrxatten = eep.txRxAttenCh0
            for (off in intArrayOf(0, blk1)) {
                hw.rmwField(R.AR_PHY_GAIN_2GHZ + off, R.AR_PHY_GAIN_2GHZ_XATTEN1_MARGIN, eep.bswMargin0)
                hw.rmwField(R.AR_PHY_GAIN_2GHZ + off, R.AR_PHY_GAIN_2GHZ_XATTEN1_DB, eep.bswAtten0)
                hw.rmwField(R.AR_PHY_GAIN_2GHZ + off, R.AR_PHY_GAIN_2GHZ_XATTEN2_MARGIN, eep.xatten2Margin0)
                hw.rmwField(R.AR_PHY_GAIN_2GHZ + off, R.AR_PHY_GAIN_2GHZ_XATTEN2_DB, eep.xatten2Db0)
            }
        }
        for (off in intArrayOf(0, blk1)) {
            hw.rmwField(R.AR_PHY_RXGAIN + off, R.AR9280_PHY_RXGAIN_TXRX_ATTEN, txrxatten)
            hw.rmwField(R.AR_PHY_RXGAIN + off, R.AR9280_PHY_RXGAIN_TXRX_MARGIN, eep.rxTxMarginCh0)
        }
        hw.rmwBufferFlush()
    }

    private fun setAntDiversity(hw: AthHw, eep: Map4k) {
        val c1 = eep.antdivCtl1; val c2 = eep.antdivCtl2
        var v = hw.read(R.AR_PHY_MULTICHAIN_GAIN_CTL) and R.AR_PHY_9285_ANT_DIV_CTL_ALL.inv()
        v = v or sm(c1, R.AR_PHY_9285_ANT_DIV_CTL)
        v = v or sm(c2, R.AR_PHY_9285_ANT_DIV_ALT_LNACONF)
        v = v or sm(c2 ushr 2, R.AR_PHY_9285_ANT_DIV_MAIN_LNACONF)
        v = v or sm(c1 ushr 1, R.AR_PHY_9285_ANT_DIV_ALT_GAINTB)
        v = v or sm(c1 ushr 2, R.AR_PHY_9285_ANT_DIV_MAIN_GAINTB)
        hw.write(R.AR_PHY_MULTICHAIN_GAIN_CTL, v)
        hw.read(R.AR_PHY_MULTICHAIN_GAIN_CTL)
        v = hw.read(R.AR_PHY_CCK_DETECT) and R.AR_PHY_CCK_DETECT_BB_ENABLE_ANT_FAST_DIV.inv()
        v = v or sm(c1 ushr 3, R.AR_PHY_CCK_DETECT_BB_ENABLE_ANT_FAST_DIV)
        hw.write(R.AR_PHY_CCK_DETECT, v)
        hw.read(R.AR_PHY_CCK_DETECT)
    }

    private fun obDbByVersion(eep: Map4k): Array<IntArray> {
        val ob = eep.ob; val db1 = eep.db1; val db2 = eep.db2
        return when {
            eep.modalVersion >= 2 -> arrayOf(ob, db1, db2)
            eep.modalVersion == 1 -> arrayOf(
                intArrayOf(ob[0], ob[1], ob[1], ob[1], ob[1]),
                intArrayOf(db1[0], db1[1], db1[1], db1[1], db1[1]),
                intArrayOf(db2[0], db2[1], db2[1], db2[1], db2[1]))
            else -> arrayOf(
                IntArray(5) { ob[0] }, IntArray(5) { db1[0] }, IntArray(5) { db1[0] })
        }
    }

    private fun applyBbDesiredScale(hw: AthHw, eep: Map4k) {
        val bbScale = eep.bbScaleSmrtAntenna and R.EEP_4K_BB_DESIRED_SCALE_MASK
        if (eep.raw.u8(31) != 0 || bbScale == 0) return
        hw.enableRmwBuffer()
        var mask = (1 shl 0) or (1 shl 5) or (1 shl 10) or (1 shl 15) or (1 shl 20) or (1 shl 25)
        hw.rmw(R.AR_PHY_TX_PWRCTRL8, mask * bbScale, mask * 0x1f)
        hw.rmw(R.AR_PHY_TX_PWRCTRL10, mask * bbScale, mask * 0x1f)
        hw.rmw(R.AR_PHY_CH0_TX_PWRCTRL12, mask * bbScale, mask * 0x1f)
        mask = (1 shl 0) or (1 shl 5) or (1 shl 15)
        hw.rmw(R.AR_PHY_TX_PWRCTRL9, mask * bbScale, mask * 0x1f)
        mask = (1 shl 0) or (1 shl 5)
        hw.rmw(R.AR_PHY_CH0_TX_PWRCTRL11, mask * bbScale, mask * 0x1f)
        hw.rmw(R.AR_PHY_CH0_TX_PWRCTRL13, mask * bbScale, mask * 0x1f)
        hw.rmwBufferFlush()
    }

    private fun setAnalogBias(hw: AthHw, eep: Map4k) {
        val a = obDbByVersion(eep)
        val ob = a[0]; val db1 = a[1]; val db2 = a[2]
        hw.enableRmwBuffer()
        hw.rmwField(R.AR9285_AN_RF2G3, R.AR9271_AN_RF2G3_OB_cck, ob[0])
        hw.rmwField(R.AR9285_AN_RF2G3, R.AR9271_AN_RF2G3_OB_psk, ob[1])
        hw.rmwField(R.AR9285_AN_RF2G3, R.AR9271_AN_RF2G3_OB_qam, ob[2])
        hw.rmwField(R.AR9285_AN_RF2G3, R.AR9271_AN_RF2G3_DB_1, db1[0])
        hw.rmwField(R.AR9285_AN_RF2G4, R.AR9271_AN_RF2G4_DB_2, db2[0])
        hw.rmwBufferFlush()
    }

    fun setBoardValues(hw: AthHw, chan: Channel) {
        val eep = Map4k(hw.eeprom)
        hw.write(R.AR_PHY_SWITCH_COM, eep.antCtrlCommon)
        setGain(hw, eep)
        if (eep.modalVersion >= 3) setAntDiversity(hw, eep)
        setAnalogBias(hw, eep)
        hw.enableRmwBuffer()
        hw.rmwField(R.AR_PHY_SETTLING, R.AR_PHY_SETTLING_SWITCH, eep.switchSettling)
        hw.rmwField(R.AR_PHY_DESIRED_SZ, R.AR_PHY_DESIRED_SZ_ADC, eep.adcDesiredSize)
        hw.rmw(R.AR_PHY_RF_CTL4,
            sm(eep.txEndToXpaOff, R.AR_PHY_RF_CTL4_TX_END_XPAA_OFF) or
                sm(eep.txEndToXpaOff, R.AR_PHY_RF_CTL4_TX_END_XPAB_OFF) or
                sm(eep.txFrameToXpaOn, R.AR_PHY_RF_CTL4_FRAME_XPAA_ON) or
                sm(eep.txFrameToXpaOn, R.AR_PHY_RF_CTL4_FRAME_XPAB_ON), 0)
        hw.rmwField(R.AR_PHY_RF_CTL3, R.AR_PHY_TX_END_TO_A2_RX_ON, eep.txEndToRxOn)
        hw.rmwField(R.AR_PHY_CCA, R.AR9280_PHY_CCA_THRESH62, eep.thresh62)
        hw.rmwField(R.AR_PHY_EXT_CCA0, R.AR_PHY_EXT_CCA0_THRESH62, eep.thresh62)
        if (eep.eepromRev >= R.AR5416_EEP_MINOR_VER_2) {
            hw.rmwField(R.AR_PHY_RF_CTL2, R.AR_PHY_TX_END_DATA_START, eep.txFrameToDataStart)
            hw.rmwField(R.AR_PHY_RF_CTL2, R.AR_PHY_TX_END_PA_ON, eep.txFrameToPaOn)
        }
        hw.rmwBufferFlush()
        applyBbDesiredScale(hw, eep)
    }
}
