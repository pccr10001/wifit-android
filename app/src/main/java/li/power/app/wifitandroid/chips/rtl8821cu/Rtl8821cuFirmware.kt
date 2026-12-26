package li.power.app.wifitandroid.chips.rtl8821cu

import android.util.Log
import li.power.app.wifitandroid.chips.common.FirmwareException

/**
 * RTL8821CU firmware download (HALMAC iDDMA path) + FW general-info H2C — port of wifit3
 * `chips/rtl8821cu_dkms/firmware.py`.
 *
 * Reached from the MAC-hidden-rpt readback (the chip-info read powers the chip and pulls FW
 * capability bits, so the cold-boot FW download happens there). `fwDl` powers the chip on again
 * (idempotent), drains the TX FIFO, then `downloadFirmware` pushes the FW blob into the 8051's
 * DMEM/IMEM/EMEM.
 *
 * Mechanism: the FW blob's three sections are each chunked (<= 4096 B); per chunk the host
 * bulk-OUTs a 48-byte TX descriptor + the chunk into TXBUF (rsvd-page path), then the iDDMA
 * engine (REG_DDMA_CH0*) copies TXBUF -> target memory and runs a rolling checksum. End flow sets
 * FW-ready and polls REG_MCUFW_CTRL == 0xC078.
 *
 * Ported from:
 *   [SRC] hal/hal_halmac.c:3964 rtw_halmac_dlfw / :3350 download_fw / :3802 txfifo_wait_empty
 *   [SRC] hal/halmac/halmac_88xx/halmac_fw_88xx.c:115 download_firmware_88xx / :233 start_dlfw_88xx
 *         / :567 dlfw_to_mem_88xx / :720 send_fwpkt_88xx / :754 iddma_dlfw_88xx / :784 iddma_en_88xx
 *         / :647 dlfw_end_flow_88xx / :802 check_fw_chksum_88xx
 *   [SRC] hal/halmac/halmac_88xx/halmac_common_88xx.c:314 dl_rsvd_page_88xx / :3338 ltecoex_reg_read
 *         / :3368 ltecoex_reg_write / :3271 txfifo_is_empty_88xx / :355 wlan_cpu_en_88xx
 *   [SRC] hal/rtl8821c/usb/rtl8821cu_halmac.c:130 usb_write_data (TX-desc build)
 *   [SRC] hal/halmac/halmac_88xx/halmac_8821c/halmac_common_8821c.c:138 fill_txdesc_check_sum
 * Register addrs/bits pasted from halmac_reg2.h / halmac_bit_8821c.h.
 *
 * The FW image (`assets/firmware/rtl8821cu_fw_nic.bin`, wifit3: `assets/rtl8821cu_fw_nic.bin`)
 * is passed in by the caller: an Android process has no `__file__`-relative asset path.
 */
object Rtl8821cuFirmware {
    private const val TAG = "Rtl8821cuFirmware"

    // --- registers [SRC] halmac_reg2.h -------------------------------------
    const val REG_SYS_FUNC_EN = 0x0002
    const val REG_SYS_CLK_CTRL = 0x0008           // :64
    const val REG_RSV_CTRL = 0x001C
    const val REG_MCUFW_CTRL = 0x0080
    const val REG_CR = 0x0100
    const val REG_TXDMA_PQ_MAP = 0x010C           // :844
    const val REG_FIFOPAGE_CTRL_2 = 0x0204        // :1223 (rsvd-page window + bcn-valid at +1)
    const val REG_TXDMA_STATUS = 0x0210           // :1255
    const val REG_TXPKT_EMPTY = 0x041A            // :2580
    const val REG_FWHW_TXQ_CTRL = 0x0420          // :2591
    const val REG_RQPN_CTRL_2 = 0x022C            // :1349
    const val REG_FIFOPAGE_INFO_1 = 0x0230        // :1363
    const val REG_BCN_CTRL = 0x0550               // :3646
    const val REG_CPU_DMEM_CON = 0x1080           // :6204
    const val REG_DDMA_CH0SA = 0x1200             // :6657
    const val REG_DDMA_CH0DA = 0x1204             // :6658
    const val REG_DDMA_CH0CTRL = 0x1208           // :6659
    const val REG_H2CQ_CSR = 0x1330               // :6772
    const val REG_LTECOEX_CTRL = 0x1700           // REG_WL2LTECOEX_INDIRECT_ACCESS_CTRL_V1 :8232
    const val REG_LTECOEX_WDATA = 0x1704          // :8233
    const val REG_LTECOEX_RDATA = 0x1708          // :8234
    // general-info H2C path
    const val REG_PKTBUF_DBG_CTRL = 0x0140        // FIFO page select for dump
    const val REG_HMETFR = 0x01CC                 // H2C box fw-read flags
    const val REG_HMEBOX0 = 0x01D0                // H2C message box 0
    const val REG_HMEBOX_E0 = 0x01F0              // H2C ext message box 0
    const val REG_RCR = 0x0608

