package li.power.app.wifitandroid.chips.rtl8821au

import li.power.app.wifitandroid.dot11.*

import li.power.app.wifitandroid.chips.Rtl8821auConstants as C
import li.power.app.wifitandroid.chips.Rtl8821auEfuseTables as T
import li.power.app.wifitandroid.chips.common.*
import java.security.SecureRandom

class PathTxPwr(
    val cckBase: IntArray = IntArray(0), val bw40Base: IntArray = IntArray(0),
    val cckDiff: IntArray = IntArray(0), val ofdmDiff: IntArray = IntArray(0), val bw20Diff: IntArray = IntArray(0)
)

data class HalVersion(val chipType: Int, val vendorType: Int, val cutVersion: Int)

class ChipParams(
    val crystalCap: Int, val macAddress: String, val versionId: HalVersion,
    val autoloadFail: Boolean, val eepromIdValid: Boolean, val eepromVersion: Int,
    val eepromVid: Int, val eepromPid: Int, val eepromCustomerId: Int, val eepromSubcustomerId: Int,
    val customerId: Int, val regulatory: Int, val interfaceSel: Int, val channelPlan: Int,
    val countryCode: String, val thermalMeter: Int, val thermalMeterIgnore: Boolean,
    val remoteWakeup: Boolean, val usbModeSwitch: Boolean, val usbTypeAntenna: Int,
    val usbTypeWmode: Int, val usbTypeDisable11ac: Boolean, val paType2g: Int, val lnaType2g: Int,
    val paType5g: Int, val lnaType5g: Int, val externalPa2g: Boolean, val externalLna2g: Boolean,
    val externalPa5g: Boolean, val externalLna5g: Boolean, val btCoexist: Boolean, val btAntNum: Int,
    val txPower: PathTxPwr, val txPower5g: PathTxPwr,
    val bbSwing2g: Pair<Int, Int>, val bbSwing5g: Pair<Int, Int>,
    val extLna2g: Boolean, val boardType: Int
)

object Rtl8821auEfuse {
    private const val ODM_BOARD_BT = 1 shl 2
    private const val ODM_BOARD_EXT_PA_2G = 1 shl 3
    private const val ODM_BOARD_EXT_LNA_2G = 1 shl 4
    private const val ODM_BOARD_EXT_PA_5G = 1 shl 6
    private const val ODM_BOARD_EXT_LNA_5G = 1 shl 7

    fun readEFuseByte(t: Rtl8821auTransport, addr: Int): Int {
        t.write8(C.REG_EFUSE_CTRL + 1, addr and 0xFF)
        var v = t.read8(C.REG_EFUSE_CTRL + 2)
        t.write8(C.REG_EFUSE_CTRL + 2, ((addr ushr 8) and 0x03) or (v and 0xFC))
        v = t.read8(C.REG_EFUSE_CTRL + 3)
        t.write8(C.REG_EFUSE_CTRL + 3, v and 0x7F)
        var value32 = t.read32(C.REG_EFUSE_CTRL)
        var retry = 0
        while (((value32 ushr 24) and 0x80) == 0 && retry < 10000) {
            value32 = t.read32(C.REG_EFUSE_CTRL)
            retry++
        }
        value32 = t.read32(C.REG_EFUSE_CTRL)
        return value32 and 0xFF
    }

    fun efuseOneByteRead(t: Rtl8821auTransport, addr: Int, versionId: HalVersion): Int {
        if (versionId.vendorType == C.CHIP_VENDOR_SMIC) t.write16(0x34, t.read16(0x34) and C.BIT11.inv())
        t.write8(C.REG_EFUSE_CTRL + 1, addr and 0xFF)
        t.write8(C.REG_EFUSE_CTRL + 2, ((addr ushr 8) and 0x03) or (t.read8(C.REG_EFUSE_CTRL + 2) and 0xFC))
        val readbyte = t.read8(C.REG_EFUSE_CTRL + 3)
        t.write8(C.REG_EFUSE_CTRL + 3, readbyte and 0x7F)
        var tmpidx = 0
        while ((0x80 and t.read8(C.REG_EFUSE_CTRL + 3)) == 0 && tmpidx < 1000) {
            try { Thread.sleep(1) } catch (_: InterruptedException) { }
            tmpidx++
        }
        if (tmpidx < 100) return t.read8(C.REG_EFUSE_CTRL)
        return 0xFF
    }

