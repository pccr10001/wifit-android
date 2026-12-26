package li.power.app.wifitandroid.chips.rtl8821au

import li.power.app.wifitandroid.chips.Rtl8821auConstants as C
import li.power.app.wifitandroid.chips.common.*

object Rtl8821auChan {
    val BB_SWING_DEFAULT = Pair(0x200, 0x200)
    private const val RF_MOD_AG = (1 shl 18) or (1 shl 17) or (1 shl 16) or (1 shl 9) or (1 shl 8)
    private const val REG_CCK_CHECK = 0x0454
    private const val REG_TXPKT_EMPTY = 0x041A
    private const val BAND_ON_2_4G = 0
    private const val BAND_ON_5G = 1

    private fun setBb(t: Rtl8821auTransport, reg: Int, mask: Int, value: Int) = Rtl8821auRf.setBb(t, reg, mask, value)
    private fun setRf(t: Rtl8821auTransport, path: Int, addr: Int, mask: Int, value: Int) = Rtl8821auRf.setRfReg(t, path, addr, mask, value)

    private fun extBandSwitch(t: Rtl8821auTransport, band5g: Boolean) {
        setBb(t, 0x004C, 1 shl 23, 0)
        setBb(t, 0x004C, 1 shl 24, 1)
        setBb(t, 0x0CB4, 0x0000000F, 7)
        setBb(t, 0x0CB4, 0x000000F0, 7)
        setBb(t, 0x0CB4, (1 shl 29) or (1 shl 28), if (band5g) 2 else 1)
    }

    private fun setRfe2g(t: Rtl8821auTransport, extLna2g: Boolean) {
        setBb(t, 0x0CB0, 0x0000F000, 0x7)
        setBb(t, 0x0CB0, 0x000000F0, 0x7)
        if (extLna2g) {
            setBb(t, 0x0CB4, 0x00100000, 0x1)
            setBb(t, 0x0CB4, 0x00400000, 0x0)
            setBb(t, 0x0CB0, 0x00000007, 0x2)
            setBb(t, 0x0CB0, 0x00000700, 0x2)
        } else {
            setBb(t, 0x0CB4, 0x00100000, 0x0)
            setBb(t, 0x0CB4, 0x00400000, 0x0)
            setBb(t, 0x0CB0, 0x00000007, 0x7)
            setBb(t, 0x0CB0, 0x00000700, 0x7)
        }
    }

    private fun phySetBbSwingByBand8812A(t: Rtl8821auTransport, band: Int, previousBand: Int, bbSwing: Pair<Int, Int>, rf: HalRf, cali: DmRfCalibration) {
        setBb(t, 0x0C1C, 0xFFE00000.toInt(), bbSwing.first)
        setBb(t, 0x0E1C, 0xFFE00000.toInt(), bbSwing.second)
        if (band == BAND_ON_2_4G) cali.bbSwingDiff2g = Rtl8821auDig.BB_SWING_DIFF[bbSwing.second] ?: 0
        else cali.bbSwingDiff5g = Rtl8821auDig.BB_SWING_DIFF[bbSwing.second] ?: 0
        if (band != previousBand) {
            var diff = cali.bbSwingDiff2g - cali.bbSwingDiff5g
            diff = if (band == BAND_ON_2_4G) diff else -diff
            cali.defaultOfdmIndex = (cali.defaultOfdmIndex + diff * 2) and 0xFF
        }
        Rtl8821auDig.odmClearTxpowertrackingState(rf, cali)
    }

    private fun updateTxBasicRate(t: Rtl8821auTransport, brateCfg: Int, raTab: RaTable) {
        val tempRrsr = (t.read32(0x0440) and 0xFFFF0000.toInt()) or brateCfg
        raTab.rrsrValInit = tempRrsr
        setBb(t, 0x0440, 0x000FFFFF, tempRrsr)
        t.write8(0x0442, t.read8(0x0442) and 0xF0)
    }

    private fun switchBand2g(t: Rtl8821auTransport, previousBand: Int, bbSwing: Pair<Int, Int>, extLna2g: Boolean, isMpChip: Boolean, drvAntBandSwitch: Boolean, raTab: RaTable, rf: HalRf, cali: DmRfCalibration) {
        if (drvAntBandSwitch) extBandSwitch(t, false)
        setBb(t, 0x808, 0x30000000, 0x3)
        setRfe2g(t, extLna2g)
        if (isMpChip) setBb(t, 0x0C1C, 0x00000F00, 0x0) else setBb(t, 0x082C, 0x00000003, 0x0)
        setBb(t, 0x080C, 0x000000F0, 0x1)
        setBb(t, 0x0A04, 0x0F000000, 0x1)
        updateTxBasicRate(t, 0x015F, raTab)
        t.write8(REG_CCK_CHECK, t.read8(REG_CCK_CHECK) and 0x80.inv())
        phySetBbSwingByBand8812A(t, BAND_ON_2_4G, previousBand, bbSwing, rf, cali)
    }

