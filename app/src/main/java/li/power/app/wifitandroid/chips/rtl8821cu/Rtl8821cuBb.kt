package li.power.app.wifitandroid.chips.rtl8821cu

import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuTables.AGC_TAB
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuTables.AGC_TAB_DIFF_BTG
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuTables.PHY_REG_TBL

/**
 * RTL8821CU BB (baseband) init — the BB half of rtl8821c_phy_init.
 *
 * [SRC] hal/rtl8821c/rtl8821c_phy.c init_bb_rf, config_phydm_parameter_init_8821c PRE/POST, and
 * _init_phy_parameter_bb (PHY_REG then AGC PHYDM tables).
 */
object Rtl8821cuBb {
    // --- registers / bits [SRC] halmac_reg_8821c.h, halmac_bit_8821c.h ---
    private const val REG_SYS_FUNC_EN = 0x0002
    private const val REG_RF_CTRL = 0x001F
    private const val REG_WLRF1 = 0x00EC
    private const val BIT_FEN_USBA = 1 shl 2
    private const val BIT_FEN_BB_GLB_RSTN = 1 shl 1
    private const val BIT_FEN_BBRSTB = 1 shl 0
    private const val BIT_RF_SDMRSTB = 1 shl 2
    private const val BIT_RF_RSTB = 1 shl 1
    private const val BIT_RF_EN = 1 shl 0
    private const val RF_ON = 0x07 // BIT_RF_EN | BIT_RF_RSTB | BIT_RF_SDMRSTB

    private const val R_0x808 = 0x0808 // OFDM/CCK block enable [SRC] phydm_hal_api8821c.c
    private const val MASK_DWORD = -1 // 0xFFFFFFFF

    private const val REG_AFE_XTAL = 0x0024 // crystal-cap field 0x24[30:25]
    private const val REG_AFE_PLL = 0x0028 // crystal-cap field 0x28[6:1]
    private const val R_0xA2C = 0x0A2C // rCCK0_FalseAlarmReport [SRC] rtl8821c_phy.c:203

    /** rtl8821c_write_bb_reg [SRC] rtl8821c_phy.c:347 — full-dword writes go straight out; a
     * partial mask is read-modify-write, shifting val to the mask's lowest set bit. */
    fun setBbReg(t: Rtl8821cuTransport, addr: Int, mask: Int, value: Int) {
        var out = value
        if (mask != MASK_DWORD) {
            val shift = Integer.numberOfTrailingZeros(mask)
            out = (t.read32(addr) and mask.inv()) or ((out shl shift) and mask)
        }
        t.write32(addr, out)
    }

    /** init_bb_rf [SRC] rtl8821c_phy.c:57 — enable the BB analog (USBA), pulse the BB global +
     * BB reset bits, then power the path-A RF on (RF_CTRL + WLRF1 BTG). */
    fun initBbRf(t: Rtl8821cuTransport) {
        var val8 = t.read8(REG_SYS_FUNC_EN) or BIT_FEN_USBA
        t.write8(REG_SYS_FUNC_EN, val8)
        val8 = val8 or BIT_FEN_BB_GLB_RSTN or BIT_FEN_BBRSTB
        t.write8(REG_SYS_FUNC_EN, val8)
        val8 = val8 and (BIT_FEN_BB_GLB_RSTN or BIT_FEN_BBRSTB).inv()
        t.write8(REG_SYS_FUNC_EN, val8)
        val8 = val8 or BIT_FEN_BB_GLB_RSTN or BIT_FEN_BBRSTB
        t.write8(REG_SYS_FUNC_EN, val8)
        t.write8(REG_RF_CTRL, RF_ON) // 0x1F = path-A RF power on
        t.write8(REG_WLRF1 + 3, RF_ON) // 0xEF = BTG RF power on
    }

