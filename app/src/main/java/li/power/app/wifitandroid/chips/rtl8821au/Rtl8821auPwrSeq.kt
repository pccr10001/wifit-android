package li.power.app.wifitandroid.chips.rtl8821au

object Rtl8821auPwrSeq {
    const val PWR_CMD_READ = 0x00
    const val PWR_CMD_WRITE = 0x01
    const val PWR_CMD_POLLING = 0x02
    const val PWR_CMD_DELAY = 0x03
    const val PWR_CMD_END = 0x04
    const val PWR_BASEADDR_MAC = 0x00
    const val PWR_BASEADDR_SDIO = 0x03
    const val PWR_INTF_SDIO_MSK = 0x01
    const val PWR_INTF_USB_MSK = 0x02
    const val PWR_INTF_PCI_MSK = 0x04
    const val PWR_INTF_ALL_MSK = 0x0F
    const val PWR_FAB_ALL_MSK = 0x0F
    const val PWR_CUT_TESTCHIP_MSK = 0x01
    const val PWR_CUT_A_MSK = 0x02
    const val PWR_CUT_ALL_MSK = 0xFF
    const val PWRSEQ_DELAY_US = 0
    const val PWRSEQ_DELAY_MS = 1
    const val POLL_MAX = 5000
    private val B = IntArray(8) { 1 shl it }
    private val B0 = B[0]; private val B1 = B[1]; private val B2 = B[2]; private val B3 = B[3]
    private val B4 = B[4]; private val B5 = B[5]; private val B6 = B[6]; private val B7 = B[7]
    private const val MAC = PWR_BASEADDR_MAC
    private const val SDIO = PWR_BASEADDR_SDIO
    private const val ALL = PWR_INTF_ALL_MSK
    private const val USB = PWR_INTF_USB_MSK
    private const val USB_SDIO = PWR_INTF_USB_MSK or PWR_INTF_SDIO_MSK
    private const val PCI = PWR_INTF_PCI_MSK
    private const val SDIOI = PWR_INTF_SDIO_MSK
    private const val CA = PWR_CUT_ALL_MSK
    private const val FA = PWR_FAB_ALL_MSK

    // each row: offset, cut, fab, intf, base, cmd, msk, value
    private val TRANS_CARDDIS_TO_CARDEMU = arrayOf(
        intArrayOf(0x0005, CA, FA, ALL, MAC, PWR_CMD_WRITE, B3 or B7, 0),
        intArrayOf(0x0086, CA, FA, SDIOI, SDIO, PWR_CMD_WRITE, B0, 0),
        intArrayOf(0x0086, CA, FA, SDIOI, SDIO, PWR_CMD_POLLING, B1, B1),
        intArrayOf(0x004A, CA, FA, USB, MAC, PWR_CMD_WRITE, B0, 0),
        intArrayOf(0x0005, CA, FA, ALL, MAC, PWR_CMD_WRITE, B3 or B4, 0),
        intArrayOf(0x0023, CA, FA, SDIOI, MAC, PWR_CMD_WRITE, B4, 0),
        intArrayOf(0x0301, CA, FA, PCI, MAC, PWR_CMD_WRITE, 0xFF, 0)
    )