    const val QSEL_H2C = 0x13                     // [SRC] halmac_type.h HALMAC_TXDESC_QSEL_H2C_CMD
    const val H2C_PKT_SIZE = 32                   // [SRC] halmac_88xx_cfg.h:32 H2C_PKT_SIZE_88XX
    const val SUB_CMD_GENERAL_INFO = 0x0D         // [SRC] halmac_fw_offload_h2c_nic.h:88
    const val SUB_CMD_PHYDM_INFO = 0x11           // [SRC] halmac_fw_offload_h2c_nic.h:92
    const val HALMAC_RF_1T1R = 4                  // [SRC] halmac_type.h:1080
    const val BB_PATH_A = 1                       // rx/tx ant status for the 1T1R A path

    // --- bits [SRC] halmac_bit_8821c.h ; CR/iDDMA semantics -----------------
    const val BIT_HCI_TXDMA_EN = 1 shl 0
    const val BIT_TXDMA_EN = 1 shl 2
    const val BIT_FW_DW_RDY = 1 shl 14            // :1622
    const val BIT_IMEM_DW_OK = 1 shl 3
    const val BIT_IMEM_CHKSUM_OK = 1 shl 4
    const val BIT_DMEM_DW_OK = 1 shl 5
    const val BIT_DMEM_CHKSUM_OK = 1 shl 6
    const val BIT_DDMACH0_OWN = 1 shl 31
    const val BIT_DDMACH0_CHKSUM_EN = 1 shl 29
    const val BIT_DDMACH0_CHKSUM_STS = 1 shl 27
    const val BIT_DDMACH0_RESET_CHKSUM_STS = 1 shl 25
    const val BIT_DDMACH0_CHKSUM_CONT = 1 shl 24
    const val DDMACH0_DLEN_MASK = 0x3FFFF

    // --- transfer / FW-header constants ------------------------------------
    const val OCPBASE_TXBUF = 0x18780000          // [SRC] halmac_88xx_cfg.h:38
    const val OCPBASE_DMEM = 0x00200000           // [SRC] halmac_88xx_cfg.h:39
    const val TX_DESC_SIZE = 48                   // [SRC] rtw_xmit.h:219 TXDESC_SIZE
    const val PACKET_OFFSET_SZ = 8                // [SRC] rtw_xmit.h:239
    const val DLFW_PKT_SIZE = 4096                // adapter->dlfw_pkt_size for 8821c USB
    const val QSEL_BEACON = 0x10                  // [SRC] halmac_type.h:627 HALMAC_TXDESC_QSEL_BEACON
    const val DMA_MAPPING_HIGH = 3                // [SRC] halmac_type.h HALMAC_DMA_MAPPING_HIGH
    const val CHKSUM_SIZE = 8                     // WLAN_FW_HDR_CHKSUM_SIZE
    const val HDR_SIZE = 64                       // WLAN_FW_HDR_SIZE
    const val HDR_MEM_USAGE = 24
    const val HDR_DMEM_ADDR = 32
    const val HDR_DMEM_SIZE = 36
    const val HDR_IMEM_SIZE = 48
    const val HDR_EMEM_SIZE = 52
    const val HDR_EMEM_ADDR = 56
    const val HDR_IMEM_ADDR = 60

    const val FW_READY = 0xC078                   // REG_MCUFW_CTRL value once the CPU is up
    const val HALMAC_DDMA_POLLING_COUNT = 1000    // [SRC] halmac_fw_88xx.h:23
    const val REG_FW_DBG7 = 0x10FC                // [SRC] halmac_reg2.h:6399
    private val ILLEGAL_KEY_GROUP: Int = 0xFAAAAA00.toInt() // [SRC] halmac_fw_88xx.c:24

    // --- little helpers -----------------------------------------------------
    private fun le32(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or ((b[off + 3].toInt() and 0xFF) shl 24)

    private fun le32u(b: ByteArray, off: Int): Long = le32(b, off).toLong() and 0xFFFFFFFFL

    /** Python `b[from:to]`: truncates instead of throwing on an out-of-range end. */
    private fun slice(b: ByteArray, from: Int, to: Int): ByteArray {
        val end = if (to > b.size) b.size else to
        if (from >= end) return ByteArray(0)
        return b.copyOfRange(from, end)
    }

    /** SET_BITS_TO_LE_4BYTE — set bits [start, start+length) of the LE u32 at buf[off]. */
    private fun setField(buf: ByteArray, off: Int, start: Int, length: Int, value: Int) {
        var word = le32(buf, off)
        val mask = ((1 shl length) - 1) shl start
        word = (word and mask.inv()) or ((value shl start) and mask)
        buf[off] = (word and 0xFF).toByte()
        buf[off + 1] = ((word ushr 8) and 0xFF).toByte()
        buf[off + 2] = ((word ushr 16) and 0xFF).toByte()
        buf[off + 3] = ((word ushr 24) and 0xFF).toByte()
    }

    private fun sleepMs(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) { }
    }

