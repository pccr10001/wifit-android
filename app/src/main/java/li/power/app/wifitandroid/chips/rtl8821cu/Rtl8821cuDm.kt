package li.power.app.wifitandroid.chips.rtl8821cu

/**
 * RTL8821CU PHYDM dynamic-mechanism init — `rtl8821c_phy_init_haldm` (wifit3 dm.py).
 *
 * Ports the wire-touching sub-inits of `odm_dm_init` in capture order. Software-only PHYDM state
 * is accumulated in [Rtl8821cuDmState]. Bit masks/values keep the Python 32-bit patterns (Int is
 * two's-complement 32-bit; masks with bit 31 set use `toInt()`).
 */
object Rtl8821cuDm {
    const val MASK_DWORD = -1                   // 0xFFFFFFFF
    private const val SWITCH_TO_BTG = 0         // phydm_hal_api8821c.h rf_set enum

    // --- phydm_common_info_self_init register I/O -------------------------------------------
    private const val R_0xa9c = 0x0A9C          // CCK new-AGC check
    private const val BIT_CCK_NEW_AGC = 1 shl 17
    private const val R_0x804 = 0x0804          // CCK_RPT_FORMAT
    private const val BIT_CCK_RPT_FORMAT = 1 shl 16
    private const val R_0x808 = 0x0808          // BB_RX_PATH
    private const val MASK_BB_RX_PATH = 0xF
    private const val R_0x19a8 = 0x19A8         // soft-ML setting
    private const val SOML_MASK = 0xF0000000.toInt()
    private const val SOML_VAL = 0xD

    // --- phydm_dig_init --------------------------------------------------------------------
    private const val R_0xc50 = 0x0C50          // IGI_A
    private const val MASK_IGI = 0x7F

    // --- phydm_cck_pd_init (8821C = CCK_PD_IC_TYPE2) ---------------------------------------
    private const val R_0xaaa = 0x0AAA          // aaa_default source (extend cca)
    private const val R_0xa2c = 0x0A2C          // r_mrx / r_cca_mrc (cck_n_rx probe)
    private const val R_0xa08 = 0x0A08          // cck pd_th field [4:0]<<16
    private const val R_0xaa8 = 0x0AA8          // cck cs_ratio field [4:0]<<16
    private const val CCK_PD_LV_1 = 1
    // lv -> (cs_ratio add, 2R offset, pd_th) [SRC] phydm_set_cckpd_lv_type2
    private val CCKPD_LV2_PARAMS = arrayOf(
        Triple(0, 0, 0x3), Triple(2, 1, 0x7), Triple(4, 3, 0xD),
        Triple(6, 4, 0xD), Triple(8, 5, 0xD)
    )

    // --- phydm_env_monitor_init (NHM/CLM/FAHM, 11AC) ---------------------------------------
    private const val R_0x990 = 0x0990          // CLM period (MASKLWORD)
    private const val R_0x994 = 0x0994          // NHM/FAHM ctrl + nhm_th[10:9] + CRC-check
    private const val R_0x998 = 0x0998          // nhm_th[3:0]
    private const val R_0x99c = 0x099C          // nhm_th[7:4]
    private const val R_0x9a0 = 0x09A0          // nhm_th[8] (MASKBYTE0)
    private const val R_0x1c38 = 0x1C38         // fahm_th[2:0]
    private const val R_0x1c78 = 0x1C78         // fahm_th[5:3]
    private const val R_0x1c7c = 0x1C7C         // fahm_th[7:6]
    private const val R_0x1cb8 = 0x1CB8         // fahm_th[10:8]
    private const val CCA_CAP = 14              // phydm_ccx.h:41
    private const val CLM_PERIOD_INIT = 65535   // phydm_clm_init -> phydm_clm_setting(65535)

    // --- phydm_adaptivity_init (11AC, not PWDB_EDCCA) --------------------------------------
    private const val R_0x944 = 0x0944          // rx-source select for EDCCA [29:28]
    private const val R_0x8a4 = 0x08A4          // EDCCA L2H[7:0] / H2L[15:8] threshold
    private const val R_0x520 = 0x0520          // MAC: ignore-EDCCA bit15
    private const val R_0x524 = 0x0524          // MAC: EDCCA count-down bit11
    private const val EDCCA_NOLINK_TH = 0x7F    // phydm_set_edcca_threshold(0x7f, 0x7f)

