package li.power.app.wifitandroid.chips.rtl8821au

import li.power.app.wifitandroid.chips.Rtl8821auConstants as C
import li.power.app.wifitandroid.chips.Rtl8821auLedConst as L
import li.power.app.wifitandroid.chips.Rtl8821auMonitorConst as M

object Rtl8821auMonitor {
    fun setMsr(t: Rtl8821auTransport, netType: Int) {
        t.write8(M.MSR, (t.read8(M.MSR) and M.MSR_NETTYPE_MASK) or netType)
    }

    private fun hwVarSetMonitor(t: Rtl8821auTransport) {
        t.read32(M.REG_RCR)
        t.write32(M.REG_RCR, M.RCR_MONITOR_VALUE)
        t.read16(M.REG_RXFLTMAP0); t.read16(M.REG_RXFLTMAP1); t.read16(M.REG_RXFLTMAP2)
        t.write16(M.REG_RXFLTMAP0, M.RXFLTMAP_ACCEPT_ALL)
        t.write16(M.REG_RXFLTMAP1, M.RXFLTMAP_ACCEPT_ALL)
        t.write16(M.REG_RXFLTMAP2, M.RXFLTMAP_ACCEPT_ALL)
    }

    fun enterMonitor(t: Rtl8821auTransport) {
        setMsr(t, M.MSR_NOLINK)
        hwVarSetMonitor(t)
    }

    fun writeMacAddr(t: Rtl8821auTransport, mac6: ByteArray) {
        for (i in 0 until 6) t.write8(M.REG_MAC_ADDR + i, mac6[i].toInt() and 0xFF)
    }
}

object Rtl8821auLed {
    const val INTF_SEL2_MINICARD = 2
    const val INTF_SEL3_USB_SOLO = 3
    const val INTF_SEL4_USB_COMBO = 4
    const val TX_BLINK_INTERVAL_MS = 50

    fun turnOn(t: Rtl8821auTransport, interfaceSel: Int) {
        if (interfaceSel == INTF_SEL2_MINICARD || interfaceSel == INTF_SEL3_USB_SOLO || interfaceSel == INTF_SEL4_USB_COMBO) {
            t.read8(L.REG_LEDCFG2)
            val ledCfg = t.read8(L.REG_LEDCFG2)
            t.write8(L.REG_LEDCFG2, (ledCfg and 0xF0) or C.BIT(5) or C.BIT(6))
        } else {
            val ledCfg = t.read8(L.REG_LEDCFG2) and 0xC0
            val gpio8Cfg = t.read32(L.REG_GPIO_PIN_CTRL_2)
            t.write8(L.REG_LEDCFG2, ledCfg)
            t.write32(L.REG_GPIO_PIN_CTRL_2, (gpio8Cfg or L.BIT_GPIO8_OUTPUT_ENABLE) and L.BIT_GPIO8_OUTPUT.inv() and L.BIT_GPIO8_MODE.inv())
        }
    }

    fun turnOff(t: Rtl8821auTransport, interfaceSel: Int) {
        if (interfaceSel == INTF_SEL2_MINICARD || interfaceSel == INTF_SEL3_USB_SOLO || interfaceSel == INTF_SEL4_USB_COMBO) {
            val ledCfg = t.read8(L.REG_LEDCFG2) and 0x90
            t.write8(L.REG_LEDCFG2, ledCfg or C.BIT(3))
            val cfg = t.read8(L.REG_MAC_PINMUX_CFG) and 0xFE
            t.write8(L.REG_MAC_PINMUX_CFG, cfg)
        } else {
            val gpio8Cfg = t.read32(L.REG_GPIO_PIN_CTRL_2)
            t.write32(L.REG_GPIO_PIN_CTRL_2, (gpio8Cfg or L.BIT_GPIO8_OUTPUT_ENABLE or L.BIT_GPIO8_OUTPUT) and L.BIT_GPIO8_MODE.inv())
        }
    }
}
