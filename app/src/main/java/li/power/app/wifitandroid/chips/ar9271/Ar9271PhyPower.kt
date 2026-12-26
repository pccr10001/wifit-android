package li.power.app.wifitandroid.chips.ar9271

import li.power.app.wifitandroid.chips.Ar9271Reg as R

object Ar9271PhyPower {
    private const val NO_CTL = 0xFF
    private const val DEFAULT_CHAN_MAX_POWER = 20
    private const val MAX_COMBINED_POWER = 254
    private const val Ar5416RateSize = 36
    private const val rate6mb = 0; private const val rate9mb = 1; private const val rate12mb = 2
    private const val rate18mb = 3; private const val rate24mb = 4; private const val rate36mb = 5
    private const val rate48mb = 6; private const val rate54mb = 7
    private const val rate1l = 8; private const val rate2l = 9; private const val rate2s = 10
    private const val rate5_5l = 11; private const val rate5_5s = 12; private const val rate11l = 13; private const val rate11s = 14
    private const val rateXr = 15
    private const val rateHt20_0 = 16
    private const val rateHt40_0 = 24

    private fun freq2fbin(freq: Int): Int = (freq - 2300) and 0xFF
    private fun fbin2freq(fbin: Int): Int = if (fbin == R.AR5416_BCHAN_UNUSED) fbin else 2300 + fbin

    private fun interpolate(target: Int, sl: Int, sr: Int, tl: Int, tr: Int): Int {
        if (sr == sl) return tl
        return ((target - sl) * tr + (sr - target) * tl) / (sr - sl)
    }

    private class LowerUpper(val match: Boolean, val idxL: Int, val idxR: Int)

    private fun lowerUpperIndex(target: Int, plist: IntArray, n: Int): LowerUpper {
        if (target <= plist[0]) return LowerUpper(true, 0, 0)
        if (target >= plist[n - 1]) return LowerUpper(true, n - 1, n - 1)
        for (i in 0 until n - 1) {
            if (plist[i] == target) return LowerUpper(true, i, i)
            if (target < plist[i + 1]) return LowerUpper(false, i, i + 1)
        }
        return LowerUpper(false, 0, 0)
    }

    private fun fillVpdTable(pwrMin: Int, pwrMax: Int, pPwr: IntArray, pVpd: IntArray, numI: Int): IntArray {
        val count = maxOf(0, (pwrMax - pwrMin) / 2 + 1)
        val out = IntArray(count)
        var curr = pwrMin
        for (i in out.indices) {
            val lu = lowerUpperIndex(curr, pPwr, numI)
            var idxL = lu.idxL; var idxR = lu.idxR
            if (idxR < 1) idxR = 1
            if (idxL == numI - 1) idxL = numI - 2
            val k = if (pPwr[idxL] == pPwr[idxR]) pVpd[idxL]
            else ((curr - pPwr[idxL]) * pVpd[idxR] + (pPwr[idxR] - curr) * pVpd[idxL]) / (pPwr[idxR] - pPwr[idxL])
            out[i] = k and 0xFF
            curr += 2
        }
        return out
    }

    private fun legacyTargetPowers(powInfo: List<CalTargetLeg>, numChannels: Int, numRates: Int, freq: Int): IntArray {
        var matchIndex = -1; var lowIndex = -1
        var i = 0
        if (freq <= fbin2freq(powInfo[0].bChannel)) {
            matchIndex = 0
        } else {
            var broke = false
            for (k in 0 until numChannels) {
                i = k
                if (powInfo[k].bChannel == R.AR5416_BCHAN_UNUSED) { broke = true; break }
                val f = fbin2freq(powInfo[k].bChannel)
                if (freq == f) { matchIndex = k; broke = true; break }
                if (freq < f && k > 0 && freq > fbin2freq(powInfo[k - 1].bChannel)) { lowIndex = k - 1; broke = true; break }
            }
            if (!broke) i = numChannels
            if (matchIndex == -1 && lowIndex == -1) matchIndex = i - 1
        }
        if (matchIndex != -1) return powInfo[matchIndex].tPow2x.copyOfRange(0, numRates)
        val clo = fbin2freq(powInfo[lowIndex].bChannel)
        val chi = fbin2freq(powInfo[lowIndex + 1].bChannel)
        return IntArray(numRates) { k ->
            interpolate(freq, clo, chi, powInfo[lowIndex].tPow2x[k], powInfo[lowIndex + 1].tPow2x[k]) and 0xFF
        }
    }

