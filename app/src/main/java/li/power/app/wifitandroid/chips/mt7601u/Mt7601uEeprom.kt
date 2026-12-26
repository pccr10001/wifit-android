package li.power.app.wifitandroid.chips.mt7601u

import li.power.app.wifitandroid.dot11.*

import li.power.app.wifitandroid.chips.Mt7601uConstants as C
import li.power.app.wifitandroid.chips.common.*
import java.security.SecureRandom

class PowerPerRate(var raw: Int = 0, var bw20: Int = 0, var bw40: Int = 0)
class Mt7601uRatePower(
    val cck: Array<PowerPerRate> = Array(2) { PowerPerRate() },
    val ofdm: Array<PowerPerRate> = Array(4) { PowerPerRate() },
    val ht: Array<PowerPerRate> = Array(4) { PowerPerRate() }
)
class RegChannelBounds(var start: Int = 1, var num: Int = 14)
class Mt7601uTssiData(var tx0DeltaOffset: Int = 0, var slope: Int = 0, val offset: IntArray = IntArray(3))

class Mt7601uEepromParams(
    var tssiEnabled: Boolean = false,
    var rfFreqOff: Int = 0,
    val rssiOffset: IntArray = IntArray(2),
    var refTemp: Int = 0,
    var lnaGain: Int = 0,
    val chanPwr: IntArray = IntArray(C.N_CHAN_PWR),
    var powerRateTable: Mt7601uRatePower = Mt7601uRatePower(),
    val realCckBw20: IntArray = IntArray(2),
    val tssiData: Mt7601uTssiData = Mt7601uTssiData(),
    var reg: RegChannelBounds = RegChannelBounds(),
    var tssiDataInit: Int = 0,
    var tssiDataInitHvga: Int = 0,
    var tssiInitHvgaOffsetDb: Int = 0
)

object Mt7601uEepromUtil {
    fun s8(v: Int): Int = if ((v and 0x80) != 0) v - 0x100 else v
    fun fieldValid(v: Int): Boolean = v != 0xFF
    fun fieldValidate(v: Int): Int = if (fieldValid(v)) v else 0
    fun s6Validate(reg: Int): Int = reg and C.MAX_PWR
    fun s6ToInt(reg: Int): Int {
        val s6 = s6Validate(reg)
        return if ((s6 and C.S6_SIGN_BIT) != 0) s6 - C.S6_MODULUS else s6
    }
    fun intToS6(value: Int): Int {
        if (value < -0x20) return 0x20
        if (value > 0x1F) return 0x1F
        return value and 0x3F
    }
}

class Mt7601uEeprom(val tp: Mt7601uTransport, val ee: Mt7601uEepromParams = Mt7601uEepromParams()) {
    val raw = ByteArray(C.MT7601U_EEPROM_SIZE)
    var macaddr = ByteArray(6)
    var versionEe = 0
    var versionFae = 0

    fun efuseRead(addr: Int, mode: Int): ByteArray {
        var v = tp.rr(C.MT_EFUSE_CTRL)
        v = v and (C.MT_EFUSE_CTRL_AIN or C.MT_EFUSE_CTRL_MODE).inv()
        v = v or fieldPrep(C.MT_EFUSE_CTRL_AIN, addr and 0xF.inv()) or
            fieldPrep(C.MT_EFUSE_CTRL_MODE, mode) or C.MT_EFUSE_CTRL_KICK
        tp.wr(C.MT_EFUSE_CTRL, v)
        if (!pollEfuseDone()) throw BringUpException("efuse", "efuse read timed out at 0x%06x".format(addr))
        v = tp.rr(C.MT_EFUSE_CTRL)
        if ((v and C.MT_EFUSE_CTRL_AOUT) == C.MT_EFUSE_CTRL_AOUT) return ByteArray(16) { 0xFF.toByte() }
        val out = ByteArray(16)
        for (i in 0 until 4) {
            val w = tp.rr(C.MT_EFUSE_DATA(i))
            out[i * 4] = (w and 0xFF).toByte()
            out[i * 4 + 1] = ((w ushr 8) and 0xFF).toByte()
            out[i * 4 + 2] = ((w ushr 16) and 0xFF).toByte()
            out[i * 4 + 3] = ((w ushr 24) and 0xFF).toByte()
        }
        return out
    }

    private fun pollEfuseDone(): Boolean {
        var timeout = 1000 / 10
        while (true) {
            if ((tp.rr(C.MT_EFUSE_CTRL) and C.MT_EFUSE_CTRL_KICK) == 0) return true
            if (timeout <= 0) return false
            timeout -= 1
        }
    }

