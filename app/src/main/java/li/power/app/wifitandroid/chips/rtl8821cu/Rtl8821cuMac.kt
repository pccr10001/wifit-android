package li.power.app.wifitandroid.chips.rtl8821cu

import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuTransport.Companion.HALMAC_DMA_MAPPING_EXTRA
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuTransport.Companion.HALMAC_DMA_MAPPING_HIGH
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuTransport.Companion.HALMAC_DMA_MAPPING_LOW
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuTransport.Companion.HALMAC_DMA_MAPPING_NORMAL
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuTransport.Companion.HALMAC_PQ_MAP_BE
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuTransport.Companion.HALMAC_PQ_MAP_BK
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuTransport.Companion.HALMAC_PQ_MAP_HI
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuTransport.Companion.HALMAC_PQ_MAP_MG
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuTransport.Companion.HALMAC_PQ_MAP_VI
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuTransport.Companion.HALMAC_PQ_MAP_VO

/** RTL8821CU MAC init flow — halmac_init_mac_cfg(NORMAL) for 8821C (wifit3 mac.py). */
object Rtl8821cuMac {
    // --- registers [SRC] halmac_reg2.h -----------------------------------------
    const val REG_MACID = 0x0610
    const val REG_CR = 0x0100
    const val REG_TXDMA_PQ_MAP = 0x010C
    const val REG_TRXFF_BNDY = 0x0114
    const val REG_RXFF_BNDY = 0x011C
    const val REG_RX_DRVINFO_SZ = 0x060F
    const val BIT_APP_PHYSTS = 1 shl 28          // [SRC] halmac_bit2.h:46980
    const val REG_C2HEVT_MSG_NORMAL = 0x01A0
    const val REG_FIFOPAGE_CTRL_2 = 0x0204
    const val REG_AUTO_LLT_V1 = 0x0208
    const val REG_TXDMA_OFFSET_CHK = 0x020C
    const val REG_RQPN_CTRL_2 = 0x022C
    const val REG_FIFOPAGE_INFO_1 = 0x0230
    const val REG_H2C_HEAD = 0x0244
    const val REG_H2C_TAIL = 0x0248
    const val REG_H2C_READ_ADDR = 0x024C
    const val REG_H2C_INFO = 0x0254
    const val REG_H2C_PKT_READADDR = 0x10D0
    const val REG_H2C_PKT_WRITEADDR = 0x10D4
    const val REG_RXDMA_AGG_PG_TH = 0x0280
    const val REG_FWFF_CTRL = 0x029C
    const val REG_FWFF_PKT_INFO = 0x02A0
    const val REG_FWHW_TXQ_CTRL = 0x0420
    const val REG_BCNQ_BDNY_V1 = 0x0424
    const val REG_BCNQ1_BDNY_V1 = 0x0456
    const val REG_AMPDU_MAX_TIME_V1 = 0x0455
    const val REG_TX_HANG_CTRL = 0x045E
    const val REG_INIRTS_RATE_SEL = 0x0480
    const val REG_PROT_MODE_CTRL = 0x04C8
    const val REG_BAR_MODE_CTRL = 0x04CC
    const val REG_RA_TRY_RATE_AGG_LMT = 0x04CF
    const val REG_PRECNT_CTRL = 0x04E5
    const val REG_MISC_CTRL = 0x0577
    const val REG_CAMCMD = 0x0670
    const val REG_NAN_RX_TSF_FILTER = 0x0691
    const val REG_RXFLTMAP0 = 0x06A0          // mgmt-subtype accept map
    const val REG_RXFLTMAP1 = 0x06A2          // ctrl-subtype accept map
    const val BIT_CTRLFLT13EN = 1 shl 13      // ACK subtype [SRC] halmac_bit_8821c.h:15508
    const val REG_RXFLTMAP2 = 0x06A4          // data-subtype accept map
    const val REG_EDCA_VO_PARAM = 0x0500
    const val REG_EDCA_VI_PARAM = 0x0504
    const val REG_PIFS = 0x0512
    const val REG_SIFS = 0x0514
    const val REG_SLOT = 0x051B
    const val REG_TX_PTCL_CTRL = 0x0520
    const val REG_TXPAUSE = 0x0522
    const val REG_TBTT_PROHIBIT = 0x0540
    const val REG_RD_NAV_NXT = 0x0544
    const val REG_BCN_CTRL = 0x0550
    const val REG_DRVERLYINT = 0x0558
    const val REG_BCNDMATIM = 0x0559
    const val REG_RXTSF_OFFSET_CCK = 0x055E
    const val REG_TIMER0_SRC_SEL = 0x05B4
    const val REG_WMAC_FWPKT_CR = 0x0601
    const val BIT_FWEN = 1 shl 7              // [SRC] halmac_bit2.h:46581
    const val REG_TCR = 0x0604
    const val REG_RCR = 0x0608
    const val REG_RX_PKT_LIMIT = 0x060C
    const val REG_ACKTO_CCK = 0x0639
    const val REG_WMAC_TRXPTCL_CTL_H = 0x066C
    const val REG_SND_PTCL_CTRL = 0x0718
    const val REG_WMAC_OPTION_FUNCTION = 0x07D0
    const val REG_WMAC_OPTION_FUNCTION_2 = 0x07D8
    const val REG_SYS_CFG2 = 0x00FC
    const val REG_RXDMA_MODE = 0x0290
    const val REG_USB_USBSTAT = 0xFE11
    const val REG_H2CQ_CSR = 0x1330
    const val REG_FAST_EDCA_VOVI_SETTING = 0x1448
    const val REG_FAST_EDCA_BEBK_SETTING = 0x144C