    private fun htTargetPowers(powInfo: List<CalTargetHt>, numChannels: Int, numRates: Int, freq: Int): IntArray {
        var matchIndex = -1; var lowIndex = -1
        var i = 0
        if (freq <= fbin2freq(powInfo[0].bChannel)) matchIndex = 0
        else {
            var broke = false
            for (k in 0 until numChannels) {
                i = k
                if (powInfo[k].bChannel == R.AR5416_BCHAN_UNUSED) { broke = true; break }
                val f = fbin2freq(powInfo[k].bChannel)
                if (freq == f) { matchIndex = k; broke = true; break }
                if (freq < f && k > 0 && freq > fbin2freq(powInfo[k - 1].bChannel)) { lowIndex = k - 1; broke = true; break }
            }
            if (!broke) i = numChannels
            if (matchIndex == -1 && lowIndex == -1) matchIndex = i - 1
        }
        if (matchIndex != -1) return powInfo[matchIndex].tPow2x.copyOfRange(0, numRates)
        val clo = fbin2freq(powInfo[lowIndex].bChannel)
        val chi = fbin2freq(powInfo[lowIndex + 1].bChannel)
        return IntArray(numRates) { k ->
            interpolate(freq, clo, chi, powInfo[lowIndex].tPow2x[k], powInfo[lowIndex + 1].tPow2x[k]) and 0xFF
        }
    }

    private fun maxEdgePower(freq: Int, edges: Array<IntArray>, n: Int): Int {
        var twiceMax = R.MAX_RATE_POWER
        for (i in 0 until n) {
            if (edges[i][0] == R.AR5416_BCHAN_UNUSED) break
            val f = fbin2freq(edges[i][0])
            if (freq == f) { twiceMax = ctlEdgeTpower(edges[i][1]); break }
            if (i > 0 && freq < f) {
                if (fbin2freq(edges[i - 1][0]) < freq && ctlEdgeFlags(edges[i - 1][1]) != 0) twiceMax = ctlEdgeTpower(edges[i - 1][1])
                break
            }
        }
        return twiceMax
    }

