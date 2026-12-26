package li.power.app.wifitandroid.chips.rtl8821cu

import kotlin.math.abs

/**
 * RTL8821CU phydm dynamic-check watchdog tick — the third async producer of the operational phase
 * (wifit3 watchdog.py).
 *
 * The ~2 s `rtw_dynamic_chk_wk_hdl` work: sreset xmit/linked status checks, `dm_DynamicUsbTxAgg`
 * (USB rx-agg reconfig), then `phydm_watchdog` (FA counters / DIG / CCK-PD / adaptivity / RRSR /
 * halrf thermal / dyn-bw / env monitor), in wire order. State across ticks lives in
 * [Rtl8821cuWatchdogState]; per-device calibration state lives in `t.rfCalibrateInfo`, traffic
 * statistics in `t.trafficStat`.
 */
object Rtl8821cuWatchdog {
    // --- sreset status checks --------------------------------------------------------------
    private const val REG_TXDMA_STATUS = 0x0210      // xmit_status_check (==0 -> no reset)
    private const val REG_RXDMA_STATUS = 0x0288      // linked_status_check
    private const val REG_RXFF_PTR_V1 = 0x1118       // check_rx_count (16-bit)

    // --- USB rx-agg reconfig ---------------------------------------------------------------
    private const val REG_TXDMA_PQ_MAP = 0x010C      // agg_enable byte
    private const val REG_RXDMA_AGG_PG_TH = 0x0280   // [3]=dma_usb_agg ; word = size | timeout<<8
    private const val BIT_EN_PRE_CALC = 1 shl 29     // BIT_EN_PRE_CALC (size_limit_en)
    private const val BIT_RXDMA_AGG_EN = 1 shl 2     // USB-mode agg enable on 0x10c
    private const val BIT_DMA_USB_AGG = 1 shl 7      // USB-mode bit on 0x283

    private const val REG_RCR = 0x0608               // hw_var_rcr_get read interleaved into the tick

    // --- phydm_false_alarm_counter_statistics (AC) -----------------------------------------
    // OFDM-FA TYPE1..6, OFDM-FA count, CCK-FA count, CCA + CRC32 counters — read in this order.
    private val FA_READ_SEQ = intArrayOf(
        0x0FCC, 0x0FD0, 0x0FBC, 0x0FC0, 0x0FC4, 0x0FC8, 0x0F48, 0x0A5C,
        0x0F08, 0x0F04, 0x0F14, 0x0F1C, 0x0F10, 0x0F18, 0x0F0C, 0x0F54
    )
    private const val REG_OFDM_FA = 0x0F48           // cnt_ofdm_fail = [15:0]
    private const val REG_CCK_FA = 0x0A5C            // cnt_cck_fail = [15:0] (ODM_REG_CCK_FA_11AC)
    private const val REG_BB_RX_PATH = 0x0808        // cck_enable = BIT28
    private const val CCK_ENABLE = 1 shl 28
    private const val ADAPTIVITY_DBG_PORT = 0x209    // EDCCA-flag dbg port read after dbg port 0x0

    // --- FA-counter reset ------------------------------------------------------------------
    private const val REG_OFDM_FA_RST = 0x09A4       // BIT17 set->clear resets OFDM FA
    private const val REG_CCK_FA_RST = 0x0A2C        // BIT15 set resets CCK FA
    private const val REG_BB_HW_CNT_RST = 0x0B58     // BIT0 set->clear resets page-F counters
    private const val REG_CRC32_CNT2_RATE = 0x0B04   // crc32-cnt2-rate (first tick only)
    private const val SPEC_RATE_6M = 0xB             // PHYDM_SPEC_RATE_6M

    // --- DIG -------------------------------------------------------------------------------
    private const val REG_IGI_A = 0x0C50             // ODM_REG_IGI_A_11AC ([6:0] = IGI)
    private const val DIG_MIN = 0x1C
    private const val DIG_MAX_OF_MIN = 0x2A          // no-link rx_gain_range_min / max
    private val FA_TH = intArrayOf(2000, 4000, 5000) // no-link non-DFS FA thresholds

    // --- CCK-PD type2 ----------------------------------------------------------------------
    private const val REG_CCK_N_RX = 0x0A2C          // cck_n_rx = (BIT18 && BIT22) ? 2 : 1
    private const val REG_CCK_PD_TH = 0x0A08         // [21:16] = pd_th
    private const val REG_CCK_CS_RATIO = 0x0AA8      // [20:16] = cs_ratio
    private const val CCK_PD_LV0 = 0
    private const val CCK_PD_LV1 = 1
    private const val CCK_FA_MA_RESET = -1           // 0xFFFFFFFF sentinel (State.kt cckFaMa default)
    // lv -> (cs_ratio add, 2R cs offset, pd_th) [SRC] phydm_set_cckpd_lv_type2
    private val CCKPD_LV2_PARAMS = arrayOf(
        Triple(0, 0, 0x3), Triple(2, 1, 0x7), Triple(4, 3, 0xD),
        Triple(6, 4, 0xD), Triple(8, 5, 0xD)
    )