    fun programMacaddr(addr: ByteArray) {
        val valid = addr.size == 6 && (addr[0].toInt() and 0x01) == 0 && !addr.all { it.toInt() == 0 }
        if (valid) {
            macaddr = addr.copyOf()
        } else {
            val rnd = ByteArray(6)
            SecureRandom().nextBytes(rnd)
            rnd[0] = ((rnd[0].toInt() and 0xFE) or 0x02).toByte()
            macaddr = rnd
        }
        tp.wr(C.MT_MAC_ADDR_DW0, u32le(macaddr, 0))
        tp.wr(C.MT_MAC_ADDR_DW1, u16le(macaddr, 4) or fieldPrep(C.MT_MAC_ADDR_DW1_U2ME_MASK, 0xFF))
    }

    private fun hasTssi(eeprom: ByteArray): Boolean {
        val nic1 = u16le(eeprom, C.MT_EE_NIC_CONF_1)
        return (nic1.inv() and 0xFFFF) != 0 && (nic1 and C.MT_EE_NIC_CONF_1_TX_ALC_EN) != 0
    }

    private fun setChipCap(eeprom: ByteArray) {
        var nic0 = u16le(eeprom, C.MT_EE_NIC_CONF_0)
        var nic1 = u16le(eeprom, C.MT_EE_NIC_CONF_1)
        if (!Mt7601uEepromUtil.fieldValid(nic1 and 0xFF)) nic1 = nic1 and 0xFF00
        ee.tssiEnabled = hasTssi(eeprom) && (nic1 and C.MT_EE_NIC_CONF_1_TEMP_TX_ALC) == 0
        if ((nic0 ushr 8) != 0xFF) {
            if (fieldGet(C.MT_EE_NIC_CONF_0_RX_PATH, nic0) > 1 || fieldGet(C.MT_EE_NIC_CONF_0_TX_PATH, nic0) > 1) {
                // more than 1 stream: unsupported
            }
        }
    }

    private fun setChannelPower(eeprom: ByteArray) {
        val v = tp.rr(C.MT_TX_ALC_CFG_0)
        val maxPwr = fieldGet(C.MT_TX_ALC_CFG_0_LIMIT_0, v)
        if (hasTssi(eeprom)) {
            var trgt = eeprom.u8(C.MT_EE_TX_TSSI_TARGET_POWER)
            if (trgt > maxPwr || trgt == 0) trgt = 0x20
            for (i in 0 until C.N_CHAN_PWR) ee.chanPwr[i] = trgt
            return
        }
        for (i in 0 until C.N_CHAN_PWR) {
            var power = Mt7601uEepromUtil.s8(Mt7601uEepromUtil.fieldValidate(eeprom.u8(C.MT_EE_TX_POWER_OFFSET + i)))
            if (power > maxPwr || power < 0) power = C.MT7601U_DEFAULT_TX_POWER
            ee.chanPwr[i] = power
        }
    }

    private fun setCountryReg(eeprom: ByteArray) {
        val bounds = listOf(
            RegChannelBounds(1, 11), RegChannelBounds(1, 13), RegChannelBounds(10, 2), RegChannelBounds(10, 4),
            RegChannelBounds(14, 1), RegChannelBounds(1, 14), RegChannelBounds(3, 7), RegChannelBounds(5, 9),
            RegChannelBounds(1, 11), RegChannelBounds(1, 14)
        )
        val v = eeprom.u8(C.MT_EE_COUNTRY_REGION)
        var idx = -1
        if (v < 8) idx = v
        if (v in 32..32) idx = v - 32 + 8
        if (idx == -1) idx = 5
        ee.reg = bounds[idx]
    }

    private fun setRfFreqOff(eeprom: ByteArray) {
        val comp = Mt7601uEepromUtil.fieldValidate(eeprom.u8(C.MT_EE_FREQ_OFFSET_COMPENSATION))
        ee.rfFreqOff = Mt7601uEepromUtil.fieldValidate(eeprom.u8(C.MT_EE_FREQ_OFFSET))
        ee.rfFreqOff = if ((comp and 0x80) != 0) ee.rfFreqOff - (comp and 0x7F) else ee.rfFreqOff + comp
    }

    private fun setRssiOffset(eeprom: ByteArray) {
        for (i in 0 until 2) {
            var off = Mt7601uEepromUtil.s8(eeprom.u8(C.MT_EE_RSSI_OFFSET + i))
            if (off !in -10..10) off = 0
            ee.rssiOffset[i] = off
        }
    }

    private fun setPowerRate(rate: PowerPerRate, delta: Int, value: Int) {
        if (value == 0xFF) return
        rate.raw = Mt7601uEepromUtil.s6Validate(value)
        rate.bw20 = Mt7601uEepromUtil.s6ToInt(value)
        rate.bw40 = rate.bw20 + delta
    }

