package li.power.app.wifitandroid.chips.rtl8821cu

import android.util.Log

/**
 * RTL8821CU (8821cu_dkms) RX path — bulk-IN buffer decode, port of wifit3
 * `chips/rtl8821cu_dkms/rx.py`.
 *
 * [SRC] hal/rtl8821c/rtl8821c_rxdesc.c `rtl8821c_query_rx_desc_status` + the USB
 * `recvbuf2recvframe` [SRC] os_dep/linux/usb_ops_linux.c. One bulk-IN transfer carries several
 * USB-aggregated RX packets, each:
 *
 *     [ 24 B rx_pkt_desc ][ drvinfo_sz PHY-status ][ shift_sz pad ][ pkt_len MPDU ]
 *
 * rounded up to an 8-byte boundary. The monitor RCR is 0x90000001 (RCR_APP_FCS = BIT31 set), so
 * the HW appends the 4-byte FCS; it is stripped here before the frame is yielded, so every
 * driver delivers FCS-stripped frames (frame_end == MPDU_end).
 *
 * The rx_pkt_desc dword layout is the HALMAC NIC format ([SRC] rtl8821c_rxdesc2attribute
 * rtl8821c_ops.c). RSSI comes from the PHY-status report, which on 8821C is the PHYDM Jaguar-2
 * `phy_sts_rpt_jgr2_type0/1` — 8821C is PHYSTS_2ND_TYPE_IC, parsed by `phydm_rx_physts_2nd_type`
 * ([SRC] phydm_phystatus.c), NOT the Jaguar-1 `phy_status_rpt_8812`. CCK vs OFDM is the report's
 * page nibble (byte 0), not the data rate. A C2H packet goes to `c2h_pre_handler_rtl8821c`; a
 * crc/icv-error packet ends the walk.
 */
object Rtl8821cuRx {
    private const val TAG = "Rtl8821cuRx"

    const val RXDESC_SIZE = 24            // [SRC] rtw_recv.h RXDESC_SIZE (6 dwords)
    const val FCS_LEN = 4                 // IEEE80211_FCS_LEN
    const val MAX_FRAMES = 32             // per-call cap on the returned frame list
    private const val RSSI_UNKNOWN = 0

    // enum _RX_PACKET_TYPE [SRC] rtw_recv.h:635-641
    const val NORMAL_RX = 0
    const val C2H_PACKET = 4

    /** rx_pkt_desc fields ([SRC] rtl8821c_rxdesc2attribute rtl8821c_ops.c:3425-3460). */
    data class RxDesc(
        val pktLen: Int,            // MPDU length incl. the HW-appended FCS
        val pktRptType: Int,        // NORMAL_RX or C2H_PACKET
        val crcErr: Boolean,
        val icvErr: Boolean,
        val drvinfoSz: Int,         // PHY-status size in bytes (desc nibble * 8)
        val shiftSz: Int,
        val physt: Boolean,         // PHY-status present (drvinfo carries RSSI)
        val dataRate: Int           // DESC rate index (<= 3 => CCK)
    )

    // CCK old-AGC LNA gain by 4-bit LNA index. [SRC] phydm_cck_rssi_8821c
    // phydm_hal_api8821c.c:47-55. The card's default_rf_set picks the table: BTG (report_type 1)
    // -> the 16-entry table_1; WLG/WLA (report_type 0) -> the 8-entry table_0
    // [SRC] phydm_cck_lna_bit_num_chk phydm.c:178-185. The rfe-0x22 reference is BTG -> table_1.
    // The LNA index is 4-bit for both; table_0 has 8 entries, and an index > 7 reads past it
    // (python IndexError, here ArrayIndexOutOfBoundsException).
    val CCK_LNA_GAIN_TABLE_1: IntArray =
        intArrayOf(10, 6, 2, -2, -6, -10, -14, -17, -20, -24, -28, -31, -34, -37, -40, -44)
    val CCK_LNA_GAIN_TABLE_0: IntArray = intArrayOf(22, 8, -6, -22, -31, -40, -46, -52)

