package li.power.app.wifitandroid.chips.ar9271

import li.power.app.wifitandroid.dot11.*

import li.power.app.wifitandroid.chips.Ar9271Reg as R
import li.power.app.wifitandroid.chips.Ar9271Constants as C
import li.power.app.wifitandroid.chips.common.*

object Ar9271Eeprom {
    private val BASE_LE16_OFFSETS = intArrayOf(0, 2, 4, 8, 10, 20, 22, 24)
    private val MODAL_LE32_OFFSETS = intArrayOf(52, 56)
    private val SPUR_LE16_OFFSETS = IntArray(5) { 100 + it * 4 }

    private fun swab16At(data: ByteArray, offset: Int) {
        val t = data[offset]; data[offset] = data[offset + 1]; data[offset + 1] = t
    }

    private fun swab32At(data: ByteArray, offset: Int) {
        data[offset] = data[offset + 3].also { data[offset + 3] = data[offset] }
        data[offset + 1] = data[offset + 2].also { data[offset + 2] = data[offset + 1] }
    }

    private fun nvramSwapData(hw: AthHw, magic: Int): Boolean {
        if ((((magic ushr 8) or ((magic and 0xFF) shl 8)) and 0xFFFF) == R.AR5416_EEPROM_MAGIC) {
            var off = 0
            while (off < hw.eeprom.size) { swab16At(hw.eeprom, off); off += 2 }
        } else if (magic != R.AR5416_EEPROM_MAGIC) {
            throw RuntimeException("invalid EEPROM magic 0x%04x".format(magic))
        }
        return (hw.eeprom.u8(7) and R.AR5416_EEPMISC_BIG_ENDIAN) != 0
    }

    private fun swabBigEndianFields(hw: AthHw) {
        for (off in BASE_LE16_OFFSETS) swab16At(hw.eeprom, off)
        for (off in MODAL_LE32_OFFSETS) swab32At(hw.eeprom, off)
        for (off in SPUR_LE16_OFFSETS) swab16At(hw.eeprom, off)
    }

    private fun genFill(hw: AthHw, startLoc: Int, size: Int): IntArray {
        val words = ArrayList<Int>()
        val addrs = ArrayList<Int>()
        for (addr in 0 until size) {
            addrs.add(R.AR5416_EEPROM_OFFSET + ((addr + startLoc) shl R.AR5416_EEPROM_S))
            if (addrs.size == 8) {
                hw.multiRead(addrs).forEach { words.add(it) }
                addrs.clear()
            }
        }
        if (addrs.isNotEmpty()) hw.multiRead(addrs).forEach { words.add(it) }
        return words.toIntArray()
    }

    fun usbEepromRead(hw: AthHw, off: Int): Int {
        hw.read(R.AR5416_EEPROM_OFFSET + (off shl R.AR5416_EEPROM_S))
        if (!hw.wait(R.AR_EEPROM_STATUS_DATA, R.AR_EEPROM_STATUS_DATA_BUSY or R.AR_EEPROM_STATUS_DATA_PROT_ACCESS, 0)) {
            throw RuntimeException("EEPROM read timeout")
        }
        return hw.read(R.AR_EEPROM_STATUS_DATA) and R.AR_EEPROM_STATUS_DATA_VAL
    }

    private fun word(hw: AthHw, idx: Int): Int = u16le(hw.eeprom, idx * 2)

    fun fill(hw: AthHw) {
        val words = genFill(hw, R.AR5416_EEP4K_START_LOC, R.SIZE_EEPROM_4K)
        val bytes = ByteArray(words.size * 2)
        for (i in words.indices) {
            bytes[i * 2] = (words[i] and 0xFF).toByte()
            bytes[i * 2 + 1] = ((words[i] ushr 8) and 0xFF).toByte()
        }
        hw.eeprom = bytes
    }