    private fun readLogicalMap(t: Rtl8821auTransport): ByteArray {
        val word = Array(C.EFUSE_MAX_SECTION_JAGUAR) { IntArray(C.EFUSE_MAX_WORD_UNIT) { 0xFFFF } }
        var addr = 0
        var header = readEFuseByte(t, addr)
        addr += 1
        if (header == 0xFF) return ByteArray(C.EFUSE_MAP_LEN_JAGUAR)
        while (header != 0xFF && addr < C.EFUSE_REAL_CONTENT_LEN_JAGUAR) {
            val offset: Int
            val wden: Int
            if ((header and 0x1F) == 0x0F) {
                val offset20 = (header and 0xE0) ushr 5
                val ext = readEFuseByte(t, addr)
                if ((ext and 0x0F) == 0x0F) {
                    addr += 1
                    header = readEFuseByte(t, addr)
                    if (header != 0xFF && addr < C.EFUSE_REAL_CONTENT_LEN_JAGUAR) addr += 1
                    continue
                }
                offset = ((ext and 0xF0) ushr 1) or offset20
                wden = ext and 0x0F
                addr += 1
            } else {
                offset = (header ushr 4) and 0x0F
                wden = header and 0x0F
            }
            if (offset < C.EFUSE_MAX_SECTION_JAGUAR) {
                for (i in 0 until C.EFUSE_MAX_WORD_UNIT) {
                    if ((wden and (1 shl i)) != 0) continue
                    var data = readEFuseByte(t, addr)
                    addr += 1
                    word[offset][i] = data and 0xFF
                    if (addr >= C.EFUSE_REAL_CONTENT_LEN_JAGUAR) break
                    data = readEFuseByte(t, addr)
                    addr += 1
                    word[offset][i] = word[offset][i] or ((data shl 8) and 0xFF00)
                    if (addr >= C.EFUSE_REAL_CONTENT_LEN_JAGUAR) break
                }
            } else {
                for (i in 0 until C.EFUSE_MAX_WORD_UNIT) {
                    if ((wden and 0x01) != 0) continue
                    addr += 1
                    if (addr >= C.EFUSE_REAL_CONTENT_LEN_JAGUAR) break
                    addr += 1
                    if (addr >= C.EFUSE_REAL_CONTENT_LEN_JAGUAR) break
                }
            }
            header = readEFuseByte(t, addr)
            if (header != 0xFF && addr < C.EFUSE_REAL_CONTENT_LEN_JAGUAR) addr += 1
        }
        val tbl = ByteArray(C.EFUSE_MAP_LEN_JAGUAR)
        for (i in 0 until C.EFUSE_MAX_SECTION_JAGUAR) {
            for (j in 0 until C.EFUSE_MAX_WORD_UNIT) {
                tbl[i * 8 + j * 2] = (word[i][j] and 0xFF).toByte()
                tbl[i * 8 + j * 2 + 1] = ((word[i][j] ushr 8) and 0xFF).toByte()
            }
        }
        return tbl
    }

    fun isAddressMaskedMp8821aMusb(offset: Int): Boolean {
        val r = offset / 16
        val c = (offset % 16) / 2
        val result = if (c < 4) T.Array_MP_8821A_MUSB[r] and (0x10 shl c)
        else T.Array_MP_8821A_MUSB[r] and (0x01 shl (c - 4))
        return result <= 0
    }