    // C2H IDs [SRC] hal_com_c2h.h:50-81, halmac_original_c2h_nic.h:21
    const val CMD_ID_C2H_SND_TXBF = 0x02
    const val C2H_FW_SCAN_COMPLETE = 0x07
    const val C2H_IQK_FINISH = 0x11
    const val C2H_MAC_HIDDEN_RPT = 0x19
    const val C2H_MAC_HIDDEN_RPT_2 = 0x1A
    const val C2H_BCN_EARLY_RPT = 0x1E
    const val C2H_DEFEATURE_DBG = 0x22
    const val MAC_HIDDEN_RPT_LEN = 8
    const val MAC_HIDDEN_RPT_2_LEN = 5
    const val DEFEATURE_DBG_LEN = 1

    // 0xFF sub-command IDs [SRC] halmac_fw_offload_c2h_nic.h:18-64
    const val C2H_SUB_CMD_ID_C2H_DBG = 0x00
    const val C2H_SUB_CMD_ID_H2C_ACK_HDR = 0x01
    const val C2H_SUB_CMD_ID_SCAN_STATUS_RPT = 0x03
    const val C2H_SUB_CMD_ID_PSD_DATA = 0x04
    const val C2H_SUB_CMD_ID_EFUSE_DATA = 0x05
    const val C2H_SUB_CMD_ID_C2H_PKT_FTM_DBG = 0x07
    const val C2H_SUB_CMD_ID_C2H_PKT_FTM_2_DBG = 0x08
    const val C2H_SUB_CMD_ID_C2H_PKT_FTM_3_DBG = 0x09
    const val C2H_SUB_CMD_ID_C2H_PKT_FTM_4_DBG = 0x0A
    const val C2H_SUB_CMD_ID_FTMACKRPT_HDL_DBG = 0x0B
    const val C2H_SUB_CMD_ID_FTMC2H_RPT = 0x0C
    const val C2H_SUB_CMD_ID_DRVFTMC2H_RPT = 0x0D
    const val C2H_SUB_CMD_ID_C2H_PKT_FTM_5_DBG = 0x0E
    const val C2H_SUB_CMD_ID_CCX_RPT = 0x0F
    const val C2H_SUB_CMD_ID_C2H_PKT_NAN_RPT = 0x10
    const val C2H_SUB_CMD_ID_C2H_PKT_ATM_RPT = 0x11
    const val C2H_SUB_CMD_ID_C2H_PKT_SCC_CSA_RPT = 0x1A
    const val C2H_SUB_CMD_ID_C2H_PKT_FW_STATUS_NOTIFY = 0x1B
    const val C2H_SUB_CMD_ID_C2H_PKT_FTMSESSION_END = 0x1C
    const val C2H_SUB_CMD_ID_C2H_PKT_DETECT_THERMAL = 0x1D
    const val C2H_SUB_CMD_ID_FW_FWCTRL_RPT = 0x1F
    const val C2H_SUB_CMD_ID_SCAN_CH_NOTIFY = 0x22
    const val C2H_SUB_CMD_ID_FW_TBTT_RPT = 0x23
    const val C2H_SUB_CMD_ID_BCN_OFFLOAD = 0x24
    const val C2H_SUB_CMD_ID_DPK_DATA = 0x25
    const val C2H_SUB_CMD_ID_FW_DBG_MSG = 0xFF
    const val C2H_DBG_HDR_LEN = 4                 // [SRC] halmac_fw_info.h:48-49
    const val C2H_DBG_CONTENT_MAX_LENGTH = 228
    const val HALMAC_RET_SUCCESS = 0x00           // [SRC] halmac_type.h:433,509
    const val HALMAC_RET_C2H_NOT_HANDLED = 0x4C

    // enum phydm_c2h_id [SRC] phydm_interface.h:56-68
    const val PHYDM_C2H_DBG = 0
    const val PHYDM_C2H_RA_RPT = 12
    const val PHYDM_C2H_RA_PARA_RPT = 14
    const val PHYDM_C2H_IQK_FINISH = 17
    const val PHYDM_C2H_CLM_MONITOR = 0x2A
    const val PHYDM_C2H_DBG_CODE = 0xFE
    const val PHYDM_C2H_EXTEND = 0xFF

