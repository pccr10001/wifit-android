package li.power.app.wifitandroid.chips.rtl8821cu

import li.power.app.wifitandroid.chips.common.BringUpException
import li.power.app.wifitandroid.chips.common.u16le

/** RTL8821CU EFUSE read, physical->logical decode and parse chain (wifit3 efuse.py). */
object Rtl8821cuEfuse {
    const val REG_SYS_EEPROM_CTRL = 0x000A
    const val REG_EFUSE_CTRL = 0x0030
    const val REG_LDO_EFUSE_CTRL = 0x0034
    const val REG_WL_BT_PWR_CTRL = 0x0068

    const val EFUSE_SIZE_8821C = 512
    const val EEPROM_SIZE_8821C = 512
    private const val PRTCT_EFUSE_SIZE = 96

    const val RTL_EEPROM_ID = 0x8129
    const val EEPROM_RF_BOARD_OPTION = 0xC1
    const val EEPROM_RF_BT_SETTING = 0xC3
    const val EEPROM_RFE_OPTION = 0xCA
    const val EEPROM_XTAL = 0xB9
    const val EEPROM_THERMAL_METER = 0xBA
    const val EEPROM_TX_BBSWING_2G = 0xC6
    const val EEPROM_TX_BBSWING_5G = 0xC7
    const val DEFAULT_THERMAL_METER = 0x12
    const val EEPROM_MAC_ADDR_8821CU = 0x107

    private const val BIT_BT_FUNC_EN = 1 shl 18
    private const val BIT_AUTOLOAD_SUS = 1 shl 5
    private const val BIT_EF_FLAG = 1 shl 31
    private const val SHIFT_EF_ADDR = 8
    private const val MASK_EF_ADDR = 0x3FF
    private const val BITS_EF_ADDR = MASK_EF_ADDR shl SHIFT_EF_ADDR
    private const val MASK_EF_DATA = 0xFF
    private const val EFUSE_POLL_CNT = 1000000

    // PPG (per-package-gain) physical EFUSE offsets for kfree trim.
    private const val PPG_THERMAL = 0x1EF
    private const val PPG_2G_TXAB = 0x1EE
    private val PPG_5G = intArrayOf(0x1EC, 0x1E8, 0x1E4, 0x1E0, 0x1DC)

    // HalEfuseMask8821C_USB.c Array_MP_8821C_MUSB
    private val ARRAY_MP_8821C_MUSB = intArrayOf(
        0xFF, 0xF3, 0xEF, 0x9E, 0x70, 0x00, 0x00, 0x00,
        0x00, 0x00, 0x00, 0x03, 0xF7, 0x00, 0x00, 0x00,
        0xFF, 0xFF, 0xFF, 0xFF, 0xC0, 0x00, 0x00, 0x00,
        0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00
    )

    private data class BoardInfo(
        val btCoexist: Boolean,
        val rfeType: Int,
        val singleAntPath: Int,
        val antNum: Int
    )

    private fun cfgLdo25(t: Rtl8821cuTransport, enable: Boolean) {
        val v = t.read8(REG_LDO_EFUSE_CTRL + 3)
        t.write8(REG_LDO_EFUSE_CTRL + 3, if (enable) (v or 0x80) else (v and 0x80.inv()))
    }

    private fun switchEfuseBankWifi(t: Rtl8821cuTransport) {
        val rv = t.read8(REG_LDO_EFUSE_CTRL + 1)
        if ((rv and 0x3) == 0) return
        t.write8(REG_LDO_EFUSE_CTRL + 1, rv and 0x3.inv())
        if ((t.read8(REG_LDO_EFUSE_CTRL + 1) and 0x3) != 0) {
            throw RuntimeException("RTL8821CU: switch efuse bank to WIFI failed")
        }
    }

    /** Read `size` physical EFUSE bytes via the REG_EFUSE_CTRL (0x30) indirect controller. */
    fun readHwEfuse(t: Rtl8821cuTransport, offset: Int = 0, size: Int = EFUSE_SIZE_8821C): ByteArray {
        cfgLdo25(t, false)
        var value32 = t.read32(REG_EFUSE_CTRL)
        val out = ByteArray(size)
        for (addr in offset until offset + size) {
            value32 = value32 and (MASK_EF_DATA or BITS_EF_ADDR).inv()
            value32 = value32 or ((addr and MASK_EF_ADDR) shl SHIFT_EF_ADDR)
            t.write32(REG_EFUSE_CTRL, value32 and BIT_EF_FLAG.inv())
            var tmp32 = 0
            var ok = false
            for (i in 0 until EFUSE_POLL_CNT) {
                tmp32 = t.read32(REG_EFUSE_CTRL)
                if ((tmp32 and BIT_EF_FLAG) != 0) {
                    ok = true
                    break
                }
            }
            if (!ok) throw RuntimeException("RTL8821CU: efuse read addr 0x%03x timed out".format(addr))
            out[addr - offset] = (tmp32 and MASK_EF_DATA).toByte()
        }
        return out
    }