    // --- adaptivity EDCCA (NORMAL mode) ----------------------------------------------------
    private const val REG_EDCCA = 0x08A4             // byte0 = L2H, byte1 = H2L
    private const val TH_L2H_DIFF_IGI = 8
    private const val EDCCA_TH_L2H_LB = 48
    private const val EDCCA_HL_DIFF_NORMAL = 8

    // --- halrf thermal (tx-power tracking) -------------------------------------------------
    // A 2-phase trigger toggled by tmTrigger each callback: ARM (read meter, set RF 0x42[17:16]=3)
    // then, the next tick, CALLBACK (read the now-settled meter, run the thermal tracking method).
    private const val REG_RF_T_METER = 0x42          // RF 0x42 (= BB 0x2908)
    private const val RF_T_METER_TRIG = 0x3          // ARM sets [17:16]=3, CALLBACK reads [15:10]
    private const val THERMAL_FIELD = 0xFC00
    private const val REG_OFDM_TX_AGC = 0x0C94       // R_0xc94 [6:1] = absolute_ofdm_swing_idx & 0x3f
    private const val REG_OFDM_BB_SWING = 0x0C1C     // REG_A_TX_SCALE_JAGUAR [31:21]
    private const val AVG_THERMAL_NUM_8821C = 4
    private const val IQK_THRESHOLD = 8
    private const val TXPWR_TRACK_TABLE_SIZE = 30
    private const val IEEE80211_CCK_RATE_1MB = 0x02
    private const val IEEE80211_OFDM_RATE_6MB = 0x0C
    private val CCK_RATES = intArrayOf(0x02, 0x04, 0x0B, 0x16)   // IS_CCK_RATE 1/2/5.5/11M

    // --- dyn-bw indication (bw-fixed) ------------------------------------------------------
    private const val REG_BW_FIXED = 0x0840          // [3:0]=pri-ch (20 MHz->0) ; BIT4 = enable

    // --- env-monitor NHM/CLM/FAHM ----------------------------------------------------------
    private const val REG_CCX_CTRL = 0x0994          // [0]=CLM trig [1]=NHM trig [2]=FAHM trig
    private const val REG_CCX_PERIOD = 0x0990        // [31:16]=NHM period [15:0]=CLM period
    private const val REG_NHM_RDY = 0x0FB4           // NHM ready BIT16 (+ duration [15:0])
    private val REG_NHM_RPT = intArrayOf(0x0FA8, 0x0FAC, 0x0FB0)   // NHM report words
    private const val REG_CLM_RDY = 0x0FA4           // CLM ready BIT16 (+ result [15:0])
    private const val REG_FAHM_RDY = 0x1F98          // FAHM ready BIT31 (+ denom [15:0])
    private const val REG_FAHM_RPT = 0x1F80          // FAHM report base (6 dwords)
    private const val REG_FAHM_CTRL = 0x1CF8         // FAHM period [23:8]
    private const val NHM_PERIOD_MAX = 0xFFFE
    private const val CLM_PERIOD_MAX = 0xFFFF
    // NHM/FAHM set_th_reg targets (IGI-changed threshold recompute, mirrors Dm nhmInit/fahmInit)
    private const val REG_NHM_TH0 = 0x0998
    private const val REG_NHM_TH4 = 0x099C
    private const val REG_NHM_TH8 = 0x09A0
    private const val REG_FAHM_TH0 = 0x1C38
    private const val REG_FAHM_TH3 = 0x1C78
    private const val REG_FAHM_TH6 = 0x1C7C
    private const val REG_FAHM_TH8 = 0x1CB8

    private fun setBb(t: Rtl8821cuTransport, addr: Int, mask: Int, value: Int) =
        Rtl8821cuDm.setBbReg(t, addr, mask, value)

    private fun getBb(t: Rtl8821cuTransport, addr: Int, mask: Int): Int =
        Rtl8821cuDm.getBbReg(t, addr, mask)

    private fun nhmSetTh(t: Rtl8821cuTransport, igi: Int) {
        val th = Rtl8821cuDm.nhmThBackground(igi)
        setBb(t, REG_NHM_TH0, Rtl8821cuDm.MASK_DWORD, Rtl8821cuDm.b2d(th[3], th[2], th[1], th[0]))
        setBb(t, REG_NHM_TH4, Rtl8821cuDm.MASK_DWORD, Rtl8821cuDm.b2d(th[7], th[6], th[5], th[4]))
        setBb(t, REG_NHM_TH8, 0xFF, th[8])
        setBb(t, REG_CCX_CTRL, 0xFFFF0000.toInt(), Rtl8821cuDm.b2d(0, 0, th[10], th[9]))
    }

