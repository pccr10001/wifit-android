package li.power.app.wifitandroid.chips.rtl8821cu

import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuTables.RADIOA_TBL

/**
 * RTL8821CU RF radio-A init — init_rf_reg (the RF half of rtl8821c_phy_init).
 *
 * [SRC] hal/rtl8821c/rtl8821c_phy.c:207 _init_phy_parameter_rf -> odm_config_rf_radioa_8821c ->
 * odm_config_rf_reg_8821c -> config_phydm_write_rf_reg_8821c. RF registers are written through
 * the path-A LSSI 3-wire port (0x0C90), packed as (addr[7:0] << 20) | data[19:0]. Table addresses
 * 0xFE / 0xFFE are delay opcodes. The Tx-power-track config that follows only fills software tables.
 */
object Rtl8821cuRf {
    private const val REG_LSSI_WRITE_A = 0x0C90 // rA_LSSIWrite_Jaguar — path-A RF 3-wire write port
    private const val SI_READ_A_BASE = 0x2800 // config_phydm_read_rf_reg_8821c: BB read base + (addr<<2)
    private const val RFREGOFFSETMASK = 0xFFFFF
    private const val INVALID_RF_DATA = -1 // 0xFFFFFFFF [SRC] phydm_api.h:76

    /** config_phydm_write_rf_reg_8821c [SRC] phydm_hal_api8821c.c (full-mask path): pack the RF
     * address into bits [27:20] and data into [19:0], write the LSSI port. */
    fun writeRf(t: Rtl8821cuTransport, addr: Int, data: Int) {
        t.write32(REG_LSSI_WRITE_A, (((addr and 0xFF) shl 20) or (data and RFREGOFFSETMASK)) and 0x0FFFFFFF)
    }

    /** config_phydm_read_rf_reg_8821c [SRC] phydm_hal_api8821c.c (path A): the RF readback is a
     * direct BB read at 0x2800 + (addr<<2) — e.g. RF 0xef reads back at 0x2bbc. */
    fun readRf(t: Rtl8821cuTransport, addr: Int): Int =
        t.read32(SI_READ_A_BASE + ((addr and 0xFF) shl 2)) and RFREGOFFSETMASK

    /** [SRC] phydm_hal_api8821c.h:25. */
    fun configPhydmReadRfCheck8821c(data: Int): Boolean = data != INVALID_RF_DATA

    /** config_phydm_write_rf_reg_8821c masked path — a partial mask read-modify-writes the RF reg
     * (read the full reg via readRf, merge the field at the mask's lowest bit, LSSI-write).
     * A full-mask (RFREGOFFSETMASK) write skips the read, same as writeRf. */
    fun writeRfMasked(t: Rtl8821cuTransport, addr: Int, mask: Int, data: Int) {
        var out = data
        val m = mask and RFREGOFFSETMASK
        if (m != RFREGOFFSETMASK) {
            val shift = Integer.numberOfTrailingZeros(m)
            out = (readRf(t, addr) and m.inv()) or (out shl shift)
        }
        writeRf(t, addr, out)
    }

    private fun delayMs(ms: Int) {
        try {
            Thread.sleep(ms.toLong())
        } catch (_: InterruptedException) {
        }
    }

    /** init_rf_reg [SRC] rtl8821c_phy.c:207 — apply the RF radio-A table via the conditional
     * walker; odm_config_rf_reg_8821c [SRC] phydm_regconfig8821c.c:57-74 (non-offload path). */
    fun configRadioa(t: Rtl8821cuTransport, cfg: PhyCondConfig) {
        Rtl8821cuPhyCond.walk(RADIOA_TBL, cfg) { addr, data ->
            val a = addr.toInt()
            when (a) {
                0xFFE -> delayMs(50) // ODM_sleep_ms(50)
                0xFE -> { } // ODM_sleep_us(100)
                else -> writeRf(t, a, data.toInt()) // then ODM_delay_us(1)
            }
        }
    }

