package li.power.app.wifitandroid.chips.ar9271

import li.power.app.wifitandroid.chips.Ar9271Reg as R

object Ar9271Ani {
    fun updateMibstats(hw: AthHw) {
        hw.multiRead(listOf(R.AR_RTS_OK, R.AR_RTS_FAIL, R.AR_ACK_FAIL, R.AR_FCS_FAIL, R.AR_BEACON_CNT))
    }

    fun aniRestart(hw: AthHw) {
        hw.enableWriteBuffer()
        hw.write(R.AR_PHY_ERR_1, 0)
        hw.write(R.AR_PHY_ERR_2, 0)
        hw.write(R.AR_PHY_ERR_MASK_1, R.AR_PHY_ERR_OFDM_TIMING)
        hw.write(R.AR_PHY_ERR_MASK_2, R.AR_PHY_ERR_CCK_TIMING)
        hw.writeFlush()
        updateMibstats(hw)
    }

    fun enableMibCounters(hw: AthHw) {
        updateMibstats(hw)
        hw.enableWriteBuffer()
        hw.write(R.AR_FILT_OFDM, 0)
        hw.write(R.AR_FILT_CCK, 0)
        hw.write(R.AR_MIBC, (R.AR_MIBC_COW or R.AR_MIBC_FMC or R.AR_MIBC_CMC or R.AR_MIBC_MCS).inv() and 0x0f)
        hw.write(R.AR_PHY_ERR_MASK_1, R.AR_PHY_ERR_OFDM_TIMING)
        hw.write(R.AR_PHY_ERR_MASK_2, R.AR_PHY_ERR_CCK_TIMING)
        hw.writeFlush()
    }

    fun aniReset(hw: AthHw, isScanning: Boolean = false) { aniRestart(hw) }

    fun aniInit(hw: AthHw) {
        aniRestart(hw)
        enableMibCounters(hw)
    }
}