    /** Sub-commands parse_c2h_pkt_88xx accepts and drops (halmac offload commands wifit3 never
     * sends; each C handler drops them on its seq/proc_status check). */
    private val SUB_CMD_HANDLED = setOf(
        C2H_SUB_CMD_ID_H2C_ACK_HDR, C2H_SUB_CMD_ID_SCAN_STATUS_RPT, C2H_SUB_CMD_ID_PSD_DATA,
        C2H_SUB_CMD_ID_EFUSE_DATA, C2H_SUB_CMD_ID_SCAN_CH_NOTIFY, C2H_SUB_CMD_ID_DPK_DATA
    )

    /** Sub-commands rtw_halmac_c2h_handle filters out before halmac ever sees them. */
    private val SUB_CMD_UNHANDLED = setOf(
        C2H_SUB_CMD_ID_C2H_PKT_FTM_DBG, C2H_SUB_CMD_ID_C2H_PKT_FTM_2_DBG,
        C2H_SUB_CMD_ID_C2H_PKT_FTM_3_DBG, C2H_SUB_CMD_ID_C2H_PKT_FTM_4_DBG,
        C2H_SUB_CMD_ID_FTMACKRPT_HDL_DBG, C2H_SUB_CMD_ID_FTMC2H_RPT,
        C2H_SUB_CMD_ID_DRVFTMC2H_RPT, C2H_SUB_CMD_ID_C2H_PKT_FTM_5_DBG,
        C2H_SUB_CMD_ID_CCX_RPT, C2H_SUB_CMD_ID_C2H_PKT_NAN_RPT,
        C2H_SUB_CMD_ID_C2H_PKT_ATM_RPT, C2H_SUB_CMD_ID_C2H_PKT_SCC_CSA_RPT,
        C2H_SUB_CMD_ID_C2H_PKT_FW_STATUS_NOTIFY, C2H_SUB_CMD_ID_C2H_PKT_FTMSESSION_END,
        C2H_SUB_CMD_ID_C2H_PKT_DETECT_THERMAL, C2H_SUB_CMD_ID_FW_FWCTRL_RPT,
        C2H_SUB_CMD_ID_SCAN_CH_NOTIFY, C2H_SUB_CMD_ID_FW_TBTT_RPT,
        C2H_SUB_CMD_ID_BCN_OFFLOAD, C2H_SUB_CMD_ID_FW_DBG_MSG
    )

    private val PHYDM_C2H_IDS = setOf(
        PHYDM_C2H_DBG, PHYDM_C2H_RA_RPT, PHYDM_C2H_RA_PARA_RPT, PHYDM_C2H_IQK_FINISH,
        PHYDM_C2H_CLM_MONITOR, PHYDM_C2H_DBG_CODE, PHYDM_C2H_EXTEND
    )

    // --- little helpers -----------------------------------------------------

    /** Python `int.from_bytes(b[off:off+4], "little")`: a short slice reads as 0. */
    private fun le32(b: ByteArray, off: Int): Int {
        var v = 0
        for (i in 0 until 4) {
            val idx = off + i
            if (idx in b.indices) v = v or ((b[idx].toInt() and 0xFF) shl (8 * i))
        }
        return v
    }

    /** Python `b[idx]` for bytes: unsigned, 0 past the end instead of IndexError. */
    private fun u8(b: ByteArray, idx: Int): Int = if (idx in b.indices) b[idx].toInt() and 0xFF else 0

    /** Python `b[from:to]`: truncates instead of throwing on an out-of-range end. */
    private fun slice(b: ByteArray, from: Int, to: Int): ByteArray {
        val start = if (from < 0) 0 else from
        val end = if (to > b.size) b.size else to
        if (start >= end) return ByteArray(0)
        return b.copyOfRange(start, end)
    }

    private fun rnd8(x: Int): Int = (x + 7) and (-8)

    private fun hexDump(b: ByteArray): String = b.joinToString(" ") { "%02x".format(it.toInt() and 0xFF) }