    fun rtwMaskMapRead(data: ByteArray): ByteArray = ByteArray(data.size) { i ->
        if (isAddressMaskedMp8821aMusb(i)) 0xFF.toByte() else data[i]
    }

    private fun le16(m: ByteArray, off: Int): Int = m.u8(off) or (m.u8(off + 1) shl 8)

    private fun eepromIdValid(m: ByteArray): Boolean = le16(m, 0) == C.RTL_EEPROM_ID

    private fun parseCrystalCap(m: ByteArray, autoloadFail: Boolean): Int {
        if (autoloadFail) return C.EEPROM_DEFAULT_CRYSTAL_CAP
        val v = m.u8(C.EEPROM_XTAL)
        return if (v == 0xFF) C.EEPROM_DEFAULT_CRYSTAL_CAP else v
    }

    private fun parseEepromVersion(m: ByteArray, autoloadFail: Boolean): Int {
        if (autoloadFail) return C.EEPROM_DEFAULT_VERSION
        val v = m.u8(C.EEPROM_VERSION_8821)
        return if (v == 0xFF) C.EEPROM_DEFAULT_VERSION else v
    }

    private fun customerIdFromIds(vid: Int, pid: Int): Int = when {
        vid == 0x050D && pid == 0x1106 -> C.RT_CID_819X_SERCOMM_BELKIN
        vid == 0x0846 && pid == 0x9051 -> C.RT_CID_819X_SERCOMM_NETGEAR
        vid == 0x2001 && pid == 0x330E -> C.RT_CID_819X_ALPHA_DLINK
        vid == 0x0B05 && pid == 0x17D2 -> C.RT_CID_819X_EDIMAX_ASUS
        vid == 0x0846 && pid == 0x9052 -> C.RT_CID_NETGEAR
        vid == 0x0411 && (pid == 0x0242 || pid == 0x025D) -> C.RT_CID_DNI_BUFFALO
        (vid == 0x2001 && pid == 0x3314) || (vid == 0x20F4 && pid == 0x804B) || (vid == 0x20F4 && pid == 0x805B) ||
            (vid == 0x2001 && pid == 0x3315) || (vid == 0x2001 && pid == 0x3316) -> C.RT_CID_DLINK
        else -> C.RT_CID_DEFAULT
    }

    private fun customizedCustomerId(vid: Int, pid: Int, eepromCustomerId: Int, baseId: Int): Int {
        var resolved = baseId
        when {
            vid == 0x103C && pid == 0x1629 -> resolved = C.RT_CID_819X_HP
            vid == 0x9846 && pid == 0x9041 -> resolved = C.RT_CID_NETGEAR
            vid == 0x2019 && pid == 0x1201 -> resolved = C.RT_CID_PLANEX
            vid == 0x0BDA && pid == 0x5088 -> resolved = C.RT_CID_CC_C
            vid == 0x0411 && (pid == 0x0242 || pid == 0x025D) -> resolved = C.RT_CID_DNI_BUFFALO
            (vid == 0x2001 && pid == 0x3314) || (vid == 0x20F4 && pid == 0x804B) || (vid == 0x20F4 && pid == 0x805B) ||
                (vid == 0x2001 && pid == 0x3315) || (vid == 0x2001 && pid == 0x3316) -> resolved = C.RT_CID_DLINK
        }
        if (eepromCustomerId == C.EEPROM_CID_DEFAULT) {
            if (vid == 0x2001 && (pid == 0x3308 || pid == 0x3309 || pid == 0x330A)) return C.RT_CID_DLINK
            if (vid == 0x0BFF && pid == 0x8160) return C.RT_CID_CHINA_MOBILE
            if (vid == 0x0BDA && pid == 0x5088) return C.RT_CID_CC_C
            if (vid == 0x0846 && pid == 0x9052) return C.RT_CID_NETGEAR
            if (vid == 0x0411 && (pid == 0x0242 || pid == 0x025D)) return C.RT_CID_DNI_BUFFALO
            if ((vid == 0x2001 && pid == 0x3314) || (vid == 0x20F4 && pid == 0x804B) || (vid == 0x20F4 && pid == 0x805B) ||
                (vid == 0x2001 && pid == 0x3315) || (vid == 0x2001 && pid == 0x3316)) return C.RT_CID_DLINK
            return resolved
        }
        if (eepromCustomerId == C.EEPROM_CID_WHQL) return resolved
        return C.RT_CID_DEFAULT
    }

