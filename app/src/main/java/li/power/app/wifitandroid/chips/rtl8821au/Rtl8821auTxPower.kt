package li.power.app.wifitandroid.chips.rtl8821au

import li.power.app.wifitandroid.chips.Rtl8821auConstants as C

object Rtl8821auTxPower {
    private val BYTE_MASK = intArrayOf(0x000000FF, 0x0000FF00, 0x00FF0000, 0xFF000000.toInt())
    private val RATE_REGS = arrayOf(
        Triple(0x0C20, "cck", 4), Triple(0x0C24, "ofdm", 4), Triple(0x0C28, "ofdm", 4),
        Triple(0x0C2C, "bw20", 4), Triple(0x0C30, "bw20", 4), Triple(0x0C3C, "bw20", 4),
        Triple(0x0C40, "bw20", 4), Triple(0x0C44, "bw20", 2)
    )
    private val RATE_REGS_5G = RATE_REGS.filter { it.second != "cck" }.toTypedArray()
    private const val REG_A_TXPWR_TRAINING = 0x0C54
    private val CH_GROUP_5G = arrayOf(
        intArrayOf(36, 42, 0), intArrayOf(44, 48, 1), intArrayOf(50, 58, 2), intArrayOf(60, 64, 3),
        intArrayOf(100, 106, 4), intArrayOf(108, 114, 5), intArrayOf(116, 122, 6), intArrayOf(124, 130, 7),
        intArrayOf(132, 138, 8), intArrayOf(140, 144, 9), intArrayOf(149, 155, 10), intArrayOf(157, 161, 11),
        intArrayOf(165, 171, 12), intArrayOf(173, 177, 13)
    )

    private fun chGroup2g(channel: Int): Pair<Int, Int> {
        val g = when {
            channel <= 2 -> 0; channel <= 5 -> 1; channel <= 8 -> 2; channel <= 11 -> 3; else -> 4
        }
        return Pair(g, if (channel == 14) 5 else g)
    }

    private fun getTxPowerTrackingOffset(cali: DmRfCalibration, section: String): Int {
        if (cali.txpowertrackControl == 0) return 0
        return if (section == "cck") cali.remnantCckSwingIdx else cali.remnantOfdmSwingIdx[0]
    }

    private fun pgIdx(pp: PathTxPwr, section: String, group: Int, cckGroup: Int, isMpChip: Boolean, cali: DmRfCalibration): Int {
        var v = when (section) {
            "cck" -> (pp.cckBase.getOrElse(cckGroup) { 0 }) + (pp.cckDiff.getOrElse(0) { 0 })
            "ofdm" -> pp.bw40Base[group] + pp.ofdmDiff[0]
            else -> pp.bw40Base[group] + pp.bw20Diff[0]
        }
        v += getTxPowerTrackingOffset(cali, section)
        v = maxOf(0, minOf(C.txgi_max, v))
        if (v % 2 == 1 && !isMpChip) v -= 1
        return v
    }

    private fun chGroup5g(channel: Int): Int {
        for (row in CH_GROUP_5G) if (channel in row[0]..row[1]) return row[2]
        throw IllegalArgumentException("5G channel $channel has no PG group")
    }

    private fun trainingWord(bw20Idx: Int): Int {
        var powerLevel = bw20Idx
        var writeData = 0
        val steps = intArrayOf(10, 8, 6)
        for (i in steps.indices) {
            powerLevel = (powerLevel - steps[i])
            writeData = writeData or (maxOf(powerLevel, 2) shl (i * 8))
        }
        return writeData
    }

    private fun setTxPowerLevelByPath(t: Rtl8821auTransport, channel: Int, pp: PathTxPwr, isMpChip: Boolean, cali: DmRfCalibration) {
        val g: Int; val cckG: Int; val regs: Array<Triple<Int, String, Int>>
        if (channel <= 14) { val p = chGroup2g(channel); g = p.first; cckG = p.second; regs = RATE_REGS }
        else { g = chGroup5g(channel); cckG = 0; regs = RATE_REGS_5G }
        for ((reg, section, nBytes) in regs) {
            val idx = pgIdx(pp, section, g, cckG, isMpChip, cali)
            for (b in 0 until nBytes) Rtl8821auRf.setBb(t, reg, BYTE_MASK[b], idx)
        }
    }

    fun setTxPower(t: Rtl8821auTransport, channel: Int, pp: PathTxPwr, isMpChip: Boolean, cali: DmRfCalibration) {
        setTxPowerLevelByPath(t, channel, pp, isMpChip, cali)
        val (g, cckG) = chGroup2g(channel)
        Rtl8821auRf.setBb(t, REG_A_TXPWR_TRAINING, 0x00FFFFFF, trainingWord(pgIdx(pp, "bw20", g, cckG, isMpChip, cali)))
    }

    fun setTxPower5g(t: Rtl8821auTransport, channel: Int, pp: PathTxPwr, isMpChip: Boolean, cali: DmRfCalibration) {
        setTxPowerLevelByPath(t, channel, pp, isMpChip, cali)
        val bw20Idx = pgIdx(pp, "bw20", chGroup5g(channel), 0, isMpChip, cali)
        Rtl8821auRf.setBb(t, REG_A_TXPWR_TRAINING, 0x00FFFFFF, trainingWord(bw20Idx))
    }
}