    // --- FIFO page allocation [SRC] init_8821c.c:648 + halmac_8821c_cfg.h ------
    private const val TX_FIFO_SIZE = 65536
    private const val RX_FIFO_SIZE = 16384
    private const val TX_PAGE_SHIFT = 7
    private const val C2H_PKT_BUF = 256
    // reserved-page counts [SRC] halmac_init_8821c.c:39-46 RSVD_PG_*_NUM
    private const val RSVD_H2C_EXTRA = 24
    private const val RSVD_H2C_STATIC = 8
    private const val RSVD_H2CQ = 8
    private const val RSVD_CPU_INSTR = 0
    private const val RSVD_FW_TXBUF = 4
    private const val RSVD_CSIBUF = 0
    private const val BLK_DESC_NUM = 3         // USB descriptor blocks [SRC] init_8821c.c:617
    const val MAX_BEACON_LEN = 512             // [SRC] rtw_xmit.h:107

    /** PageNum [SRC] hal_com.h:225. */
    private fun pageNum(length: Int, size: Int): Int =
        length / size + (if ((length and (size - 1)) != 0) 1 else 0)

    /** rtw_hal_get_rsvd_page_num -> _rtw_hal_set_fw_rsvd_page(page_num) [SRC] hal_com.c:11880-12214
     * at init: no iface associated, no WOW, CONFIG_BT_COEXIST off: beacon, PS-Poll, Null, QoS Null. */
    private fun rtwHalGetRsvdPageNum(): Int {
        val pageSize = 1 shl TX_PAGE_SHIFT
        val beaconLength = MAX_BEACON_LEN - Rtl8821cuTx.TXDESC_SIZE
        var totalPageNum = pageNum(Rtl8821cuTx.TXDESC_SIZE + beaconLength, pageSize)
        totalPageNum += pageNum(Rtl8821cuTx.TXDESC_SIZE + 16, pageSize)  // PSPollLength [SRC] hal_com.c:8024
        totalPageNum += pageNum(Rtl8821cuTx.TXDESC_SIZE + 24, pageSize)  // sizeof(rtw_ieee80211_hdr_3addr)
        totalPageNum += pageNum(Rtl8821cuTx.TXDESC_SIZE + 26, pageSize)  // sizeof(rtw_ieee80211_hdr_3addr_qos)
        return totalPageNum
    }

    /** [SRC] hal_halmac.c:2861-2882, as the page count cfg_drv_rsvd_pg_num_88xx stores. */
    private fun rsvdPageNumDrv2Halmac(num: Int): Int {
        for (pgNum in intArrayOf(8, 16, 24, 32, 64, 128)) {
            if (num <= pgNum) return pgNum
        }
        // num > 256: Python logs a warning, then returns the 256 cap.
        return 256
    }

    // _cfg_drv_rsvd_pg_num [SRC] hal_halmac.c:3126-3161, run by init_mac_flow before init_mac_cfg
    private val RSVD_DRV = rsvdPageNumDrv2Halmac(rtwHalGetRsvdPageNum())

    private const val HALMAC_MAP2_HQ = HALMAC_DMA_MAPPING_HIGH       // [SRC] halmac_type.h:603-606
    private const val HALMAC_MAP2_NQ = HALMAC_DMA_MAPPING_NORMAL
    private const val HALMAC_MAP2_LQ = HALMAC_DMA_MAPPING_LOW
    private const val HALMAC_MAP2_EXQ = HALMAC_DMA_MAPPING_EXTRA
    // HALMAC_TRX_MODE_NORMAL rows (vo, vi, be, bk, mg, hi) [SRC] init_8821c.c:182-186,205-209,228-232
    private val HALMAC_RQPN_2BULKOUT_8821C = intArrayOf(
        HALMAC_MAP2_NQ, HALMAC_MAP2_NQ, HALMAC_MAP2_NQ, HALMAC_MAP2_HQ,
        HALMAC_MAP2_HQ, HALMAC_MAP2_HQ
    )
    private val HALMAC_RQPN_3BULKOUT_8821C = intArrayOf(
        HALMAC_MAP2_NQ, HALMAC_MAP2_NQ, HALMAC_MAP2_LQ, HALMAC_MAP2_LQ,
        HALMAC_MAP2_HQ, HALMAC_MAP2_HQ
    )
    private val HALMAC_RQPN_4BULKOUT_8821C = intArrayOf(
        HALMAC_MAP2_NQ, HALMAC_MAP2_NQ, HALMAC_MAP2_LQ, HALMAC_MAP2_LQ,
        HALMAC_MAP2_EXQ, HALMAC_MAP2_HQ
    )
    // HALMAC_TRX_MODE_NORMAL rows (hq, nq, lq, exq, gap) [SRC] init_8821c.c:286-289,297-300,308-311
    private val HALMAC_PG_NUM_2BULKOUT_8821C = intArrayOf(16, 16, 0, 0, 1)
    private val HALMAC_PG_NUM_3BULKOUT_8821C = intArrayOf(16, 16, 16, 0, 1)
    private val HALMAC_PG_NUM_4BULKOUT_8821C = intArrayOf(16, 16, 16, 14, 1)
    private const val MAC_TRX_ENABLE = 0xFF     // CR all-TRX enable [SRC] init_8821c.c:451