    private fun fahmSetTh(t: Rtl8821cuTransport, igi: Int) {
        val th = Rtl8821cuDm.nhmThBackground(igi)
        setBb(t, REG_FAHM_TH0, 0xFFFFFF00.toInt(), Rtl8821cuDm.b2d(0, th[2], th[1], th[0]))
        setBb(t, REG_FAHM_TH3, 0xFFFFFF00.toInt(), Rtl8821cuDm.b2d(0, th[5], th[4], th[3]))
        setBb(t, REG_FAHM_TH6, 0xFFFF0000.toInt(), Rtl8821cuDm.b2d(0, 0, th[7], th[6]))
        setBb(t, REG_FAHM_TH8, 0xFFFFFF00.toInt(), Rtl8821cuDm.b2d(0, th[10], th[9], th[8]))
    }

    /** `rtw_mlme.c:4041-4066`, TX side. */
    fun collectTrafficStatistics(trafficStat: Rtl8821cuTrafficStatistics) {
        trafficStat.curTxBytes = trafficStat.txBytes - trafficStat.lastTxBytes
        trafficStat.lastTxBytes = trafficStat.txBytes
        trafficStat.curTxTp = trafficStat.curTxBytes * 8 / 2 / 1024 / 1024
    }

    // ======================================================================
    // member helpers (wire order)
    // ======================================================================

    /** `rtw_hal_sreset_xmit/linked_status_check` — DMA status reads + RX-FIFO pointer. */
    private fun sresetCheck(t: Rtl8821cuTransport) {
        t.read32(REG_TXDMA_STATUS)
        t.read32(REG_RXDMA_STATUS)
        t.read16(REG_RXFF_PTR_V1)
    }

    /** `HW_VAR_RXDMA_AGG_PG_TH` -> `cfg_usb_rx_agg_88xx` (USB mode). */
    private fun usbRxAgg(t: Rtl8821cuTransport) {
        val rxaggUsbTimeout: Int
        val rxaggUsbSize: Int
        if (t.trafficStat.curTxTp < 1) {          // cur_rx_tp is 0 (rtw_traffic_statistics)
            rxaggUsbTimeout = 0x01
            rxaggUsbSize = 0
        } else {
            rxaggUsbTimeout = 0x20
            rxaggUsbSize = 0x05
        }
        val dmaUsbAgg = t.read8(REG_RXDMA_AGG_PG_TH + 3)
        val aggEnable = t.read8(REG_TXDMA_PQ_MAP)
        val value32 = t.read32(REG_RXDMA_AGG_PG_TH)
        t.write32(REG_RXDMA_AGG_PG_TH, value32 or BIT_EN_PRE_CALC)
        t.write8(REG_TXDMA_PQ_MAP, aggEnable or BIT_RXDMA_AGG_EN)
        t.write8(REG_RXDMA_AGG_PG_TH + 3, dmaUsbAgg and BIT_DMA_USB_AGG.inv())
        t.write16(REG_RXDMA_AGG_PG_TH, rxaggUsbSize or (rxaggUsbTimeout shl 8))
    }

    /**
     * `phydm_false_alarm_counter_statistics` (AC): read the FA/CCA/CRC32 counters, the two
     * diagnostic dbg ports, reset the counters, and (first tick) set the crc32-cnt2 spec-rate.
     * Returns `(cnt_all, cnt_cck_fail)`.
     */
    private fun faCntStatistics(t: Rtl8821cuTransport, st: Rtl8821cuWatchdogState): Pair<Int, Int> {
        var cntOfdmFail = 0
        var cntCckFail = 0
        for (addr in FA_READ_SEQ) {
            val value = t.read32(addr)
            if (addr == REG_OFDM_FA) cntOfdmFail = value and 0xFFFF
            if (addr == REG_CCK_FA) cntCckFail = value and 0xFFFF
        }
        val cckEnable = (t.read32(REG_BB_RX_PATH) and CCK_ENABLE) != 0
        val cntAll = cntOfdmFail + (if (cckEnable) cntCckFail else 0)

        // phydm_get_dbg_port_info: dbg port 0x0 (dbg_port0) then 0x209 (EDCCA flag) — diagnostics.
        for (port in intArrayOf(0x0, ADAPTIVITY_DBG_PORT)) {
            Rtl8821cuDm.setBbDbgPort(t, port)
            Rtl8821cuDm.getBbDbgPortVal(t)
            Rtl8821cuDm.releaseBbDbgPort(t)
        }

        // phydm_false_alarm_counter_reg_reset (11AC): OFDM FA, CCK FA, page-F.
        setBb(t, REG_OFDM_FA_RST, 1 shl 17, 1)
        setBb(t, REG_OFDM_FA_RST, 1 shl 17, 0)
        setBb(t, REG_CCK_FA_RST, 1 shl 15, 0)
        setBb(t, REG_CCK_FA_RST, 1 shl 15, 1)
        setBb(t, REG_BB_HW_CNT_RST, 1 shl 0, 1)
        setBb(t, REG_BB_HW_CNT_RST, 1 shl 0, 0)

        if (st.firstTick) {
            // phydm_set_crc32_cnt2_rate: ofdm2=6M (0xb), ht2/vht2 idx 0.
            setBb(t, REG_CRC32_CNT2_RATE, 0x0000F000, SPEC_RATE_6M)
            setBb(t, REG_CRC32_CNT2_RATE, 0x007F0000, 0x0)
            setBb(t, REG_CRC32_CNT2_RATE, 0x0F000000, 0x0)
            setBb(t, REG_CRC32_CNT2_RATE, 0x30000000, 0x0)
        }
        return Pair(cntAll, cntCckFail)
    }

