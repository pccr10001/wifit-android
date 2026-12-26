package li.power.app.wifitandroid.chips.rtl8821au

import li.power.app.wifitandroid.chips.Rtl8821auConstants as C
import li.power.app.wifitandroid.chips.Rtl8821auInitvals as IV
import li.power.app.wifitandroid.chips.Rtl8821auTxpowertrack as TPT
import li.power.app.wifitandroid.chips.common.*

object Rtl8821auRf {
    const val RF_PATH_A = 0
    const val RF_PATH_B = 1
    const val RF_CHNLBW = 0x18
    const val RF_APK_JAGUAR = 0x63
    const val RFREG_WRITE_MASK = 0x000FFFFF
    const val REG_HSSI_READ = 0x08B0
    private val RF3WIRE = intArrayOf(0x0C90, 0x0E90)
    private val PI_MODE_REG = intArrayOf(0x0C00, 0x0E00)
    private val SI_READBACK = intArrayOf(0x0D08, 0x0D48)
    private val PI_READBACK = intArrayOf(0x0D04, 0x0D44)

    fun queryBb(t: Rtl8821auTransport, reg: Int, mask: Int): Int =
        (t.read32(reg) and mask) ushr Integer.numberOfTrailingZeros(mask)

    fun setBb(t: Rtl8821auTransport, reg: Int, mask: Int, value: Int) {
        if (mask == -1) { t.write32(reg, value); return }
        val cur = t.read32(reg)
        t.write32(reg, (cur and mask.inv()) or ((value shl Integer.numberOfTrailingZeros(mask)) and mask))
    }

    private fun rfSerialRead(t: Rtl8821auTransport, path: Int, offset: Int): Int {
        val isPi = queryBb(t, PI_MODE_REG[path], 0x4) != 0
        setBb(t, REG_HSSI_READ, 0xFF, offset and 0xFF)
        val rb = if (isPi) PI_READBACK[path] else SI_READBACK[path]
        return queryBb(t, rb, 0x000FFFFF)
    }

    fun queryRfReg(t: Rtl8821auTransport, path: Int, addr: Int, mask: Int): Int =
        (rfSerialRead(t, path, addr) and mask) ushr Integer.numberOfTrailingZeros(mask)

    fun setRfReg(t: Rtl8821auTransport, path: Int, addr: Int, mask: Int, valueIn: Int) {
        if (mask == 0) return
        var value = valueIn
        if (mask != RFREG_WRITE_MASK) {
            val orig = rfSerialRead(t, path, addr)
            value = (orig and mask.inv()) or (value shl Integer.numberOfTrailingZeros(mask))
        }
        t.write32(RF3WIRE[path], (((addr and 0xFF) shl 20) or (value and 0xFFFFF)) and 0x0FFFFFFF)
    }

    private fun delayUs(us: Int) {
        if (us >= 1000) try { Thread.sleep((us / 1000).toLong()) } catch (_: InterruptedException) { }
        else try { Thread.sleep(0, us * 1000) } catch (_: InterruptedException) { }
    }

    fun odmConfigRfReg8821a(t: Rtl8821auTransport, addr: Int, data: Int) {
        when (addr) {
            0xFE, 0xFFE -> delayUs(50_000)
            0xFD -> delayUs(5_000)
            0xFC -> delayUs(1_000)
            0xFB, 0xFA, 0xF9 -> { }
            else -> setRfReg(t, RF_PATH_A, addr, RFREG_WRITE_MASK, data)
        }
    }

    fun phyRfConfig(t: Rtl8821auTransport, params: JaguarParams) {
        Rtl8821auPhyCond.applyTable(IV.RF_RADIOA, { a, d -> odmConfigRfReg8821a(t, a, d) }, params)
    }

    fun odmConfigRfWithTxPwrTrackHeaderFile(cali: DmRfCalibration) {
        cali.deltaSwingTableIdx2gaP = TPT.g_delta_swing_table_idx_mp_2ga_p_txpowertrack_usb_8821a
        cali.deltaSwingTableIdx2gaN = TPT.g_delta_swing_table_idx_mp_2ga_n_txpowertrack_usb_8821a
        cali.deltaSwingTableIdx2gbP = TPT.g_delta_swing_table_idx_mp_2gb_p_txpowertrack_usb_8821a
        cali.deltaSwingTableIdx2gbN = TPT.g_delta_swing_table_idx_mp_2gb_n_txpowertrack_usb_8821a
        cali.deltaSwingTableIdx2gCckAP = TPT.g_delta_swing_table_idx_mp_2g_cck_a_p_txpowertrack_usb_8821a
        cali.deltaSwingTableIdx2gCckAN = TPT.g_delta_swing_table_idx_mp_2g_cck_a_n_txpowertrack_usb_8821a
        cali.deltaSwingTableIdx2gCckBP = TPT.g_delta_swing_table_idx_mp_2g_cck_b_p_txpowertrack_usb_8821a
        cali.deltaSwingTableIdx2gCckBN = TPT.g_delta_swing_table_idx_mp_2g_cck_b_n_txpowertrack_usb_8821a
        for (i in 0 until 3) {
            cali.deltaSwingTableIdx5gaP[i] = TPT.g_delta_swing_table_idx_mp_5ga_p_txpowertrack_usb_8821a[i]
            cali.deltaSwingTableIdx5gaN[i] = TPT.g_delta_swing_table_idx_mp_5ga_n_txpowertrack_usb_8821a[i]
            cali.deltaSwingTableIdx5gbP[i] = TPT.g_delta_swing_table_idx_mp_5gb_p_txpowertrack_usb_8821a[i]
            cali.deltaSwingTableIdx5gbN[i] = TPT.g_delta_swing_table_idx_mp_5gb_n_txpowertrack_usb_8821a[i]
        }
    }
}