    /** set_trx_fifo_info_8821c: reserved-page boundary math (NORMAL trx, no rx-expand/LA).
     * [SRC] init_8821c.c:648-711. Public view of the reserved-page layout for the H2C/general-info path. */
    fun txffPages(): Map<String, Int> {
        val txPg = TX_FIFO_SIZE shr TX_PAGE_SHIFT
        val rsvd = RSVD_DRV + RSVD_H2C_EXTRA + RSVD_H2C_STATIC + RSVD_H2CQ +
            RSVD_CPU_INSTR + RSVD_FW_TXBUF + RSVD_CSIBUF
        val acq = txPg - rsvd
        val boundary = txPg - rsvd
        val fwTxbufAddr = txPg - RSVD_CSIBUF - RSVD_FW_TXBUF
        val h2cqAddr = fwTxbufAddr - RSVD_CPU_INSTR - RSVD_H2CQ
        return mapOf(
            "boundary" to boundary, "acq" to acq, "h2cq_addr" to h2cqAddr,
            "fw_tx_boundary" to fwTxbufAddr - boundary
        )
    }

    /** init_trx_cfg_8821c [SRC] init_8821c.c:422 — queue mapping + CR reset/enable + H2CQ. */
    private fun initTrxCfg(t: Rtl8821cuTransport, bulkoutNum: Int) {
        // txdma_queue_mapping_8821c [SRC] init_8821c.c:478-516; rqpn_parser_88xx sets adapter->pq_map
        val curRqpnSel = when (bulkoutNum) {
            2 -> HALMAC_RQPN_2BULKOUT_8821C
            3 -> HALMAC_RQPN_3BULKOUT_8821C
            4 -> HALMAC_RQPN_4BULKOUT_8821C
            else -> throw IllegalArgumentException(
                "RTL8821CU: txdma_queue_mapping_8821c: bulkout_num $bulkoutNum not supported"
            )
        }
        curRqpnSel.copyInto(t.pqMap)
        val value16 = (t.pqMap[HALMAC_PQ_MAP_HI] shl 14) or (t.pqMap[HALMAC_PQ_MAP_MG] shl 12) or
            (t.pqMap[HALMAC_PQ_MAP_BK] shl 10) or (t.pqMap[HALMAC_PQ_MAP_BE] shl 8) or
            (t.pqMap[HALMAC_PQ_MAP_VI] shl 6) or (t.pqMap[HALMAC_PQ_MAP_VO] shl 4)
        t.write16(REG_TXDMA_PQ_MAP, value16)
        val enFwff = t.read8(REG_WMAC_FWPKT_CR) and BIT_FWEN
        if (enFwff != 0) {
            t.write8(REG_WMAC_FWPKT_CR, t.read8(REG_WMAC_FWPKT_CR) and BIT_FWEN.inv())
            fwffIsEmpty(t) // Python logs "fwff is not empty"; no wire effect
        }
        t.write8(REG_CR, 0)
        t.write16(REG_FWFF_CTRL, t.read16(REG_FWFF_PKT_INFO))
        t.write8(REG_CR, MAC_TRX_ENABLE)
        if (enFwff != 0) {
            t.write8(REG_WMAC_FWPKT_CR, t.read8(REG_WMAC_FWPKT_CR) or BIT_FWEN)
        }
        t.write32(REG_H2CQ_CSR, 1 shl 31)
    }

    /** fwff_is_empty_88xx [SRC] halmac_init_88xx.c:897-912; the 50 us delay is a re-read. */
    private fun fwffIsEmpty(t: Rtl8821cuTransport): Boolean {
        var cnt = 5000
        while (t.read16(REG_FWFF_CTRL) != t.read16(REG_FWFF_PKT_INFO)) {
            if (cnt == 0) return false // Python logs "polling fwff empty fail"
            cnt -= 1
        }
        return true
    }

    /** priority_queue_cfg_8821c [SRC] init_8821c.c:523 — FIFO page numbers/boundaries, the
     * USB block-desc + auto-LLT init, and the transfer mode. */
    private fun priorityQueueCfg(t: Rtl8821cuTransport, bulkoutNum: Int) {
        val pg = txffPages()
        val bnd = pg.getValue("boundary")
        val curPgNum = when (bulkoutNum) {
            2 -> HALMAC_PG_NUM_2BULKOUT_8821C
            3 -> HALMAC_PG_NUM_3BULKOUT_8821C
            else -> HALMAC_PG_NUM_4BULKOUT_8821C
        }
        // pg_num_parser_88xx [SRC] halmac_init_88xx.c:812-864
        val hpqNum = curPgNum[0]
        val npqNum = curPgNum[1]
        val lpqNum = curPgNum[2]
        val expqNum = curPgNum[3]
        val gapqNum = curPgNum[4]
        val pubqNum = pg.getValue("acq") - hpqNum - lpqNum - npqNum - expqNum - gapqNum
        t.write16(REG_FIFOPAGE_INFO_1, hpqNum)
        t.write16(REG_FIFOPAGE_INFO_1 + 4, lpqNum)      // INFO_2
        t.write16(REG_FIFOPAGE_INFO_1 + 8, npqNum)      // INFO_3
        t.write16(REG_FIFOPAGE_INFO_1 + 12, expqNum)    // INFO_4
        t.write16(REG_FIFOPAGE_INFO_1 + 16, pubqNum)    // INFO_5
        t.write32(REG_RQPN_CTRL_2, t.read32(REG_RQPN_CTRL_2) or (1 shl 31))
        t.write16(REG_FIFOPAGE_CTRL_2, bnd)
        t.write8(REG_FWHW_TXQ_CTRL + 2, t.read8(REG_FWHW_TXQ_CTRL + 2) or (1 shl 4))
        t.write16(REG_BCNQ_BDNY_V1, bnd)
        t.write16(REG_FIFOPAGE_CTRL_2 + 2, bnd)
        t.write16(REG_BCNQ1_BDNY_V1, bnd)
        t.write32(REG_RXFF_BNDY, RX_FIFO_SIZE - C2H_PKT_BUF - 1)
        // USB block-desc + auto-init LLT
        val v = t.read8(REG_AUTO_LLT_V1)
        t.write8(REG_AUTO_LLT_V1, (v and (0xF shl 4).inv()) or (BLK_DESC_NUM shl 4))
        t.write8(REG_AUTO_LLT_V1 + 3, BLK_DESC_NUM)
        t.write8(REG_TXDMA_OFFSET_CHK + 1, t.read8(REG_TXDMA_OFFSET_CHK + 1) or (1 shl 1))
        t.write8(REG_AUTO_LLT_V1, t.read8(REG_AUTO_LLT_V1) or (1 shl 0))
        var autoLltDone = false
        for (i in 0 until 1000) {
            if ((t.read8(REG_AUTO_LLT_V1) and (1 shl 0)) == 0) {
                autoLltDone = true
                break
            }
        }
        if (!autoLltDone) throw IllegalStateException("RTL8821CU: auto-init LLT timed out")
        t.write8(REG_CR + 3, 0)                         // HALMAC_TRNSFER_NORMAL
    }