    fun check(hw: AthHw) {
        val magic = usbEepromRead(hw, R.AR5416_EEPROM_MAGIC_OFFSET)
        var needSwap = nvramSwapData(hw, magic)
        var length = word(hw, 0)
        if (needSwap) length = ((length ushr 8) and 0xFF) or ((length and 0xFF) shl 8)
        val el = minOf(length / 2, R.SIZE_EEPROM_4K)
        var checksum = 0
        for (i in 0 until el) checksum = checksum xor word(hw, i)
        if (checksum != 0xFFFF) throw RuntimeException("bad EEPROM checksum 0x%04x".format(checksum))
        if (needSwap) swabBigEndianFields(hw)
        val version = word(hw, 2)
        val ver = (version and R.AR5416_EEP_VER_MAJOR_MASK) ushr R.AR5416_EEP_VER_MAJOR_SHIFT
        val rev = version and R.AR5416_EEP_VER_MINOR_MASK
        if (ver != R.AR5416_EEP_VER || rev < R.AR5416_EEP_NO_BACK_VER) throw RuntimeException("bad EEPROM version")
    }

    fun txgainType(hw: AthHw): Int = hw.eeprom.u8(31)

    fun init(hw: AthHw) {
        fill(hw)
        check(hw)
        hw.rxchainmask = hw.eeprom.u8(18)
        hw.txchainmask = hw.eeprom.u8(19)
        hw.macaddr = hw.eeprom.copyOfRange(12, 18)
    }
}

class CalTargetLeg(val bChannel: Int, val tPow2x: IntArray)
class CalTargetHt(val bChannel: Int, val tPow2x: IntArray)
class CalPier4k(val pwrPdg: Array<IntArray>, val vpdPdg: Array<IntArray>)

class Map4k(rawIn: ByteArray) {
    val raw: ByteArray = rawIn.copyOf()
    private fun u8(off: Int): Int = raw.u8(off)
    private fun le16(off: Int): Int = u16le(raw, off)

    companion object {
        private const val MODAL = 52
        private const val OFF_VERSION = 4
        private const val OFF_TXMASK = 19
        private const val OFF_ANTGAIN = MODAL + 8
        private const val OFF_XPDGAIN = MODAL + 20
        private const val OFF_PDGAINOVERLAP = MODAL + 24
        private const val OFF_HT40INC = MODAL + 30
        private const val CALFREQPIER2G = 120
        private const val CALPIERDATA2G = 123
        private const val CALTARGET_CCK = 183
        private const val CALTARGET_2G = 198
        private const val CALTARGET_2GHT20 = 213
        private const val CTLINDEX = 267
        private const val CTLDATA = 279
        private const val SPURCHANS = MODAL + 48
    }

    val version: Int get() = le16(OFF_VERSION)
    val eepromRev: Int get() = version and R.AR5416_EEP_VER_MINOR_MASK
    val txMask: Int get() = u8(OFF_TXMASK)
    val antennaGainCh0: Int get() = u8(OFF_ANTGAIN)
    val noiseFloorThreshCh0: Int get() { val v = u8(MODAL + 19); return if ((v and 0x80) != 0) v - 256 else v }
    val xpdGain: Int get() = u8(OFF_XPDGAIN)
    val pdGainOverlap: Int get() = u8(OFF_PDGAINOVERLAP)
    val ht40PowerIncForPdadc: Int get() = u8(OFF_HT40INC)
    val calFreqPier2G: IntArray get() = IntArray(R.AR5416_EEP4K_NUM_2G_CAL_PIERS) { u8(CALFREQPIER2G + it) }

    fun calPierData2G(): List<CalPier4k> {
        val ng = R.AR5416_EEP4K_NUM_PD_GAINS; val ni = R.AR5416_PD_GAIN_ICEPTS
        return (0 until R.AR5416_EEP4K_NUM_2G_CAL_PIERS).map { p ->
            val base = CALPIERDATA2G + p * (ng * ni * 2)
            val pwr = Array(ng) { g -> IntArray(ni) { k -> u8(base + g * ni + k) } }
            val vpd = Array(ng) { g -> IntArray(ni) { k -> u8(base + ng * ni + g * ni + k) } }
            CalPier4k(pwr, vpd)
        }
    }