    /**
     * `phydm_dig` — no-link new-IGI from the FA count, clamped to [0x1c, 0x2a]; only writes
     * 0xC50 on a change.
     */
    private fun dig(t: Rtl8821cuTransport, st: Rtl8821cuWatchdogState, cntAll: Int) {
        var igi = st.curIgValue
        if (cntAll > FA_TH[2]) {
            igi += 2
        } else if (cntAll > FA_TH[1]) {
            igi += 1
        } else if (cntAll < FA_TH[0]) {
            igi -= 2
        }
        val newIgi = maxOf(DIG_MIN, minOf(igi, DIG_MAX_OF_MIN))
        if (newIgi != st.curIgValue) {
            if (t.cckNewAgc) {                    // odm_write_dig
                setBb(t, Rtl8821cuDm.R_0xa0c, 0x3F00, newIgi shr 1)
            }
            setBb(t, REG_IGI_A, 0x7F, newIgi)
            st.curIgValue = newIgi
        }
    }

    private fun writeCckPdType2(t: Rtl8821cuTransport, pdTh: Int, csRatio: Int) {
        setBb(t, REG_CCK_PD_TH, 0x3F0000, pdTh)
        setBb(t, REG_CCK_CS_RATIO, 0x1F0000, csRatio)
    }

    /**
     * `phydm_set_cckpd_lv_type2` — read cck_n_rx (0xa2c: BIT18 && BIT22), then the
     * (lv, n_rx)-unchanged early-return. On a real change reset the FA moving-average and write
     * pd_th/cs_ratio.
     */
    private fun setCckpdLvType2(t: Rtl8821cuTransport, st: Rtl8821cuWatchdogState, lv: Int) {
        val cckNRx = if (getBb(t, REG_CCK_N_RX, 1 shl 18) != 0 && getBb(t, REG_CCK_N_RX, 1 shl 22) != 0) 2 else 1
        if (lv == st.cckPdLv && cckNRx == st.cckNRx) return
        st.cckNRx = cckNRx
        st.cckPdLv = lv
        st.cckFaMa = CCK_FA_MA_RESET
        val (csAdd, cs2rOffset, pdTh) = CCKPD_LV2_PARAMS[lv]
        var csRatio = st.aaaDefault + csAdd
        if (cckNRx == 2) {
            csRatio = if (csRatio >= cs2rOffset) csRatio - cs2rOffset else 0
        }
        writeCckPdType2(t, pdTh, csRatio)
    }

    /**
     * `phydm_cck_pd_th` -> `phydm_cckpd_type2` (no-link): fold the CCK-FA count into the moving
     * average, then pick the PD level (LV_1 if MA>1000, LV_0 if MA<500, else hold).
     */
    private fun cckPdTh(t: Rtl8821cuTransport, st: Rtl8821cuWatchdogState, cntCckFail: Int) {
        if (st.cckFaMa == CCK_FA_MA_RESET) {
            st.cckFaMa = cntCckFail
        } else {
            st.cckFaMa = (st.cckFaMa * 3 + cntCckFail) shr 2
        }
        val lv: Int
        if (st.cckFaMa > 1000) {
            lv = CCK_PD_LV1
        } else if (st.cckFaMa < 500) {
            lv = CCK_PD_LV0
        } else {
            return
        }
        setCckpdLvType2(t, st, lv)
    }

    /** `phydm_adaptivity` -> `phydm_set_edcca_threshold` (NORMAL). */
    private fun adaptivity(t: Rtl8821cuTransport, st: Rtl8821cuWatchdogState) {
        val thL2h = maxOf(st.curIgValue + TH_L2H_DIFF_IGI, EDCCA_TH_L2H_LB)
        val thH2l = thL2h - EDCCA_HL_DIFF_NORMAL
        setBb(t, REG_EDCCA, 0x000000FF, thL2h)
        setBb(t, REG_EDCCA, 0x0000FF00, thH2l)
    }