    // delta_swingidx_mp_*_txpwrtrk_8821c tables [SRC] halhwimg8821c_rf.c:2784-3045.
    val delta_swingidx_mp_2ga_p_txpwrtrk_8821c = intArrayOf(
        0, 1, 1, 1, 1, 2, 2, 2, 3, 3, 3, 3, 4, 4, 5, 5, 5, 5, 6, 6, 6, 7, 7, 7, 8, 8, 9, 9, 9, 9)
    val delta_swingidx_mp_2ga_n_txpwrtrk_8821c = intArrayOf(
        0, 0, 0, 1, 1, 1, 2, 2, 2, 3, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 6, 6, 6, 7, 7, 8, 8, 9)
    val delta_swingidx_mp_5ga_p_txpwrtrk_8821c: Array<IntArray> = arrayOf(
        intArrayOf(0, 1, 1, 2, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 11, 11, 12, 12, 12, 12, 12, 12, 12),
        intArrayOf(0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 5, 6, 7, 7, 8, 8, 9, 10, 10, 11, 11, 12, 12, 12, 12, 12, 12, 12, 12),
        intArrayOf(0, 1, 1, 1, 2, 3, 3, 3, 4, 4, 4, 5, 6, 6, 7, 7, 8, 8, 9, 10, 10, 11, 11, 12, 12, 12, 12, 12, 12, 12))
    val delta_swingidx_mp_5ga_n_txpwrtrk_8821c: Array<IntArray> = arrayOf(
        intArrayOf(0, 1, 1, 2, 3, 3, 3, 4, 4, 5, 5, 6, 6, 6, 7, 8, 8, 8, 9, 9, 9, 10, 10, 11, 11, 12, 12, 12, 12, 12),
        intArrayOf(0, 1, 1, 1, 2, 3, 3, 4, 4, 5, 5, 5, 6, 6, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 12, 12, 12, 12, 12),
        intArrayOf(0, 1, 2, 2, 3, 4, 4, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 9, 10, 10, 11, 11, 12, 12, 12, 12, 12, 12))
    val delta_swingidx_mp_2ga_p_txpwrtrk_type0x20_8821c = intArrayOf(
        0, 1, 1, 1, 1, 2, 2, 2, 3, 3, 3, 3, 4, 4, 5, 5, 5, 5, 6, 6, 6, 7, 7, 7, 8, 8, 9, 9, 9, 9)
    val delta_swingidx_mp_2ga_n_txpwrtrk_type0x20_8821c = intArrayOf(
        0, 0, 0, 1, 1, 1, 2, 2, 2, 3, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 6, 6, 6, 7, 7, 8, 8, 9)
    val delta_swingidx_mp_5ga_p_txpwrtrk_type0x20_8821c: Array<IntArray> = arrayOf(
        intArrayOf(0, 1, 2, 2, 2, 3, 3, 4, 5, 5, 5, 6, 6, 7, 8, 8, 8, 9, 9, 10, 11, 11, 12, 12, 12, 12, 12, 12, 12, 12),
        intArrayOf(0, 1, 2, 2, 3, 4, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 8, 9, 10, 10, 11, 11, 12, 12, 12, 12, 12, 12, 12, 12),
        intArrayOf(0, 1, 1, 1, 2, 3, 3, 3, 4, 4, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 12, 12, 12, 12, 12))
    val delta_swingidx_mp_5ga_n_txpwrtrk_type0x20_8821c: Array<IntArray> = arrayOf(
        intArrayOf(0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6, 6, 6, 7, 8, 8, 8, 9, 9, 9, 10, 10, 11, 11, 12, 12, 12, 12, 12),
        intArrayOf(0, 0, 1, 1, 2, 2, 3, 3, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 12, 12, 12, 12, 12),
        intArrayOf(0, 1, 2, 3, 4, 4, 4, 5, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 9, 10, 10, 11, 11, 12, 12, 12, 12, 12, 12, 12))
    val delta_swingidx_mp_2ga_p_txpwrtrk_type0x28_8821c = intArrayOf(
        0, 1, 1, 1, 1, 2, 2, 2, 3, 3, 3, 3, 4, 4, 5, 5, 5, 5, 6, 6, 6, 7, 7, 7, 8, 8, 9, 9, 9, 9)
    val delta_swingidx_mp_2ga_n_txpwrtrk_type0x28_8821c = intArrayOf(
        0, 0, 0, 1, 1, 1, 2, 2, 2, 3, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 6, 6, 6, 7, 7, 8, 8, 9)
    val delta_swingidx_mp_5ga_p_txpwrtrk_type0x28_8821c: Array<IntArray> = arrayOf(
        intArrayOf(0, 1, 2, 3, 3, 3, 4, 5, 7, 7, 8, 8, 9, 9, 10, 11, 12, 12, 13, 14, 15, 16, 16, 17, 17, 17, 17, 17, 17, 17),
        intArrayOf(0, 1, 2, 3, 3, 4, 4, 5, 6, 7, 8, 9, 10, 10, 11, 13, 13, 14, 15, 15, 16, 16, 17, 17, 17, 17, 17, 17, 17, 17),
        intArrayOf(0, 1, 2, 2, 3, 4, 4, 5, 6, 7, 7, 8, 8, 9, 10, 10, 11, 12, 13, 14, 14, 14, 14, 15, 16, 16, 16, 16, 16, 16))
    val delta_swingidx_mp_5ga_n_txpwrtrk_type0x28_8821c: Array<IntArray> = arrayOf(
        intArrayOf(0, 1, 3, 3, 4, 5, 5, 6, 7, 8, 8, 9, 10, 10, 11, 12, 12, 12, 14, 15, 15, 16, 16, 17, 18, 18, 18, 18, 18, 18),
        intArrayOf(0, 1, 2, 3, 4, 4, 5, 7, 7, 8, 8, 9, 10, 10, 11, 12, 12, 13, 14, 14, 15, 16, 16, 17, 18, 18, 18, 18, 18, 18),
        intArrayOf(0, 1, 2, 3, 4, 6, 6, 6, 6, 7, 8, 9, 10, 11, 11, 12, 12, 13, 14, 14, 15, 16, 16, 17, 18, 18, 18, 18, 18, 18))