    /** init_h2c_8821c [SRC] init_8821c.c:820 — point the H2C queue at its reserved pages. */
    private fun initH2c(t: Rtl8821cuTransport) {
        val h2cqAddr = txffPages().getValue("h2cq_addr") shl TX_PAGE_SHIFT
        val h2cqSize = RSVD_H2CQ shl TX_PAGE_SHIFT
        t.write32(REG_H2C_HEAD, (t.read32(REG_H2C_HEAD) and 0xFFFC0000.toInt()) or h2cqAddr)
        t.write32(REG_H2C_READ_ADDR, (t.read32(REG_H2C_READ_ADDR) and 0xFFFC0000.toInt()) or h2cqAddr)
        t.write32(REG_H2C_TAIL, (t.read32(REG_H2C_TAIL) and 0xFFFC0000.toInt()) or (h2cqAddr + h2cqSize))
        t.write8(REG_H2C_INFO, (t.read8(REG_H2C_INFO) and 0xFC) or 0x01)
        t.write8(REG_H2C_INFO, (t.read8(REG_H2C_INFO) and 0xFB) or 0x04)
        t.write8(REG_TXDMA_OFFSET_CHK + 1, (t.read8(REG_TXDMA_OFFSET_CHK + 1) and 0x7F) or 0x80)
        val bufSize = h2cqSize
        // get_h2c_buf_free_space_88xx [SRC] halmac_common_88xx.c:674-690
        val hwWptr = t.read32(REG_H2C_PKT_WRITEADDR) and 0x3FFFF
        val fwRptr = t.read32(REG_H2C_PKT_READADDR) and 0x3FFFF
        val bufFs = if (hwWptr >= fwRptr) {
            bufSize - (hwWptr - fwRptr)
        } else {
            fwRptr - hwWptr
        }
        if (bufSize != bufFs) throw IllegalStateException("RTL8821CU: get h2c free space error!")
    }

    /** init_protocol_cfg_8821c [SRC] init_8821c.c:766 — AMPDU/RTS/BAR/fast-EDCA thresholds. */
    private fun initProtocolCfg(t: Rtl8821cuTransport) {
        t.write8(REG_AMPDU_MAX_TIME_V1, 0x70)
        t.write8(REG_TX_HANG_CTRL, t.read8(REG_TX_HANG_CTRL) or (1 shl 2))   // BIT_EN_EOF_V1
        val preTxcnt = 0x1E4 or (1 shl 11)                                    // | BIT_EN_PRECNT
        t.write8(REG_PRECNT_CTRL, preTxcnt and 0xFF)
        t.write8(REG_PRECNT_CTRL + 1, preTxcnt ushr 8)
        t.write32(REG_PROT_MODE_CTRL, 0x101008FF)
        t.write16(REG_BAR_MODE_CTRL + 2, 0x01 or (0x08 shl 8))
        t.write8(REG_FAST_EDCA_VOVI_SETTING, 0x06)
        t.write8(REG_FAST_EDCA_VOVI_SETTING + 2, 0x06)
        t.write8(REG_FAST_EDCA_BEBK_SETTING, 0x06)
        t.write8(REG_FAST_EDCA_BEBK_SETTING + 2, 0x06)
        t.write8(REG_INIRTS_RATE_SEL, t.read8(REG_INIRTS_RATE_SEL) or (1 shl 5))
    }

    /** init_edca_cfg_8821c [SRC] init_8821c.c:878 — slot/SIFS/TXOP/NAV/beacon timing. */
    private fun initEdcaCfg(t: Rtl8821cuTransport) {
        t.write8(REG_TIMER0_SRC_SEL, t.read8(REG_TIMER0_SRC_SEL) and ((1 shl 4) or (1 shl 5) or (1 shl 6)).inv())
        t.write16(REG_TXPAUSE, 0)
        t.write8(REG_SLOT, 0x09)
        t.write8(REG_PIFS, 0x19)
        t.write32(REG_SIFS, 0x10100E0A)
        t.write16(REG_EDCA_VO_PARAM + 2, 0x0186)
        t.write16(REG_EDCA_VI_PARAM + 2, 0x03BC)
        t.write32(REG_RD_NAV_NXT, 0x001B0005)
        t.write16(REG_RXTSF_OFFSET_CCK, 0x3030)
        t.write8(REG_BCN_CTRL, t.read8(REG_BCN_CTRL) or (1 shl 3))          // BIT_EN_BCN_FUNCTION
        t.write32(REG_TBTT_PROHIBIT, 0x00006404)
        t.write8(REG_DRVERLYINT, 0x04)
        t.write8(REG_BCNDMATIM, 0x02)
        t.write8(REG_TX_PTCL_CTRL + 1, t.read8(REG_TX_PTCL_CTRL + 1) and (1 shl 4).inv())
    }

