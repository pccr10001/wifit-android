package li.power.app.wifitandroid.chips.rtl8821au

import li.power.app.wifitandroid.chips.Rtl8821auTxpowertrack as TPT
import li.power.app.wifitandroid.chips.common.*
import kotlin.math.min

class PhydmDig(var curIgValue: Int = 0)
class PhydmCckpd(var cckPdLv: Int = 0xFF, var cckFaMa: Int = -1, var curCckCcaThres: Int = 0)

class PhydmCcx {
    var nhmTh = IntArray(11)
    var nhmPeriod = 0
    var nhmIncludeCca = 0
    var nhmIncludeTxon = 0
    var nhmDividerOpt = 0
    var nhmIgi = 0
    var nhmSetLv = 0
    var nhmOngoing = false
    var clmPeriod = 0
    var clmSetLv = 0
    var clmOngoing = false
}

class RaTable {
    var rrsrValInit = 0
    var rrsrValCurr = 0
    var dynamicRrsrEn = false
}

class PhydmAdaptivity {
    var adaptIgiUp = 0
    var h2lLb = 0
    var l2hLb = 0
}

class HalRf {
    var rfSupportability = 0
    var eepromThermal = 0
    var pRateIndex = 0
}

class DmRfCalibration {
    var txPowercount = 0
    var isTxpowertrackingInit = false
    var txpowertrackControl = 0
    var tmTrigger = 0
    var thermalValue = 0
    var thermalValueLck = 0
    var thermalValueDelta = 0
    var thermalValueAvg = IntArray(8)
    var thermalValueAvgIndex = 0
    var txpowertrackingCallbackCnt = 0
    var powerIndexOffset = IntArray(4)
    var deltaPowerIndex = IntArray(4)
    var deltaPowerIndexLast = IntArray(4)
    var absoluteOfdmSwingIdx = IntArray(4)
    var bbSwingDiff2g = 0
    var bbSwingDiff5g = 0
    var defaultBbSwingIndexFlag = false
    var defaultOfdmIndex = 0
    var defaultCckIndex = 0
    var remnantOfdmSwingIdx = IntArray(4)
    var remnantCckSwingIdx = 0
    var modifyTxAgcFlagPathA = false
    var deltaSwingTableIdx2gCckAP = IntArray(30)
    var deltaSwingTableIdx2gCckAN = IntArray(30)
    var deltaSwingTableIdx2gCckBP = IntArray(30)
    var deltaSwingTableIdx2gCckBN = IntArray(30)
    var deltaSwingTableIdx2gaP = IntArray(30)
    var deltaSwingTableIdx2gaN = IntArray(30)
    var deltaSwingTableIdx2gbP = IntArray(30)
    var deltaSwingTableIdx2gbN = IntArray(30)
    var deltaSwingTableIdx5gaP = Array(4) { IntArray(30) }
    var deltaSwingTableIdx5gaN = Array(4) { IntArray(30) }
    var deltaSwingTableIdx5gbP = Array(4) { IntArray(30) }
    var deltaSwingTableIdx5gbN = Array(4) { IntArray(30) }
}