    private fun parseIds(m: ByteArray, autoloadFail: Boolean): IntArray {
        if (autoloadFail) return intArrayOf(C.EEPROM_DEFAULT_VID, C.EEPROM_DEFAULT_PID,
            C.EEPROM_DEFAULT_CUSTOMER_ID, C.EEPROM_DEFAULT_SUBCUSTOMER_ID, C.RT_CID_DEFAULT)
        val vid = le16(m, C.EEPROM_VID_8821AU)
        val pid = le16(m, C.EEPROM_PID_8821AU)
        val customer = m.u8(C.EEPROM_CUSTOM_ID_8812)
        val sub = C.EEPROM_DEFAULT_SUBCUSTOMER_ID
        return intArrayOf(vid, pid, customer, sub, customizedCustomerId(vid, pid, customer, customerIdFromIds(vid, pid)))
    }

    private fun parseRegulatory(m: ByteArray, autoloadFail: Boolean): Int {
        if (autoloadFail) return 0
        var board = m.u8(C.EEPROM_RF_BOARD_OPTION_8821AU)
        if (board == 0xFF) board = C.EEPROM_DEFAULT_BOARD_OPTION
        return board and 0x7
    }

    private fun parseInterfaceSel(m: ByteArray, autoloadFail: Boolean): Int {
        if (autoloadFail) return 0
        var board = m.u8(C.EEPROM_RF_BOARD_OPTION_8821AU)
        if (board == 0xFF) board = C.EEPROM_DEFAULT_BOARD_OPTION
        return (board and 0xE0) ushr 5
    }

    private fun parseCountryCode(m: ByteArray): String {
        val raw = m.copyOfRange(C.EEPROM_COUNTRY_CODE_8812, C.EEPROM_COUNTRY_CODE_8812 + 2)
        if (raw.size != 2 || (raw[0].toInt() and 0xFF) == 0xFF && (raw[1].toInt() and 0xFF) == 0xFF ||
            (raw[0].toInt() == 0 && raw[1].toInt() == 0)) return ""
        return String(raw, Charsets.US_ASCII)
    }

    private fun parseThermalMeter(m: ByteArray, autoloadFail: Boolean): Pair<Int, Boolean> {
        val v = if (autoloadFail) C.EEPROM_DEFAULT_THERMAL_METER_8812 else m.u8(C.EEPROM_THERMAL_METER_8821)
        if (v == 0xFF || autoloadFail) return Pair(0xFF, true)
        return Pair(v, false)
    }

    private fun s4(n: Int): Int = if ((n and 0x8) != 0) n - 16 else n

    private fun loadPgTxpwrBase(m: ByteArray, offset: Int): Int {
        for (map in listOf(m, ByteArray(T.rtl8821a_pg_txpwr_def_info.size) { T.rtl8821a_pg_txpwr_def_info[it].toByte() },
            ByteArray(T.pg_txpwr_def_info.size) { T.pg_txpwr_def_info[it].toByte() })) {
            if (map.u8(offset) <= C.txgi_max) return map.u8(offset)
        }
        return C.PG_TXPWR_INVALID_BASE
    }