    /** rtw_halmac_txfifo_wait_empty [SRC] hal_halmac.c:3802-3850: txfifo_is_empty_88xx(chk_num=10)
     * every 2 ms until empty or past ``timeoutMs``, then the CONFIG_RTW_DEBUG register dump. */
    private fun txfifoWaitEmpty(t: Rtl8821cuTransport, timeoutMs: Int) {
        var cnt = 0
        val startNs = System.nanoTime()
        while (true) {
            cnt++
            // txfifo_is_empty_88xx [SRC] halmac_common_88xx.c:3271-3289. Python's all() does not
            // short-circuit across the 10 probes, so neither does this loop.
            var empty = true
            for (i in 0 until 10) {
                val probe = t.read8(REG_TXPKT_EMPTY) == 0xFF &&
                    (t.read8(REG_TXPKT_EMPTY + 1) and 0x06) == 0x06
                if (!probe) empty = false
            }
            if (empty) return
            if ((System.nanoTime() - startNs) / 1_000_000.0 > timeoutMs) break
            sleepMs(2)
        }
        for (reg in intArrayOf(0x210, 0x230, 0x234, 0x238, 0x23C, 0x240, 0x418, 0x10FC, 0x10F8, 0x11F4, 0x11F8)) {
            Log.e(TAG, "REG_%X:0x%08x".format(reg, t.read32(reg)))
        }
        throw FirmwareException("rtw_halmac_txfifo_wait_empty: Fail to wait txfifo empty!(cnt=$cnt)")
    }

    /** ltecoex_reg_read_88xx [SRC] common_88xx.c:3338 — wait ready, issue read cmd, take data. */
    private fun ltecoexRead(t: Rtl8821cuTransport, offset: Int): Int {
        var cnt = 10000
        while ((t.read8(REG_LTECOEX_CTRL + 3) and (1 shl 5)) == 0) {
            if (cnt == 0) throw FirmwareException("RTL8821CU: lte ready(R)")
            cnt -= 1
        }
        t.write32(REG_LTECOEX_CTRL, 0x800F0000.toInt() or offset)
        return t.read32(REG_LTECOEX_RDATA)
    }

    /** ltecoex_reg_write_88xx [SRC] common_88xx.c:3368 — wait ready, set data, issue write cmd. */
    private fun ltecoexWrite(t: Rtl8821cuTransport, offset: Int, value: Int) {
        var cnt = 10000
        while ((t.read8(REG_LTECOEX_CTRL + 3) and (1 shl 5)) == 0) {
            if (cnt == 0) throw FirmwareException("RTL8821CU: lte ready(W)")
            cnt -= 1
        }
        t.write32(REG_LTECOEX_WDATA, value)
        t.write32(REG_LTECOEX_CTRL, 0xC00F0000.toInt() or offset)
    }

    /** wlan_cpu_en_88xx [SRC] common_88xx.c:355 — gate the WL CPU IO + clock. Enable toggles
     * RSV_CTRL+1 BIT0 then SYS_FUNC_EN+1 BIT2; disable does the reverse order. */
    private fun wlanCpuEn(t: Rtl8821cuTransport, enable: Boolean) {
        if (enable) {
            t.write8(REG_RSV_CTRL + 1, t.read8(REG_RSV_CTRL + 1) or (1 shl 0))
            t.write8(REG_SYS_FUNC_EN + 1, t.read8(REG_SYS_FUNC_EN + 1) or (1 shl 2))
        } else {
            t.write8(REG_SYS_FUNC_EN + 1, t.read8(REG_SYS_FUNC_EN + 1) and (1 shl 2).inv())
            t.write8(REG_RSV_CTRL + 1, t.read8(REG_RSV_CTRL + 1) and (1 shl 0).inv())
        }
    }