object Rtl8821auDig {
    const val WATCHDOG_PERIOD_MS = 2000
    val BB_SWING_DIFF = mapOf(0x200 to 0, 0x16A to -3, 0x101 to -6, 0x0B6 to -9)
    private const val REG_IGI = 0x0C50
    private const val IGI_MASK = 0x7F
    private const val R_0xa0a = 0x0A0A
    private const val R_0x990 = 0x0990
    private const val R_0x994 = 0x0994
    private const val R_0x998 = 0x0998
    private const val R_0x99c = 0x099C
    private const val R_0x9a0 = 0x09A0
    private const val R_0xfa4 = 0x0FA4
    private const val R_0xfa8 = 0x0FA8
    private const val R_0xfac = 0x0FAC
    private const val R_0xfb0 = 0x0FB0
    private const val R_0xfb4 = 0x0FB4
    private const val R_0x440 = 0x0440
    private const val MS_TO_4US_RATIO = 250
    private const val CCA_CAP = 14
    private const val NHM_TH_NUM = 11
    private const val NHM_CNT_ALL = 0
    private const val NHM_CNT_INIT = 2
    private const val NHM_EXCLUDE_CCA = 0
    private const val NHM_CCA_INIT = 2
    private const val NHM_EXCLUDE_TXON = 0
    private const val NHM_TXON_INIT = 2
    private const val NHM_LV_1 = 1
    private const val NHM_RELEASE = 0
    private const val CLM_LV_1 = 1
    private const val CLM_RELEASE = 0
    private const val CLM_PERIOD_MAX = 65535
    private const val NHM_PERIOD_MAX = 65534
    private const val TH_L2H_INI = -17
    private const val TH_EDCCA_HL_DIFF = 7
    private const val IGI_BASE = 0x32
    private const val IGI_TARGET_DC = 0x32
    private const val ADAPT_DC_BACKOFF = 2
    private const val RESEARCH_IGI_UB = 0x26
    private const val ADAPTIVITY_DBG_PORT = 0x209
    private const val HAL_RF_TX_PWR_TRACK = 1 shl 0
    private const val HAL_RF_IQK = 1 shl 1
    private const val HAL_RF_LCK = 1 shl 2
    private const val OFDM_TABLE_SIZE = 43
    private const val CCK_TABLE_SIZE = 33
    private const val TXSCALE_TABLE_SIZE = 37
    private const val MAX_RF_PATH = 4
    private const val MASKBYTE0 = 0x000000FF
    private const val MASKHWORD = 0xFFFF0000.toInt()
    private const val MASKLWORD = 0x0000FFFF
    private const val MASKDWORD = -1

    private fun setBb(t: Rtl8821auTransport, reg: Int, mask: Int, value: Int) = Rtl8821auRf.setBb(t, reg, mask, value)
    private fun queryBb(t: Rtl8821auTransport, reg: Int, mask: Int): Int = Rtl8821auRf.queryBb(t, reg, mask)

    private fun initGpio(t: Rtl8821auTransport) {
        val v = t.read8(0x0040)
        t.write8(0x0040, v and (1 shl 5).inv())
    }

    private fun commonInfoSelfInit(t: Rtl8821auTransport) {
        t.read32(0x0804); t.read32(0x0808)
    }

    private fun digInit(t: Rtl8821auTransport, dig: PhydmDig) {
        dig.curIgValue = t.read32(REG_IGI) and IGI_MASK
    }

    private fun writeCckPdType1(t: Rtl8821auTransport, cck: PhydmCckpd, ccaTh: Int) {
        t.write8(R_0xa0a, ccaTh)
        cck.curCckCcaThres = ccaTh
    }

    private fun setCckpdLvType1(t: Rtl8821auTransport, cck: PhydmCckpd, lv: Int) {
        if (cck.cckPdLv == lv) return
        cck.cckPdLv = lv
        cck.cckFaMa = -1
        val pdTh = when (lv) {
            4 -> 0xED; 3 -> 0xDD; 2 -> 0xCD; 1 -> 0x83; 0 -> 0x40; else -> 0
        }
        writeCckPdType1(t, cck, pdTh)
    }

    private fun cckPdInit(t: Rtl8821auTransport, cck: PhydmCckpd) {
        cck.cckPdLv = 0xFF
        setCckpdLvType1(t, cck, 1)
    }