    // --- phydm_ra_info_init ----------------------------------------------------------------
    const val R_0x440 = 0x0440                  // RRSR (rrsr_val_init read)
    // ARFR fallback tables for rate_id 16/18 (PHYDM_IC_RATE_IDX_TYPE2)
    private val ARFR_WRITES = arrayOf(
        Pair(0x0494, 0xFE01F015.toInt()), Pair(0x0498, 0x40000000),
        Pair(0x04A4, 0x003FF015), Pair(0x04A8, 0x40000000)
    )

    // --- phydm_cfo_tracking_init -----------------------------------------------------------
    private const val R_0x10 = 0x0010           // crystal-cap control-by-WiFi bit6

    // --- phydm_rf_init (get_swing_index) + phydm_dc_cancellation ---------------------------
    private const val R_0xc1c = 0x0C1C          // OFDM TX BB-swing (get_swing_index read)
    const val TXSCALE_TABLE_SIZE = 37
    val txScalingTableJaguar: IntArray = intArrayOf(
        0x081, 0x088, 0x090, 0x099, 0x0A2, 0x0AC, 0x0B6, 0x0C0, 0x0CC, 0x0D8, 0x0E5, 0x0F2, 0x101,
        0x110, 0x120, 0x131, 0x143, 0x156, 0x16A, 0x180, 0x197, 0x1AF, 0x1C8, 0x1E3, 0x200, 0x21E,
        0x23E, 0x261, 0x285, 0x2AB, 0x2D3, 0x2FE, 0x32B, 0x35C, 0x38E, 0x3C4, 0x3FE
    )
    const val AVG_THERMAL_NUM = 8
    const val MAX_PATH_NUM_8821C = 1
    private const val R_0x198c = 0x198C         // BB dbg-port clock enable [2:0]
    private const val R_0x8fc = 0x08FC          // BB dbg-port index select
    private const val R_0xfa0 = 0x0FA0          // BB dbg-port read-back value (11AC)
    private const val R_0x8f8 = 0x08F8          // BB dbg-port header select [25:22]
    private const val R_0x522 = 0x0522          // MAC TX-queue pause bitmap (1 byte)
    private const val R_0x838 = 0x0838          // OFDM RX-CCA disable bit1
    private const val R_0xa04 = 0x0A04          // CCK Tx-path enable [31:28]
    private const val R_0xc00 = 0x0C00          // path-A 3-wire ctrl [3:0]
    private const val R_0xe00 = 0x0E00          // path-B 3-wire ctrl [3:0]
    private const val R_0xa78 = 0x0A78          // CCK DCNF disable (MASKBYTE1)
    private const val R_0x8b4 = 0x08B4          // ck320 stop bit6
    private const val R_0xc10 = 0x0C10          // path-A DC-cancel I (offset)
    private const val R_0xc14 = 0x0C14          // path-A DC-cancel Q (offset)
    const val R_0xa0c = 0x0A0C                  // CCK IGI for new-CCK-AGC
    const val PHYDM_SET_FAIL = 0
    const val PHYDM_SET_SUCCESS = 1

    // --- odm_dm_init tail: la_init / psd_init ----------------------------------------------
    private const val R_0x7cc = 0x07CC          // LA-mode buffer select (bit30 = full/half)
    private const val R_0x910 = 0x0910          // PSD parameter register (11AC)

    /** `odm_get_bb_reg` — full-dword read masked + right-shifted to the mask's lowest set bit. */
    fun getBbReg(t: Rtl8821cuTransport, addr: Int, mask: Int): Int {
        val shift = Integer.numberOfTrailingZeros(mask)
        return (t.read32(addr) and mask) ushr shift
    }

    /** `set_bb_reg` via the shared BB-patch helper. */
    fun setBbReg(t: Rtl8821cuTransport, addr: Int, mask: Int, value: Int) =
        Rtl8821cuBb.setBbReg(t, addr, mask, value)

    private fun commonInfoSelfInit(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, st: Rtl8821cuDmState) {
        st.cckNewAgc = getBbReg(t, R_0xa9c, BIT_CCK_NEW_AGC) != 0
        t.cckNewAgc = st.cckNewAgc             // surface to the RX RSSI decode
        // phydm_cck_lna_bit_num_chk: report_type 1 (BTG table) iff default_rf_set == BTG, else 0.
        t.cckAgcReportType = if (info.defaultRfSet == SWITCH_TO_BTG) 1 else 0
        st.isCckHighPower = getBbReg(t, R_0x804, BIT_CCK_RPT_FORMAT) != 0
        st.rfPathRxEnable = getBbReg(t, R_0x808, MASK_BB_RX_PATH)
        setBbReg(t, R_0x19a8, SOML_MASK, SOML_VAL)
    }