    /** Decode the packed physical EFUSE into the 0xFF-initialised logical shadow map. */
    fun eepromParser(phyMap: ByteArray): ByteArray {
        val logMap = ByteArray(EEPROM_SIZE_8821C) { 0xFF.toByte() }
        val endM1 = EFUSE_SIZE_8821C - PRTCT_EFUSE_SIZE - 1
        val end = EFUSE_SIZE_8821C - PRTCT_EFUSE_SIZE
        var idx = 0
        while (true) {
            val hdr = phyMap[idx].toInt() and 0xFF
            val blk: Int
            val wordEn: Int
            if ((hdr and 0x1F) == 0x0F) {
                idx += 1
                val hdr2 = phyMap[idx].toInt() and 0xFF
                if (hdr2 == 0xFF) break
                blk = ((hdr2 and 0xF0) shr 1) or ((hdr shr 5) and 0x07)
                wordEn = hdr2 and 0x0F
            } else {
                blk = (hdr and 0xF0) shr 4
                wordEn = hdr and 0x0F
            }
            if (hdr == 0xFF) break
            idx += 1
            if (idx >= endM1) throw RuntimeException("RTL8821CU: efuse parse overran physical map (header)")
            for (i in 0 until 4) {
                if (((wordEn shr i) and 1) == 0) {
                    val eep = (blk shl 3) + (i shl 1)
                    if (eep + 1 > EEPROM_SIZE_8821C) {
                        throw RuntimeException("RTL8821CU: efuse parse logical idx overflow")
                    }
                    logMap[eep] = phyMap[idx]
                    idx += 1
                    if (idx > endM1) throw RuntimeException("RTL8821CU: efuse parse overran physical map (word lo)")
                    logMap[eep + 1] = phyMap[idx]
                    idx += 1
                    if (idx > end) throw RuntimeException("RTL8821CU: efuse parse overran physical map (word hi)")
                }
            }
        }
        return logMap
    }

    private fun efuseIsMasked(offset: Int): Boolean {
        val r = offset / 16
        val c = (offset % 16) / 2
        val result = if (c < 4) {
            ARRAY_MP_8821C_MUSB[r] and (0x10 shl c)
        } else {
            ARRAY_MP_8821C_MUSB[r] and (0x01 shl (c - 4))
        }
        return !(result > 0)
    }

    private fun rtwMaskMapRead(logMap: ByteArray): ByteArray {
        val data = logMap.copyOf()
        for (i in data.indices) {
            if (efuseIsMasked(i)) data[i] = 0xFF.toByte()
        }
        return data
    }

    private fun parseBoardInfo(
        t: Rtl8821cuTransport, logMap: ByteArray, mapValid: Boolean
    ): BoardInfo {
        val boardOpt = logMap[EEPROM_RF_BOARD_OPTION].toInt() and 0xFF
        var btCoexist = false
        if (mapValid && boardOpt != 0xFF) {
            val pwrCtrl = t.read32(REG_WL_BT_PWR_CTRL)
            val interfaceSel = (boardOpt and 0xE0) shr 5
            btCoexist = interfaceSel == 0x01 && (pwrCtrl and BIT_BT_FUNC_EN) != 0
        }

        val setting = logMap[EEPROM_RF_BT_SETTING].toInt() and 0xFF
        val antNum: Int
        val singleAntPath: Int
        if (mapValid && setting != 0xFF) {
            antNum = if ((setting and (1 shl 0)) != 0) 1 else 2
            singleAntPath = if ((setting and (1 shl 6)) != 0) 1 else 0
        } else {
            antNum = 1
            singleAntPath = 0
        }

        val rfeOpt = logMap[EEPROM_RFE_OPTION].toInt() and 0xFF
        val rfeType = if (mapValid && rfeOpt != 0xFF) {
            rfeOpt
        } else {
            throw BringUpException("efuse", "Empty EFUSE with unknown REF type!!")
        }
        return BoardInfo(btCoexist, rfeType, singleAntPath, antNum)
    }