    private fun igi2NhmTh(igi: Int): Int = igi shl 1
    private fun byte2Dword(b3: Int, b2: Int, b1: Int, b0: Int): Int = (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
    private fun bit2Byte(b3: Int, b2: Int, b1: Int, b0: Int): Int = (b3 shl 3) or (b2 shl 2) or (b1 shl 1) or b0

    private fun getIgi(t: Rtl8821auTransport): Int = queryBb(t, REG_IGI, IGI_MASK)

    private fun ccxHwRestart(t: Rtl8821auTransport) {
        setBb(t, R_0x994, 0x7, 0); setBb(t, R_0x994, 1 shl 8, 0); setBb(t, R_0x994, 1 shl 8, 1)
    }

    private fun nhmRacingRelease(ccx: PhydmCcx) { ccx.nhmOngoing = false; ccx.nhmSetLv = NHM_RELEASE }

    private fun nhmRacingCtrl(t: Rtl8821auTransport, ccx: PhydmCcx, nhmLv: Int): Boolean {
        if (ccx.nhmOngoing) {
            if (nhmLv <= ccx.nhmSetLv) return false
            ccxHwRestart(t); ccx.nhmOngoing = false
        }
        ccx.nhmSetLv = nhmLv
        return true
    }

    private fun nhmSetThReg(t: Rtl8821auTransport, ccx: PhydmCcx) {
        val th = ccx.nhmTh
        setBb(t, R_0x998, MASKDWORD, byte2Dword(th[3], th[2], th[1], th[0]))
        setBb(t, R_0x99c, MASKDWORD, byte2Dword(th[7], th[6], th[5], th[4]))
        setBb(t, R_0x9a0, MASKBYTE0, th[8])
        setBb(t, R_0x994, 0xFFFF0000.toInt(), byte2Dword(0, 0, th[10], th[9]))
    }

    private fun nhmThUpdateChk(t: Rtl8821auTransport, ccx: PhydmCcx, nhmTh: IntArray): Int? {
        val igiCurr = getIgi(t)
        val thTmp = (igiCurr - CCA_CAP) and 0xFF
        val thStep = 2
        if (igiCurr < 0x10) return null
        if (ccx.nhmIgi == igiCurr) return null
        nhmTh[0] = igi2NhmTh(thTmp) and 0xFF
        for (i in 1..10) nhmTh[i] = (nhmTh[0] + igi2NhmTh(thStep * i)) and 0xFF
        return igiCurr
    }

    private fun nhmSet(t: Rtl8821auTransport, ccx: PhydmCcx, includeTx: Int, includeCca: Int, diviOpt: Int, period: Int) {
        if (includeTx != ccx.nhmIncludeTxon || includeCca != ccx.nhmIncludeCca || diviOpt != ccx.nhmDividerOpt) {
            setBb(t, R_0x994, 0xF00, bit2Byte(diviOpt, includeTx, includeCca, 1))
            ccx.nhmIncludeTxon = includeTx; ccx.nhmIncludeCca = includeCca; ccx.nhmDividerOpt = diviOpt
        }
        if (period != ccx.nhmPeriod) { setBb(t, R_0x990, MASKHWORD, period); ccx.nhmPeriod = period }
        val nhmTh = IntArray(NHM_TH_NUM)
        val igi = nhmThUpdateChk(t, ccx, nhmTh)
        if (igi != null) { ccx.nhmIgi = igi; ccx.nhmTh = nhmTh; nhmSetThReg(t, ccx) }
    }

    private fun nhmInit(t: Rtl8821auTransport, ccx: PhydmCcx) {
        ccx.nhmIgi = 0xFF; ccx.nhmOngoing = false; ccx.nhmSetLv = NHM_RELEASE
        val igi = nhmThUpdateChk(t, ccx, ccx.nhmTh)
        if (igi != null) { ccx.nhmIgi = igi; nhmSetThReg(t, ccx) }
        ccx.nhmPeriod = 0; ccx.nhmIncludeCca = NHM_CCA_INIT; ccx.nhmIncludeTxon = NHM_TXON_INIT; ccx.nhmDividerOpt = NHM_CNT_INIT
    }

    private fun clmSetting(t: Rtl8821auTransport, ccx: PhydmCcx, clmPeriod: Int) {
        if (ccx.clmPeriod != clmPeriod) { setBb(t, R_0x990, MASKLWORD, clmPeriod); ccx.clmPeriod = clmPeriod }
    }

    private fun clmInit(t: Rtl8821auTransport, ccx: PhydmCcx) {
        ccx.clmOngoing = false; ccx.clmPeriod = 0; clmSetting(t, ccx, 65535)
    }

    private fun envMonitorInit(t: Rtl8821auTransport, ccx: PhydmCcx) {
        ccxHwRestart(t); nhmInit(t, ccx); clmInit(t, ccx)
    }

    private fun lnaSetting(t: Rtl8821auTransport, enable: Boolean) {
        Rtl8821auRf.setRfReg(t, 0, 0xEF, 0x80000, 0x1)
        Rtl8821auRf.setRfReg(t, 0, 0x30, Rtl8821auRf.RFREG_WRITE_MASK, 0x18000)
        Rtl8821auRf.setRfReg(t, 0, 0x31, Rtl8821auRf.RFREG_WRITE_MASK, 0x0002F)
        Rtl8821auRf.setRfReg(t, 0, 0x32, Rtl8821auRf.RFREG_WRITE_MASK, if (enable) 0xFB0BB else 0xFB09B)
        Rtl8821auRf.setRfReg(t, 0, 0xEF, 0x80000, 0x0)
    }

    private fun raInfoInit(t: Rtl8821auTransport, ra: RaTable) {
        ra.rrsrValInit = t.read32(R_0x440); ra.dynamicRrsrEn = false
    }

    private fun psdInit(t: Rtl8821auTransport) {
        val iq = 3; val avg = 2; val fft = 0; val ant = 0; val input = 0
        setBb(t, 0x0910, (1 shl 11) or (1 shl 10), iq)
        setBb(t, 0x0910, (1 shl 13) or (1 shl 12), avg)
        setBb(t, 0x0910, (1 shl 15) or (1 shl 14), fft)
        setBb(t, 0x0910, (1 shl 17) or (1 shl 16), ant)
        setBb(t, 0x0910, 1 shl 23, input)
    }

    private fun setEdccaThreshold(t: Rtl8821auTransport, h2l: Int, l2h: Int) {
        setBb(t, 0x08A4, 0x000000FF, l2h and 0xFF)
        setBb(t, 0x08A4, 0x0000FF00, h2l and 0xFF)
    }

    private fun setBbDbgPort(t: Rtl8821auTransport, debugPort: Int) { setBb(t, 0x08FC, -1, debugPort) }
    private fun getBbDbgPortVal(t: Rtl8821auTransport): Int = t.read32(0x0FA0)
    private fun releaseBbDbgPort(t: Rtl8821auTransport) { setBb(t, 0x08F8, 0x03C00000, 0) }

    private fun searchPwdbLowerBound(t: Rtl8821auTransport, adaptivity: PhydmAdaptivity) {
        lnaSetting(t, false)
        var igi = IGI_BASE + 30 + TH_L2H_INI - TH_EDCCA_HL_DIFF
        var thL2h = min(TH_L2H_INI + (IGI_TARGET_DC - igi), 10)
        var thH2l = thL2h - TH_EDCCA_HL_DIFF
        setEdccaThreshold(t, thH2l, thL2h)
        try { Thread.sleep(30) } catch (_: InterruptedException) { }
        var isAdjust = true
        while (isAdjust) {
            setBbDbgPort(t, 0x0)
            var regValue = getBbDbgPortVal(t)
            var tryCount = 0
            while ((regValue and (1 shl 3)) != 0 && tryCount < 3) {
                try { Thread.sleep(3) } catch (_: InterruptedException) { }
                tryCount++
                regValue = getBbDbgPortVal(t)
            }
            releaseBbDbgPort(t)
            var txEdcca1 = 0
            repeat(20) {
                setBbDbgPort(t, ADAPTIVITY_DBG_PORT)
                val value32 = getBbDbgPortVal(t)
                releaseBbDbgPort(t)
                if ((value32 and (1 shl 29)) != 0) txEdcca1++
            }
            if (txEdcca1 > 1) {
                igi -= 1
                thL2h = min(thL2h + 1, 10)
                thH2l = thL2h - TH_EDCCA_HL_DIFF
                setEdccaThreshold(t, thH2l, thL2h)
                if (thL2h == 10) isAdjust = false
            } else isAdjust = false
        }
        adaptivity.adaptIgiUp = igi - ADAPT_DC_BACKOFF
        adaptivity.h2lLb = thH2l + ADAPT_DC_BACKOFF
        adaptivity.l2hLb = thL2h + ADAPT_DC_BACKOFF
        lnaSetting(t, true)
        setEdccaThreshold(t, 0x7F, 0x7F)
    }

    private fun macEdccaState(t: Rtl8821auTransport) {
        setBb(t, 0x0520, 1 shl 15, 0)
        setBb(t, 0x0524, 1 shl 11, 1)
    }

    private fun adaptivityInit(t: Rtl8821auTransport, adaptivity: PhydmAdaptivity) {
        adaptivity.adaptIgiUp = 0; adaptivity.h2lLb = 0; adaptivity.l2hLb = 0
        searchPwdbLowerBound(t, adaptivity)
        if (adaptivity.adaptIgiUp + ADAPT_DC_BACKOFF <= RESEARCH_IGI_UB) searchPwdbLowerBound(t, adaptivity)
        macEdccaState(t)
    }

    private fun halrfSupportabilityInit(rf: HalRf) { rf.rfSupportability = HAL_RF_TX_PWR_TRACK or HAL_RF_IQK or HAL_RF_LCK }

    private fun getSwingIndex(cali: DmRfCalibration, bbSwing2g: Pair<Int, Int>): Int {
        val bbSwing = bbSwing2g.first
        cali.bbSwingDiff2g = BB_SWING_DIFF[bbSwing] ?: 0
        for (i in 0 until TXSCALE_TABLE_SIZE) if (bbSwing == TPT.tx_scaling_table_jaguar[i]) return i
        return TXSCALE_TABLE_SIZE
    }

    private fun txpowertrackingThermalMeterInit(rf: HalRf, cali: DmRfCalibration, bbSwing2g: Pair<Int, Int>) {
        val swingIdx = getSwingIndex(cali, bbSwing2g)
        val cckSwingIdx = 0
        cali.txPowercount = 0; cali.isTxpowertrackingInit = false; cali.txpowertrackControl = 1
        cali.thermalValue = rf.eepromThermal; cali.thermalValueLck = rf.eepromThermal
        if (!cali.defaultBbSwingIndexFlag) {
            cali.defaultOfdmIndex = if (swingIdx >= OFDM_TABLE_SIZE) 30 else swingIdx
            cali.defaultCckIndex = if (cckSwingIdx >= CCK_TABLE_SIZE) 20 else cckSwingIdx
            cali.defaultBbSwingIndexFlag = true
        }
        for (p in 0 until MAX_RF_PATH) {
            cali.deltaPowerIndex[p] = 0; cali.deltaPowerIndexLast[p] = 0; cali.powerIndexOffset[p] = 0
        }
        cali.tmTrigger = 0
    }

    fun odmClearTxpowertrackingState(rf: HalRf, cali: DmRfCalibration) {
        for (p in 0 until MAX_RF_PATH) {
            cali.powerIndexOffset[p] = 0; cali.deltaPowerIndex[p] = 0; cali.deltaPowerIndexLast[p] = 0
            cali.absoluteOfdmSwingIdx[p] = 0; cali.remnantOfdmSwingIdx[p] = 0
        }
        cali.modifyTxAgcFlagPathA = false; cali.remnantCckSwingIdx = 0; cali.thermalValue = rf.eepromThermal
    }

    private fun phydmRfInit(rf: HalRf, cali: DmRfCalibration, bbSwing2g: Pair<Int, Int>) {
        txpowertrackingThermalMeterInit(rf, cali, bbSwing2g)
        odmClearTxpowertrackingState(rf, cali)
    }

    fun initHalDm(
        t: Rtl8821auTransport, adaptivity: PhydmAdaptivity, dig: PhydmDig, cckpd: PhydmCckpd,
        ccx: PhydmCcx, raTab: RaTable, rf: HalRf, cali: DmRfCalibration,
        bbSwing2g: Pair<Int, Int>, searchEdcca: Boolean = true
    ) {
        initGpio(t)
        halrfSupportabilityInit(rf)
        commonInfoSelfInit(t)
        digInit(t, dig)
        cckPdInit(t, cckpd)
        envMonitorInit(t, ccx)
        if (searchEdcca) adaptivityInit(t, adaptivity)
        raInfoInit(t, raTab)
        phydmRfInit(rf, cali, bbSwing2g)
        psdInit(t)
    }
}
