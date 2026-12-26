package li.power.app.wifitandroid.chips.rtl8821au

import li.power.app.wifitandroid.chips.Rtl8821auConstants as C
import li.power.app.wifitandroid.chips.Rtl8821auInitvals as IV
import li.power.app.wifitandroid.chips.Rtl8821auMacConst as M
import li.power.app.wifitandroid.chips.common.*

object Rtl8821auMac {
    private const val MACTXEN = 0x40
    private const val MACRXEN = 0x80
    private const val MASK_NETTYPE = 0x30000
    private const val NT_LINK_AP = 0x2
    private const val RXDMA_AGG_EN = 0x04
    private const val EN_AMPDU_RTY_NEW = 0x80
    private const val LD_RQPN = 1 shl 31
    private const val QUEUE_EXTRA = 0
    private const val QUEUE_LOW = 1
    private const val QUEUE_NORMAL = 2
    private const val QUEUE_HIGH = 3
    private const val RX_DMA_BOUNDARY_8821 = 0x3E7F
    private const val TX_BNDY = C.TX_PAGE_BOUNDARY_8821
    private const val CAM_INVALIDATE_ALL = 0xC0000000.toInt()

    fun phyMacConfig(t: Rtl8821auTransport) {
        for (row in IV.MAC_REG_TABLE) t.write8(row[0], row[1])
    }

    private fun initQueueReservedPage8821AUsb(t: Rtl8821auTransport) {
        val (outEpQueueSel, _) = t.outEpConfig()
        val numHQ = if ((outEpQueueSel and C.TX_SELE_HQ) != 0) C.NORMAL_PAGE_NUM_HPQ_8821 else 0
        val numLQ = if ((outEpQueueSel and C.TX_SELE_LQ) != 0) C.NORMAL_PAGE_NUM_LPQ_8821 else 0
        val numNQ = if ((outEpQueueSel and C.TX_SELE_NQ) != 0) C.NORMAL_PAGE_NUM_NPQ_8821 else 0
        val numEQ = if ((outEpQueueSel and C.TX_SELE_EQ) != 0) C.NORMAL_PAGE_NUM_EPQ_8821 else 0
        val numPubQ = C.TX_TOTAL_PAGE_NUMBER_8821 - numHQ - numLQ - numNQ - numEQ
        t.write32(M.REG_RQPN_NPQ, (numNQ and 0xFF) or ((numEQ and 0xFF) shl 16))
        t.write32(M.REG_RQPN, (numHQ and 0xFF) or ((numLQ and 0xFF) shl 8) or ((numPubQ and 0xFF) shl 16) or LD_RQPN)
    }

    private fun initNormalChipRegPriority(t: Rtl8821auTransport, beQ: Int, bkQ: Int, viQ: Int, voQ: Int, mgtQ: Int, hiQ: Int) {
        var v = t.read16(M.REG_TRXDMA_CTRL) and 0x7
        v = v or ((beQ and 0x3) shl 8) or ((bkQ and 0x3) shl 10) or ((viQ and 0x3) shl 6) or
            ((voQ and 0x3) shl 4) or ((mgtQ and 0x3) shl 12) or ((hiQ and 0x3) shl 14)
        t.write16(M.REG_TRXDMA_CTRL, v)
    }

    private fun initQueuePriority(t: Rtl8821auTransport) {
        val (outEpQueueSel, outEpNumber) = t.outEpConfig()
        when (outEpNumber) {
            2 -> {
                val valueHi: Int; val valueLow: Int
                if (outEpQueueSel == (C.TX_SELE_HQ or C.TX_SELE_LQ)) { valueHi = QUEUE_HIGH; valueLow = QUEUE_LOW }
                else if (outEpQueueSel == (C.TX_SELE_NQ or C.TX_SELE_LQ)) { valueHi = QUEUE_NORMAL; valueLow = QUEUE_LOW }
                else { valueHi = QUEUE_HIGH; valueLow = QUEUE_NORMAL }
                initNormalChipRegPriority(t, valueLow, valueLow, valueHi, valueHi, valueHi, valueHi)
            }
            3 -> initNormalChipRegPriority(t, QUEUE_LOW, QUEUE_LOW, QUEUE_NORMAL, QUEUE_HIGH, QUEUE_HIGH, QUEUE_HIGH)
            4 -> {
                initNormalChipRegPriority(t, QUEUE_LOW, QUEUE_LOW, QUEUE_NORMAL, QUEUE_NORMAL, QUEUE_EXTRA, QUEUE_HIGH)
                t.write8(M.REG_HIQ_NO_LMT_EN, 0xFF)
            }
        }
    }