    private val TRANS_CARDEMU_TO_ACT = arrayOf(
        intArrayOf(0x0020, CA, FA, USB_SDIO, MAC, PWR_CMD_WRITE, B0, B0),
        intArrayOf(0x0067, CA, FA, USB_SDIO, MAC, PWR_CMD_WRITE, B4, 0),
        intArrayOf(0x0001, CA, FA, USB_SDIO, MAC, PWR_CMD_DELAY, 1, PWRSEQ_DELAY_MS),
        intArrayOf(0x0000, CA, FA, USB_SDIO, MAC, PWR_CMD_WRITE, B5, 0),
        intArrayOf(0x0005, CA, FA, ALL, MAC, PWR_CMD_WRITE, B4 or B3 or B2, 0),
        intArrayOf(0x0075, CA, FA, PCI, MAC, PWR_CMD_WRITE, B0, B0),
        intArrayOf(0x0006, CA, FA, ALL, MAC, PWR_CMD_POLLING, B1, B1),
        intArrayOf(0x0075, CA, FA, PCI, MAC, PWR_CMD_WRITE, B0, 0),
        intArrayOf(0x0006, CA, FA, ALL, MAC, PWR_CMD_WRITE, B0, B0),
        intArrayOf(0x0005, CA, FA, ALL, MAC, PWR_CMD_WRITE, B7, 0),
        intArrayOf(0x0005, CA, FA, ALL, MAC, PWR_CMD_WRITE, B4 or B3, 0),
        intArrayOf(0x0005, CA, FA, ALL, MAC, PWR_CMD_WRITE, B0, B0),
        intArrayOf(0x0005, CA, FA, ALL, MAC, PWR_CMD_POLLING, B0, 0),
        intArrayOf(0x004F, CA, FA, ALL, MAC, PWR_CMD_WRITE, B0, B0),
        intArrayOf(0x0067, CA, FA, ALL, MAC, PWR_CMD_WRITE, B5 or B4, B5 or B4),
        intArrayOf(0x0025, CA, FA, ALL, MAC, PWR_CMD_WRITE, B6, 0),
        intArrayOf(0x0049, CA, FA, ALL, MAC, PWR_CMD_WRITE, B1, B1),
        intArrayOf(0x0063, CA, FA, ALL, MAC, PWR_CMD_WRITE, B1, B1),
        intArrayOf(0x0062, CA, FA, ALL, MAC, PWR_CMD_WRITE, B1, 0),
        intArrayOf(0x0058, CA, FA, ALL, MAC, PWR_CMD_WRITE, B0, B0),
        intArrayOf(0x005A, CA, FA, ALL, MAC, PWR_CMD_WRITE, B1, B1),
        intArrayOf(0x007A, PWR_CUT_TESTCHIP_MSK, FA, ALL, MAC, PWR_CMD_WRITE, 0xFF, 0x3A),
        intArrayOf(0x002E, CA, FA, ALL, MAC, PWR_CMD_WRITE, 0xFF, 0x82),
        intArrayOf(0x0010, PWR_CUT_A_MSK, FA, ALL, MAC, PWR_CMD_WRITE, B6, B6)
    )

    private val TRANS_ACT_TO_CARDEMU = arrayOf(
        intArrayOf(0x001F, CA, FA, ALL, MAC, PWR_CMD_WRITE, 0xFF, 0),
        intArrayOf(0x004F, CA, FA, ALL, MAC, PWR_CMD_WRITE, B0, 0),
        intArrayOf(0x0049, CA, FA, ALL, MAC, PWR_CMD_WRITE, B1, 0),
        intArrayOf(0x0006, CA, FA, ALL, MAC, PWR_CMD_WRITE, B0, B0),
        intArrayOf(0x0005, CA, FA, ALL, MAC, PWR_CMD_WRITE, B1, B1),
        intArrayOf(0x0005, CA, FA, ALL, MAC, PWR_CMD_POLLING, B1, 0),
        intArrayOf(0x0000, CA, FA, USB_SDIO, MAC, PWR_CMD_WRITE, B5, B5),
        intArrayOf(0x0020, CA, FA, USB_SDIO, MAC, PWR_CMD_WRITE, B0, 0)
    )

    private val TRANS_CARDEMU_TO_CARDDIS = arrayOf(
        intArrayOf(0x0007, CA, FA, SDIOI, MAC, PWR_CMD_WRITE, 0xFF, 0x20),
        intArrayOf(0x0005, CA, FA, USB_SDIO, MAC, PWR_CMD_WRITE, B3 or B4, B3),
        intArrayOf(0x0005, CA, FA, PCI, MAC, PWR_CMD_WRITE, B2, B2),
        intArrayOf(0x004A, CA, FA, USB, MAC, PWR_CMD_WRITE, B0, 1),
        intArrayOf(0x0023, CA, FA, SDIOI, MAC, PWR_CMD_WRITE, B4, B4),
        intArrayOf(0x0086, CA, FA, SDIOI, SDIO, PWR_CMD_WRITE, B0, B0),
        intArrayOf(0x0086, CA, FA, SDIOI, SDIO, PWR_CMD_POLLING, B1, 0)
    )