    private fun parseTxPower(m: ByteArray): PathTxPwr {
        val base = C.PG_TXPWR_SADDR
        val cckBase = IntArray(6) { loadPgTxpwrBase(m, base + it) }
        val bw40Base = IntArray(5) { loadPgTxpwrBase(m, base + 6 + it) }
        val d = IntArray(7) { m.u8(base + 11 + it) }
        val bw20Diff = intArrayOf(s4(d[0] ushr 4), s4(d[1] and 0xF), s4(d[3] and 0xF))
        val ofdmDiff = intArrayOf(s4(d[0] and 0xF), s4(d[2] ushr 4), s4(d[4] ushr 4))
        val cckDiff = intArrayOf(0, s4(d[2] and 0xF), s4(d[4] and 0xF))
        return PathTxPwr(cckBase, bw40Base, cckDiff, ofdmDiff, bw20Diff)
    }

    private fun parseTxPower5g(m: ByteArray): PathTxPwr {
        val b5 = C.PG_TXPWR_SADDR + 18
        val bw40Base = IntArray(14) { loadPgTxpwrBase(m, b5 + it) }
        val b14 = m.u8(b5 + 14); val b18 = m.u8(b5 + 18)
        val ofdmDiff = intArrayOf(s4(b14 and 0xF), s4(b18 ushr 4), s4(b18 and 0xF))
        val bw20Diff = intArrayOf(s4(b14 ushr 4), s4(m.u8(b5 + 15) and 0xF), s4(m.u8(b5 + 16) and 0xF))
        return PathTxPwr(IntArray(0), bw40Base, IntArray(0), ofdmDiff, bw20Diff)
    }

    private val BB_SWING = mapOf(0 to 0x200, 1 to 0x16A, 2 to 0x101, 3 to 0x0B6)

    private fun parseBbSwing(m: ByteArray, autoloadFail: Boolean, band5g: Boolean, externalPa2g: Boolean): Pair<Int, Int> {
        if (autoloadFail) {
            val out = if (!band5g) (if (externalPa2g) 0x16A else 0x200) else 0x16A
            return Pair(out, out)
        }
        var swing = m.u8(if (band5g) C.EEPROM_TX_BBSWING_5G else C.EEPROM_TX_BBSWING_2G)
        if (swing == 0xFF) swing = 0
        return Pair(BB_SWING[(swing and 0x3) ushr 0]!!, BB_SWING[(swing and 0xC) ushr 2]!!)
    }

    private fun extAmplifierFlags(m: ByteArray, autoloadFail: Boolean): Array<Any> {
        if (autoloadFail) return arrayOf(0, 0, 0, 0, false, false, false, false)
        var pa = m.u8(C.EEPROM_PA_TYPE_8821AU)
        var lna2 = m.u8(C.EEPROM_LNA_TYPE_2G_8821AU)
        var lna5 = m.u8(C.EEPROM_LNA_TYPE_5G_8821AU)
        if (pa == 0xFF) pa = 0
        if (lna2 == 0xFF) lna2 = 0
        if (lna5 == 0xFF) lna5 = 0
        val extPa2g = (pa and C.BIT4) != 0
        val extLna2g = (lna2 and C.BIT3) != 0
        val extPa5g = (pa and C.BIT0) != 0
        val extLna5g = (lna5 and C.BIT3) != 0
        return arrayOf(pa, lna2, pa, lna5, extPa2g, extLna2g, extPa5g, extLna5g)
    }

    private fun parseBtCoexist(t: Rtl8821auTransport, m: ByteArray, autoloadFail: Boolean): Pair<Boolean, Int> {
        if (autoloadFail) return Pair(false, C.Ant_x2)
        val tmpU32 = t.read32(C.REG_MULTI_FUNC_CTRL)
        return Pair((tmpU32 and C.BIT_BT_FUNC_EN) != 0, m.u8(C.EEPROM_RF_BT_SETTING_8821) and 0x1)
    }

