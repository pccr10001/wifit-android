package li.power.app.wifitandroid.chips.rtl8821cu

/** [SRC] halbtc8821cwifionly.h:20-31 (the fields switch_antenna reads). */
data class Rtl8821cuWifiOnlyRfe(
    val extAntSwitchExist: Boolean,
    val antAtMainPort: Boolean,
    val wlgLocateAtBtg: Boolean,
    val extAntSwitchCtrlPolarity: Int = 0     // always 0 in set_rfe_type
)

/** RTL8821CU WiFi-only coexistence — the front-end setup and antenna switch (wifit3 btcwifionly.py).
 *
 * Ported from [SRC] halbtc8821cwifionly.c:166 ex_hal8821c_wifi_only_hw_config,
 * halbtc8821cwifionly.c:22 hal8821c_wifi_only_switch_antenna,
 * halbtc8821cwifionly.c:93 halbtc8821c_wifi_only_set_rfe_type,
 * rtl8821c_halinit.c:294 / rtl8821c_phy.c:721. */
object Rtl8821cuBtCoex {
    // ext-ant-switch position/control selectors [SRC] halbtc8821cwifionly.h:41-55
    private const val CTRL_BY_BBSW = 0x0
    private const val CTRL_BY_ANTDIV = 0x2
    private const val TO_WLG = 0x1
    private const val TO_WLA = 0x2
    // AntDivCfg (`haldata_info.ant_div_cfg = pHalData->AntDivCfg`) — the driver-registry antenna
    // diversity flag, off on this 1T1R card, so ctrl resolves to BBSW [SRC] halbtc8821cwifionly.c:59.
    private const val ANT_DIV_CFG = false

    /** halbtc8821c_wifi_only_set_rfe_type [SRC] halbtc8821cwifionly.c:93-163: module types 1-7,
     * all others fall to case 0 (WLG/main). */
    fun decodeRfe(rfeType: Int): Rtl8821cuWifiOnlyRfe {
        val m = rfeType and 0x1F
        val noSwitch = m == 5 || m == 6              // 2-Ant, no antenna switch (cases 5/6)
        val auxPort = m == 3 || m == 4               // 1-Ant at Aux (cases 3/4)
        val wlgLocateAtBtg = m == 2 || m == 4 || m == 7   // WLG located at BTG (cases 2/4/7)
        return Rtl8821cuWifiOnlyRfe(
            extAntSwitchExist = !noSwitch,
            antAtMainPort = !auxPort,
            wlgLocateAtBtg = wlgLocateAtBtg
        )
    }

    /** ex_hal8821c_wifi_only_hw_config [SRC] halbtc8821cwifionly.c:166: GNT owner -> WL,
     * gnt_wl=1/gnt_bt=0 via the LTE-coex 0x38 word (two direct BB writes), and the coex tables. */
    fun hwConfig(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo) {
        decodeRfe(info.rfeType)                       // set_rfe_type: pure logic, no wire effect
        Rtl8821cuBb.setBbReg(t, 0x70, 0x04000000, 0x1)  // gnt_wl/gnt_bt control owner -> WL
        t.write32(0x1704, 0x7700)                     // gnt_wl=1, gnt_bt=0 (LTE-coex 0x38 wdata)
        t.write32(0x1700, 0xC00F0038.toInt())         // LTE-coex indirect write to 0x38
        t.write32(0x06C0, 0xAAAAAAAA.toInt())
        t.write32(0x06C4, 0xAAAAAAAA.toInt())
    }

    /** hal8821c_wifi_only_switch_antenna [SRC] halbtc8821cwifionly.c:22 — route the external antenna
     * switch to the WiFi band. The scan/connect/switchband notifies all reduce to this. */
    fun switchAntenna(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, is5g: Boolean) {
        val rfe = decodeRfe(info.rfeType)
        if (!rfe.extAntSwitchExist) {
            return
        }
        var switchPolarityInverse = rfe.extAntSwitchCtrlPolarity != 0
        if (!rfe.antAtMainPort) {
            switchPolarityInverse = !switchPolarityInverse
        }
        val posType = if (is5g) TO_WLA else TO_WLG
        if (posType == TO_WLG && !rfe.wlgLocateAtBtg) {
            switchPolarityInverse = !switchPolarityInverse
        }
        val ctrlType = if (ANT_DIV_CFG) CTRL_BY_ANTDIV else CTRL_BY_BBSW
        if (ctrlType == CTRL_BY_BBSW) {
            Rtl8821cuBb.setBbReg(t, 0x4C, 0x01800000, 0x2)
            Rtl8821cuBb.setBbReg(t, 0xCB4, 0x000000FF, 0x77)       // DPDT uses RFE_ctrl8/9 as control pin
            val regval0xcb7 = if (!switchPolarityInverse) 0x1 else 0x2
            Rtl8821cuBb.setBbReg(t, 0xCB4, 0x30000000, regval0xcb7)
        } else if (ctrlType == CTRL_BY_ANTDIV) {
            Rtl8821cuBb.setBbReg(t, 0x4C, 0x01800000, 0x2)
            Rtl8821cuBb.setBbReg(t, 0xCB4, 0x000000FF, 0x88)       // switch value driven by antenna diversity
        }
    }
}
