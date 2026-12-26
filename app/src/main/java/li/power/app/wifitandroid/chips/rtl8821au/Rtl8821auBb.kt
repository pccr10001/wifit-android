package li.power.app.wifitandroid.chips.rtl8821au

import li.power.app.wifitandroid.chips.Rtl8821auConstants as C
import li.power.app.wifitandroid.chips.Rtl8821auInitvals as IV

object Rtl8821auBb {
    private const val FEN_BBRSTB = 0x01
    private const val FEN_BB_GLB_RSTn = 0x02
    private const val FEN_USBA = 0x04
    private const val REG_OPT_CTRL_8812 = 0x0074
    private const val REG_RFE_CTRL_XTAL = 0x002C

    fun phyBbConfig(t: Rtl8821auTransport, crystalCap: Int, params: JaguarParams) {
        val tmp = t.read8(C.REG_SYS_FUNC_EN) or FEN_USBA
        t.write8(C.REG_SYS_FUNC_EN, tmp)
        t.write8(C.REG_SYS_FUNC_EN, tmp or FEN_BB_GLB_RSTn or FEN_BBRSTB)
        t.write8(C.REG_RF_CTRL, 0x07)
        t.write8(REG_OPT_CTRL_8812 + 2, 0x07)
        Rtl8821auPhyCond.applyTable(IV.BB_PHY_REG, { a, v -> t.write32(a, v) }, params)
        Rtl8821auPhyCond.applyTable(IV.BB_AGC_TAB, { a, v -> t.write32(a, v) }, params)
        val regVal = (crystalCap and 0x3F) or ((crystalCap and 0x3F) shl 6)
        val cur = t.read32(REG_RFE_CTRL_XTAL)
        t.write32(REG_RFE_CTRL_XTAL, (cur and 0x00FFF000.inv()) or ((regVal shl 12) and 0x00FFF000))
    }
}