    fun macInitMisc(t: Rtl8821auTransport) {
        initQueueReservedPage8821AUsb(t)
        t.write8(M.REG_BCNQ_BDNY, TX_BNDY)
        t.write8(M.REG_MGQ_BDNY, TX_BNDY)
        t.write8(M.REG_WMAC_LBK_BF_HD, TX_BNDY)
        t.write8(M.REG_TRXFF_BNDY, TX_BNDY)
        t.write8(M.REG_TDECTRL + 1, TX_BNDY)
        initQueuePriority(t)
        t.write16(M.REG_TRXFF_BNDY + 2, RX_DMA_BOUNDARY_8821)
        t.write8(M.REG_RX_DRVINFO_SZ, 0x04)
        t.write32(M.REG_HIMR0, 0x00000000)
        t.write32(M.REG_HIMR1, 0x00000000)
        t.write32(C.REG_CR, (t.read32(C.REG_CR) and MASK_NETTYPE.inv()) or ((NT_LINK_AP and 0x3) shl 16))
        t.write32(M.REG_RCR, 0xF40060CE.toInt())
        t.write32(M.REG_MAR, -1)
        t.write32(M.REG_MAR + 4, -1)
        t.write16(M.REG_RXFLTMAP1, 0x0400)
        t.read32(M.REG_RRSR)
        t.write32(M.REG_RRSR, (t.read32(M.REG_RRSR) and 0xFFFFF.inv()) or 0xFFFF1)
        t.write16(M.REG_SPEC_SIFS, 0x1010)
        t.write16(M.REG_RETRY_LIMIT, 0x3030)
        t.write16(M.REG_SPEC_SIFS, 0x100A)
        t.write16(M.REG_MAC_SPEC_SIFS, 0x100A)
        t.write16(M.REG_SIFS_CTX, 0x100A)
        t.write16(M.REG_SIFS_TRX, 0x100A)
        t.write32(M.REG_EDCA_BE_PARAM, 0x005EA42B)
        t.write32(M.REG_EDCA_BK_PARAM, 0x0000A44F)
        t.write32(M.REG_EDCA_VI_PARAM, 0x005EA324)
        t.write32(M.REG_EDCA_VO_PARAM, 0x002FA226)
        t.write8(M.REG_USTIME_TSF, 0x50)
        t.write8(M.REG_USTIME_EDCA, 0x50)
        t.write8(M.REG_FWHW_TXQ_CTRL, t.read8(M.REG_FWHW_TXQ_CTRL) or EN_AMPDU_RTY_NEW)
        t.write8(M.REG_ACKTO, 0x80)
        val v = (t.read32(M.REG_TDECTRL) and (0xF shl 4).inv()) or ((6 and 0xF) shl 4)
        t.write32(M.REG_TDECTRL, v)
        t.write8(M.REG_DWBCN1_CTRL, (6 shl 1) and 0xFF)
        val valueDma = t.read8(M.REG_TRXDMA_CTRL) or RXDMA_AGG_EN
        t.write16(M.REG_RXDMA_AGG_PG_TH, 0x05 or (0x20 shl 8))
        t.write8(M.REG_TRXDMA_CTRL, valueDma)
        t.write16(M.REG_BCN_CTRL, 0x1010)
        t.write8(M.REG_TBTT_PROHIBIT, 0x04)
        t.write8(M.REG_TBTT_PROHIBIT + 1, 0x64)
        t.write8(M.REG_TBTT_PROHIBIT + 2, (t.read8(M.REG_TBTT_PROHIBIT + 2) and 0xF0) or 0x00)
        t.write8(M.REG_DRVERLYINT, 0x05)
        t.write8(M.REG_BCNDMATIM, 0x02)
        t.write16(M.REG_BCNTCFG, 0x4413)
        t.write8(M.REG_BCN_MAX_ERR, 0xFF)
        t.write8(0xF050, 0x01)
        t.write16(M.REG_RXDMA_STATUS, 0x7400)
        t.write8(M.REG_RXDMA_STATUS + 1, 0xF5)
        t.write8(M.REG_AMPDU_MAX_TIME, 0x5E)
        t.write32(M.REG_AMPDU_MAX_LENGTH, -1)
        t.write8(M.REG_USTIME_TSF, 0x50)
        t.write8(M.REG_USTIME_EDCA, 0x50)
        val temp = t.read8(0xFE17)
        val provalue = t.read8(M.REG_RXDMA_PRO)
        if (((temp ushr 4) and 0x03) == 0) {
            t.write8(M.REG_RXDMA_PRO, (provalue or (1 shl 4) or (1 shl 3) or (1 shl 2) or (1 shl 1)) and (1 shl 5).inv())
        } else {
            t.write8(M.REG_RXDMA_PRO, (provalue or (1 shl 5) or (1 shl 3) or (1 shl 2) or (1 shl 1)) and (1 shl 4).inv())
        }
        t.write8(C.REG_SYS_FUNC_EN, (t.read8(C.REG_SYS_FUNC_EN) and (1 shl 10).inv()) and 0xFF)
        t.write8(M.REG_HT_SINGLE_AMPDU, t.read8(M.REG_HT_SINGLE_AMPDU) or 0x80)
        t.write8(M.REG_RX_PKT_LIMIT, 0x18)
        t.write8(M.REG_PIFS, 0x00)
        t.write16(M.REG_MAX_AGGR_NUM, 0x1F1F)
        t.write8(M.REG_FWHW_TXQ_CTRL, 0x80)
        t.write32(M.REG_FAST_EDCA_CTRL, 0x03087777)
        t.write8(C.REG_RSV_CTRL, t.read8(C.REG_RSV_CTRL) or (1 shl 5) or (1 shl 6))
        t.write32(0x0444, 0x00000010)
        t.write32(0x0448, 0xFFFFF000.toInt())
        t.write32(0x044C, 0x00000010)
        t.write32(0x0450, 0x003FF000)
        t.write32(0x048C, 0x00000015)
        t.write32(0x0490, 0x003FF000)
        t.write32(0x0494, 0x00000015)
        t.write32(0x0498, 0xFFCFF000.toInt())
        t.write8(C.REG_CR, t.read8(C.REG_CR) or MACTXEN or MACRXEN)
    }

    fun halInitMiscPre(t: Rtl8821auTransport) {
        t.write32(M.REG_CAMCMD, CAM_INVALIDATE_ALL)
        t.write8(M.REG_HWSEQ_CTRL, 0xFF)
        t.write32(M.REG_BAR_MODE_CTRL, 0x0201FFFF)
        t.write8(0x0652, 0x00)
    }

    fun halInitMiscPost(t: Rtl8821auTransport) {
        t.write8(M.REG_QUEUE_CTRL, t.read8(M.REG_QUEUE_CTRL) and 0xF7)
        t.write8(M.REG_FWHW_TXQ_CTRL + 1, 0x0F)
        t.write8(M.REG_EARLY_MODE_CONTROL_8812 + 3, 0x01)
        t.write16(M.REG_TX_RPT_TIME, 0x3DF0)
        t.write8(M.REG_SDIO_CTRL_8812, 0x00)
        t.write8(M.REG_ACLK_MON_M5, 0x00)
        t.write8(M.REG_USB_HRPWM, 0x00)
        t.write32(M.REG_FWHW_TXQ_CTRL, t.read32(M.REG_FWHW_TXQ_CTRL) or C.BIT(12))
    }
}