    private fun parseBoardType(ext: Array<Any>, btCoexist: Boolean): Int {
        var bt = if (btCoexist) ODM_BOARD_BT else 0
        if (ext[5] as Boolean) bt = bt or ODM_BOARD_EXT_LNA_2G
        if (ext[7] as Boolean) bt = bt or ODM_BOARD_EXT_LNA_5G
        if (ext[4] as Boolean) bt = bt or ODM_BOARD_EXT_PA_2G
        if (ext[6] as Boolean) bt = bt or ODM_BOARD_EXT_PA_5G
        return bt
    }

    private fun parseRemoteWakeup(m: ByteArray, autoloadFail: Boolean): Boolean =
        if (autoloadFail) false else (m.u8(C.EEPROM_USB_OPTIONAL_FUNCTION0_8811AU) and C.BIT1) != 0

    private fun parseUsbModeSwitch(m: ByteArray, autoloadFail: Boolean): Boolean =
        if (autoloadFail) false else ((m.u8(C.EEPROM_USB_MODE_8812) and C.BIT1) ushr 1) != 0

    fun halReadUsbType8812au(t: Rtl8821auTransport, versionId: HalVersion): Triple<Int, Int, Boolean> {
        var antenna = 0; var wmode = 0
        for (i in 0 until 2) {
            val r = efuseOneByteRead(t, 1019 - i, versionId)
            if (((r ushr 5) and 0x7) != 0) { antenna = (r ushr 5) and 0x7; break }
            else if (((r ushr 1) and 0x07) != 0) { antenna = (r ushr 1) and 0x07; break }
        }
        for (i in 0 until 2) {
            val r = efuseOneByteRead(t, 1021 - i, versionId)
            if (((r ushr 2) and 0x3) != 0) { wmode = (r ushr 2) and 0x3; break }
        }
        return Triple(antenna, wmode, antenna == 2 && wmode == 2)
    }

    private fun parseMacAddress(m: ByteArray, autoloadFail: Boolean): String {
        var mac = if (autoloadFail) ByteArray(6) else m.copyOfRange(C.EEPROM_MAC_ADDR_8821AU, C.EEPROM_MAC_ADDR_8821AU + 6)
        if (mac.all { it.toInt() == 0 } || mac.all { it.toInt() == 0xFF } ||
            (mac[0].toInt() and C.BIT0) != 0 || (mac[0].toInt() and C.BIT1) != 0) {
            val rnd = SecureRandom().nextInt()
            mac = byteArrayOf(0x00, 0xE0.toByte(), 0x4C, ((rnd ushr 24) and 0xFF).toByte(), ((rnd ushr 16) and 0xFF).toByte(), ((rnd ushr 8) and 0xFF).toByte())
        }
        return mac.joinToString(":") { "%02x".format(it.toInt() and 0xFF) }
    }

    fun readChipVersion(t: Rtl8821auTransport): HalVersion {
        val value32 = t.read32(C.REG_SYS_CFG)
        val chipType = if ((value32 and C.RTL_ID) != 0) C.TEST_CHIP else C.NORMAL_CHIP
        var vendor = (value32 and C.EXT_VENDOR_ID) ushr C.EXT_VENDOR_ID_SHIFT
        vendor = when (vendor) { 0 -> C.CHIP_VENDOR_TSMC; 1 -> C.CHIP_VENDOR_SMIC; 2 -> C.CHIP_VENDOR_UMC; else -> vendor }
        val cut = (value32 and C.CHIP_VER_RTL_MASK) ushr C.CHIP_VER_RTL_SHIFT
        t.read32(C.REG_MULTI_FUNC_CTRL)
        return HalVersion(chipType, vendor, cut)
    }