    // --- the rsvd-page TX packet (txdesc + chunk) ---------------------------
    /** usb_write_data [SRC] rtl8821cu_halmac.c:142-182: a zeroed 48-byte TX desc + the chunk with
     * the HW XOR checksum. The BEACON (rsvd-page) path sets OFFSET and the +8 PACKET_OFFSET arm
     * (which fires only when (48+size) aligns to the USB bulk size — not on this card's chunks);
     * the H2C_CMD path sets only TXPKTSIZE + QSEL. */
    private fun buildTxdescPkt(
        t: Rtl8821cuTransport,
        chunk: ByteArray,
        qsel: Int = QSEL_BEACON,
        setOffset: Boolean = true
    ): ByteArray {
        val size = chunk.size
        val extra = if (setOffset && (TX_DESC_SIZE + size) % t.usbBulkOutSize == 0) PACKET_OFFSET_SZ else 0
        val buf = ByteArray(TX_DESC_SIZE + extra + size)
        System.arraycopy(chunk, 0, buf, TX_DESC_SIZE + extra, size)
        setField(buf, 0x00, 0, 16, size)                              // TXPKTSIZE
        if (setOffset) {
            setField(buf, 0x00, 16, 8, TX_DESC_SIZE + extra)          // OFFSET
            if (extra != 0) setField(buf, 0x04, 24, 5, 1)             // PKT_OFFSET
        }
        setField(buf, 0x04, 8, 5, qsel)                               // QSEL
        fillTxdescChecksum(buf)
        return buf
    }

    /** fill_txdesc_check_sum_8821c: XOR the 16 LE halfwords of the first 32 B into
     * TXDESC_CHECKSUM. */
    private fun fillTxdescChecksum(buf: ByteArray) {
        setField(buf, 0x1C, 0, 16, 0)
        var chksum = 0
        for (i in 0 until 16) {
            chksum = chksum xor ((buf[2 * i].toInt() and 0xFF) or
                ((buf[2 * i + 1].toInt() and 0xFF) shl 8))
        }
        setField(buf, 0x1C, 0, 16, chksum and 0xFFFF)
    }

    /** dl_rsvd_page_88xx [SRC] common_88xx.c:314 (+ send_fwpkt's USB dummy byte,
     * fw_88xx.c:726): open the rsvd-page window, bulk the txdesc+chunk, poll bcn-valid, restore
     * CR/TXQ/window.
     *
     * ``full`` selects the descriptor: cold init (not_xmitframe_fw_dl=1) takes the minimal
     * usb_write_data_not_xmitframe path; the real hal_init (airmon) leaves the flag 0 so the chunk
     * goes through dump_mgntframe -> the full update_txdesc builder [SRC] rtl8821cu_xmit.c:35.
     * ``rsvdBoundary`` is the window restored at the end (txff_alloc.rsvd_boundary). */
    private fun sendRsvdPage(
        t: Rtl8821cuTransport,
        chunkIn: ByteArray,
        full: Boolean = false,
        rsvdBoundary: Int = 0
    ) {
        var chunk = chunkIn
        // send_fwpkt_88xx, halmac_fw_88xx.c:725-726
        if (((chunk.size + TX_DESC_SIZE) and (512 - 1)) == 0) chunk = chunk + ByteArray(1)
        t.write16(REG_FIFOPAGE_CTRL_2, 0 or (1 shl 15))               // pg_addr 0 (src fixed at 0)
        val rCr = t.read8(REG_CR + 1)
        t.write8(REG_CR + 1, rCr or (1 shl 0))
        val rTxq = t.read8(REG_FWHW_TXQ_CTRL + 2)
        t.write8(REG_FWHW_TXQ_CTRL + 2, rTxq and (1 shl 6).inv())
        val pkt = if (full) Rtl8821cuTx.buildMgntTxdesc(t, chunk, qsel = QSEL_BEACON)
        else buildTxdescPkt(t, chunk)
        t.bulkOut(t.rtwHalMacUsbGetBulkoutId(pkt), pkt)
        var cnt = 1000
        while ((t.read8(REG_FIFOPAGE_CTRL_2 + 1) and (1 shl 7)) == 0) {
            cnt -= 1
            if (cnt == 0) break
        }
        // DL_RSVD_PG_END
        t.write16(REG_FIFOPAGE_CTRL_2, rsvdBoundary or (1 shl 15))
        t.write8(REG_FWHW_TXQ_CTRL + 2, rTxq)
        t.write8(REG_CR + 1, rCr)
        if (cnt == 0) throw FirmwareException("RTL8821CU: bcn valid!!")
    }

    /** iddma_dlfw_88xx + iddma_en_88xx [SRC] fw_88xx.c:754/:784 — wait CH0 idle, then program
     * SA/DA/CTRL (OWN | CHKSUM_EN | len, + CHKSUM_CONT after the first chunk) and poll OWN clear. */
    private fun iddmaDlfw(t: Rtl8821cuTransport, src: Int, dest: Int, length: Int, first: Boolean) {
        var cnt = HALMAC_DDMA_POLLING_COUNT
        while ((t.read32(REG_DDMA_CH0CTRL) and BIT_DDMACH0_OWN) != 0) {
            cnt -= 1
            if (cnt == 0) throw FirmwareException("RTL8821CU: ch0 ready!!")
        }
        var ctrl = BIT_DDMACH0_CHKSUM_EN or BIT_DDMACH0_OWN or (length and DDMACH0_DLEN_MASK)
        if (!first) ctrl = ctrl or BIT_DDMACH0_CHKSUM_CONT
        t.write32(REG_DDMA_CH0SA, src)
        t.write32(REG_DDMA_CH0DA, dest)
        t.write32(REG_DDMA_CH0CTRL, ctrl)
        cnt = HALMAC_DDMA_POLLING_COUNT
        while ((t.read32(REG_DDMA_CH0CTRL) and BIT_DDMACH0_OWN) != 0) {
            cnt -= 1
            if (cnt == 0) throw FirmwareException("RTL8821CU: iddma en!!")
        }
    }

