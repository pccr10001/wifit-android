package li.power.app.wifitandroid.chips.rtl8821cu

/** RTL8821CU pre-power-on / power-on system config (wifit3 init.py).
 *
 * Ported from [SRC] halmac_init_8821c.c:975 pre_init_system_cfg_8821c,
 * halmac_cfg_wmac_88xx.c:637 enable_bb_rf_88xx and
 * halmac_common_88xx.c:533 set_hw_value(HW_EN_BB_RF). */
object Rtl8821cuInit {
    const val REG_SYS_FUNC_EN = 0x0002        // [SRC] halmac_reg2.h:45
    const val REG_RSV_CTRL = 0x001C           // [SRC] halmac_reg2.h:149
    const val REG_RF_CTRL = 0x001F            // [SRC] halmac_reg2.h:166
    const val REG_GPIO_MUXCFG = 0x0040        // [SRC] halmac_reg2.h:328
    const val REG_LED_CFG = 0x004C            // [SRC] halmac_reg2.h:365
    const val REG_PAD_CTRL1 = 0x0064          // [SRC] halmac_reg2.h:388
    const val REG_MCUFW_CTRL = 0x0080         // [SRC] halmac_reg2.h:497
    const val REG_WLRF1 = 0x00EC              // [SRC] halmac_reg2.h:798
    const val REG_SYS_CFG1 = 0x00F0           // [SRC] halmac_reg2.h:814
    const val REG_SYS_CFG2 = 0x00FC           // [SRC] halmac_reg2.h:817
    const val REG_CPU_DMEM_CON = 0x1080       // [SRC] halmac_reg2.h:6204
    const val REG_USB_DMA_AGG_TO = 0xFE5B     // [SRC] halmac_reg2.h:8540

    private const val SYS_FUNC_EN = 0xD8            // [SRC] halmac_init_8821c.c:36 (written to FUNC_EN+1)
    private const val BIT_WL_PLATFORM_RST = 1 shl 16  // [SRC] halmac_bit2.h:58085
    private const val BIT_BOOT_FSPI_EN = 1 shl 20     // [SRC] halmac_bit2.h:12788
    private const val BIT_FSPI_EN = 1 shl 19          // [SRC] halmac_bit2.h:7200

    /** Toggle BB (SYS_FUNC_EN BIT0/1), RF (RF_CTRL BIT0/1/2) and the WLRF1 RF-clock bits
     * (BIT24/25/26) together. [SRC] enable_bb_rf_88xx halmac_cfg_wmac_88xx.c:637.
     * (8821c skips board_rf_fine_tune — that arm is 8822B-only.) */
    private fun enableBbRf(t: Rtl8821cuTransport, enable: Boolean) {
        if (enable) {
            t.write8(REG_SYS_FUNC_EN, t.read8(REG_SYS_FUNC_EN) or (1 shl 0) or (1 shl 1))
            t.write8(REG_RF_CTRL, t.read8(REG_RF_CTRL) or (1 shl 0) or (1 shl 1) or (1 shl 2))
            t.write32(REG_WLRF1, t.read32(REG_WLRF1) or (1 shl 24) or (1 shl 25) or (1 shl 26))
        } else {
            t.write8(REG_SYS_FUNC_EN, t.read8(REG_SYS_FUNC_EN) and ((1 shl 0) or (1 shl 1)).inv())
            t.write8(REG_RF_CTRL, t.read8(REG_RF_CTRL) and ((1 shl 0) or (1 shl 1) or (1 shl 2)).inv())
            t.write32(REG_WLRF1, t.read32(REG_WLRF1) and ((1 shl 24) or (1 shl 25) or (1 shl 26)).inv())
        }
    }

    /** [SRC] pre_init_system_cfg_8821c halmac_init_8821c.c:975 (USB path). */
    fun preInitSystemCfg(t: Rtl8821cuTransport) {
        t.write8(REG_RSV_CTRL, 0)

        if (t.read8(REG_SYS_CFG2 + 3) == 0x20) {
            t.write8(REG_USB_DMA_AGG_TO, t.read8(REG_USB_DMA_AGG_TO) or (1 shl 4))
        }

        val pad = t.read32(REG_PAD_CTRL1)
        t.write32(REG_PAD_CTRL1, pad or (1 shl 28) or (1 shl 29))

        val led = t.read32(REG_LED_CFG)
        t.write32(REG_LED_CFG, led and ((1 shl 25) or (1 shl 26)).inv())

        val gpio = t.read32(REG_GPIO_MUXCFG)
        t.write32(REG_GPIO_MUXCFG, gpio or (1 shl 2))

        enableBbRf(t, false)

        t.read8(REG_SYS_CFG1 + 2)       // test-mode probe (BIT4); vendor only logs, no state change
    }

    /** The third leg of rtw_hal_power_on (after pre-init + power switch): platform-reset the WL
     * CPU, enable the SYS clocks, and disable boot-from-flash so the driver downloads FW itself.
     * [SRC] init_system_cfg_8821c halmac_init_8821c.c:721 (USB path; the HW_PCIE_REF_AUTOK arm is
     * PCIe-only, not on the USB call graph). */
    fun initSystemCfg(t: Rtl8821cuTransport) {
        t.write32(REG_CPU_DMEM_CON, t.read32(REG_CPU_DMEM_CON) or BIT_WL_PLATFORM_RST)
        t.write8(REG_SYS_FUNC_EN + 1, t.read8(REG_SYS_FUNC_EN + 1) or SYS_FUNC_EN)

        val tmp = t.read32(REG_MCUFW_CTRL)
        if ((tmp and BIT_BOOT_FSPI_EN) != 0) {
            t.write32(REG_MCUFW_CTRL, tmp and BIT_BOOT_FSPI_EN.inv())
            t.write32(REG_GPIO_MUXCFG, t.read32(REG_GPIO_MUXCFG) and BIT_FSPI_EN.inv())
        }
    }
}