    /** `phydm_masked_rrsr_set_register`. */
    private fun maskedRrsrSetRegister(t: Rtl8821cuTransport, st: Rtl8821cuWatchdogState, rrsrVal: Int) {
        if (st.rrsrValCurr == rrsrVal) return
        st.rrsrValCurr = rrsrVal
        setBb(t, Rtl8821cuDm.R_0x440, 0xFFFFF, rrsrVal)
    }

    /** `phydm_rrsr_mask`, !is_linked (dynamic_rrsr_en = 1). */
    private fun rrsrMask(t: Rtl8821cuTransport, st: Rtl8821cuWatchdogState) {
        maskedRrsrSetRegister(t, st, st.rrsrValInit)
    }

    /**
     * `odm_txpowertracking_check_ce` — a 2-phase trigger toggled by tmTrigger every tick. ARM:
     * read the meter, set RF 0x42[17:16]=3 so it settles for next tick. CALLBACK: the meter has
     * settled -> run the thermal power-tracking callback.
     */
    private fun halrfThermal(t: Rtl8821cuTransport, st: Rtl8821cuWatchdogState) {
        if (!st.tmTrigger) {
            val cur = Rtl8821cuRf.readRf(t, REG_RF_T_METER)
            val data = (cur and (0x3 shl 16).inv()) or (RF_T_METER_TRIG shl 16)
            t.write32(0x0C90, (REG_RF_T_METER shl 20) or (data and 0xFFFFF))
            st.tmTrigger = true
        } else {
            odmTxpowertrackingCallbackThermalMeter(t, st)
            st.tmTrigger = false
        }
    }

    /**
     * `halrf_8821c.c:239-291`, path A: (temperature_up_a, temperature_down_a) for the current
     * channel's band/sub-band.
     */
    fun getDeltaSwingTable8821c(t: Rtl8821cuTransport): Pair<IntArray, IntArray> {
        val caliInfo = t.rfCalibrateInfo
        val channel = t.currentChannel ?: 0
        var temperatureUpA = caliInfo.deltaSwingTableIdx2gaP
        var temperatureDownA = caliInfo.deltaSwingTableIdx2gaN
        if (channel in 36..64) {
            temperatureUpA = caliInfo.deltaSwingTableIdx5gaP[0]
            temperatureDownA = caliInfo.deltaSwingTableIdx5gaN[0]
        } else if (channel in 100..144) {
            temperatureUpA = caliInfo.deltaSwingTableIdx5gaP[1]
            temperatureDownA = caliInfo.deltaSwingTableIdx5gaN[1]
        } else if (channel in 149..177) {
            temperatureUpA = caliInfo.deltaSwingTableIdx5gaP[2]
            temperatureDownA = caliInfo.deltaSwingTableIdx5gaN[2]
        }
        return Pair(temperatureUpA, temperatureDownA)
    }

    /** `halphyrf_ce.c:171-369`, path A. */
    fun odmGetTrackingTable(t: Rtl8821cuTransport, st: Rtl8821cuWatchdogState, thermalValue: Int, delta: Int) {
        val caliInfo = t.rfCalibrateInfo
        val (pwrtrkTabUpA, pwrtrkTabDownA) = getDeltaSwingTable8821c(t)
        if (thermalValue > st.eepromThermal) {
            for (p in 0 until Rtl8821cuDm.MAX_PATH_NUM_8821C) {
                caliInfo.deltaPowerIndexLast[p] = caliInfo.deltaPowerIndex[p]
                caliInfo.deltaPowerIndex[p] = pwrtrkTabUpA[delta]
                caliInfo.absoluteOfdmSwingIdx[p] = pwrtrkTabUpA[delta]
            }
        } else {
            for (p in 0 until Rtl8821cuDm.MAX_PATH_NUM_8821C) {
                caliInfo.deltaPowerIndexLast[p] = caliInfo.deltaPowerIndex[p]
                caliInfo.deltaPowerIndex[p] = -1 * pwrtrkTabDownA[delta]
                caliInfo.absoluteOfdmSwingIdx[p] = -1 * pwrtrkTabDownA[delta]
            }
        }
    }