    /** check_fw_chksum_88xx [SRC] fw_88xx.c:802 — mark IMEM/DMEM download+checksum OK in
     * REG_MCUFW_CTRL (DMEM bits when the dest is in DMEM space, else IMEM bits). */
    private fun checkFwChksum(t: Rtl8821cuTransport, memAddr: Int) {
        var fwCtrl = t.read8(REG_MCUFW_CTRL)
        val failed = (t.read32(REG_DDMA_CH0CTRL) and BIT_DDMACH0_CHKSUM_STS) != 0
        if (memAddr < OCPBASE_DMEM) {
            val ok = if (failed) BIT_IMEM_DW_OK else (BIT_IMEM_DW_OK or BIT_IMEM_CHKSUM_OK)
            fwCtrl = if (failed) (fwCtrl and BIT_IMEM_CHKSUM_OK.inv()) or ok else fwCtrl or ok
        } else {
            val ok = if (failed) BIT_DMEM_DW_OK else (BIT_DMEM_DW_OK or BIT_DMEM_CHKSUM_OK)
            fwCtrl = if (failed) (fwCtrl and BIT_DMEM_CHKSUM_OK.inv()) or ok else fwCtrl or ok
        }
        t.write8(REG_MCUFW_CTRL, fwCtrl and 0xFF)
        if (failed) throw FirmwareException("RTL8821CU: FW checksum failed for mem 0x%08x".format(memAddr))
    }

    /** dlfw_to_mem_88xx [SRC] fw_88xx.c:567 — reset the rolling checksum, then chunk the section:
     * send each chunk to TXBUF and iDDMA it to dest+offset; finally verify the checksum. */
    private fun dlfwToMem(
        t: Rtl8821cuTransport,
        data: ByteArray,
        dest: Int,
        size: Int,
        full: Boolean = false,
        rsvdBoundary: Int = 0
    ) {
        t.write32(REG_DDMA_CH0CTRL, t.read32(REG_DDMA_CH0CTRL) or BIT_DDMACH0_RESET_CHKSUM_STS)
        var offset = 0
        var first = true
        while (offset < size) {
            val chunkLen = minOf(size - offset, DLFW_PKT_SIZE)
            sendRsvdPage(t, slice(data, offset, offset + chunkLen), full, rsvdBoundary)
            iddmaDlfw(t, OCPBASE_TXBUF + TX_DESC_SIZE, dest + offset, chunkLen, first)
            first = false
            offset += chunkLen
        }
        checkFwChksum(t, dest)
    }

