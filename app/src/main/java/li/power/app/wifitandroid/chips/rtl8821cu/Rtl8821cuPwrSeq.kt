package li.power.app.wifitandroid.chips.rtl8821cu

import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuChipId.HALMAC_CHIP_VER_A_CUT
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuChipId.HALMAC_CHIP_VER_B_CUT
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuChipId.HALMAC_CHIP_VER_C_CUT
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuChipId.HALMAC_CHIP_VER_D_CUT
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuChipId.HALMAC_CHIP_VER_E_CUT
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuChipId.HALMAC_CHIP_VER_F_CUT
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuChipId.HALMAC_CHIP_VER_TEST
import java.util.concurrent.TimeUnit

/** RTL8821CU HALMAC power-sequence runtime + 8821c transition tables (wifit3 pwrseq.py). */
object Rtl8821cuPwrSeq {
    const val CMD_READ = 0x00
    const val CMD_WRITE = 0x01
    const val CMD_POLLING = 0x02
    const val CMD_DELAY = 0x03
    const val CMD_END = 0x04

    const val ADDR_MAC = 0x00
    const val ADDR_USB = 0x01
    const val ADDR_PCIE = 0x02
    const val ADDR_SDIO = 0x03

    const val INTF_SDIO = 1 shl 0
    const val INTF_USB = 1 shl 1
    const val INTF_PCI = 1 shl 2
    const val INTF_ALL = (1 shl 0) or (1 shl 1) or (1 shl 2) or (1 shl 3)
    private const val INTF_USB_SDIO = INTF_USB or INTF_SDIO
    private const val INTF_USB_PCI = INTF_USB or INTF_PCI

    const val HALMAC_PWR_CUT_TESTCHIP_MSK = 1 shl 0
    const val HALMAC_PWR_CUT_A_MSK = 1 shl 1
    const val HALMAC_PWR_CUT_B_MSK = 1 shl 2
    const val HALMAC_PWR_CUT_C_MSK = 1 shl 3
    const val HALMAC_PWR_CUT_D_MSK = 1 shl 4
    const val HALMAC_PWR_CUT_E_MSK = 1 shl 5
    const val HALMAC_PWR_CUT_F_MSK = 1 shl 6
    private const val CUT_ALL = 0xFF

    const val DELAY_US = 0
    const val DELAY_MS = 1

    const val POLLING_CNT = 20000

    const val REG_RPWM = 0xFE58
    const val REG_MCUFW_CTRL = 0x0080
    const val REG_CR = 0x0100
    const val REG_SYS_STATUS1 = 0x00F4
    const val REG_SW_MDIO = 0x10C0
    private const val MCUFW_FW_PRESENT = 0xC078
    private const val CR_POWER_OFF = 0xEA

    /** One halmac_wlan_pwr_cfg row: offset, cut mask, interface mask, base, cmd, mask, value. */
    data class PwrCfg(
        val offset: Int,
        val cutMsk: Int,
        val intfMsk: Int,
        val base: Int,
        val cmd: Int,
        val msk: Int,
        val value: Int
    )

    private fun b(vararg bits: Int): Int {
        var m = 0
        for (n in bits) m = m or (1 shl n)
        return m
    }

    private fun cfg(
        offset: Int, cutMsk: Int, intfMsk: Int, base: Int,
        cmd: Int, msk: Int, value: Int
    ) = PwrCfg(offset, cutMsk, intfMsk, base, cmd, msk, value)

    private val TRANS_CARDDIS_TO_CARDEMU: List<PwrCfg> = listOf(
        cfg(0x0086, CUT_ALL, INTF_SDIO, ADDR_SDIO, CMD_WRITE, b(0), 0),
        cfg(0x0086, CUT_ALL, INTF_SDIO, ADDR_SDIO, CMD_POLLING, b(1), b(1)),
        cfg(0x004A, CUT_ALL, INTF_USB, ADDR_MAC, CMD_WRITE, b(0), 0),
        cfg(0x0005, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_WRITE, b(3, 4, 7), 0),
        cfg(0x0300, CUT_ALL, INTF_PCI, ADDR_MAC, CMD_WRITE, 0xFF, 0),
        cfg(0x0301, CUT_ALL, INTF_PCI, ADDR_MAC, CMD_WRITE, 0xFF, 0),
        cfg(0xFFFF, CUT_ALL, INTF_ALL, 0, CMD_END, 0, 0)
    )

