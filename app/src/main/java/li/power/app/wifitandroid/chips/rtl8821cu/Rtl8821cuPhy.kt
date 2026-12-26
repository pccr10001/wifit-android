package li.power.app.wifitandroid.chips.rtl8821cu

/**
 * RTL8821CU PHYDM (BB/RF dynamic-mechanism) bring-up — the slice reached during cold init.
 *
 * [SRC] hal/phydm/rtl8821c/phydm_hal_api8821c.c:328 phydm_init_hw_info_by_rfe_type_8821c
 * (via phydm_init_hw_info_by_rfe phydm.c:222).
 */
object Rtl8821cuPhy {
    const val REG_DPDT_CTRL = 0x0CB4 // BB DPDT/SPDT antenna-switch control (4-byte default)

    const val SWITCH_TO_BTG = 0 // [SRC] phydm_hal_api8821c.h:33 enum
    const val SWITCH_TO_WLG = 1

    // rfe_type_expand -> default 2.4G RF set [SRC] phydm_hal_api8821c.c:339-356
    private val RF_SET_BTG = setOf(2, 4, 7, 0x22, 0x24, 0x27, 0x2A, 0x2C, 0x2F)
    private val RF_SET_WLG = setOf(
        0, 1, 3, 5, 6, 0x20, 0x21, 0x23, 0x25, 0x26, 0x28, 0x29, 0x2B, 0x2D, 0x2E)
    // rfe_type_expand values that set package_type=1 (the 0x2x combo range) [SRC] :345-357
    private val PKG_TYPE1_RFE = setOf(
        0x22, 0x24, 0x27, 0x2A, 0x2C, 0x2F, 0x20, 0x21, 0x23, 0x25, 0x26, 0x28, 0x29, 0x2B, 0x2D, 0x2E)

    /** [SRC] phydm_init_hw_info_by_rfe_type_8821c phydm_hal_api8821c.c:328 — the DPDT default for
     * 0xCB4 keyed on the RFE module type, plus dm->rfe_type = rfe_type_expand >> 3 and the
     * package_type = 1 override for the 0x2x combo range. */
    fun initHwInfoByRfe(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo) {
        val rfeType = info.rfeType // rfe_type_expand (raw EFUSE board option)
        val pkg1 = rfeType in PKG_TYPE1_RFE
        info.phydmRfeType = rfeType shr 3
        // Only the 0x2x combo arms call odm_cmn_info_init(PACKAGE_TYPE, 1) [SRC] :349/356; for every
        // other rfe dm->package_type stays at its zero-init 0.
        info.phydmPackageType = if (pkg1) 1 else 0
        if (rfeType in RF_SET_BTG) {
            info.defaultRfSet = SWITCH_TO_BTG
        } else if (rfeType in RF_SET_WLG) {
            info.defaultRfSet = SWITCH_TO_WLG
        }
        val value = if (info.phydmPackageType == 1 && rfeType in 0x28..0x2F) {
            0x00000073
        } else if (rfeType == 4) {
            0x20000077
        } else {
            0x10000077
        }
        t.write32(REG_DPDT_CTRL, value)
    }
}