    /** init_wmac_cfg_8821c [SRC] init_8821c.c:924 — RX filter maps, RCR, TX/RX function cfg. */
    private fun initWmacCfg(t: Rtl8821cuTransport) {
        t.write32(REG_RXFLTMAP0, 0x0FFFFFFF)
        t.write16(REG_RXFLTMAP2, 0xFFFF)
        t.write32(REG_RCR, 0xE400220E.toInt())
        t.write8(REG_RX_PKT_LIMIT, 0x18)
        t.write8(REG_TCR + 2, 0x30)
        t.write8(REG_TCR + 1, 0x30)
        t.write8(REG_ACKTO_CCK, 0x40)
        t.write8(REG_WMAC_TRXPTCL_CTL_H, t.read8(REG_WMAC_TRXPTCL_CTL_H) or (1 shl 1))
        t.write8(REG_SND_PTCL_CTRL, t.read8(REG_SND_PTCL_CTRL) or (1 shl 6))
        t.write32(REG_WMAC_OPTION_FUNCTION_2, 0x30810041)
        t.write8(REG_WMAC_OPTION_FUNCTION + 4, 0x98)                      // NORMAL trx mode
    }

    /** halmac_init_mac_cfg(NORMAL) for 8821c [SRC] init_8821c.c:382 init_mac_cfg_8821c. */
    fun initMacCfg(t: Rtl8821cuTransport, bulkoutNum: Int) {
        initTrxCfg(t, bulkoutNum)
        priorityQueueCfg(t, bulkoutNum)
        initH2c(t)
        initProtocolCfg(t)
        initEdcaCfg(t)
        initWmacCfg(t)
    }

    /** cfg_usb_rx_agg_88xx for rx_agg_switch(USB) [SRC] halmac_usb_88xx.c:87 — enable RX DMA
     * aggregation (drv_define=0 -> USB2.0 size 5 / timeout 0x20; size_limit_en=1). */
    private fun cfgUsbRxAgg(t: Rtl8821cuTransport) {
        var dmaUsbAgg = t.read8(REG_RXDMA_AGG_PG_TH + 3)
        val aggEnable = t.read8(REG_TXDMA_PQ_MAP) or (1 shl 2)        // BIT_RXDMA_AGG_EN
        dmaUsbAgg = dmaUsbAgg and (1 shl 7).inv()                      // USB mode
        val size: Int
        val timeout: Int
        if (t.read8(REG_SYS_CFG2 + 3) == 0x20) {
            size = 0x5
            timeout = 0xA
        } else {
            size = 0x5
            timeout = 0x20
        }
        t.write32(REG_RXDMA_AGG_PG_TH, t.read32(REG_RXDMA_AGG_PG_TH) or (1 shl 29))  // EN_PRE_CALC
        t.write8(REG_TXDMA_PQ_MAP, aggEnable)
        t.write8(REG_RXDMA_AGG_PG_TH + 3, dmaUsbAgg)
        t.write16(REG_RXDMA_AGG_PG_TH, (size or (timeout shl 8)) and 0xFFFF)
    }

    /** init_mac_flow [SRC] hal_halmac.c:3452 — MAC cfg, the RCR-cache sync read, RTS-full-BW
     * enable (CONFIG_RTS_FULL_BW on in this build), and the USB RX-aggregation switch. */
    fun initMacFlow(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo) {
        initMacCfg(t, t.rtOutPipe.size)       // halmac_set_bulkout_num(d->RtNumOutPipes) hal_halmac.c:3495
        t.read32(REG_RCR)                     // HW_VAR_RCR cache sync
        t.write8(REG_INIRTS_RATE_SEL, t.read8(REG_INIRTS_RATE_SEL) or (1 shl 5))  // rts_full_bw(TRUE)
        cfgUsbRxAgg(t)
    }

    /** rtl8821c_init_phy_parameter_mac [SRC] rtl8821c_phy.c:97 -> odm_config_mac_8821c — apply the
     * PHYDM MAC-register table (138 plain 1-byte writes, no cut/rfe conditionals). */
    fun initMacRegister(t: Rtl8821cuTransport) {
        for (row in Rtl8821cuTables.MAC_REG_TBL) {
            t.write8(row[0], row[1])
        }
    }

    /** cfg_drv_info_8821c(HALMAC_DRV_INFO_PHY_STATUS) [SRC] halmac_cfg_wmac_8821c.c — size the RX
     * driver-info area to 4 B and turn on APP_PHYSTS so RX carries the PHY status; sniffer/PLCP off.
     * Then the RCR cache-sync read (rtw_halmac_config_rx_info's HW_VAR_RCR get [SRC] hal_halmac.c). */
    fun configRxInfo(t: Rtl8821cuTransport) {
        t.write8(REG_RX_DRVINFO_SZ, 4)                          // drv_info_size (PHY_STATUS)
        val v = t.read8(REG_TRXFF_BNDY + 1)
        t.write8(REG_TRXFF_BNDY + 1, (v and 0xF0) or 0x0F)       // rxdesc len=0 workaround
        t.write32(REG_RCR, t.read32(REG_RCR) or BIT_APP_PHYSTS)
        t.write32(
            REG_WMAC_OPTION_FUNCTION + 4,
            t.read32(REG_WMAC_OPTION_FUNCTION + 4) and ((1 shl 8) or (1 shl 9)).inv()
        )
        t.read32(REG_RCR)                                       // HW_VAR_RCR cache sync
    }