    // --- rx_pkt_desc --------------------------------------------------------

    /** rtl8821c_rxdesc2attribute rtl8821c_ops.c:3425-3460. dword0: pkt_len[13:0], crc[14],
     * icv[15], drvinfo_sz[19:16], shift[25:24], physt[26]; dword2: c2h[28]; dword3:
     * rx_rate[6:0]. */
    fun queryRxDesc(desc: ByteArray): RxDesc {
        val dw0 = le32(desc, 0)
        val dw2 = le32(desc, 8)
        val dw3 = le32(desc, 12)
        val pktLen = dw0 and 0x3FFF
        val pktRptType = if (((dw2 ushr 28) and 1) != 0) C2H_PACKET else NORMAL_RX
        if (pktRptType != NORMAL_RX) {
            return RxDesc(
                pktLen = pktLen, pktRptType = pktRptType, crcErr = false, icvErr = false,
                drvinfoSz = 0, shiftSz = 0, physt = false, dataRate = 0
            )
        }
        return RxDesc(
            pktLen = pktLen,
            pktRptType = pktRptType,
            crcErr = ((dw0 ushr 14) and 1) != 0,
            icvErr = ((dw0 ushr 15) and 1) != 0,
            drvinfoSz = ((dw0 ushr 16) and 0xF) * 8,
            shiftSz = (dw0 ushr 24) and 0x3,
            physt = ((dw0 ushr 26) and 1) != 0,
            dataRate = dw3 and 0x7F
        )
    }

    // --- RSSI ---------------------------------------------------------------

    /** CCK signal power (dBm) for the old-AGC path: LNA gain minus the 5-bit VGA back-off. The
     * LNA-gain table is selected by cck_agc_report_type (1 -> BTG table_1, 0 -> table_0).
     * [SRC] phydm_cck_rssi_8821c phydm_hal_api8821c.c:42-60. */
    private fun cckRssi(lnaIdx: Int, vgaIdx: Int, reportType: Int): Int {
        val table = if (reportType != 0) CCK_LNA_GAIN_TABLE_1 else CCK_LNA_GAIN_TABLE_0
        return table[lnaIdx] - 2 * vgaIdx
    }

    /** Per-frame RSSI (dBm) from the PHYDM Jaguar-2 PHY-status report. The page nibble (byte 0)
     * picks the struct: page 0 = CCK (`phy_sts_rpt_jgr2_type0`), page 1/2 = OFDM/HT/VHT
     * (`phy_sts_rpt_jgr2_type1/2`); page >= 3 parses nothing and keeps phydm_reset_phy_info's
     * -110. [SRC] phydm_rx_physts_2nd_type phydm_phystatus.c:3075-3095, phydm_reset_phy_info :209.
     *
     * OFDM is per-path `pwdb[0]` (path A, byte 1) - 110. CCK with the new CCK-AGC latch
     * (0xa9c[17]) is `pwdb` (byte 1) - 100; otherwise the old-AGC 4-bit LNA (byte 13[7:5] | byte
     * 14[7]) + 5-bit VGA (byte 13[4:0]). This 1T1R card reads `cckNewAgc` false, so CCK takes the
     * LNA/VGA path. */
    fun decodeRssi(phyStatus: ByteArray, cckNewAgc: Boolean, cckReportType: Int = 1): Int {
        if (phyStatus.size < 2) return RSSI_UNKNOWN
        val page = phyStatus[0].toInt() and 0xF
        if (page == 0) {
            if (cckNewAgc) return u8(phyStatus, 1) - 100
            if (phyStatus.size < 15) return RSSI_UNKNOWN
            val b13 = u8(phyStatus, 13)
            val b14 = u8(phyStatus, 14)
            val vgaIdx = b13 and 0x1F
            val lnaIdx = ((b14 ushr 7) shl 3) or (b13 ushr 5)   // 4-bit LNA = lna_h<<3 | lna_l
            return cckRssi(lnaIdx, vgaIdx, cckReportType)
        }
        if (page == 1 || page == 2) return u8(phyStatus, 1) - 110
        return -110
    }

    // --- C2H ----------------------------------------------------------------