    /** download_firmware_88xx [SRC] fw_88xx.c:115 — back up LTE-coex + the MAC regs the iDDMA
     * download borrows, push DMEM/IMEM/EMEM, restore, then end-flow (FW-ready + CPU enable). */
    fun downloadFirmware(
        t: Rtl8821cuTransport,
        info: Rtl8821cuEfuseInfo,
        fw: ByteArray,
        full: Boolean = false,
        rsvdBoundary: Int = 0
    ) {
        // chk_fw_size_88xx [SRC] fw_88xx.c:319-352
        if (fw.size < HDR_SIZE) throw FirmwareException("RTL8821CU: FW size error!")
        val dmemSizeL = le32u(fw, HDR_DMEM_SIZE) + CHKSUM_SIZE
        val imemSizeL = le32u(fw, HDR_IMEM_SIZE) + CHKSUM_SIZE
        val ememSizeL = if ((fw[HDR_MEM_USAGE].toInt() and (1 shl 4)) != 0)
            le32u(fw, HDR_EMEM_SIZE) + CHKSUM_SIZE else 0L
        if (fw.size.toLong() != HDR_SIZE.toLong() + dmemSizeL + imemSizeL + ememSizeL)
            throw FirmwareException("RTL8821CU: size != real size!")
        val dmemSize = dmemSizeL.toInt()
        val imemSize = imemSizeL.toInt()
        val ememSize = ememSizeL.toInt()
        val dmemDest = le32(fw, HDR_DMEM_ADDR) and (1 shl 31).inv()
        val imemDest = le32(fw, HDR_IMEM_ADDR) and (1 shl 31).inv()
        val ememDest = le32(fw, HDR_EMEM_ADDR) and (1 shl 31).inv()

        val lteBackup = ltecoexRead(t, 0x38)
        wlanCpuEn(t, false)

        // Back up + repurpose the MAC regs the HIQ/iDDMA download path needs.
        val bPq = t.read8(REG_TXDMA_PQ_MAP + 1)
        t.write8(REG_TXDMA_PQ_MAP + 1, DMA_MAPPING_HIGH shl 6)
        val bCr = t.read8(REG_CR)
        t.write8(REG_CR, BIT_HCI_TXDMA_EN or BIT_TXDMA_EN)
        t.write32(REG_H2CQ_CSR, 1 shl 31)
        val bFifo = t.read16(REG_FIFOPAGE_INFO_1)
        val bRqpn = t.read32(REG_RQPN_CTRL_2) or (1 shl 31)
        t.write16(REG_FIFOPAGE_INFO_1, 0x200)
        t.write32(REG_RQPN_CTRL_2, bRqpn)
        val bBcn = t.read8(REG_BCN_CTRL)
        t.write8(REG_BCN_CTRL, (bBcn and (1 shl 3).inv()) or (1 shl 4))

        // pltfm_reset_88xx: toggle the WL-CPU reset + clock-sync bits.
        t.write8(REG_CPU_DMEM_CON + 2, t.read8(REG_CPU_DMEM_CON + 2) and (1 shl 0).inv())
        t.write8(REG_SYS_CLK_CTRL + 1, t.read8(REG_SYS_CLK_CTRL + 1) and (1 shl 6).inv())
        t.write8(REG_CPU_DMEM_CON + 2, t.read8(REG_CPU_DMEM_CON + 2) or (1 shl 0))
        t.write8(REG_SYS_CLK_CTRL + 1, t.read8(REG_SYS_CLK_CTRL + 1) or (1 shl 6))

        try {
            try {
                // start_dlfw_88xx: enable FW-download, push the sections.
                t.write16(REG_MCUFW_CTRL, (t.read16(REG_MCUFW_CTRL) and 0x3800) or (1 shl 0))
                var base = HDR_SIZE
                dlfwToMem(t, slice(fw, base, base + dmemSize), dmemDest, dmemSize, full, rsvdBoundary)
                base += dmemSize
                dlfwToMem(t, slice(fw, base, base + imemSize), imemDest, imemSize, full, rsvdBoundary)
                base += imemSize
                if (ememSize != 0)
                    dlfwToMem(t, slice(fw, base, base + ememSize), ememDest, ememSize, full, rsvdBoundary)
            } finally {
                // restore_mac_reg_88xx (in backup order), whatever start_dlfw_88xx returned.
                t.write8(REG_TXDMA_PQ_MAP + 1, bPq)
                t.write8(REG_CR, bCr)
                t.write32(REG_H2CQ_CSR, 1 shl 31)
                t.write16(REG_FIFOPAGE_INFO_1, bFifo)
                t.write32(REG_RQPN_CTRL_2, bRqpn)
                t.write8(REG_BCN_CTRL, bBcn)
            }

            // dlfw_end_flow_88xx: confirm IMEM+DMEM checksums, set FW-ready, boot the CPU,
            // wait ready.
            t.write32(REG_TXDMA_STATUS, 1 shl 2)
            val fwCtrl = t.read16(REG_MCUFW_CTRL)
            if ((fwCtrl and 0x50) != 0x50)
                throw FirmwareException("RTL8821CU: IMEM/DMEM checksum not OK after download")
            t.write16(REG_MCUFW_CTRL, (fwCtrl or BIT_FW_DW_RDY) and (1 shl 0).inv())
            wlanCpuEn(t, true)
            var cnt = 5000
            while (t.read16(REG_MCUFW_CTRL) != FW_READY) {
                if (cnt == 0) {
                    Log.e(TAG, "Check 0x80 = 0xC078 fail")
                    if ((t.read32(REG_FW_DBG7) and 0xFFFFFF00.toInt()) == ILLEGAL_KEY_GROUP)
                        throw FirmwareException("RTL8821CU: Key!!")
                    throw FirmwareException("RTL8821CU: Check 0x80 = 0xC078 fail")
                }
                cnt -= 1
            }
        } catch (e: FirmwareException) {
            // DLFW_FAIL: disable FWDL_EN, re-enable the CPU, restore LTE-coex 0x38.
            t.write8(REG_MCUFW_CTRL, t.read8(REG_MCUFW_CTRL) and (1 shl 0).inv())
            t.write8(REG_SYS_FUNC_EN + 1, t.read8(REG_SYS_FUNC_EN + 1) or (1 shl 2))
            ltecoexWrite(t, 0x38, lteBackup)
            throw e
        }

        ltecoexWrite(t, 0x38, lteBackup)
    }