    /** cfg_mac_addr_88xx(port 0) [SRC] halmac_cfg_wmac_88xx.c — program the interface MAC into
     * REG_MACID: the low 4 bytes as a dword, the high 2 as a word (`rtw_hal_iface_init` ->
     * HW_VAR_MAC_ADDR -> rtw_halmac_set_mac_address). */
    fun setMacAddr(t: Rtl8821cuTransport, mac6: ByteArray) {
        val low = (mac6[0].toInt() and 0xFF) or
            ((mac6[1].toInt() and 0xFF) shl 8) or
            ((mac6[2].toInt() and 0xFF) shl 16) or
            ((mac6[3].toInt() and 0xFF) shl 24)
        t.write32(REG_MACID, low)
        val high = (mac6[4].toInt() and 0xFF) or ((mac6[5].toInt() and 0xFF) shl 8)
        t.write16(REG_MACID + 4, high)
    }

    private const val BCN_PORT_EN = (1 shl 2) or (1 shl 3) or (1 shl 4)   // EN_RXBCN_RPT | EN_BCN_FUNCTION | DIS_TSF_UDT

    /** hw_var_hw_port_cfg(enable) [SRC] rtl8821c_ops.c -> hw_bcn_ctrl_add(port 0): BCN_CTRL |=
     * EN_P0_RXBCN_RPT | DIS_TSF_UDT | EN_BCN_FUNCTION. (`rtw_hal_hw_port_enable`, iface-init tail.) */
    fun hwPortEnable(t: Rtl8821cuTransport) {
        t.write8(REG_BCN_CTRL, t.read8(REG_BCN_CTRL) or BCN_PORT_EN)
    }

    /** HW_VAR_ENABLE_RX_BAR(TRUE) [SRC] hal_com.c:13475 — accept BlockAckReq control frames
     * (RXFLTMAP1 |= BIT8). `init_hw_mlme_ext` sets this before the first channel set. */
    fun enableRxBar(t: Rtl8821cuTransport) {
        t.write16(REG_RXFLTMAP1, t.read16(REG_RXFLTMAP1) or (1 shl 8))
    }

    // --- opmode / monitor-mode entry (the airmon vif setopmode after the channel tune) ---
    private const val REG_MSR = 0x0102               // net-type (REG_CR+2); port 0 = bits [1:0]
    private const val HW_STATE_NOLINK = 0
    private const val HW_STATE_STATION = 2
    private const val TBTT_HOLD_STOP_BCN = 0x64
    private const val MONITOR_RCR = 0x90000001.toInt()   // AAP | APP_PHYSTS | APP_FCS [SRC] rtl8821c_ops.c:893
    private const val BIT_DIS_TSF_UDT = 1 shl 4          // BCN_CTRL DIS_TSF_UDT [SRC] hal_com_reg.h:1548
    private const val BIT_EN_BCN_FUNCTION = 1 shl 3

    /** Set_MSR -> HW_VAR_MEDIA_STATUS [SRC] rtw_wlan_util.c — the port-0 net-type into MSR
     * (0x0102[1:0]). */
    private fun setMsr(t: Rtl8821cuTransport, netType: Int) {
        t.write8(REG_MSR, (t.read8(REG_MSR) and (0x3).inv()) or (netType and 0x3))
    }

    /** StopTxBeacon [SRC] hal_com.c — pause beacon TX (FWHW_TXQ_CTRL+2[6]=0) and load the
     * stop-beacon TBTT-prohibit hold time (0x540[19:8] = 0x64). */
    private fun stopTxBeacon(t: Rtl8821cuTransport) {
        t.write8(REG_FWHW_TXQ_CTRL + 2, t.read8(REG_FWHW_TXQ_CTRL + 2) and (1 shl 6).inv())
        t.write8(REG_TBTT_PROHIBIT + 1, TBTT_HOLD_STOP_BCN and 0xFF)
        t.write8(
            REG_TBTT_PROHIBIT + 2,
            (t.read8(REG_TBTT_PROHIBIT + 2) and 0xF0) or (TBTT_HOLD_STOP_BCN ushr 8)
        )
    }

    /** hw_var_set_opmode(STATION) [SRC] rtl8821c_ops.c:1002 (non-monitor path) — re-program the
     * MAC, disable TSF update (BCN_CTRL[DIS_TSF_UDT], already set so no write), net-type STATION,
     * stop beacon TX, then BCN_CTRL = EN_BCN_FUNCTION | DIS_TSF_UDT. */
    fun setOpmodeStation(t: Rtl8821cuTransport, mac6: ByteArray) {
        setMacAddr(t, mac6)
        // rtw_iface_disable_tsf_update -> rtw_hal_set_tsf_update(0) [SRC] hal_com.c:3340-3367
        val val8 = t.read8(REG_BCN_CTRL)
        if ((val8 and BIT_DIS_TSF_UDT) == 0) {
            t.write8(REG_BCN_CTRL, val8 or BIT_DIS_TSF_UDT)
        }
        setMsr(t, HW_STATE_STATION)
        stopTxBeacon(t)
        t.write8(REG_BCN_CTRL, BIT_EN_BCN_FUNCTION or BIT_DIS_TSF_UDT)
    }