    fun readChipParams(t: Rtl8821auTransport): ChipParams {
        val versionId = readChipVersion(t)
        val eeValue = t.read8(C.REG_9346CR)
        val eepromOrEfuse = (eeValue and C.BOOT_FROM_EEPROM) != 0
        var autoloadFail = (eeValue and C.EEPROM_EN) == 0
        var m: ByteArray
        if (eepromOrEfuse) {
            m = ByteArray(C.EFUSE_MAP_LEN_JAGUAR)
        } else if (autoloadFail) {
            m = ByteArray(C.EFUSE_MAP_LEN_JAGUAR) { 0xFF.toByte() }
        } else {
            t.write8(C.REG_EFUSE_ACCESS, C.EFUSE_ACCESS_ON)
            t.read16(C.REG_SYS_ISO_CTRL)
            var tmpV16 = t.read16(C.REG_SYS_FUNC_EN)
            if ((tmpV16 and C.FEN_ELDR) == 0) { tmpV16 = tmpV16 or C.FEN_ELDR; t.write16(C.REG_SYS_FUNC_EN, tmpV16) }
            tmpV16 = t.read16(C.REG_SYS_CLKR)
            if ((tmpV16 and C.LOADER_CLK_EN) == 0 || (tmpV16 and C.ANA8M) == 0) {
                tmpV16 = tmpV16 or C.LOADER_CLK_EN or C.ANA8M; t.write16(C.REG_SYS_CLKR, tmpV16)
            }
            m = readLogicalMap(t)
            t.write8(C.REG_EFUSE_ACCESS, C.EFUSE_ACCESS_OFF)
            m = rtwMaskMapRead(m)
        }
        val eepromIdValid = eepromIdValid(m)
        autoloadFail = !eepromIdValid
        val ids = parseIds(m, autoloadFail)
        val (btCoexist, btAntNum) = parseBtCoexist(t, m, autoloadFail)
        val (thermalMeter, thermalIgnore) = parseThermalMeter(m, autoloadFail)
        val ext = extAmplifierFlags(m, autoloadFail)
        val (usbAntenna, usbWmode, usbDisable11ac) = halReadUsbType8812au(t, versionId)
        val extPa2g = ext[4] as Boolean; val extLna2g = ext[5] as Boolean
        val extPa5g = ext[6] as Boolean; val extLna5g = ext[7] as Boolean
        return ChipParams(
            crystalCap = parseCrystalCap(m, autoloadFail), macAddress = parseMacAddress(m, autoloadFail),
            versionId = versionId, autoloadFail = autoloadFail, eepromIdValid = eepromIdValid,
            eepromVersion = parseEepromVersion(m, autoloadFail),
            eepromVid = ids[0], eepromPid = ids[1], eepromCustomerId = ids[2], eepromSubcustomerId = ids[3],
            customerId = ids[4], regulatory = parseRegulatory(m, autoloadFail),
            interfaceSel = parseInterfaceSel(m, autoloadFail), channelPlan = m.u8(C.EEPROM_CHANNEL_PLAN_8821),
            countryCode = parseCountryCode(m), thermalMeter = thermalMeter, thermalMeterIgnore = thermalIgnore,
            remoteWakeup = parseRemoteWakeup(m, autoloadFail), usbModeSwitch = parseUsbModeSwitch(m, autoloadFail),
            usbTypeAntenna = usbAntenna, usbTypeWmode = usbWmode, usbTypeDisable11ac = usbDisable11ac,
            paType2g = ext[0] as Int, lnaType2g = ext[1] as Int, paType5g = ext[2] as Int, lnaType5g = ext[3] as Int,
            externalPa2g = extPa2g, externalLna2g = extLna2g, externalPa5g = extPa5g, externalLna5g = extLna5g,
            btCoexist = btCoexist, btAntNum = btAntNum, txPower = parseTxPower(m), txPower5g = parseTxPower5g(m),
            bbSwing2g = parseBbSwing(m, autoloadFail, false, extPa2g),
            bbSwing5g = parseBbSwing(m, autoloadFail, true, extPa2g),
            extLna2g = extLna2g, boardType = parseBoardType(ext, btCoexist)
        )
    }

    fun buildJaguarParams(params: ChipParams): JaguarParams =
        JaguarParams(cutVersion = params.versionId.cutVersion, boardType = params.boardType)
}