    private fun digInit(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, st: Rtl8821cuDmState) {
        st.curIgValue = getBbReg(t, R_0xc50, MASK_IGI)
    }

    private fun writeCckPdType2(t: Rtl8821cuTransport, ccaTh: Int, ccaThAaa: Int) {
        setBbReg(t, R_0xa08, 0x3F0000, ccaTh)
        setBbReg(t, R_0xaa8, 0x1F0000, ccaThAaa)
    }

    private fun setCckpdLvType2(t: Rtl8821cuTransport, st: Rtl8821cuDmState, lv: Int) {
        // C `&&` short-circuits: BIT18 is clear on this 1R card, so only one 0xa2c read hits the wire.
        val cckNRx = if (getBbReg(t, R_0xa2c, 1 shl 18) != 0 && getBbReg(t, R_0xa2c, 1 shl 22) != 0) 2 else 1
        st.cckNRx = cckNRx
        val (add, cs2rOffset, pdTh) = CCKPD_LV2_PARAMS[lv]
        var csRatio = st.aaaDefault + add
        if (st.cckNRx == 2) {
            csRatio = if (csRatio >= cs2rOffset) csRatio - cs2rOffset else 0
        }
        writeCckPdType2(t, pdTh, csRatio)
    }

    private fun cckPdInit(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, st: Rtl8821cuDmState) {
        st.aaaDefault = t.read8(R_0xaaa) and 0x1F
        setCckpdLvType2(t, st, CCK_PD_LV_1)
    }