    /** config_phydm_parameter_init_8821c [SRC] phydm_hal_api8821c.c — gate the OFDM/CCK blocks
     * in 0x808 BIT28|29 (off before the tables, on after); POST also caches three AGC regs. */
    fun phyParameterInit(t: Rtl8821cuTransport, post: Boolean) {
        setBbReg(t, R_0x808, (1 shl 28) or (1 shl 29), if (post) 0x3 else 0x0)
        if (post) {
            // rega24/28/aac_8821c globals — cached here, re-applied per channel by
            // config_phydm_switch_channel ([SRC] phydm_hal_api8821c.c:1234-1236).
            t.rega24 = t.read32(0x0A24)
            t.rega28 = t.read32(0x0A28)
            t.regaac = t.read32(0x0AAC)
        }
    }

    private fun delayMs(ms: Int) {
        try {
            Thread.sleep(ms.toLong())
        } catch (_: InterruptedException) {
        }
    }

    /** odm_config_bb_phy_8821c [SRC] phydm_regconfig8821c.c:210-228 (non-offload path) — 0xF9-0xFE
     * are delay opcodes; every other row is a full-dword BB write. */
    private fun applyPhy(t: Rtl8821cuTransport, addr: Int, value: Int) {
        when (addr) {
            0xFE -> delayMs(50) // ODM_sleep_ms(50)
            0xFD -> delayMs(5) // ODM_delay_ms(5)
            0xFC -> delayMs(1) // ODM_delay_ms(1)
            0xFB, 0xFA, 0xF9 -> { } // ODM_delay_us(50 / 5 / 1)
            else -> setBbReg(t, addr, MASK_DWORD, value)
        }
    }

    /** _init_phy_parameter_bb step 1 — apply the PHY_REG table via the conditional walker. */
    fun phyBbConfig(t: Rtl8821cuTransport, cfg: PhyCondConfig) {
        Rtl8821cuPhyCond.walk(PHY_REG_TBL, cfg) { addr, value ->
            applyPhy(t, addr.toInt(), value.toInt())
        }
    }

    /** phydm_set_crystal_cap_reg (8821c arm) [SRC] phydm_cfotracking.c:255 — write the 6-bit
     * crystal cap to 0x24[30:25] and 0x28[6:1] (masked RMW; odm_set_mac_reg is the BB write path). */
    fun setCrystalCap(t: Rtl8821cuTransport, crystalCap: Int) {
        val cap = crystalCap and 0x3F
        setBbReg(t, REG_AFE_XTAL, 0x7E000000, cap)
        setBbReg(t, REG_AFE_PLL, 0x0000007E, cap)
    }

    /** init_bb_reg [SRC] rtl8821c_phy.c:186 — the PHY_REG + AGC tables, then set the crystal cap
     * and clear rCCK0_FalseAlarmReport BIT18|BIT22. */
    fun initBbReg(t: Rtl8821cuTransport, cfg: PhyCondConfig, defaultRfSet: Int, crystalCap: Int) {
        phyBbConfig(t, cfg)
        phyAgcConfig(t, cfg, defaultRfSet)
        setCrystalCap(t, crystalCap)
        setBbReg(t, R_0xA2C, (1 shl 18) or (1 shl 22), 0)
    }

    /** _init_phy_parameter_bb step 2 — apply the AGC table, then (per [SRC] phydm_hwconfig.c:1225)
     * the BTG "diff" table for a BTG card. Every row is a full-dword BB write. */
    fun phyAgcConfig(t: Rtl8821cuTransport, cfg: PhyCondConfig, defaultRfSet: Int) {
        val write = { addr: Long, value: Long ->
            setBbReg(t, addr.toInt(), MASK_DWORD, value.toInt())
        }
        Rtl8821cuPhyCond.walk(AGC_TAB, cfg, write)
        if (defaultRfSet == Rtl8821cuPhy.SWITCH_TO_BTG) {
            Rtl8821cuPhyCond.walk(AGC_TAB_DIFF_BTG, cfg, write)
        }
    }
}