    private val TRANS_CARDEMU_TO_ACT: List<PwrCfg> = listOf(
        cfg(0x0020, CUT_ALL, INTF_USB_SDIO, ADDR_MAC, CMD_WRITE, b(0), b(0)),
        cfg(0x0001, CUT_ALL, INTF_USB_SDIO, ADDR_MAC, CMD_DELAY, 1, DELAY_MS),
        cfg(0x0000, CUT_ALL, INTF_USB_SDIO, ADDR_MAC, CMD_WRITE, b(5), 0),
        cfg(0x0005, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_WRITE, b(4, 3, 2), 0),
        cfg(0x0075, CUT_ALL, INTF_PCI, ADDR_MAC, CMD_WRITE, b(0), b(0)),
        cfg(0x0006, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_POLLING, b(1), b(1)),
        cfg(0x0075, CUT_ALL, INTF_PCI, ADDR_MAC, CMD_WRITE, b(0), 0),
        cfg(0x0006, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_WRITE, b(0), b(0)),
        cfg(0x0005, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_WRITE, b(7), 0),
        cfg(0x0005, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_WRITE, b(4, 3), 0),
        cfg(0x10C3, CUT_ALL, INTF_USB, ADDR_MAC, CMD_WRITE, b(0), b(0)),
        cfg(0x0005, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_WRITE, b(0), b(0)),
        cfg(0x0005, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_POLLING, b(0), 0),
        cfg(0x0020, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_WRITE, b(3), b(3)),
        cfg(0x0074, CUT_ALL, INTF_PCI, ADDR_MAC, CMD_WRITE, b(5), b(5)),
        cfg(0x0022, CUT_ALL, INTF_PCI, ADDR_MAC, CMD_WRITE, b(1), 0),
        cfg(0x0062, CUT_ALL, INTF_PCI, ADDR_MAC, CMD_WRITE, b(7, 6, 5), b(7, 6, 5)),
        cfg(0x0061, CUT_ALL, INTF_PCI, ADDR_MAC, CMD_WRITE, b(7, 6, 5), 0),
        cfg(0x007C, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_WRITE, b(1), 0),
        cfg(0xFFFF, CUT_ALL, INTF_ALL, 0, CMD_END, 0, 0)
    )

    private val TRANS_ACT_TO_CARDEMU: List<PwrCfg> = listOf(
        cfg(0x0093, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_WRITE, 0xFF, 0xC4),
        cfg(0x001F, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_WRITE, 0xFF, 0),
        cfg(0x0049, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_WRITE, b(1), 0),
        cfg(0x0006, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_WRITE, b(0), b(0)),
        cfg(0x0002, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_WRITE, b(1), 0),
        cfg(0x10C3, CUT_ALL, INTF_USB, ADDR_MAC, CMD_WRITE, b(0), 0),
        cfg(0x0005, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_WRITE, b(1), b(1)),
        cfg(0x0005, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_POLLING, b(1), 0),
        cfg(0x0020, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_WRITE, b(3), 0),
        cfg(0x0000, CUT_ALL, INTF_USB_SDIO, ADDR_MAC, CMD_WRITE, b(5), b(5)),
        cfg(0xFFFF, CUT_ALL, INTF_ALL, 0, CMD_END, 0, 0)
    )

    private val TRANS_CARDEMU_TO_CARDDIS: List<PwrCfg> = listOf(
        cfg(0x0007, CUT_ALL, INTF_USB_SDIO, ADDR_MAC, CMD_WRITE, 0xFF, 0x20),
        cfg(0x0067, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_WRITE, b(5), 0),
        cfg(0x0005, CUT_ALL, INTF_PCI, ADDR_MAC, CMD_WRITE, b(2), b(2)),
        cfg(0x004A, CUT_ALL, INTF_USB, ADDR_MAC, CMD_WRITE, b(0), 0),
        cfg(0x0067, CUT_ALL, INTF_SDIO, ADDR_MAC, CMD_WRITE, b(5), 0),
        cfg(0x0067, CUT_ALL, INTF_SDIO, ADDR_MAC, CMD_WRITE, b(4), 0),
        cfg(0x004F, CUT_ALL, INTF_SDIO, ADDR_MAC, CMD_WRITE, b(0), 0),
        cfg(0x0067, CUT_ALL, INTF_SDIO, ADDR_MAC, CMD_WRITE, b(1), 0),
        cfg(0x0046, CUT_ALL, INTF_SDIO, ADDR_MAC, CMD_WRITE, b(6), b(6)),
        cfg(0x0067, CUT_ALL, INTF_SDIO, ADDR_MAC, CMD_WRITE, b(2), 0),
        cfg(0x0046, CUT_ALL, INTF_SDIO, ADDR_MAC, CMD_WRITE, b(7), b(7)),
        cfg(0x0062, CUT_ALL, INTF_SDIO, ADDR_MAC, CMD_WRITE, b(4), b(4)),
        cfg(0x0081, CUT_ALL, INTF_ALL, ADDR_MAC, CMD_WRITE, b(7, 6), 0),
        cfg(0x0005, CUT_ALL, INTF_USB_SDIO, ADDR_MAC, CMD_WRITE, b(3, 4), b(3)),
        cfg(0x0086, CUT_ALL, INTF_SDIO, ADDR_SDIO, CMD_WRITE, b(0), b(0)),
        cfg(0x0086, CUT_ALL, INTF_SDIO, ADDR_SDIO, CMD_POLLING, b(1), 0),
        cfg(0x0090, CUT_ALL, INTF_USB_PCI, ADDR_MAC, CMD_WRITE, b(1), 0),
        cfg(0x0044, CUT_ALL, INTF_SDIO, ADDR_SDIO, CMD_WRITE, 0xFF, 0),
        cfg(0x0040, CUT_ALL, INTF_SDIO, ADDR_SDIO, CMD_WRITE, 0xFF, 0x90),
        cfg(0x0041, CUT_ALL, INTF_SDIO, ADDR_SDIO, CMD_WRITE, 0xFF, 0x00),
        cfg(0x0042, CUT_ALL, INTF_SDIO, ADDR_SDIO, CMD_WRITE, 0xFF, 0x04),
        cfg(0xFFFF, CUT_ALL, INTF_ALL, 0, CMD_END, 0, 0)
    )