    /** halmac_common_88xx.c:779-840: print each FW debug message as "[RTKFW, SEQ=%d]: %s".
     * next_msg and msg_len are u8 in the C and wrap the same way here. */
    fun getC2hDbg88xx(buf: ByteArray, size: Int): Int {
        val contentLen = u8(buf, 3)                    // C2H_HDR_GET_LEN
        if (contentLen > C2H_DBG_CONTENT_MAX_LENGTH) {
            Log.e(TAG, "[HALMAC][ERR]c2h size > max len!")
            return HALMAC_RET_C2H_NOT_HANDLED
        }
        var nextMsg = 0
        for (i in 0 until contentLen) {
            if (u8(buf, C2H_DBG_HDR_LEN + i) == '\n'.code) {
                val next = u8(buf, C2H_DBG_HDR_LEN + i + 1)
                if (next == 0x00 || next == 0xFF) {
                    nextMsg = (C2H_DBG_HDR_LEN + i + 1) and 0xFF
                    break
                }
            }
        }
        var msgLen = (nextMsg - C2H_DBG_HDR_LEN) and 0xFF
        var c2hBuf = slice(buf, C2H_DBG_HDR_LEN, C2H_DBG_HDR_LEN + msgLen)
        var seqNum = u8(c2hBuf, 0)
        Log.i(TAG, "[HALMAC][RTKFW, SEQ=$seqNum]: ${dbgMessage(c2hBuf, msgLen)}")
        while (u8(buf, nextMsg) != 0) {
            val curMsg = nextMsg
            msgLen = (u8(buf, curMsg + 3) - 1) and 0xFF
            nextMsg = (nextMsg + C2H_DBG_HDR_LEN + msgLen) and 0xFF
            c2hBuf = slice(buf, curMsg + C2H_DBG_HDR_LEN, curMsg + C2H_DBG_HDR_LEN + msgLen)
            seqNum = u8(c2hBuf, 0)
            Log.i(TAG, "[HALMAC][RTKFW, SEQ=$seqNum]: ${dbgMessage(c2hBuf, msgLen)}")
        }
        return HALMAC_RET_SUCCESS
    }

    /** `c2h_buf[1:msg_len - 1].split(b"\0", 1)[0].decode("latin-1")`. */
    private fun dbgMessage(c2hBuf: ByteArray, msgLen: Int): String {
        val end = minOf(msgLen - 1, c2hBuf.size)
        if (1 >= end) return ""
        var nul = end
        for (i in 1 until end) {
            if (c2hBuf[i].toInt() == 0) {
                nul = i
                break
            }
        }
        return String(c2hBuf, 1, nul - 1, Charsets.ISO_8859_1)
    }

    /** halmac_common_88xx.c:727-776, reached through get_c2h_info_88xx (:709-724) whose
     * GET_RX_DESC_C2H check is always 1 here. H2C-ack, scan, PSD, EFUSE and DPK data feed halmac
     * offload commands wifit3 never sends; each C handler drops them on its seq/proc_status
     * check. */
    fun parseC2hPkt88xx(buf: ByteArray, size: Int): Int {
        val c2hPkt = slice(buf, RXDESC_SIZE, buf.size)
        val c2hSize = size - RXDESC_SIZE
        if (c2hPkt.isEmpty()) return HALMAC_RET_C2H_NOT_HANDLED
        val cmdId = u8(c2hPkt, 0)
        if (cmdId != 0xFF) return HALMAC_RET_C2H_NOT_HANDLED
        val subCmdId = u8(c2hPkt, 2)
        if (subCmdId == C2H_SUB_CMD_ID_C2H_DBG) return getC2hDbg88xx(c2hPkt, c2hSize)
        if (subCmdId in SUB_CMD_HANDLED) return HALMAC_RET_SUCCESS
        Log.w(TAG, "[HALMAC][WARN]Sub cmd id!!")
        return HALMAC_RET_C2H_NOT_HANDLED
    }