    /** `halrf_8821c.c:59-121`. */
    fun getMixModeTxAgcBbSwingOffset8821c(
        t: Rtl8821cuTransport, rfPath: Int,
        txPowerIndexOffestUpperBound: Int, txPowerIndexOffestLowerBound: Int
    ) {
        val caliInfo = t.rfCalibrateInfo
        val bbSwingUpperBound = caliInfo.defaultOfdmIndex + 10
        val bbSwingLowerBound = 0
        var txAgcIndex = 0
        var txBbSwingIndex = caliInfo.defaultOfdmIndex
        var upper = txPowerIndexOffestUpperBound
        var lower = txPowerIndexOffestLowerBound
        if (upper > 0xF) upper = 0xF
        if (lower < -15) lower = -15
        val absolute = caliInfo.absoluteOfdmSwingIdx[rfPath]
        if (absolute in 0..upper) {
            txAgcIndex = absolute
            txBbSwingIndex = caliInfo.defaultOfdmIndex
        } else if (absolute >= 0 && absolute > upper) {
            txAgcIndex = upper
            caliInfo.remnantOfdmSwingIdx[rfPath] = absolute - upper
            txBbSwingIndex = caliInfo.defaultOfdmIndex + caliInfo.remnantOfdmSwingIdx[rfPath]
            if (txBbSwingIndex > bbSwingUpperBound) {
                txBbSwingIndex = bbSwingUpperBound
            }
        } else if (absolute < 0 && absolute >= lower) {
            txAgcIndex = absolute
            txBbSwingIndex = caliInfo.defaultOfdmIndex
        } else if (absolute < 0 && absolute < lower) {
            txAgcIndex = lower
            caliInfo.remnantOfdmSwingIdx[rfPath] = absolute - lower
            if (caliInfo.defaultOfdmIndex > caliInfo.remnantOfdmSwingIdx[rfPath] * -1) {
                txBbSwingIndex = caliInfo.defaultOfdmIndex + caliInfo.remnantOfdmSwingIdx[rfPath]
            } else {
                txBbSwingIndex = bbSwingLowerBound
            }
        }
        caliInfo.absoluteOfdmSwingIdx[rfPath] = txAgcIndex
        caliInfo.bbSwingIdxOfdm[rfPath] = txBbSwingIndex
    }

    /**
     * `halrf_8821c.c:123-237`, MIX_MODE, not mp_mode, no forced rate, no linked client: tx_rate is
     * rf->p_rate_index, its section from mgn_rate_to_rs.
     */
    fun odmTxPwrTrackSetPwr8821c(t: Rtl8821cuTransport, st: Rtl8821cuWatchdogState, rfPath: Int) {
        val caliInfo = t.rfCalibrateInfo
        val txRate = st.pRateIndex
        val rs = if (txRate in CCK_RATES) "cck" else "ofdm"
        val info = st.info ?: return
        val channel = t.currentChannel ?: 0
        var txPowerIndex = Rtl8821cuTxPower.phyGetTxPowerIndex(info, rfPath, rs, channel)
        if (txPowerIndex >= 63) txPowerIndex = 63
        val txPowerIndexOffestUpperBound = 63 - txPowerIndex
        val txPowerIndexOffestLowerBound = 0 - txPowerIndex
        getMixModeTxAgcBbSwingOffset8821c(
            t, rfPath, txPowerIndexOffestUpperBound, txPowerIndexOffestLowerBound
        )
        setBb(t, REG_OFDM_TX_AGC, 0x7E, caliInfo.absoluteOfdmSwingIdx[rfPath] and 0x3F)
        setBb(
            t, REG_OFDM_BB_SWING, 0xFFE00000.toInt(),
            Rtl8821cuDm.txScalingTableJaguar[caliInfo.bbSwingIdxOfdm[rfPath]]
        )
    }

    /** `halrf_8821c.c:293-307`. */
    fun aacCheck8821c(t: Rtl8821cuTransport, st: Rtl8821cuWatchdogState) {
        if (!st.aacChecked) {
            val temp = (Rtl8821cuRf.readRf(t, 0xC9) and 0xF8) shr 3
            if (temp < 4 || temp > 7) {
                Rtl8821cuRf.writeRfMasked(t, 0xCA, 1 shl 19, 0x0)
                Rtl8821cuRf.writeRfMasked(t, 0xB2, 0x7C000, 0x6)
            }
            st.aacChecked = true
        }
    }

    /** `halrf_8821c.c:332-340`, the `#if 1` arm. */
    private fun phyLcCalibrate8821c(t: Rtl8821cuTransport, st: Rtl8821cuWatchdogState) {
        aacCheck8821c(t, st)
        Rtl8821cuRf.writeRf(t, 0xCC, 0x2018)
        Rtl8821cuRf.writeRf(t, 0xC4, 0x8F602)
        Rtl8821cuRf.writeRf(t, 0xCC, 0x201C)
    }

    /** `halrf.c:2018-2187`: mp_mode 0, no MP hooks, HAL_RF_LCK set. */
    fun halrfLckTrigger(t: Rtl8821cuTransport, st: Rtl8821cuWatchdogState) {
        if (st.rfkForbidden) return
        if (t.bScanInProcess) return
        val caliInfo = t.rfCalibrateInfo
        if (!caliInfo.isLckInProgress) {
            caliInfo.isLckInProgress = true
            phyLcCalibrate8821c(t, st)
            caliInfo.isLckInProgress = false
        }
    }