    /** cfg_drv_info_8821c(PHY_SNIFFER) [SRC] halmac_cfg_wmac_8821c.c:57 — 5-byte drv-info,
     * APP_PHYSTS on (RCR), sniffer-info on (0x7d4[9]), the rxdesc-len-0 workaround (0x115), then the
     * HW_VAR_RCR cache-sync read. */
    private fun configRxInfoSniffer(t: Rtl8821cuTransport) {
        t.write8(REG_RX_DRVINFO_SZ, 5)
        t.write8(REG_TRXFF_BNDY + 1, (t.read8(REG_TRXFF_BNDY + 1) and 0xF0) or 0x0F)
        t.write32(REG_RCR, t.read32(REG_RCR) or BIT_APP_PHYSTS)
        t.write32(
            REG_WMAC_OPTION_FUNCTION + 4,
            (t.read32(REG_WMAC_OPTION_FUNCTION + 4) and ((1 shl 8) or (1 shl 9)).inv()) or (1 shl 9)
        )
        t.read32(REG_RCR)
    }

    /** hw_var_set_opmode(MONITOR) [SRC] rtl8821c_ops.c:1035 -> Set_MSR(NOLINK) + hw_var_set_monitor:
     * promiscuous RCR (AAP|APP_PHYSTS|APP_FCS), sniffer drv-info, RX_DRVINFO_SZ|0x80, and all-open
     * RXFLTMAP except ACKs (wifit3: off until _enable_rx_acks) — the airmon monitor RX-enable. */
    fun setOpmodeMonitor(t: Rtl8821cuTransport) {
        setMsr(t, HW_STATE_NOLINK)
        t.read32(REG_RCR)                                       // mon->rcr backup
        t.write32(REG_RCR, MONITOR_RCR)
        configRxInfoSniffer(t)
        t.write8(REG_RX_DRVINFO_SZ, t.read8(REG_RX_DRVINFO_SZ) or 0x80)
        for (r in intArrayOf(REG_RXFLTMAP0, REG_RXFLTMAP1, REG_RXFLTMAP2)) {  // back up all three first
            t.read16(r)
        }
        t.write16(REG_RXFLTMAP0, 0xFFFF)                            // then open all
        t.write16(REG_RXFLTMAP1, 0xFFFF and BIT_CTRLFLT13EN.inv())
        t.write16(REG_RXFLTMAP2, 0xFFFF)
    }

    // RXDMA burst [SRC] halmac_usb_88xx.c:20 enum + halmac_bit2.h
    private const val BIT_DMA_MODE = 1 shl 1
    private const val BURST_CNT_SHIFT = 2
    private const val BURST_SIZE_SHIFT = 4
    private const val USB_BURST_3_0 = 0
    private const val USB_BURST_2_0_HS = 1
    private const val USB_BURST_2_0_FS = 2
    private const val BIT_DROP_DATA_EN = 1 shl 9

    /** init_usb_cfg_88xx [SRC] halmac_usb_88xx.c:39 — the USB RXDMA burst mode/size (from the link
     * speed: USB3 via SYS_CFG2+3==0x20, else USB2 HS/FS via USBSTAT) and the TXDMA drop-on-overflow
     * enable. Run from `_halmac_init_hal` after `rtw_hal_init_phy`. */
    fun initInterfaceCfg(t: Rtl8821cuTransport) {
        var value8 = BIT_DMA_MODE or (0x3 shl BURST_CNT_SHIFT)
        if (t.read8(REG_SYS_CFG2 + 3) == 0x20) {
            value8 = value8 or (USB_BURST_3_0 shl BURST_SIZE_SHIFT)
        } else if ((t.read8(REG_USB_USBSTAT) and 0x3) == 0x1) {
            value8 = value8 or (USB_BURST_2_0_HS shl BURST_SIZE_SHIFT)
        } else {
            value8 = value8 or (USB_BURST_2_0_FS shl BURST_SIZE_SHIFT)
        }
        t.write8(REG_RXDMA_MODE, value8)
        t.write16(REG_TXDMA_OFFSET_CHK, t.read16(REG_TXDMA_OFFSET_CHK) or BIT_DROP_DATA_EN)
    }

    // --- hal_init_misc bits [SRC] halmac_bit_8821c.h -----------------------------
    private const val BIT_SECCAM_POLLING = 1 shl 31      // :15050
    private const val BIT_SECCAM_CLR = 1 shl 30          // :15051
    private const val BIT_APP_FCS = 1 shl 31             // RCR :14151
    private const val BIT_AICV = 1 shl 9                 // RCR :14171
    private const val BIT_ACRC32 = 1 shl 8               // RCR :14172
    private const val BIT_APWRMGT = 1 shl 5              // RCR :14175
    private const val BIT_MGNT_XMIT_ACK = 1 shl 12       // FWHW_TXQ_CTRL — ack for xmit mgmt frames
    private const val BIT_MAC_SEC_EN = 1 shl 9           // CR :18758
    private const val CHK_TSF_EN_CBSSID = 0x03           // BIT_CHK_TSF_EN | BIT_CHK_TSF_CBSSID :15374-15375
    private const val DRV_INFO_SZ = 4                    // config_rx_info set DRV_INFO_PHY_STATUS (= 4 B, nonzero)
    const val REG_PAD_CTRL1 = 0x0064                     // [SRC] halmac_reg_8821c.h:48 REG_PAD_CTRL1_8821C