    /** hal_halmac.c:4178-4238 with RTW_HALMAC_FILTER_DRV_C2H (:32). */
    fun rtwHalMacC2hHandle(c2h: ByteArray, size: Int): Int {
        val c2hData = slice(c2h, RXDESC_SIZE, c2h.size)
        val sub = u8(c2hData, 2)
        if (sub in SUB_CMD_UNHANDLED) {
            Log.i(TAG, "rtw_halmac_c2h_handle: unhandled C2H, id=0xFF subid=0x%x len=%d".format(sub, u8(c2hData, 3)))
            Log.i(TAG, "C2H: ${hexDump(slice(c2hData, 0, size - RXDESC_SIZE))}")
            return 0
        }
        val status = parseC2hPkt88xx(c2h, size)
        if (status != HALMAC_RET_SUCCESS) {
            Log.e(TAG, "[HALMAC][ERR]Parse c2h pkt")
            return -1
        }
        return 0
    }

    /** phydm_interface.c:1004-1077. The FW trace handlers print only under PHYDM_DBG
     * DBG_FW_TRACE (debug_components 0); RA reports feed RA (none); CLM reports feed
     * CLM_FW_MNTR. */
    fun phydmC2hContentParsing(c2hCmdId: Int, c2hCmdLen: Int, tmpBuf: ByteArray): Boolean {
        if (c2hCmdLen > 12 || c2hCmdLen == 0) {
            Log.d(TAG, "[Warning] Error C2H ID=$c2hCmdId, len=$c2hCmdLen")
            return false
        }
        return c2hCmdId in PHYDM_C2H_IDS
    }

    /** hal_intf.c:1284-1389, CONFIG_RTW_MAC_HIDDEN_RPT on, BT_COEXIST/TDLS/MCC/CUSTOMER_STR/
     * LPS_ACK off. IQK_FINISH completes iqk_sctx, which no monitor tune waits on. The FW sends
     * MAC_HIDDEN_RPT only when asked through REG_C2HEVT_MSG_NORMAL (hal_com.c:1575). */
    fun c2hHandler(id: Int, seq: Int, plen: Int, payload: ByteArray) {
        when {
            id == C2H_FW_SCAN_COMPLETE -> Log.d(TAG, "[C2H], FW Scan Complete")
            id == C2H_IQK_FINISH -> { }
            id == C2H_BCN_EARLY_RPT -> { }
            id == C2H_MAC_HIDDEN_RPT -> {
                if (plen < MAC_HIDDEN_RPT_LEN)
                    Log.w(TAG, "c2h_mac_hidden_rpt_hdl len($plen) < $MAC_HIDDEN_RPT_LEN")
            }
            id == C2H_MAC_HIDDEN_RPT_2 -> {
                if (plen < MAC_HIDDEN_RPT_2_LEN)
                    Log.w(TAG, "c2h_mac_hidden_rpt_2_hdl len($plen) < $MAC_HIDDEN_RPT_2_LEN")
            }
            id == C2H_DEFEATURE_DBG -> {
                if (plen < DEFEATURE_DBG_LEN) {
                    Log.w(TAG, "c2h_defeature_dbg_hdl len($plen) < $DEFEATURE_DBG_LEN")
                } else {
                    for (i in 0 until plen) Log.i(TAG, "c2h_defeature_dbg_hdl: 0x%02X".format(u8(payload, i)))
                }
            }
            !phydmC2hContentParsing(id, plen, payload) -> Log.w(TAG, "c2h_handler: unknown C2H(0x%02x)".format(id))
        }
    }