    /**
     * `halphyrf_ce.c:409-853`, 8821C path A, txpowertrack_control set, not linked (no IQK).
     */
    fun odmTxpowertrackingCallbackThermalMeter(t: Rtl8821cuTransport, st: Rtl8821cuWatchdogState) {
        val caliInfo = t.rfCalibrateInfo
        var thermalValue = (Rtl8821cuRf.readRf(t, REG_RF_T_METER) and THERMAL_FIELD) shr 10
        val thermalValueTemp = thermalValue + st.thermalOffset
        if (thermalValueTemp > 63) {
            thermalValue = 63
        } else if (thermalValueTemp < 0) {
            thermalValue = 0
        } else {
            thermalValue = thermalValueTemp
        }
        if (st.eepromThermal == 0xFF) return
        caliInfo.thermalValueAvg[caliInfo.thermalValueAvgIndex] = thermalValue
        caliInfo.thermalValueAvgIndex += 1
        if (caliInfo.thermalValueAvgIndex == AVG_THERMAL_NUM_8821C) {
            caliInfo.thermalValueAvgIndex = 0
        }
        var thermalValueAvg = 0
        var thermalValueAvgCount = 0
        for (i in 0 until AVG_THERMAL_NUM_8821C) {
            if (caliInfo.thermalValueAvg[i] != 0) {
                thermalValueAvg += caliInfo.thermalValueAvg[i]
                thermalValueAvgCount += 1
            }
        }
        if (thermalValueAvgCount != 0) {
            thermalValue = thermalValueAvg / thermalValueAvgCount
        }
        val delta = abs(thermalValue - caliInfo.thermalValue)
        val deltaLck = abs(thermalValue - caliInfo.thermalValueLck)
        if (!t.bScanInProcess && !st.rfkForbidden) {
            if (deltaLck >= IQK_THRESHOLD) {
                caliInfo.thermalValueLck = thermalValue
                // c.phy_lc_calibrate; the 8821A exclusion does not cover the 8821C.
                halrfLckTrigger(t, st)
            }
        }
        if (delta > 0) {
            var d = abs(thermalValue - st.eepromThermal)
            if (d >= TXPWR_TRACK_TABLE_SIZE) {
                d = TXPWR_TRACK_TABLE_SIZE - 1
            }
            odmGetTrackingTable(t, st, thermalValue, d)
            for (p in 0 until Rtl8821cuDm.MAX_PATH_NUM_8821C) {
                if (caliInfo.deltaPowerIndex[p] == caliInfo.deltaPowerIndexLast[p]) {
                    caliInfo.powerIndexOffset[p] = 0
                } else {
                    caliInfo.powerIndexOffset[p] = caliInfo.deltaPowerIndex[p] - caliInfo.deltaPowerIndexLast[p]
                }
            }
        } else {
            for (p in 0 until Rtl8821cuDm.MAX_PATH_NUM_8821C) {
                caliInfo.powerIndexOffset[p] = 0
            }
        }
        if (caliInfo.powerIndexOffset.any { it != 0 }) {
            for (p in 0 until Rtl8821cuDm.MAX_PATH_NUM_8821C) {   // odm_pwrtrk_method, MIX_MODE
                odmTxPwrTrackSetPwr8821c(t, st, p)
            }
        }
        caliInfo.thermalValue = thermalValue
    }

    /** `phydm_dyn_bw_indication` -> `phydm_bw_fixed_setting`: pri-ch 0 (20 MHz) then enable. */
    private fun dynBwIndication(t: Rtl8821cuTransport) {
        setBb(t, REG_BW_FIXED, 0xF, 0x0)
        setBb(t, REG_BW_FIXED, 1 shl 4, 0x1)
    }

    /**
     * `phydm_{nhm,clm}_get_result` — clear the trigger bit, poll the ready flag (BIT16), and read
     * the report words only when ready.
     */
    private fun ccxGetResult(t: Rtl8821cuTransport, trigBit: Int, rdyReg: Int, rptRegs: IntArray) {
        setBb(t, REG_CCX_CTRL, trigBit, 0)
        if ((t.read32(rdyReg) and (1 shl 16)) != 0) {
            for (r in rptRegs) t.read32(r)
            t.read32(rdyReg)                     // duration/result re-read when ready
        }
    }

    /** `phydm_{nhm,clm,fahm}_trigger` — clear then set the trigger bit. */
    private fun ccxTrigger(t: Rtl8821cuTransport, trigBit: Int) {
        setBb(t, REG_CCX_CTRL, trigBit, 0)
        setBb(t, REG_CCX_CTRL, trigBit, 1)
    }