    private fun gainBoundariesPdadcs(eep: Map4k, freq: Int, tPdOverlap: Int, numXpdGains: Int): Pair<IntArray, IntArray> {
        val intercepts = R.AR5416_PD_GAIN_ICEPTS
        val piers = eep.calPierData2G()
        val bchans = eep.calFreqPier2G
        var numPiers = 0
        var foundUnused = false
        for (k in bchans.indices) { if (bchans[k] == R.AR5416_BCHAN_UNUSED) { numPiers = k; foundUnused = true; break } }
        if (!foundUnused) numPiers = bchans.size
        val synthFbin = freq2fbin(freq)
        val lu = lowerUpperIndex(synthFbin, bchans, numPiers)
        val vpdI = Array(R.AR5416_NUM_PD_GAINS) { IntArray(R.AR5416_MAX_PWR_RANGE_IN_HALF_DB) }
        val minPwr = IntArray(R.AR5416_NUM_PD_GAINS)
        val maxPwr = IntArray(R.AR5416_NUM_PD_GAINS)
        if (lu.match) {
            for (i in 0 until numXpdGains) {
                val pwr = piers[lu.idxL].pwrPdg; val vpd = piers[lu.idxL].vpdPdg
                minPwr[i] = pwr[i][0]; maxPwr[i] = pwr[i][intercepts - 1]
                val row = fillVpdTable(minPwr[i], maxPwr[i], pwr[i], vpd[i], intercepts)
                row.copyInto(vpdI[i], 0, 0, minOf(row.size, vpdI[i].size))
            }
        } else {
            for (i in 0 until numXpdGains) {
                val pwrL = piers[lu.idxL].pwrPdg; val vpdL = piers[lu.idxL].vpdPdg
                val pwrR = piers[lu.idxR].pwrPdg; val vpdR = piers[lu.idxR].vpdPdg
                minPwr[i] = maxOf(pwrL[i][0], pwrR[i][0])
                maxPwr[i] = minOf(pwrL[i][intercepts - 1], pwrR[i][intercepts - 1])
                val vL = fillVpdTable(minPwr[i], maxPwr[i], pwrL[i], vpdL[i], intercepts)
                val vR = fillVpdTable(minPwr[i], maxPwr[i], pwrR[i], vpdR[i], intercepts)
                for (j in 0..((maxPwr[i] - minPwr[i]) / 2)) {
                    if (j < vpdI[i].size && j < vL.size && j < vR.size)
                        vpdI[i][j] = interpolate(synthFbin, bchans[lu.idxL], bchans[lu.idxR], vL[j], vR[j]) and 0xFF
                }
            }
        }
        val pdadc = IntArray(R.AR5416_NUM_PDADC_VALUES)
        val boundaries = IntArray(R.AR5416_PD_GAINS_IN_MASK)
        var k = 0
        for (i in 0 until numXpdGains) {
            boundaries[i] = if (i == numXpdGains - 1) maxPwr[i] / 2 else (maxPwr[i] + minPwr[i + 1]) / 4
            boundaries[i] = minOf(R.MAX_RATE_POWER, boundaries[i])
            var ss = if (i == 0) 0 - (minPwr[i] / 2) else (boundaries[i - 1] - (minPwr[i] / 2)) - tPdOverlap + 1
            var vpdStep = vpdI[i][1] - vpdI[i][0]
            if (vpdStep < 1) vpdStep = 1
            while (ss < 0 && k < R.AR5416_NUM_PDADC_VALUES - 1) {
                val tmp = vpdI[i][0] + ss * vpdStep
                pdadc[k] = if (tmp < 0) 0 else tmp
                k++; ss++
            }
            val sizeCurr = (maxPwr[i] - minPwr[i]) / 2 + 1
            val tgt = boundaries[i] + tPdOverlap - (minPwr[i] / 2)
            val maxIndex = if (tgt < sizeCurr) tgt else sizeCurr
            while (ss < maxIndex && k < R.AR5416_NUM_PDADC_VALUES - 1) {
                if (ss >= 0 && ss < vpdI[i].size) pdadc[k] = vpdI[i][ss]
                k++; ss++
            }
            if (sizeCurr < 2) { continue }
            var vpdStep2 = vpdI[i][sizeCurr - 1] - vpdI[i][sizeCurr - 2]
            if (vpdStep2 < 1) vpdStep2 = 1
            if (tgt >= maxIndex) {
                while (ss <= tgt && k < R.AR5416_NUM_PDADC_VALUES - 1) {
                    val tmp = vpdI[i][sizeCurr - 1] + (ss - maxIndex + 1) * vpdStep2
                    pdadc[k] = if (tmp > 255) 255 else tmp
                    k++; ss++
                }
            }
        }
        var i = numXpdGains
        while (i < R.AR5416_PD_GAINS_IN_MASK) { boundaries[i] = 58; i++ }
        while (k < R.AR5416_NUM_PDADC_VALUES) { pdadc[k] = pdadc[k - 1]; k++ }
        return Pair(boundaries, pdadc)
    }