    /** [SRC] download_fw hal_halmac.c:3350 — drain TX FIFO, then download firmware.
     * (hal_halmac.c:3163-3233 `_debug_dlfw_fail` on a failed download is unported in wifit3 too.) */
    fun downloadFw(
        t: Rtl8821cuTransport,
        info: Rtl8821cuEfuseInfo,
        fw: ByteArray,
        full: Boolean = false,
        rsvdBoundary: Int = 0
    ) {
        txfifoWaitEmpty(t, 2000)
        downloadFirmware(t, info, fw, full, rsvdBoundary)
        t.lastHmeBox = 0                              // rtw_halmac_dlfw reset [SRC] hal_halmac.c:3405
    }

    /** rtw_halmac_send_h2c [SRC] hal_halmac.c:4103 — push an (up to 8-byte) H2C through the next
     * HMEBOX (transport.lastHmeBox, rotated mod 4 and reset to 0 after each FW download): poll the
     * box free in HMETFR, write the ext box (bytes 4-7) then the main box (bytes 0-3, the write
     * that triggers the FW read), and advance the box index. A box still busy skips the H2C. */
    fun sendH2c(t: Rtl8821cuTransport, h2c: ByteArray): Boolean {
        val box = t.lastHmeBox
        var boxFree = false
        for (i in 0..100) {                          // _is_fw_read_cmd_down :4070-4088: retry 100 +1
            if ((t.read8(REG_HMETFR) and (1 shl box)) == 0) {
                boxFree = true
                break
            }
            sleepMs(1)
        }
        if (!boxFree) {
            Log.w(TAG, "_is_fw_read_cmd_down, reg_1cc(%x), msg_box(%d)...".format(t.read8(REG_HMETFR), box))
            Log.w(TAG, " fw read cmd failed...")     // :4131
            return false
        }
        val padded = ByteArray(8)
        System.arraycopy(h2c, 0, padded, 0, minOf(h2c.size, 8))
        t.write32(REG_HMEBOX_E0 + box * 4, le32(padded, 4))
        t.write32(REG_HMEBOX0 + box * 4, le32(padded, 0))
        t.lastHmeBox = (box + 1) % 4
        return true
    }

    /** set_h2c_pkt_hdr_88xx [SRC] common_88xx.c:614 — the 8-byte FW-offload H2C header
     * (category 0x01, cmd 0xFF, sub-cmd, total len, seq). */
    private fun h2cHeader(buf: ByteArray, subCmd: Int, contentSize: Int, seq: Int) {
        setField(buf, 0x00, 0, 7, 0x01)
        setField(buf, 0x00, 8, 8, 0xFF)
        setField(buf, 0x00, 16, 16, subCmd)
        setField(buf, 0x04, 0, 16, 8 + contentSize)
        setField(buf, 0x04, 16, 16, seq)
    }

    /** send_h2c_pkt_88xx -> PLTFM_SEND_H2C_PKT (usb_write_data H2C_CMD): wrap the 32-byte H2C in a
     * TX desc (QSEL=H2C, no OFFSET) and bulk it out. [SRC] common_88xx.c:640 /
     * rtl8821cu_halmac.c:165. */
    private fun sendH2cPkt(t: Rtl8821cuTransport, h2c: ByteArray) {
        val pkt = buildTxdescPkt(t, h2c, qsel = QSEL_H2C, setOffset = false)
        t.bulkOut(t.rtwHalMacUsbGetBulkoutId(pkt), pkt)
    }

    /** dump_fifo_88xx(HAL_FIFO_SEL_TX, start_addr, 4) [SRC] common_88xx.c:1994 + read_buf_88xx
     * :2045: read 4 bytes back from the TX FIFO (page-select via PKTBUF_DBG_CTRL, RX clock
     * gated). */
    private fun dumpFifo(t: Rtl8821cuTransport, startAddr: Int): ByteArray {
        val tmp8 = t.read8(REG_RCR + 2)
        t.write8(REG_RCR + 2, t.read8(REG_RCR + 2) or (1 shl 3))   // rx_clk_gate(enable=0)
        val startPg = (startAddr ushr 12) + 0x780
        val residue = startAddr and 0xFFF
        val value32 = t.read16(REG_PKTBUF_DBG_CTRL) and 0xF000
        t.write16(REG_PKTBUF_DBG_CTRL, (startPg or value32) and 0xFFFF)
        val value = t.read32(0x8000 + residue)
        t.write16(REG_PKTBUF_DBG_CTRL, value32 and 0xFFFF)
        t.write8(REG_RCR + 2, tmp8)
        return byteArrayOf(
            (value and 0xFF).toByte(),
            ((value ushr 8) and 0xFF).toByte(),
            ((value ushr 16) and 0xFF).toByte(),
            ((value ushr 24) and 0xFF).toByte()
        )
    }