    private fun legs(base: Int, n: Int): List<CalTargetLeg> =
        (0 until n).map { i -> CalTargetLeg(u8(base + i * 5), IntArray(4) { k -> u8(base + i * 5 + 1 + k) }) }

    val calTargetPowerCck: List<CalTargetLeg> get() = legs(CALTARGET_CCK, 3)
    val calTargetPower2G: List<CalTargetLeg> get() = legs(CALTARGET_2G, 3)
    val calTargetPower2GHT20: List<CalTargetHt>
        get() = (0 until 3).map { i ->
            CalTargetHt(u8(CALTARGET_2GHT20 + i * 9), IntArray(8) { k -> u8(CALTARGET_2GHT20 + i * 9 + 1 + k) })
        }
    val ctlIndex: IntArray get() = IntArray(R.AR5416_EEP4K_NUM_CTLS) { u8(CTLINDEX + it) }

    fun ctlEdges(i: Int): Array<IntArray> {
        val base = CTLDATA + i * 8
        return Array(R.AR5416_EEP4K_NUM_BAND_EDGES) { k -> intArrayOf(u8(base + 2 * k), u8(base + 2 * k + 1)) }
    }

    fun getSpurChannel(i: Int): Int = le16(SPURCHANS + i * 4)

    val antCtrlChain0: Int get() = u32le(raw, MODAL)
    val antCtrlCommon: Int get() = u32le(raw, MODAL + 4)
    val switchSettling: Int get() = u8(MODAL + 9)
    val txRxAttenCh0: Int get() = u8(MODAL + 10)
    val rxTxMarginCh0: Int get() = u8(MODAL + 11)
    val adcDesiredSize: Int get() = u8(MODAL + 12)
    val txEndToXpaOff: Int get() = u8(MODAL + 15)
    val txEndToRxOn: Int get() = u8(MODAL + 16)
    val txFrameToXpaOn: Int get() = u8(MODAL + 17)
    val thresh62: Int get() = u8(MODAL + 18)
    val iqCalICh0: Int get() = u8(MODAL + 22)
    val iqCalQCh0: Int get() = u8(MODAL + 23)
    val modalVersion: Int get() = u8(MODAL + 37)
    val txFrameToDataStart: Int get() = u8(MODAL + 28)
    val txFrameToPaOn: Int get() = u8(MODAL + 29)
    val bswAtten0: Int get() = u8(MODAL + 31)
    val bswMargin0: Int get() = u8(MODAL + 32)
    val xatten2Db0: Int get() = u8(MODAL + 34)
    val xatten2Margin0: Int get() = u8(MODAL + 35)
    val bbScaleSmrtAntenna: Int get() = u8(MODAL + 46)

    val ob: IntArray get() {
        val b77 = u8(MODAL + 25); val b90 = u8(MODAL + 38); val b91 = u8(MODAL + 39)
        return intArrayOf(b77 and 0xF, (b77 ushr 4) and 0xF, b90 and 0xF, (b90 ushr 4) and 0xF, b91 and 0xF)
    }
    val db1: IntArray get() {
        val b78 = u8(MODAL + 26); val b92 = u8(MODAL + 40); val b93 = u8(MODAL + 41)
        return intArrayOf(b78 and 0xF, (b78 ushr 4) and 0xF, b92 and 0xF, (b92 ushr 4) and 0xF, b93 and 0xF)
    }
    val db2: IntArray get() {
        val b88 = u8(MODAL + 36); val b94 = u8(MODAL + 42); val b95 = u8(MODAL + 43)
        return intArrayOf(b88 and 0xF, (b88 ushr 4) and 0xF, b94 and 0xF, (b94 ushr 4) and 0xF, b95 and 0xF)
    }
    val antdivCtl1: Int get() = (u8(MODAL + 39) ushr 4) and 0xF
    val antdivCtl2: Int get() = (u8(MODAL + 41) ushr 4) and 0xF
}