    private fun switchBand5g(t: Rtl8821auTransport, previousBand: Int, bbSwing: Pair<Int, Int>, isMpChip: Boolean, drvAntBandSwitch: Boolean, raTab: RaTable, rf: HalRf, cali: DmRfCalibration) {
        if (drvAntBandSwitch) extBandSwitch(t, true)
        setBb(t, 0x0CB0, 0x0000F000, 0x5)
        setBb(t, 0x0CB0, 0x000000F0, 0x4)
        setBb(t, 0x0CB4, 0x00100000, 0x0)
        setBb(t, 0x0CB4, 0x00400000, 0x0)
        setBb(t, 0x0CB0, 0x00000007, 0x7)
        setBb(t, 0x0CB0, 0x00000700, 0x7)
        t.write8(REG_CCK_CHECK, t.read8(REG_CCK_CHECK) or 0x80)
        var count = 0
        while ((t.read16(REG_TXPKT_EMPTY) and 0x30) != 0x30 && count < 50) count++
        setBb(t, 0x808, 0x30000000, 0x3)
        if (isMpChip) setBb(t, 0x0C1C, 0x00000F00, 0x1) else setBb(t, 0x082C, 0x00000003, 0x1)
        setBb(t, 0x080C, 0x000000F0, 0x0)
        setBb(t, 0x0A04, 0x0F000000, 0xF)
        updateTxBasicRate(t, 0x0150, raTab)
        phySetBbSwingByBand8812A(t, BAND_ON_5G, previousBand, bbSwing, rf, cali)
    }

    private fun fcArea(t: Rtl8821auTransport, ch: Int) {
        val v = when {
            ch in 36..48 -> 0x494
            ch in 50..64 -> 0x453
            ch in 100..116 -> 0x452
            ch >= 118 -> 0x412
            else -> 0x96A
        }
        setBb(t, 0x0860, 0x1FFE0000, v)
    }

    private fun rfModAg(t: Rtl8821auTransport, ch: Int) {
        val v = when {
            ch in 36..64 -> 0x101
            ch in 100..140 -> 0x301
            ch > 140 -> 0x501
            else -> 0x000
        }
        setRf(t, Rtl8821auRf.RF_PATH_A, Rtl8821auRf.RF_CHNLBW, RF_MOD_AG, v)
    }

    private fun swChnl(t: Rtl8821auTransport, ch: Int, bbSwing2g: Pair<Int, Int>, bbSwing5g: Pair<Int, Int>, extLna2g: Boolean, isMpChip: Boolean, drvAntBandSwitch: Boolean, raTab: RaTable, rf: HalRf, cali: DmRfCalibration) {
        val cur5g = (t.read8(REG_CCK_CHECK) and 0x80) != 0
        val want5g = ch > 14
        if (want5g && !cur5g) switchBand5g(t, BAND_ON_2_4G, bbSwing5g, isMpChip, drvAntBandSwitch, raTab, rf, cali)
        else if (cur5g && !want5g) switchBand2g(t, BAND_ON_5G, bbSwing2g, extLna2g, isMpChip, drvAntBandSwitch, raTab, rf, cali)
        fcArea(t, ch)
        rfModAg(t, ch)
        setRf(t, Rtl8821auRf.RF_PATH_A, Rtl8821auRf.RF_CHNLBW, 0xFF, ch)
        if (!isMpChip && ch > 14) {
            val v = when {
                ch in 36..64 -> 0x710E7
                ch in 100..140 -> 0x716E9
                else -> 0x714E9
            }
            setRf(t, Rtl8821auRf.RF_PATH_A, Rtl8821auRf.RF_APK_JAGUAR, Rtl8821auRf.RFREG_WRITE_MASK, v)
        }
    }

    private fun postSetBw20(t: Rtl8821auTransport) {
        t.write16(0x0668, t.read16(0x0668) and 0xFE7F)
        t.write8(0x0483, 0x00)
        t.read8(0x0837)
        setBb(t, 0x08AC, 0x003003C3, 0x00300200)
        setBb(t, 0x08C4, 0x40000000, 0x0)
        setBb(t, 0x0848, 0x03C00000, 0x8)
        setRf(t, Rtl8821auRf.RF_PATH_A, Rtl8821auRf.RF_CHNLBW, (1 shl 11) or (1 shl 10), 3)
        setRf(t, Rtl8821auRf.RF_PATH_B, Rtl8821auRf.RF_CHNLBW, (1 shl 11) or (1 shl 10), 3)
    }

    fun setChnlBw(t: Rtl8821auTransport, ch: Int, bbSwing2g: Pair<Int, Int>, extLna2g: Boolean, isMpChip: Boolean, drvAntBandSwitch: Boolean, raTab: RaTable, rf: HalRf, cali: DmRfCalibration) {
        switchBand2g(t, BAND_ON_2_4G, bbSwing2g, extLna2g, isMpChip, drvAntBandSwitch, raTab, rf, cali)
        swChnl(t, ch, bbSwing2g, BB_SWING_DEFAULT, extLna2g, isMpChip, drvAntBandSwitch, raTab, rf, cali)
        postSetBw20(t)
        Rtl8821auDig.odmClearTxpowertrackingState(rf, cali)
    }

    fun setChannelBw(t: Rtl8821auTransport, ch: Int, bSwChnl: Boolean, bSetChnlBW: Boolean, bbSwing2g: Pair<Int, Int>, bbSwing5g: Pair<Int, Int>, extLna2g: Boolean, isMpChip: Boolean, drvAntBandSwitch: Boolean, raTab: RaTable, rf: HalRf, cali: DmRfCalibration) {
        if (bSwChnl) swChnl(t, ch, bbSwing2g, bbSwing5g, extLna2g, isMpChip, drvAntBandSwitch, raTab, rf, cali)
        if (bSetChnlBW) postSetBw20(t)
        Rtl8821auDig.odmClearTxpowertrackingState(rf, cali)
    }
}