    private val TRANS_ACT_TO_LPS = arrayOf(
        intArrayOf(0x0301, CA, FA, PCI, MAC, PWR_CMD_WRITE, 0xFF, 0xFF),
        intArrayOf(0x0522, CA, FA, ALL, MAC, PWR_CMD_WRITE, 0xFF, 0xFF),
        intArrayOf(0x05F8, CA, FA, ALL, MAC, PWR_CMD_POLLING, 0xFF, 0),
        intArrayOf(0x05F9, CA, FA, ALL, MAC, PWR_CMD_POLLING, 0xFF, 0),
        intArrayOf(0x05FA, CA, FA, ALL, MAC, PWR_CMD_POLLING, 0xFF, 0),
        intArrayOf(0x05FB, CA, FA, ALL, MAC, PWR_CMD_POLLING, 0xFF, 0),
        intArrayOf(0x0002, CA, FA, ALL, MAC, PWR_CMD_WRITE, B0, 0),
        intArrayOf(0x0002, CA, FA, ALL, MAC, PWR_CMD_DELAY, 0, PWRSEQ_DELAY_US),
        intArrayOf(0x0002, CA, FA, ALL, MAC, PWR_CMD_WRITE, B1, 0),
        intArrayOf(0x0100, CA, FA, ALL, MAC, PWR_CMD_WRITE, 0xFF, 0x03),
        intArrayOf(0x0101, CA, FA, ALL, MAC, PWR_CMD_WRITE, B1, 0),
        intArrayOf(0x0093, CA, FA, SDIOI, MAC, PWR_CMD_WRITE, 0xFF, 0x00),
        intArrayOf(0x0553, CA, FA, ALL, MAC, PWR_CMD_WRITE, B5, B5)
    )

    val CARD_ENABLE_FLOW: Array<IntArray> = TRANS_CARDDIS_TO_CARDEMU + TRANS_CARDEMU_TO_ACT
    val CARD_DISABLE_FLOW: Array<IntArray> = TRANS_ACT_TO_CARDEMU + TRANS_CARDEMU_TO_CARDDIS
    val LPS_ENTER_FLOW: Array<IntArray> = TRANS_ACT_TO_LPS

    fun halPwrSeqCmdParsing(t: Rtl8821auTransport, cut: Int, fab: Int, intf: Int, flow: Array<IntArray>): Boolean {
        var pollingCount = 0
        for (row in flow) {
            val offset = row[0]; val cutMsk = row[1]; val fabMsk = row[2]; val intfMsk = row[3]
            val cmd = row[5]; val msk = row[6]; val value = row[7]
            if (!((cutMsk and cut) != 0 && (fabMsk and fab) != 0 && (intfMsk and intf) != 0)) continue
            when (cmd) {
                PWR_CMD_WRITE -> {
                    val cur = t.read8(offset)
                    t.write8(offset, (cur and msk.inv()) or (value and msk))
                }
                PWR_CMD_POLLING -> {
                    while (true) {
                        val pollingBit = (t.read8(offset) and msk) == (value and msk)
                        if (pollingCount > POLL_MAX) return false
                        pollingCount++
                        if (pollingBit) break
                    }
                }
                PWR_CMD_DELAY -> {
                    val unit = if (value == PWRSEQ_DELAY_MS) 1000 else 1
                    val us = offset * unit
                    if (us >= 1000) try { Thread.sleep((us / 1000).toLong()) } catch (_: InterruptedException) { }
                    else try { Thread.sleep(0, us * 1000) } catch (_: InterruptedException) { }
                }
            }
        }
        return true
    }
}
