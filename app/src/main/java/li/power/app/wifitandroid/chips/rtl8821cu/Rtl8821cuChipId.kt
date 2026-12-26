package li.power.app.wifitandroid.chips.rtl8821cu

import li.power.app.wifitandroid.chips.common.BringUpException

/** RTL8821CU chip-version read: SYS_CFG1 / SYS_STATUS1 / WL_BT_PWR_CTRL decode (wifit3 chipid.py). */
object Rtl8821cuChipId {
    const val REG_SYS_CFG1 = 0x00F0
    const val REG_SYS_CFG2 = 0x00FC
    const val REG_SYS_STATUS1 = 0x00F4
    const val REG_WL_BT_PWR_CTRL = 0x0068

    const val CHIP_ID_HW_DEF_8821C = 0x09

    const val HALMAC_CHIP_VER_A_CUT = 0x00
    const val HALMAC_CHIP_VER_B_CUT = 0x01
    const val HALMAC_CHIP_VER_C_CUT = 0x02
    const val HALMAC_CHIP_VER_D_CUT = 0x03
    const val HALMAC_CHIP_VER_E_CUT = 0x04
    const val HALMAC_CHIP_VER_F_CUT = 0x05
    const val HALMAC_CHIP_VER_TEST = 0xFF

    private const val BIT_RTL_ID = 1 shl 23
    private const val BIT_RF_TYPE_ID = 1 shl 27
    private const val BIT_SPSLDO_SEL = 1 shl 24
    private const val CHIP_VER_SHIFT = 12
    private const val CHIP_VER_MASK = 0xF
    private const val VENDOR_SHIFT = 16
    private const val VENDOR_MASK = 0xF
    private const val RF_RL_ID_SHIFT = 28
    private const val RF_RL_ID_MASK = 0xF

    /** HALMAC mount-time chip detect: chip_id from SYS_CFG2 (0xFC), chip_ver from SYS_CFG1+1 (0xF1) >> 4. */
    fun mountGetChipInfo(t: Rtl8821cuTransport): Pair<Int, Int> {
        val chipId = t.read8(REG_SYS_CFG2)
        val chipVer = t.read8(REG_SYS_CFG1 + 1) shr 4
        if (chipId != CHIP_ID_HW_DEF_8821C) {
            throw BringUpException("chip-id", "expected 0x%02x, got 0x%02x".format(CHIP_ID_HW_DEF_8821C, chipId))
        }
        return chipId to chipVer
    }

    /** Interface PHY config check; the 8821c intf-phy tables are END-only so only the cut is validated. */
    fun phyCfgUsb8821c(chipVer: Int) {
        when (chipVer) {
            HALMAC_CHIP_VER_A_CUT, HALMAC_CHIP_VER_B_CUT, HALMAC_CHIP_VER_C_CUT,
            HALMAC_CHIP_VER_D_CUT, HALMAC_CHIP_VER_E_CUT, HALMAC_CHIP_VER_F_CUT,
            HALMAC_CHIP_VER_TEST -> Unit
            else -> throw BringUpException("chip-ver", "halmac_phy_cfg fail! (status=0x17), chip_ver $chipVer")
        }
    }

    fun readChipVersion(t: Rtl8821cuTransport): Rtl8821cuChipVersion {
        val v = t.read32(REG_SYS_CFG1)
        val cv = Rtl8821cuChipVersion(
            rawCfg1 = v,
            cut = (v ushr CHIP_VER_SHIFT) and CHIP_VER_MASK,
            isTestChip = (v and BIT_RTL_ID) != 0,
            vendorRaw = (v ushr VENDOR_SHIFT) and VENDOR_MASK,
            rf2t2r = (v and BIT_RF_TYPE_ID) != 0,
            ldoRegulator = (v and BIT_SPSLDO_SEL) != 0,
            romVer = 0
        )
        val s = t.read32(REG_SYS_STATUS1)
        cv.romVer = (s ushr RF_RL_ID_SHIFT) and RF_RL_ID_MASK
        t.read32(REG_WL_BT_PWR_CTRL)
        return cv
    }
}