    /**
     * `phydm_env_mntr_watchdog` — the NHM/CLM/FAHM measurement engines, in order NHM-get/set,
     * CLM-get/set, NHM-trig, CLM-trig, then FAHM (get/set/trig).
     */
    private fun envMntr(t: Rtl8821cuTransport, st: Rtl8821cuWatchdogState) {
        // NHM get + mntr_set
        ccxGetResult(t, 1 shl 1, REG_NHM_RDY, REG_NHM_RPT)
        if (!st.nhmIncludeSet) {
            setBb(t, REG_CCX_CTRL, 0xF00, 0x1)   // CNT_ALL + ccx-enable (identity)
            st.nhmIncludeSet = true
        }
        if (st.nhmPeriod != NHM_PERIOD_MAX) {
            setBb(t, REG_CCX_PERIOD, 0xFFFF0000.toInt(), NHM_PERIOD_MAX)
            st.nhmPeriod = NHM_PERIOD_MAX
        }
        var igi = t.read32(REG_IGI_A) and 0x7F         // nhm th_update_chk
        if (igi != st.nhmIgi) {
            st.nhmIgi = igi
            nhmSetTh(t, igi)                           // IGI moved -> rewrite the threshold curve
        }
        // CLM get + mntr_set (period already 0xffff from init -> suppressed)
        ccxGetResult(t, 1 shl 0, REG_CLM_RDY, IntArray(0))
        if (st.clmPeriod != CLM_PERIOD_MAX) {
            setBb(t, REG_CCX_PERIOD, 0x0000FFFF, CLM_PERIOD_MAX)
            st.clmPeriod = CLM_PERIOD_MAX
        }
        ccxTrigger(t, 1 shl 1)                         // NHM trigger
        ccxTrigger(t, 1 shl 0)                         // CLM trigger
        // FAHM get + mntr_set + trig (FAHM is ready in the capture -> denom + 6 report dwords)
        if ((t.read32(REG_FAHM_RDY) and (1 shl 31)) != 0) {
            t.read32(REG_FAHM_RDY)                     // denominator [15:0]
            for (i in 0 until 6) {
                t.read32(REG_FAHM_RPT + i * 4)
            }
        }
        if (!st.fahmIncludeSet) {
            setBb(t, REG_CCX_CTRL, 0xE0, 0x1)          // INCLUDE_FA
            st.fahmIncludeSet = true
        }
        if (st.fahmPeriod != NHM_PERIOD_MAX) {
            setBb(t, REG_FAHM_CTRL, 0xFFFF00, NHM_PERIOD_MAX)
            st.fahmPeriod = NHM_PERIOD_MAX
        }
        igi = t.read32(REG_IGI_A) and 0x7F             // fahm th_update_chk
        if (igi != st.fahmIgi) {
            st.fahmIgi = igi
            fahmSetTh(t, igi)                          // IGI moved -> rewrite the FAHM threshold
        }
        ccxTrigger(t, 1 shl 2)                         // FAHM trigger
    }

    /**
     * `hal_dm.c:1722-1763`: in monitor every iface's tx_rate is IEEE80211_CCK_RATE_1MB, so the
     * tracking rate resolves to 1M on 2.4 GHz and 6M on 5G.
     */
    private fun rtwPhydmPwrTrackingRateCheck(t: Rtl8821cuTransport): Int {
        var txRate = 0xFF
        val ifTxRate = IEEE80211_CCK_RATE_1MB
        if (ifTxRate < txRate) {
            val channel = t.currentChannel ?: 0
            if (channel > 14) {                        // 5G limit ofdm rate
                if (ifTxRate !in CCK_RATES) txRate = ifTxRate
            } else {
                txRate = ifTxRate
            }
        }
        if (txRate == 0xFF) txRate = IEEE80211_OFDM_RATE_6MB
        return txRate
    }

    /**
     * One dynamic-check watchdog tick, in wire order. `phydm_noisy_detection` / `phydm_dig`
     * (no change) / `phydm_cfo_tracking` are software-silent here.
     */
    fun tick(t: Rtl8821cuTransport, st: Rtl8821cuWatchdogState) {
        // rtw_dynamic_check_timer_handlder collects the statistics before queueing the work.
        collectTrafficStatistics(t.trafficStat)
        sresetCheck(t)
        usbRxAgg(t)
        t.read32(REG_RCR)                              // hw_var_rcr_get (interleaved)
        // rtw_phydm_watchdog, not linked
        st.pRateIndex = rtwPhydmPwrTrackingRateCheck(t)
        val (cntAll, cntCckFail) = faCntStatistics(t, st)
        dig(t, st, cntAll)
        cckPdTh(t, st, cntCckFail)
        adaptivity(t, st)
        rrsrMask(t, st)
        halrfThermal(t, st)
        dynBwIndication(t)
        envMntr(t, st)
        st.firstTick = false
    }
}
