package li.power.app.wifitandroid.chips.rtl8821cu

/** RTL8821CU hardware-LED config + the SW-LED on/off (wifit3 led.py).
 *
 * The real hal op is `rtl8821cu_hal_init` ([SRC] hal/rtl8821c/usb/rtl8821cu_halinit.c:55); on this
 * SW-LED card the wire traffic is `rtw_halmac_led_cfg(enable=TRUE, mode=3)` ([SRC] hal_halmac.c:5094):
 * pinmux the WL_LED GPIO function on, then put the LED in software-control mode (SW_LED_MODE9). */
object Rtl8821cuLed {
    const val REG_LED_CFG = 0x004C            // REG_LEDCFG0; +2 = LEDCFG2 (0x4E) [SRC] hal_com_reg.h:73
    const val REG_GPIO8_EXTWOL = 0x004A       // GPIO8 WL_EXT_WOL select reg [SRC] halmac_gpio_8821c.c:250
    const val TX_BLINK_INTERVAL_S = 0.05

    /** halmac pinmux read-modify-write: clear the field, OR the masked value back in. */
    private fun rmw8(t: Rtl8821cuTransport, addr: Int, mask: Int, value: Int) {
        val cur = t.read8(addr)
        t.write8(addr, (cur and mask.inv()) or (value and mask))
    }

    /** pinmux_switch_8821c(WL_LED) [SRC] halmac_gpio_8821c.c:889 — walk the GPIO8 pinmux list:
     * each non-target row is deselected by writing `~value & msk`, the target row (WL_LED) is
     * selected with `value & msk` and the walk stops. The GPIO8 list is [WL_EXT_WOL, WL_LED, ...],
     * so this is: deselect WL_EXT_WOL (0x4a[1:0] -> 0), then select WL_LED (0x4e[5] = 1). */
    private fun pinmuxSetFuncWlLed(t: Rtl8821cuTransport) {
        rmw8(t, REG_GPIO8_EXTWOL, 0x3, (0x3).inv() and 0x3)      // row {0x4a, msk=0x3, val=0x3}: ~val -> 0
        rmw8(t, REG_LED_CFG + 2, 1 shl 5, 1 shl 5)               // row {0x4e, msk=BIT5, val=BIT5}: select
    }

    /** pinmux_wl_led_mode_88xx(SW_CTRL) [SRC] halmac_gpio_88xx.c:29 on 0x4e (REG_LED_CFG+2):
     * clear bit6, set bit3, clear bits[2:0]; SW_CTRL contributes no extra bits. */
    private fun pinmuxWlLedModeSwCtrl(t: Rtl8821cuTransport) {
        val cur = t.read8(REG_LED_CFG + 2)
        t.write8(REG_LED_CFG + 2, ((cur and (1 shl 6).inv() and (0x7).inv()) or (1 shl 3)) and 0xFF)
    }

    /** rtw_halmac_led_cfg(enable=TRUE, mode=3=SW_CTRL) [SRC] hal_halmac.c:5094 — the SW-LED arm of
     * the USB `hal_init_misc`, run right after the core `rtl8821c_hal_init` returns. */
    fun cfgWlLed(t: Rtl8821cuTransport) {
        pinmuxSetFuncWlLed(t)
        pinmuxWlLedModeSwCtrl(t)
    }

    /** pinmux_wl_led_sw_ctrl_88xx [SRC] halmac_gpio_88xx.c:74 (via rtw_halmac_led_switch /
     * SwLedOn/Off) — LED on/off on 0x4e[3], active-low: on clears bit3, off sets it. */
    private fun pinmuxWlLedSwCtrl(t: Rtl8821cuTransport, on: Boolean) {
        val cur = t.read8(REG_LED_CFG + 2)
        t.write8(REG_LED_CFG + 2, if (on) cur and (1 shl 3).inv() else cur or (1 shl 3))
    }

    /** swledon for LED_PIN_LED0 [SRC] rtl8821cu_led.c:46-65 -> rtw_halmac_led_switch(1). */
    fun swledon(t: Rtl8821cuTransport) {
        pinmuxWlLedSwCtrl(t, true)
    }

    /** swledoff for LED_PIN_LED0 [SRC] rtl8821cu_led.c:72-91 -> rtw_halmac_led_switch(0). */
    fun swledoff(t: Rtl8821cuTransport) {
        pinmuxWlLedSwCtrl(t, false)
    }
}
