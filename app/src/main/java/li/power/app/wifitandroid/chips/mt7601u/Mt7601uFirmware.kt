package li.power.app.wifitandroid.chips.mt7601u

import li.power.app.wifitandroid.dot11.*

import li.power.app.wifitandroid.chips.Mt7601uConstants as C
import li.power.app.wifitandroid.chips.common.*

object Mt7601uFirmware {
    const val FW_HEADER_LEN = 32
    private const val FCE_TX_FS_BASE_PTR = 0x400230
    private const val FCE_PDMA_GLOBAL_CONF_VALUE = 0x44
    private const val FCE_SKIP_FS_VALUE = 3
    private const val REG_94C = 0x94C
    private const val REG_A44 = 0xA44
    private const val REG_230 = 0x230
    private const val REG_400 = 0x400
    private const val REG_800 = 0x800
    private const val VALUE_84210 = 0x84210
    private const val VALUE_80C00 = 0x80C00

    fun validate(fw: ByteArray) {
        if (fw.size < FW_HEADER_LEN) throw FirmwareException("firmware shorter than its header")
        val ilmLen = u32le(fw, 0)
        val dlmLen = u32le(fw, 4)
        if (ilmLen <= 64) throw FirmwareException("implausible ILM length $ilmLen")
        val expected = FW_HEADER_LEN + ilmLen + dlmLen
        if (fw.size != expected) throw FirmwareException("firmware size ${fw.size} != header-implied $expected")
    }

    fun loadFirmware(tp: Mt7601uTransport, mcu: Mt7601uMcu, fw: ByteArray): Boolean {
        validate(fw)
        tp.wr(C.MT_USB_DMA_CFG, C.MT_USB_DMA_CFG_RX_BULK_EN or C.MT_USB_DMA_CFG_TX_BULK_EN)
        if (mcu.firmwareRunning()) {
            mcu.mcuRunning = true
            return true
        }
        tp.wr(REG_94C, 0)
        tp.wr(C.MT_FCE_PSE_CTRL, 0)
        tp.reset()
        try { Thread.sleep(5) } catch (_: InterruptedException) { }
        tp.wr(REG_A44, 0)
        tp.wr(REG_230, VALUE_84210)
        tp.wr(REG_400, VALUE_80C00)
        tp.wr(REG_800, 1)
        tp.rmw(C.MT_PBF_CFG, 0, C.MT_PBF_CFG_TX0Q_EN or C.MT_PBF_CFG_TX1Q_EN or C.MT_PBF_CFG_TX2Q_EN or C.MT_PBF_CFG_TX3Q_EN)
        tp.wr(C.MT_FCE_PSE_CTRL, 1)
        tp.wr(C.MT_USB_DMA_CFG, C.MT_USB_DMA_CFG_RX_BULK_EN or C.MT_USB_DMA_CFG_TX_BULK_EN)
        var v = tp.rmw(C.MT_USB_DMA_CFG, 0, C.MT_USB_DMA_CFG_TX_CLR)
        v = v and C.MT_USB_DMA_CFG_TX_CLR.inv()
        tp.wr(C.MT_USB_DMA_CFG, v)
        tp.wr(C.MT_TX_CPU_FROM_FCE_BASE_PTR, FCE_TX_FS_BASE_PTR)
        tp.wr(C.MT_TX_CPU_FROM_FCE_MAX_COUNT, 1)
        tp.wr(C.MT_FCE_PDMA_GLOBAL_CONF, FCE_PDMA_GLOBAL_CONF_VALUE)
        tp.wr(C.MT_FCE_SKIP_FS, FCE_SKIP_FS_VALUE)
        mcu.uploadFirmware(fw)
        mcu.mcuRunning = true
        return false
    }

    fun mcuCmdInit(mcu: Mt7601uMcu) {
        mcu.functionSelect(C.Q_SELECT, 1)
    }
}