    private fun setPowerCalTable(hw: AthHw, eep: Map4k, chan: Channel) {
        val xpdMask = eep.xpdGain
        val pdGainOverlap = if (eep.eepromRev >= R.AR5416_EEP_MINOR_VER_2) eep.pdGainOverlap else ms(hw.read(R.AR_PHY_TPCRG5), R.AR_PHY_TPCRG5_PD_GAIN_OVERLAP)
        var numXpdGain = 0
        val xpdGainValues = IntArray(2)
        for (i in 1..R.AR5416_PD_GAINS_IN_MASK) {
            if (((xpdMask ushr (R.AR5416_PD_GAINS_IN_MASK - i)) and 1) != 0) {
                if (numXpdGain >= R.AR5416_EEP4K_NUM_PD_GAINS) break
                xpdGainValues[numXpdGain] = R.AR5416_PD_GAINS_IN_MASK - i
                numXpdGain++
            }
        }
        hw.enableRmwBuffer()
        hw.rmwField(R.AR_PHY_TPCRG1, R.AR_PHY_TPCRG1_NUM_PD_GAIN, (numXpdGain - 1) and 0x3)
        hw.rmwField(R.AR_PHY_TPCRG1, R.AR_PHY_TPCRG1_PD_GAIN_1, xpdGainValues[0])
        hw.rmwField(R.AR_PHY_TPCRG1, R.AR_PHY_TPCRG1_PD_GAIN_2, xpdGainValues[1])
        hw.rmwField(R.AR_PHY_TPCRG1, R.AR_PHY_TPCRG1_PD_GAIN_3, 0)
        hw.rmwBufferFlush()
        for (i in 0 until R.AR5416_EEP4K_MAX_CHAINS) {
            val regChainOffset = i * 0x1000
            if ((eep.txMask and (1 shl i)) == 0) continue
            val (boundaries, pdadc) = gainBoundariesPdadcs(eep, chan.centerFreq, pdGainOverlap, numXpdGain)
            hw.enableWriteBuffer()
            hw.write(R.AR_PHY_TPCRG5 + regChainOffset,
                sm(pdGainOverlap, R.AR_PHY_TPCRG5_PD_GAIN_OVERLAP) or
                    sm(boundaries[0], R.AR_PHY_TPCRG5_PD_GAIN_BOUNDARY_1) or
                    sm(boundaries[1], R.AR_PHY_TPCRG5_PD_GAIN_BOUNDARY_2) or
                    sm(boundaries[2], R.AR_PHY_TPCRG5_PD_GAIN_BOUNDARY_3) or
                    sm(boundaries[3], R.AR_PHY_TPCRG5_PD_GAIN_BOUNDARY_4))
            var regOffset = R.AR_PHY_BASE + (672 shl 2) + regChainOffset
            for (j in 0 until 32) {
                val reg32 = pdadc[4 * j] or (pdadc[4 * j + 1] shl 8) or (pdadc[4 * j + 2] shl 16) or (pdadc[4 * j + 3] shl 24)
                hw.write(regOffset, reg32)
                regOffset += 4
            }
            hw.writeFlush()
        }
    }

    private fun setPowerPerRateTable(hw: AthHw, eep: Map4k, chan: Channel, rates: IntArray, cfgCtl: Int, antennaReduction: Int, powerLimit: Int) {
        val freq = chan.centerFreq
        val scaledPower = minOf(powerLimit - antennaReduction, R.MAX_RATE_POWER)
        val ctlModes = intArrayOf(R.CTL_11B, R.CTL_11G, R.CTL_2GHT20, R.CTL_11B_EXT, R.CTL_11G_EXT, R.CTL_2GHT40)
        val numCtlModes = ctlModes.size - R.SUB_NUM_CTL_MODES_AT_2G_40
        var tpCck = legacyTargetPowers(eep.calTargetPowerCck, 3, 4, freq)
        var tpOfdm = legacyTargetPowers(eep.calTargetPower2G, 3, 4, freq)
        var tpHt20 = htTargetPowers(eep.calTargetPower2GHT20, 3, 8, freq)
        val ctlIndex = eep.ctlIndex
        for (mi in 0 until numCtlModes) {
            val mode = ctlModes[mi]
            var twiceMaxEdge = R.MAX_RATE_POWER
            for (i in 0 until R.AR5416_EEP4K_NUM_CTLS) {
                if (ctlIndex[i] == 0) break
                val baseCtl = (cfgCtl and R.CTL_MODE_M.inv()) or (mode and R.CTL_MODE_M)
                if (baseCtl == ctlIndex[i] || baseCtl == ((ctlIndex[i] and R.CTL_MODE_M) or R.SD_NO_CTL)) {
                    val twiceMinEdge = maxEdgePower(freq, eep.ctlEdges(i), R.AR5416_EEP4K_NUM_BAND_EDGES)
                    if ((cfgCtl and R.CTL_MODE_M.inv()) == R.SD_NO_CTL) twiceMaxEdge = minOf(twiceMaxEdge, twiceMinEdge)
                    else { twiceMaxEdge = twiceMinEdge; break }
                }
            }
            val minCtlPower = minOf(twiceMaxEdge, scaledPower)
            when (mode) {
                R.CTL_11B -> tpCck = IntArray(tpCck.size) { minOf(tpCck[it], minCtlPower) }
                R.CTL_11G -> tpOfdm = IntArray(tpOfdm.size) { minOf(tpOfdm[it], minCtlPower) }
                R.CTL_2GHT20 -> tpHt20 = IntArray(tpHt20.size) { minOf(tpHt20[it], minCtlPower) }
            }
        }
        for (r in intArrayOf(rate6mb, rate9mb, rate12mb, rate18mb, rate24mb)) rates[r] = tpOfdm[0]
        rates[rate36mb] = tpOfdm[1]; rates[rate48mb] = tpOfdm[2]; rates[rate54mb] = tpOfdm[3]
        rates[rateXr] = tpOfdm[0]
        for (i in 0 until 8) rates[rateHt20_0 + i] = tpIth(tpHt20, i)
        rates[rate1l] = tpCck[0]
        rates[rate2s] = tpCck[1]; rates[rate2l] = tpCck[1]
        rates[rate5_5s] = tpCck[2]; rates[rate5_5l] = tpCck[2]
        rates[rate11s] = tpCck[3]; rates[rate11l] = tpCck[3]
    }