    /** rtl8821c_hal_init_misc [SRC] rtl8821c_halinit.c:203 — the driver-level post-hal_init setup
     * `airmon-ng` reaches: clear the security CAM, open the RX filter maps (accept all mgmt + all
     * data, ps-poll-only ctrl), sync RCR (drop CRC/ICV/PWRMGT err frames, keep PHY-status), enable
     * the mgmt-xmit ack + MAC security engine, disable BAR, and turn the RX-TSF address filter on.
     * An rfe_type-2 ("1212") board also takes a PAD_CTRL1 5G-RX fix [SRC] :257 — gated on the
     * runtime EFUSE rfe (raw 0xCA), so the pcap card (rfe 0x22) skips it byte-identically. */
    fun halInitMisc(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo) {
        t.write32(REG_CAMCMD, BIT_SECCAM_POLLING or BIT_SECCAM_CLR)     // invalidate_cam_all
        t.write16(REG_RXFLTMAP1, 0x0400)                                // ps-poll only, ctrl off
        t.write16(REG_RXFLTMAP2, 0xFFFF)                                // all data
        t.write16(REG_RXFLTMAP0, 0xFFFF)                                // all mgmt
        var rcr = t.read32(REG_RCR)
        rcr = rcr and (BIT_AICV or BIT_ACRC32 or BIT_APP_FCS or BIT_APWRMGT).inv()
        if (DRV_INFO_SZ != 0) {
            rcr = rcr or BIT_APP_PHYSTS
        }
        t.write32(REG_RCR, rcr)
        t.write32(REG_FWHW_TXQ_CTRL, t.read32(REG_FWHW_TXQ_CTRL) or BIT_MGNT_XMIT_ACK)
        t.write32(REG_BAR_MODE_CTRL, 0x01FFFF or (t.read8(REG_RA_TRY_RATE_AGG_LMT) shl 24))
        t.write8(REG_MISC_CTRL, 0x03)                                   // disable secondary CCA 20/40M
        t.write16(REG_CR, t.read16(REG_CR) or BIT_MAC_SEC_EN)
        t.write8(REG_NAN_RX_TSF_FILTER, CHK_TSF_EN_CBSSID)
        if (info.rfeType == 2) {                                        // "1212 module" 5G-RX fix [SRC] :257
            t.write8(REG_PAD_CTRL1 + 3, 0x36)
        }
    }

    // --- rtl8821c_phy_bf_init [SRC] rtl8821c_phy.c (CONFIG_BEAMFORMING) ----------
    const val REG_MU_TX_CTL = 0x14C0
    const val REG_MU_BF_OPTION = 0x167C
    const val REG_WMAC_MU_BF_CTL = 0x1680
    const val REG_TXBF_CTRL = 0x042C
    const val REG_NDPA_OPT_CTRL = 0x045F
    const val REG_STA2_CSI_RATE = 0x06DF          // STA2 CSI rate (fixed 6M)
    const val REG_BF_GROUPING = 0x1C94
    private const val BIT_MU_P1_WAIT_STATE_EN = 1 shl 16  // [SRC] halmac_bit_8821c.h:11806
    private const val MU_RL_SHIFT = 12
    private const val MU_RL_MASK = 0xF                   // :11808-11809 BIT_*_R_MU_RL
    private const val BIT_EN_MU_MIMO = 1 shl 7           // :11833
    private const val MU_TABLE_VALID_MASK = 0x3F         // :11837 (shift 0)
    private const val TXMU_ACKPOLICY_SHIFT = 4           // :16609 BIT_*_WMAC_TXMU_ACKPOLICY
    private const val BIT_TXMU_ACKPOLICY_EN = 1 shl 6    // :16607
    private const val BIT_USE_NDPA_PARAMETER = 1 shl 30  // :9233 (REG_TXBF_CTRL+3 byte = BIT(30) >> 24)

    /** rtl8821c_phy_bf_init [SRC] rtl8821c_phy.c — MU-MIMO / TX-beamforming defaults, the first
     * `rtl8821c_hal_init` step after `phy_init_haldm`: set MU retry-limit 0xA + P1-wait-state, clear
     * EN_MU_MIMO until sounding + the MU-STA-valid table, default the MU ack-policy, take NDPA
     * rate/BW from 0x45F (OFDM-6M/BW20), fix STA2 CSI rate at 6M, and load the grouping bitmap. */
    fun phyBfInit(t: Rtl8821cuTransport) {
        var v32 = t.read32(REG_MU_TX_CTL) or BIT_MU_P1_WAIT_STATE_EN
        v32 = (v32 and (MU_RL_MASK shl MU_RL_SHIFT).inv()) or (0xA shl MU_RL_SHIFT)
        v32 = v32 and BIT_EN_MU_MIMO.inv()
        v32 = v32 and MU_TABLE_VALID_MASK.inv()
        t.write32(REG_MU_TX_CTL, v32)
        t.write8(REG_MU_BF_OPTION, (3 shl TXMU_ACKPOLICY_SHIFT) or BIT_TXMU_ACKPOLICY_EN)
        t.write16(REG_WMAC_MU_BF_CTL, 0)
        t.write8(REG_TXBF_CTRL + 3, t.read8(REG_TXBF_CTRL + 3) or (BIT_USE_NDPA_PARAMETER ushr 24))
        t.write8(REG_NDPA_OPT_CTRL, 0x10)                    // Rate=OFDM_6M, BW20
        t.write8(REG_STA2_CSI_RATE, (t.read8(REG_STA2_CSI_RATE) and 0xC0) or 0x4)
        t.write32(REG_BF_GROUPING, 0xAFFFAFFF.toInt())
    }
}