    /** [SRC] phydm_hwconfig.c:799-807: the delta-swing tables by dm->rfe_type into
     * t.rf_calibrate_info (path A; MAX_PATH_NUM_8821C is 1). */
    fun odmConfigRfWithTxPwrTrackHeaderFile(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo) {
        val caliInfo = t.rfCalibrateInfo
        when (info.phydmRfeType) {
            0x5 -> {
                caliInfo.deltaSwingTableIdx2gaP = delta_swingidx_mp_2ga_p_txpwrtrk_type0x28_8821c
                caliInfo.deltaSwingTableIdx2gaN = delta_swingidx_mp_2ga_n_txpwrtrk_type0x28_8821c
                caliInfo.deltaSwingTableIdx5gaP = delta_swingidx_mp_5ga_p_txpwrtrk_type0x28_8821c
                caliInfo.deltaSwingTableIdx5gaN = delta_swingidx_mp_5ga_n_txpwrtrk_type0x28_8821c
            }
            0x4 -> {
                caliInfo.deltaSwingTableIdx2gaP = delta_swingidx_mp_2ga_p_txpwrtrk_type0x20_8821c
                caliInfo.deltaSwingTableIdx2gaN = delta_swingidx_mp_2ga_n_txpwrtrk_type0x20_8821c
                caliInfo.deltaSwingTableIdx5gaP = delta_swingidx_mp_5ga_p_txpwrtrk_type0x20_8821c
                caliInfo.deltaSwingTableIdx5gaN = delta_swingidx_mp_5ga_n_txpwrtrk_type0x20_8821c
            }
            else -> {
                caliInfo.deltaSwingTableIdx2gaP = delta_swingidx_mp_2ga_p_txpwrtrk_8821c
                caliInfo.deltaSwingTableIdx2gaN = delta_swingidx_mp_2ga_n_txpwrtrk_8821c
                caliInfo.deltaSwingTableIdx5gaP = delta_swingidx_mp_5ga_p_txpwrtrk_8821c
                caliInfo.deltaSwingTableIdx5gaN = delta_swingidx_mp_5ga_n_txpwrtrk_8821c
            }
        }
    }
}