    private fun tpIth(a: IntArray, i: Int): Int = a[i]

    private fun setTxpower(hw: AthHw, chan: Channel, cfgCtl: Int, antennaReduction: Int, powerLimit: Int) {
        val eep = Map4k(hw.eeprom)
        val rates = IntArray(Ar5416RateSize)
        setPowerPerRateTable(hw, eep, chan, rates, cfgCtl, antennaReduction, powerLimit)
        setPowerCalTable(hw, eep, chan)
        hw.maxPowerLevel = 0
        for (i in 0 until Ar5416RateSize) {
            if (rates[i] > R.MAX_RATE_POWER) rates[i] = R.MAX_RATE_POWER
            if (rates[i] > hw.maxPowerLevel) hw.maxPowerLevel = rates[i]
        }
        for (i in 0 until Ar5416RateSize) rates[i] -= R.AR5416_PWR_TABLE_OFFSET_DB * 2
        val pw: (Int, Int) -> Int = { r, s -> ath9kPowSm(r, s) }
        hw.enableWriteBuffer()
        hw.write(R.AR_PHY_POWER_TX_RATE1, pw(rates[rate18mb], 24) or pw(rates[rate12mb], 16) or pw(rates[rate9mb], 8) or pw(rates[rate6mb], 0))
        hw.write(R.AR_PHY_POWER_TX_RATE2, pw(rates[rate54mb], 24) or pw(rates[rate48mb], 16) or pw(rates[rate36mb], 8) or pw(rates[rate24mb], 0))
        hw.write(R.AR_PHY_POWER_TX_RATE3, pw(rates[rate2s], 24) or pw(rates[rate2l], 16) or pw(rates[rateXr], 8) or pw(rates[rate1l], 0))
        hw.write(R.AR_PHY_POWER_TX_RATE4, pw(rates[rate11s], 24) or pw(rates[rate11l], 16) or pw(rates[rate5_5s], 8) or pw(rates[rate5_5l], 0))
        hw.write(R.AR_PHY_POWER_TX_RATE5, pw(rates[rateHt20_0 + 3], 24) or pw(rates[rateHt20_0 + 2], 16) or pw(rates[rateHt20_0 + 1], 8) or pw(rates[rateHt20_0 + 0], 0))
        hw.write(R.AR_PHY_POWER_TX_RATE6, pw(rates[rateHt20_0 + 7], 24) or pw(rates[rateHt20_0 + 6], 16) or pw(rates[rateHt20_0 + 5], 8) or pw(rates[rateHt20_0 + 4], 0))
        hw.write(R.AR_PHY_POWER_TX_RATE_MAX, R.MAX_RATE_POWER)
        hw.writeFlush()
    }

    fun applyTxpower(hw: AthHw, chan: Channel) {
        val eep = Map4k(hw.eeprom)
        val chanPwr = minOf(hw.chanMaxPower * 2, MAX_COMBINED_POWER)
        val newPwr = minOf(chanPwr, hw.regPowerLimit)
        setTxpower(hw, chan, NO_CTL, eep.antennaGainCh0, newPwr)
    }

    fun updateTxpow(hw: AthHw, chan: Channel, newTxpow: Int) {
        hw.regPowerLimit = minOf(newTxpow, MAX_COMBINED_POWER)
        applyTxpower(hw, chan)
    }
}