    /** rtl8821c_cmd.c:371-442. c2h_ccx_rpt's rtw_ack_tx_done only completes a waiter armed by
     * dump_mgntframe_and_wait_ack_timeout (rtw_mlme_ext.c:7869); monitor inject arms none. */
    fun c2hHandlerRtl8821c(pbuf: ByteArray, length: Int) {
        val descSize = RXDESC_SIZE
        if (length < descSize) {
            Log.d(TAG, "c2h_handler_rtl8821c: [ERROR] c2h length($length) is smaller than RXDESC_SIZE($descSize)!!")
            return
        }
        val c2hId = u8(pbuf, descSize)
        val c2hSn = u8(pbuf, descSize + 1)
        val c2hLen = length - descSize - 2
        if (c2hLen < 0) {
            Log.e(TAG, "c2h_handler_rtl8821c: [ERROR] C2H_ID(%02x) C2H_SN(%d) warn c2h_len :%d (length:%d)"
                .format(c2hId, c2hSn, c2hLen, length))
            return
        }
        if (c2hId == CMD_ID_C2H_SND_TXBF) {
            // CMD_ID_C2H_SND_TXBF: nothing to do
        } else if (c2hId == 0xFF) {
            val c2hSubCmdId = u8(pbuf, descSize + 2)
            if (c2hSubCmdId == C2H_SUB_CMD_ID_CCX_RPT) {
                Log.d(TAG, "rtw_ack_tx_done ack_tx not set")
            } else if (c2hSubCmdId == C2H_SUB_CMD_ID_FW_TBTT_RPT) {
                // c2h_tbtt_rpt prints only under DBG_FW_TBTT_RPT
            } else if (rtwHalMacC2hHandle(pbuf, length) == -1) {
                Log.e(TAG, "c2h_handler_rtl8821c C2H, ID=%d, SubID=%d seq=%d len=%d ,HALMAC not to handle"
                    .format(c2hId, c2hSubCmdId, c2hSn, length))
            }
        } else {
            c2hHandler(c2hId, c2hSn, c2hLen and 0xFF, slice(pbuf, descSize + 2, pbuf.size))
        }
    }

    /** rtl8821c_cmd.c:476-497. Both arms end in c2h_handler_rtl8821c: directly, or via
     * rtw_c2h_packet_wk_cmd's cmd thread (rtw_cmd.c:5370 -> hal_com.c:1288); here always
     * inline. */
    fun c2hPreHandlerRtl8821c(pbuf: ByteArray, length: Int) {
        if (length <= 0 || pbuf.isEmpty()) return
        c2hHandlerRtl8821c(pbuf, length and 0xFFFF)
    }

    // --- bulk-IN walk -------------------------------------------------------

    /** recvbuf2recvframe rtl8821cu_recv.c:62-166 — walk the aggregated bulk-IN buffer, returning
     * (frame, rssi_dbm) for each NORMAL_RX MPDU, FCS stripped. A crc/icv error or a malformed
     * length ends the walk; a C2H packet goes to c2hPreHandlerRtl8821c with the rest of the
     * buffer. The PHY-status passed to [decodeRssi] is the `drvinfo_sz` block right after the
     * desc. At most [MAX_FRAMES] frames are collected per call. */
    fun iterFrames(
        buf: ByteArray,
        cckNewAgc: Boolean = false,
        cckReportType: Int = 1
    ): List<Pair<ByteArray, Int>> {
        val out = ArrayList<Pair<ByteArray, Int>>()
        var transferLen = buf.size
        var off = 0
        while (transferLen >= RXDESC_SIZE && out.size < MAX_FRAMES) {
            val d = queryRxDesc(slice(buf, off, off + RXDESC_SIZE))
            if (d.crcErr || d.icvErr) break
            var pktOffset = RXDESC_SIZE + d.drvinfoSz + d.shiftSz + d.pktLen
            if (d.pktLen <= 0 || pktOffset > transferLen) break
            if (d.pktRptType == C2H_PACKET) {
                c2hPreHandlerRtl8821c(slice(buf, off, buf.size), transferLen)
            } else {
                val phyStart = off + RXDESC_SIZE
                val start = phyStart + d.drvinfoSz + d.shiftSz
                val frame = slice(buf, start, start + d.pktLen)
                if (frame.size > FCS_LEN) {
                    val rssi = if (d.physt)
                        decodeRssi(slice(buf, phyStart, phyStart + d.drvinfoSz), cckNewAgc, cckReportType)
                    else RSSI_UNKNOWN
                    out.add(Pair(frame.copyOfRange(0, frame.size - FCS_LEN), rssi))
                }
            }
            pktOffset = rnd8(pktOffset)
            off += pktOffset
            transferLen -= pktOffset
        }
        return out
    }
}