    /** BYTE_2_DWORD — pack 4 bytes MSB-first into a u32 field value. */
    fun b2d(b3: Int, b2: Int, b1: Int, b0: Int): Int =
        (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0

    /**
     * NHM/FAHM BACKGROUND threshold curve: th[0] = ((igi - CCA_CAP) << 1) & 0xFF,
     * th[i] = (th[0] + ((2*i) << 1)) & 0xFF for i in 1..10.
     */
    fun nhmThBackground(igiCurr: Int): IntArray {
        val th = IntArray(11)
        val th0 = ((igiCurr - CCA_CAP) shl 1) and 0xFF
        th[0] = th0
        for (i in 1..10) th[i] = (th0 + ((2 * i) shl 1)) and 0xFF
        return th
    }

    private fun ccxHwRestart(t: Rtl8821cuTransport) {
        setBbReg(t, R_0x994, 0x7, 0x0)
        setBbReg(t, R_0x994, 1 shl 8, 0x0)
        setBbReg(t, R_0x994, 1 shl 8, 0x1)
    }

    private fun nhmInit(t: Rtl8821cuTransport, st: Rtl8821cuDmState) {
        val igiCurr = getBbReg(t, R_0xc50, MASK_IGI)
        if (igiCurr < 0x10) return            // protect for invalid IGI
        st.nhmIgi = igiCurr
        val th = nhmThBackground(igiCurr)
        setBbReg(t, R_0x998, MASK_DWORD, b2d(th[3], th[2], th[1], th[0]))
        setBbReg(t, R_0x99c, MASK_DWORD, b2d(th[7], th[6], th[5], th[4]))
        setBbReg(t, R_0x9a0, 0xFF, th[8])
        setBbReg(t, R_0x994, 0xFFFF0000.toInt(), b2d(0, 0, th[10], th[9]))
    }

    private fun fahmInit(t: Rtl8821cuTransport, st: Rtl8821cuDmState) {
        val igiCurr = getBbReg(t, R_0xc50, MASK_IGI)
        if (igiCurr >= 0x10) {               // protect for invalid IGI
            st.fahmIgi = igiCurr
            val th = nhmThBackground(igiCurr)
            setBbReg(t, R_0x1c38, 0xFFFFFF00.toInt(), b2d(0, th[2], th[1], th[0]))
            setBbReg(t, R_0x1c78, 0xFFFFFF00.toInt(), b2d(0, th[5], th[4], th[3]))
            setBbReg(t, R_0x1c7c, 0xFFFF0000.toInt(), b2d(0, 0, th[7], th[6]))
            setBbReg(t, R_0x1cb8, 0xFFFFFF00.toInt(), b2d(0, th[10], th[9], th[8]))
        }
        setBbReg(t, R_0x994, 0x18, 0x3)
        setBbReg(t, R_0x994, 0x7000, 0x7)
    }

    private fun envMonitorInit(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, st: Rtl8821cuDmState) {
        ccxHwRestart(t)
        nhmInit(t, st)
        setBbReg(t, R_0x990, 0xFFFF, CLM_PERIOD_INIT)
        fahmInit(t, st)
    }

    private fun adaptivityInit(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, st: Rtl8821cuDmState) {
        setBbReg(t, R_0x944, 0x30000000, 0x1)                 // (1<<29)|(1<<28)
        setBbReg(t, R_0x8a4, 0x00FF, EDCCA_NOLINK_TH)
        setBbReg(t, R_0x8a4, 0xFF00, EDCCA_NOLINK_TH)
        setBbReg(t, R_0x520, 1 shl 15, 0)
        setBbReg(t, R_0x524, 1 shl 11, 1)
    }

    private fun raInfoInit(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, st: Rtl8821cuDmState) {
        st.rrsrValInit = getBbReg(t, R_0x440, MASK_DWORD)
        for ((addr, value) in ARFR_WRITES) {
            setBbReg(t, addr, MASK_DWORD, value)
        }
    }

    private fun cfoTrackingInit(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, st: Rtl8821cuDmState) {
        setBbReg(t, R_0x10, 0x40, 0x1)
    }

    // --- BB debug-port primitives (11AC), reused by IQK and watchdog ------------------------
    private fun bbDbgPortClockEn(t: Rtl8821cuTransport, enable: Boolean) {
        setBbReg(t, R_0x198c, 0x7, if (enable) 0x7 else 0)
    }

    /** `phydm_set_bb_dbg_port` — enable the clock then select the dbg-port index (0x8fc). */
    fun setBbDbgPort(t: Rtl8821cuTransport, debugPort: Int) {
        bbDbgPortClockEn(t, true)
        setBbReg(t, R_0x8fc, MASK_DWORD, debugPort)
    }

    /** `phydm_get_bb_dbg_port_val` — read the dbg-port value at 0x0fa0. */
    fun getBbDbgPortVal(t: Rtl8821cuTransport): Int = t.read32(R_0xfa0)

    private fun bbDbgPortHeaderSel(t: Rtl8821cuTransport, headerIdx: Int) {
        setBbReg(t, R_0x8f8, 0x3C00000, headerIdx)
    }

    /** `phydm_release_bb_dbg_port` — disable the clock then reset the header select. */
    fun releaseBbDbgPort(t: Rtl8821cuTransport) {
        bbDbgPortClockEn(t, false)
        bbDbgPortHeaderSel(t, 0)
    }

    private fun stop3Wire(t: Rtl8821cuTransport, revert: Boolean) {
        val value = if (revert) 0x7 else 0x4
        setBbReg(t, R_0xc00, 0xF, value)
        setBbReg(t, R_0xe00, 0xF, value)
    }

    private fun stopCk320(t: Rtl8821cuTransport, enable: Boolean) {
        setBbReg(t, R_0x8b4, 1 shl 6, if (enable) 1 else 0)
    }

    private fun writeDig(t: Rtl8821cuTransport, st: Rtl8821cuDmState, newIgi: Int) {
        if (st.curIgValue == newIgi) return
        if (st.cckNewAgc) {
            setBbReg(t, R_0xa0c, 0x3F00, newIgi shr 1)
        }
        setBbReg(t, R_0xc50, MASK_IGI, newIgi)
        st.curIgValue = newIgi
    }

    /** `halrf_rf_lna_setting_8821c` — path-A RF sequence to enable/disable LNA during DC estimation. */
    private fun lnaSetting(t: Rtl8821cuTransport, enable: Boolean) {
        val g1 = if (enable) 0x1AFCE else 0x0AFCE
        val g2 = if (enable) 0x0281D else 0x0280D
        Rtl8821cuRf.writeRfMasked(t, 0xEF, 1 shl 19, 0x1)
        Rtl8821cuRf.writeRf(t, 0x33, 0x00003)
        Rtl8821cuRf.writeRf(t, 0x3E, 0x00064)
        Rtl8821cuRf.writeRf(t, 0x3F, g1)
        Rtl8821cuRf.writeRfMasked(t, 0xEF, 1 shl 19, 0x0)
        Rtl8821cuRf.writeRfMasked(t, 0xEE, 1 shl 12, 0x1)
        Rtl8821cuRf.writeRf(t, 0x33, 0x00003)
        Rtl8821cuRf.writeRf(t, 0x3E, 0x00064)
        Rtl8821cuRf.writeRf(t, 0x3F, g2)
        Rtl8821cuRf.writeRfMasked(t, 0xEE, 1 shl 12, 0x0)
    }

    /**
     * `halrf_powertracking_ce.c` (8821C arm): the tx_scaling_table_jaguar index of `0xc1c[31:21]`,
     * TXSCALE_TABLE_SIZE when no entry matches.
     */
    fun getSwingIndex(t: Rtl8821cuTransport): Int {
        val bbSwing = getBbReg(t, R_0xc1c, 0xFFE00000.toInt())
        for (i in 0 until TXSCALE_TABLE_SIZE) {
            if (bbSwing == txScalingTableJaguar[i]) return i
        }
        return TXSCALE_TABLE_SIZE
    }

    /** `halrf_powertracking_ce.c:684-789` — 8821C default arm and the path-A fields. */
    fun odmTxpowertrackingThermalMeterInit(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo) {
        val caliInfo = t.rfCalibrateInfo
        val swingIdx = getSwingIndex(t)
        caliInfo.thermalValue = info.eepromThermal
        caliInfo.thermalValueLck = info.eepromThermal
        if (!caliInfo.defaultBbSwingIndexFlag) {
            caliInfo.defaultOfdmIndex = if (swingIdx >= TXSCALE_TABLE_SIZE) 24 else swingIdx
            caliInfo.defaultBbSwingIndexFlag = true
        }
        for (p in 0 until MAX_PATH_NUM_8821C) {
            caliInfo.deltaPowerIndex[p] = 0
            caliInfo.deltaPowerIndexLast[p] = 0
            caliInfo.powerIndexOffset[p] = 0
        }
    }

    /** `halphyrf_ce.c:134-169`, the path-A fields. */
    fun odmClearTxpowertrackingState(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo) {
        val caliInfo = t.rfCalibrateInfo
        for (p in 0 until MAX_PATH_NUM_8821C) {
            caliInfo.bbSwingIdxOfdm[p] = caliInfo.defaultOfdmIndex
            caliInfo.powerIndexOffset[p] = 0
            caliInfo.deltaPowerIndex[p] = 0
            caliInfo.deltaPowerIndexLast[p] = 0
            caliInfo.absoluteOfdmSwingIdx[p] = 0
            caliInfo.remnantOfdmSwingIdx[p] = 0
        }
        caliInfo.thermalValue = info.eepromThermal
    }

    private fun rfInit(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, st: Rtl8821cuDmState) {
        odmTxpowertrackingThermalMeterInit(t, info)      // odm_txpowertracking_init
        odmClearTxpowertrackingState(t, info)
    }

    /**
     * `phydm_stop_ic_trx` (11AC arm). SET: poll the dbg port until the BB is idle
     * (`(BIT17|BIT3)==0`, up to 100 reads 1 ms apart); if it never goes idle, return
     * PHYDM_SET_FAIL with TX and CCA untouched. Otherwise pause all TX (0x520), disable OFDM RX
     * CCA (0x838[1]) and CCK TRX (0x808[28] / 0xa04[31:28]), saving the TX bitmap + CCK Tx path
     * in `t.apiTable`. REVERT restores the last saved values.
     */
    fun stopIcTrx(t: Rtl8821cuTransport, set: Boolean): Int {
        val api = t.apiTable
        if (set) {
            var trxIdleSuccess = false
            setBbDbgPort(t, 0x0)
            for (i in 0 until 100) {
                if ((getBbDbgPortVal(t) and ((1 shl 17) or (1 shl 3))) == 0) {
                    trxIdleSuccess = true
                    break
                }
                Thread.sleep(1)
            }
            releaseBbDbgPort(t)
            if (!trxIdleSuccess) return PHYDM_SET_FAIL
            api.txQueueBitmap = t.read8(R_0x522)
            setBbReg(t, R_0x520, 0xFF0000, 0xFF)
            setBbReg(t, R_0x838, 1 shl 1, 1)
            api.ccktxPath = (t.read32(R_0xa04) and 0xF0000000.toInt()) ushr 28
            setBbReg(t, R_0x808, 1 shl 28, 0)
            setBbReg(t, R_0xa04, 0xF0000000.toInt(), 0)
            return PHYDM_SET_SUCCESS
        } else {
            t.write8(R_0x522, api.txQueueBitmap)
            setBbReg(t, R_0x838, 1 shl 1, 0)
            setBbReg(t, R_0x808, 1 shl 28, 1)
            setBbReg(t, R_0xa04, 0xF0000000.toInt(), api.ccktxPath)
            return PHYDM_SET_SUCCESS
        }
    }

    /**
     * `phydm_dc_cancellation` — measure the path-A DC offset on the BB debug port with TRX stopped,
     * LNA off and 3-wire halted, then write the compensation to 0xc10/0xc14.
     */
    private fun dcCancellation(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, st: Rtl8821cuDmState) {
        if (stopIcTrx(t, true) == PHYDM_SET_FAIL) return

        writeDig(t, st, 0x7E)                     // raise IGI for the measurement
        lnaSetting(t, enable = false)
        stop3Wire(t, revert = false)

        // Set dbg port to 0x200 (DC estimation read), disable CCK DCNF, latch the offset
        setBbDbgPort(t, 0x200)
        bbDbgPortHeaderSel(t, 0x0)
        setBbReg(t, R_0xa78, 0xFF00, 0x0)         // disable CCK DCNF
        stopCk320(t, true)
        val regValue32 = getBbDbgPortVal(t)       // the measured DC offset
        stopCk320(t, false)
        releaseBbDbgPort(t)

        // Restore: 3-wire, LNA, IGI, then phydm_stop_ic_trx(REVERT)
        stop3Wire(t, revert = true)
        lnaSetting(t, enable = true)
        writeDig(t, st, 0x20)
        stopIcTrx(t, false)

        // DC compensation to the CCK data path (8821C/8822B field layout, path A)
        setBbReg(t, R_0xa9c, 1 shl 20, 0x1)
        val offsetI = 0x400 - ((regValue32 and 0xFFC00) shr 10)
        val offsetQ = 0x400 - (regValue32 and 0x3FF)
        setBbReg(t, R_0xc10, 0x3C000000, (0x3C0 and offsetI) shr 6)
        setBbReg(t, R_0xc10, 0xFC00, 0x3F and offsetI)
        setBbReg(t, R_0xc14, 0x3C000000, (0x3C0 and offsetQ) shr 6)
        setBbReg(t, R_0xc14, 0xFC00, 0x3F and offsetQ)
    }

    private fun laInit(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, st: Rtl8821cuDmState) {
        setBbReg(t, R_0x7cc, 1 shl 30, 0)         // ADCSMP_BUFF_HALF clears 0x7cc[30]
    }

    private fun psdInit(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, st: Rtl8821cuDmState) {
        setBbReg(t, R_0x910, 0x00000C00, 3)       // i_q[11:10]=3
        setBbReg(t, R_0x910, 0x00003000, 2)       // hw_avg[13:12]=2
        setBbReg(t, R_0x910, 0x0000C000, 0)       // fft_idx[15:14]=0 (128 pt)
        setBbReg(t, R_0x910, 0x00030000, 0)       // ant_sel[17:16]=0
        setBbReg(t, R_0x910, 1 shl 23, 0)         // psd_input[23]=0
    }

    /**
     * `rtl8821c_phy_init_haldm` -> `rtw_phydm_init` -> `odm_dm_init`: the 8821C wire-touching
     * sub-inits in capture order. Returns the accumulated [Rtl8821cuDmState].
     */
    fun phyInitHaldm(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo): Rtl8821cuDmState {
        val st = Rtl8821cuDmState()
        commonInfoSelfInit(t, info, st)
        digInit(t, info, st)
        cckPdInit(t, info, st)
        envMonitorInit(t, info, st)
        adaptivityInit(t, info, st)
        raInfoInit(t, info, st)
        cfoTrackingInit(t, info, st)
        rfInit(t, info, st)
        dcCancellation(t, info, st)
        laInit(t, info, st)
        psdInit(t, info, st)
        return st
    }
}