    /** Autoload-status check, physical dump decoded to logical map, then the parse chain. */
    fun readEfuse(t: Rtl8821cuTransport): Rtl8821cuEfuseInfo {
        val val8 = t.read8(REG_SYS_EEPROM_CTRL)
        val autoloadOk = (val8 and BIT_AUTOLOAD_SUS) != 0
        var physMap = ByteArray(0)
        var logMap = ByteArray(EEPROM_SIZE_8821C) { 0xFF.toByte() }
        if (autoloadOk) {
            switchEfuseBankWifi(t)
            physMap = readHwEfuse(t)
            logMap = eepromParser(physMap)
        }
        logMap = rtwMaskMapRead(logMap)
        val mapValid = u16le(logMap, 0) == RTL_EEPROM_ID
        val bautoloadFailFlag = !mapValid
        val board = parseBoardInfo(t, logMap, mapValid)

        val xtal = logMap[EEPROM_XTAL].toInt() and 0xFF
        val crystalCap = if (mapValid && xtal != 0xFF) xtal else 0
        val therm = logMap[EEPROM_THERMAL_METER].toInt() and 0xFF
        val eepromThermal = if (mapValid && therm != 0xFF) therm else DEFAULT_THERMAL_METER
        val sw2g = logMap[EEPROM_TX_BBSWING_2G].toInt() and 0xFF
        val sw5g = logMap[EEPROM_TX_BBSWING_5G].toInt() and 0xFF
        val txBbswing2g = if (mapValid && sw2g != 0xFF) sw2g else 0
        val txBbswing5g = if (mapValid && sw5g != 0xFF) sw5g else 0

        return Rtl8821cuEfuseInfo(
            bautoloadFailFlag = bautoloadFailFlag,
            logMap = logMap,
            btCoexist = board.btCoexist,
            rfeType = board.rfeType,
            singleAntPath = board.singleAntPath,
            antNum = board.antNum,
            physMap = physMap,
            crystalCap = crystalCap,
            eepromThermal = eepromThermal,
            txBbswing2g = txBbswing2g,
            txBbswing5g = txBbswing5g
        )
    }

    fun macAddress(info: Rtl8821cuEfuseInfo): ByteArray =
        info.logMap.copyOfRange(EEPROM_MAC_ADDR_8821CU, EEPROM_MAC_ADDR_8821CU + 6)

    /** kfree thermal trim added to the raw meter reading (PPG byte 0x1EF); 0 when unfused. */
    fun thermalOffset(info: Rtl8821cuEfuseInfo): Int {
        var pg = info.physMap[PPG_THERMAL].toInt() and 0xFF
        if (pg == 0xFF) return 0
        pg = pg and 0x1F
        return if ((pg and 1) != 0) (pg shr 1) else -(pg shr 1)
    }

    /** 2.4 GHz PPG kfree gain byte (0x1EE); null when unfused (no kfree). */
    fun kfree2gGain(info: Rtl8821cuEfuseInfo): Int? {
        val gain = info.physMap[PPG_2G_TXAB].toInt() and 0xFF
        return if (gain == 0xFF) null else gain
    }

    /** 5 GHz bb_gain for the channel's sub-band (PPG 0x1EC/0x1E8/0x1E4/0x1E0/0x1DC). */
    fun kfree5gGain(info: Rtl8821cuEfuseInfo, channel: Int): Int {
        val off = when {
            channel in 36..48 -> PPG_5G[0]
            channel in 52..64 -> PPG_5G[1]
            channel in 100..120 -> PPG_5G[2]
            channel in 122..144 -> PPG_5G[3]
            else -> PPG_5G[4]
        }
        return info.physMap[off].toInt() and 0xFF
    }

    /** phydm thermal + power trim bank-switch reads; the trim bytes come from the cached physical map. */
    fun readPhyTrim(t: Rtl8821cuTransport, physMap: ByteArray) {
        switchEfuseBankWifi(t)                      // thermal trim @ 0x1EF
        switchEfuseBankWifi(t)                      // power trim 2G @ 0x1EE
        if ((physMap[PPG_2G_TXAB].toInt() and 0xFF) != 0xFF) {
            for (off in PPG_5G) {
                switchEfuseBankWifi(t)
            }
        }
    }
}