    private fun savePowerRate(delta: Int, v: Int, i: Int) {
        val t = ee.powerRateTable
        when (i) {
            0 -> {
                setPowerRate(t.cck[0], delta, v and 0xFF)
                setPowerRate(t.cck[1], delta, (v ushr 8) and 0xFF)
                ee.realCckBw20[0] = t.cck[0].bw20
                ee.realCckBw20[1] = t.cck[1].bw20
                setPowerRate(t.ofdm[0], delta, (v ushr 16) and 0xFF)
                setPowerRate(t.ofdm[1], delta, (v ushr 24) and 0xFF)
            }
            1 -> {
                setPowerRate(t.ofdm[2], delta, v and 0xFF)
                setPowerRate(t.ofdm[3], delta, (v ushr 8) and 0xFF)
                setPowerRate(t.ht[0], delta, (v ushr 16) and 0xFF)
                setPowerRate(t.ht[1], delta, (v ushr 24) and 0xFF)
            }
            2 -> {
                setPowerRate(t.ht[2], delta, v and 0xFF)
                setPowerRate(t.ht[3], delta, (v ushr 8) and 0xFF)
            }
        }
    }

    private fun getDelta(value: Int): Int {
        if (!Mt7601uEepromUtil.fieldValid(value) || (value and 0x80) == 0) return 0
        var ret = value and 0x1F
        if (ret > 8) ret = 8
        return if ((value and 0x40) != 0) -ret else ret
    }

    private fun configTxPowerPerRate(eeprom: ByteArray) {
        val delta = getDelta(eeprom.u8(C.MT_EE_TX_POWER_DELTA_BW40))
        for (i in 0 until C.N_RATE_POWER_GROUPS) {
            val off = C.MT_EE_TX_POWER_BYRATE(i)
            val v = u32le(eeprom, off)
            savePowerRate(delta, v, i)
            if (v != -1) tp.wr(C.MT_TX_PWR_CFG_0 + i * 4, v)
        }
        extraPowerOverMac()
    }

    private fun extraPowerOverMac() {
        var v = (tp.rr(C.MT_TX_PWR_CFG_1) and 0x0000FF00) ushr 8
        v = v or ((tp.rr(C.MT_TX_PWR_CFG_2) and 0x0000FF00) shl 8)
        tp.wr(C.MT_TX_PWR_CFG_7, v)
        tp.wr(C.MT_TX_PWR_CFG_9, (tp.rr(C.MT_TX_PWR_CFG_4) and 0x0000FF00) ushr 8)
    }

    private fun initTssiParams(eeprom: ByteArray) {
        if (!ee.tssiEnabled) return
        val d = ee.tssiData
        d.slope = eeprom.u8(C.MT_EE_TX_TSSI_SLOPE)
        d.tx0DeltaOffset = eeprom.u8(C.MT_EE_TX_TSSI_OFFSET) * 1024
        d.offset[0] = eeprom.u8(C.MT_EE_TX_TSSI_OFFSET_GROUP)
        d.offset[1] = eeprom.u8(C.MT_EE_TX_TSSI_OFFSET_GROUP + 1)
        d.offset[2] = eeprom.u8(C.MT_EE_TX_TSSI_OFFSET_GROUP + 2)
    }

    private fun physicalSizeCheck() {
        val reads = (C.MT_EFUSE_USAGE_MAP_SIZE + 15) / 16
        val data = ByteArray(reads * 16)
        for (i in 0 until reads) efuseRead(C.MT_EE_USAGE_MAP_START + i * 16, C.MT_EE_PHYSICAL_READ).copyInto(data, i * 16)
        var start = 0; var end = 0
        for (i in 0 until C.MT_EFUSE_USAGE_MAP_SIZE) {
            if (data.u8(i) == 0) {
                if (start == 0) start = C.MT_EE_USAGE_MAP_START + i
                end = C.MT_EE_USAGE_MAP_START + i
            }
        }
        val cntFree = end - start + 1
        if (C.MT_EFUSE_USAGE_MAP_SIZE - cntFree < 5) throw BringUpException("eeprom", "device needs a default EEPROM file")
    }

    fun read(): Mt7601uEepromParams {
        physicalSizeCheck()
        val eeprom = ByteArray(C.MT7601U_EEPROM_SIZE)
        var i = 0
        while (i < C.MT7601U_EEPROM_SIZE) {
            efuseRead(i, C.MT_EE_READ).copyInto(eeprom, i)
            i += 16
        }
        eeprom.copyInto(raw)
        versionEe = eeprom.u8(C.MT_EE_VERSION_EE)
        versionFae = eeprom.u8(C.MT_EE_VERSION_FAE)
        programMacaddr(eeprom.copyOfRange(C.MT_EE_MAC_ADDR, C.MT_EE_MAC_ADDR + 6))
        setChipCap(eeprom)
        setChannelPower(eeprom)
        setCountryReg(eeprom)
        setRfFreqOff(eeprom)
        setRssiOffset(eeprom)
        ee.refTemp = Mt7601uEepromUtil.s8(eeprom.u8(C.MT_EE_REF_TEMP))
        ee.lnaGain = Mt7601uEepromUtil.s8(eeprom.u8(C.MT_EE_LNA_GAIN))
        configTxPowerPerRate(eeprom)
        initTssiParams(eeprom)
        return ee
    }
}