    val CARD_EN_FLOW: List<List<PwrCfg>> = listOf(TRANS_CARDDIS_TO_CARDEMU, TRANS_CARDEMU_TO_ACT)
    val CARD_DIS_FLOW: List<List<PwrCfg>> = listOf(TRANS_ACT_TO_CARDEMU, TRANS_CARDEMU_TO_CARDDIS)

    private fun runTable(t: Rtl8821cuTransport, table: List<PwrCfg>, cut: Int, intf: Int) {
        for (row in table) {
            if ((row.intfMsk and intf) == 0 || (row.cutMsk and cut) == 0) continue
            if (row.cmd == CMD_END) return
            if (row.base == ADDR_SDIO) {
                throw NotImplementedError("RTL8821CU: SDIO-base pwr-seq row on a USB device")
            }
            when (row.cmd) {
                CMD_WRITE -> {
                    val cur = t.read8(row.offset)
                    val v = (cur and row.msk.inv()) or (row.value and row.msk)
                    t.write8(row.offset, v and 0xFF)
                }
                CMD_POLLING -> {
                    var matched = false
                    for (i in 0 until POLLING_CNT) {
                        if ((t.read8(row.offset) and row.msk) == (row.value and row.msk)) {
                            matched = true
                            break
                        }
                    }
                    if (!matched) {
                        throw RuntimeException("RTL8821CU: pwr-seq polling 0x%04x timed out".format(row.offset))
                    }
                }
                CMD_DELAY -> {
                    val nanos = if (row.value == DELAY_US) row.offset * 1_000L else row.offset * 1_000_000L
                    TimeUnit.NANOSECONDS.sleep(nanos)
                }
                CMD_READ -> Unit
                else -> throw IllegalArgumentException("RTL8821CU: bad pwr-seq cmd ${row.cmd}")
            }
        }
    }

    fun runPwrSeq(
        t: Rtl8821cuTransport,
        flow: List<List<PwrCfg>>,
        chipVer: Int,
        intf: Int = INTF_USB
    ) {
        val cut = when (chipVer) {
            HALMAC_CHIP_VER_A_CUT -> HALMAC_PWR_CUT_A_MSK
            HALMAC_CHIP_VER_B_CUT -> HALMAC_PWR_CUT_B_MSK
            HALMAC_CHIP_VER_C_CUT -> HALMAC_PWR_CUT_C_MSK
            HALMAC_CHIP_VER_D_CUT -> HALMAC_PWR_CUT_D_MSK
            HALMAC_CHIP_VER_E_CUT -> HALMAC_PWR_CUT_E_MSK
            HALMAC_CHIP_VER_F_CUT -> HALMAC_PWR_CUT_F_MSK
            HALMAC_CHIP_VER_TEST -> HALMAC_PWR_CUT_TESTCHIP_MSK
            else -> throw RuntimeException("RTL8821CU: pwr_seq_parser: chip info!! (chip_ver $chipVer)")
        }
        for (table in flow) runTable(t, table, cut, intf)
    }

    fun macPwrSwitch(t: Rtl8821cuTransport, chipVer: Int, powerOn: Boolean = true) {
        val rpwm = t.read8(REG_RPWM)
        if (t.read16(REG_MCUFW_CTRL) == MCUFW_FW_PRESENT) {
            t.write8(REG_RPWM, (rpwm xor 0x80) and 0x80)        // leave 32K: toggle RPWM bit7
        }

        val powered = if (t.read8(REG_CR) == CR_POWER_OFF) {
            false
        } else {
            (t.read8(REG_SYS_STATUS1 + 1) and (1 shl 0)) == 0
        }

        if (powerOn && powered) return
        if (!powerOn) {
            runPwrSeq(t, CARD_DIS_FLOW, chipVer)
            return
        }

        runPwrSeq(t, CARD_EN_FLOW, chipVer)
        t.write8(REG_SYS_STATUS1 + 1, t.read8(REG_SYS_STATUS1 + 1) and (1 shl 0).inv())
        t.read8(REG_SW_MDIO + 3)
    }
}