    /** _send_general_info_by_reg [SRC] hal_halmac.c:3035 -> rtw_halmac_send_h2c HMEBOX box0: an
     * 8-byte general-info-reg H2C (drv rf_type 0 for 1T1R, cut = chip_ver) written to the box. */
    private fun sendGeneralInfoByReg(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo): Boolean {
        val h2c = ByteArray(8)
        setField(h2c, 0, 0, 5, 0x0C)                  // CMD_ID_GENERAL_INFO_REG
        setField(h2c, 0, 5, 3, 0x02)                  // CLASS_GENERAL_INFO_REG
        setField(h2c, 0, 8, 8, info.rfeType)
        setField(h2c, 0, 16, 8, 0)                    // RF_TYPE drv (RF_1T1R == 0)
        setField(h2c, 0, 24, 8, info.chipVer)         // CUT_VERSION (phydm)
        setField(h2c, 4, 0, 4, BB_PATH_A)             // RX_ANT_STATUS
        setField(h2c, 4, 4, 4, BB_PATH_A)             // TX_ANT_STATUS
        return sendH2c(t, h2c)
    }

    /** _send_general_info [SRC] hal_halmac.c:3073 — two FW-offload H2C info packets (general-info
     * FW_TX_BOUNDARY + phydm rfe/rf/cut/ant), verified via the h2cq dump, then the by-reg copy.
     *
     * `Rtl8821cuMac.txffPages()` keys are the wifit3 `_txff_pages()` names ("boundary", "acq",
     * "h2cq_addr", "fw_tx_boundary"). */
    fun sendGeneralInfo(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo) {
        val pages = Rtl8821cuMac.txffPages()
        val gen = ByteArray(H2C_PKT_SIZE)
        setField(gen, 0x08, 16, 8, pages.getValue("fw_tx_boundary"))  // FW_TX_BOUNDARY
        h2cHeader(gen, SUB_CMD_GENERAL_INFO, 4, 0)
        sendH2cPkt(t, gen)

        val phy = ByteArray(H2C_PKT_SIZE)
        setField(phy, 0x08, 0, 8, info.rfeType)       // REF_TYPE
        setField(phy, 0x08, 8, 8, HALMAC_RF_1T1R)     // RF_TYPE (halmac)
        setField(phy, 0x08, 16, 8, info.chipVer)      // CUT_VER
        setField(phy, 0x08, 24, 4, BB_PATH_A)         // RX_ANT_STATUS
        setField(phy, 0x08, 28, 4, BB_PATH_A)         // TX_ANT_STATUS
        setField(phy, 0x0C, 0, 8, 0)                  // EXT_PA (driver hardcodes 0)
        setField(phy, 0x0C, 8, 8, info.packageType)   // PACKAGE_TYPE (0 until MAC-hidden rpt read)
        setField(phy, 0x0C, 16, 1, 0)                 // MP_MODE (mp_mode=0)
        h2cHeader(phy, SUB_CMD_PHYDM_INFO, 8, 1)
        sendH2cPkt(t, phy)

        // send_general_info_88xx h2cq compare [SRC] fw_88xx.c:1083-1101
        val h2cqAddr = pages.getValue("h2cq_addr") shl 7
        var cnt = 100
        while (true) {
            val h2cqEle = dumpFifo(t, h2cqAddr)
            if ((h2cqEle[0].toInt() and 0x7F) == 0x01 && (h2cqEle[1].toInt() and 0xFF) == 0xFF) break
            cnt -= 1
            if (cnt == 0) throw FirmwareException("RTL8821CU: h2cq compare!!")
        }
        // [SRC] hal_halmac.c:3116-3121
        if (!sendGeneralInfoByReg(t, info))
            throw FirmwareException("RTL8821CU: Fail to send general info by register!")
    }

    /** [SRC] rtw_halmac_dlfw hal_halmac.c:3964 — power on (idempotent), download_fw, init MAC,
     * send the FW general/phydm info. HW init is not yet complete during the MAC-hidden readback,
     * so the full path runs.
     *
     * `powerOn` is the bringup `power_on(t, info, already_on)` hook (passed in to avoid a
     * bringup<->firmware cycle); it returns the new APFM_ON_MAC flag. `fw` is the FW image
     * (wifit3: `assets/rtl8821cu_fw_nic.bin`). Returns true on success; download failures throw
     * [FirmwareException]. */
    fun fwDl(
        t: Rtl8821cuTransport,
        info: Rtl8821cuEfuseInfo,
        alreadyOn: Boolean,
        fw: ByteArray,
        powerOn: ((Rtl8821cuTransport, Rtl8821cuEfuseInfo, Boolean) -> Boolean)? = null
    ): Boolean {
        if (powerOn != null) powerOn(t, info, alreadyOn)
        downloadFw(t, info, fw)
        Rtl8821cuMac.initMacFlow(t, info)
        sendGeneralInfo(t, info)
        return true
    }
}
