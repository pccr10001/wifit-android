package li.power.app.wifitandroid.chips.ar9271

import li.power.app.wifitandroid.dot11.*

import li.power.app.wifitandroid.chips.Ar9271Reg as R
import li.power.app.wifitandroid.chips.Ar9271Constants as C
import li.power.app.wifitandroid.chips.Ar9271Initvals as I
import li.power.app.wifitandroid.chips.common.*

object Ar9271Phy {
    private fun writeIniArray(hw: AthHw, table: Array<IntArray>, col: Int) {
        hw.enableWriteBuffer()
        for (row in table) {
            val reg = row[0]
            var v = row[col]
            if (reg == R.AR_AN_TOP2 && hw.needAnTop2Fixup) v = v and R.AR_AN_TOP2_PWDCLKIND.inv()
            hw.write(reg, v)
        }
        hw.writeFlush()
    }

    fun processIni(hw: AthHw, chan: Channel) {
        val modesIndex = 4
        hw.write(arPhy(0), 0x00000007)
        hw.write(R.AR_PHY_ADC_SERIAL_CTL, R.AR_PHY_SEL_EXTERNAL_RADIO)
        hw.write(R.AR_PHY_ADC_SERIAL_CTL, R.AR_PHY_SEL_INTERNAL_ADDAC)
        writeIniArray(hw, I.MODES_9271, modesIndex)
        val txgain = if (Ar9271Eeprom.txgainType(hw) == R.AR5416_EEP_TXGAIN_HIGH_POWER) I.MODES_HIGH_POWER_TX_GAIN_9271 else I.MODES_NORMAL_POWER_TX_GAIN_9271
        writeIniArray(hw, txgain, modesIndex)
        writeIniArray(hw, I.COMMON_9271, 1)
        overrideIni(hw, chan)
        setChannelRegs(hw, chan)
        initChainMasks(hw)
        Ar9271PhyPower.applyTxpower(hw, chan)
    }

    fun setRfmode(hw: AthHw, chan: Channel) {
        var rfMode = if (chan.is2ghz()) R.AR_PHY_MODE_DYNAMIC else R.AR_PHY_MODE_OFDM
        if (!hw.is9280OrLater()) rfMode = rfMode or (if (chan.is2ghz()) R.AR_PHY_MODE_RF2GHZ else 0)
        hw.write(R.AR_PHY_MODE, rfMode)
    }

    private fun deltaSlopeVals(coefScaled: Int): Pair<Int, Int> {
        var coefExp = 1
        for (e in 31 downTo 1) {
            if (((coefScaled ushr e) and 1) != 0) { coefExp = e; break }
        }
        coefExp = 14 - (coefExp - R.COEF_SCALE_S)
        val coefMan = coefScaled + (1 shl (R.COEF_SCALE_S - coefExp - 1))
        val mantissa = coefMan ushr (R.COEF_SCALE_S - coefExp)
        val exponent = coefExp - 16
        return Pair(mantissa, exponent)
    }

    fun setDeltaSlope(hw: AthHw, chan: Channel) {
        val clockScaled = 0x64000000
        var coefScaled = clockScaled / chan.centerFreq
        var (man, exp) = deltaSlopeVals(coefScaled)
        hw.rmwField(R.AR_PHY_TIMING3, R.AR_PHY_TIMING3_DSC_MAN, man)
        hw.rmwField(R.AR_PHY_TIMING3, R.AR_PHY_TIMING3_DSC_EXP, exp)
        coefScaled = (9 * coefScaled) / 10
        val (man2, exp2) = deltaSlopeVals(coefScaled)
        hw.rmwField(R.AR_PHY_HALFGI, R.AR_PHY_HALFGI_DSC_MAN, man2)
        hw.rmwField(R.AR_PHY_HALFGI, R.AR_PHY_HALFGI_DSC_EXP, exp2)
    }

    private fun cdiv(n: Int, d: Int): Int = Math.abs(n) / d * (if (n < 0) -1 else 1)

    private fun packMask(values: IntArray, indices: IntArray, shifts: IntArray): Int {
        var out = 0
        for (i in indices.indices) out = out or (values[indices[i]] shl shifts[i])
        return out
    }

    private fun commonSpurMitigate(hw: AthHw, binValue: Int) {
        var curBin = -6000
        val lower = binValue - 100
        val upper = binValue + 100
        val pilotRegs = intArrayOf(R.AR_PHY_TIMING7, R.AR_PHY_TIMING8, R.AR_PHY_PILOT_MASK_01_30, R.AR_PHY_PILOT_MASK_31_60)
        val channelRegs = intArrayOf(R.AR_PHY_TIMING9, R.AR_PHY_TIMING10, R.AR_PHY_CHANNEL_MASK_01_30, R.AR_PHY_CHANNEL_MASK_31_60)
        val incs = intArrayOf(0, 100, 0, 0)
        for (i in 0 until 4) {
            var mask = 0
            for (b in 0 until 30) {
                if (curBin > lower && curBin < upper) mask = mask or (1 shl b)
                curBin += 100
            }
            curBin += incs[i]
            hw.write(pilotRegs[i], mask)
            hw.write(channelRegs[i], mask)
        }
        val maskM = IntArray(123)
        val maskP = IntArray(123)
        var curVit = 6100
        val lowV = binValue - 120; val upV = binValue + 120
        repeat(123) {
            if (curVit > lowV && curVit < upV) {
                val amount = if (Math.abs(curVit - binValue) < 75) 1 else 0
                if (curVit < 0) maskM[Math.abs(cdiv(curVit, 100))] = amount
                else maskP[cdiv(curVit, 100)] = amount
            }
            curVit -= 100
        }
        val negMasks = listOf(
            Triple(intArrayOf(R.AR_PHY_BIN_MASK_1, R.AR_PHY_VIT_MASK2_M_46_61), (46..61).toList().toIntArray(), (30 downTo 0 step 2).toList().toIntArray()),
            Triple(intArrayOf(R.AR_PHY_BIN_MASK_2, R.AR_PHY_MASK2_M_31_45), intArrayOf(31, 32, 33, 34, 35, 36, 37, 48, 39, 40, 41, 42, 43, 44, 45), (28 downTo 0 step 2).toList().toIntArray()),
            Triple(intArrayOf(R.AR_PHY_BIN_MASK_3, R.AR_PHY_MASK2_M_16_30), intArrayOf(16, 16, 18, 18, 20, 20, 22, 22, 24, 24, 25, 26, 27, 28, 29, 30), (30 downTo 0 step 2).toList().toIntArray()),
            Triple(intArrayOf(R.AR_PHY_MASK_CTL, R.AR_PHY_MASK2_M_00_15), (0..15).toList().toIntArray(), (30 downTo 0 step 2).toList().toIntArray())
        )
        for ((regs, idx, shifts) in negMasks) {
            val v = packMask(maskM, idx, shifts)
            hw.write(regs[0], v); hw.write(regs[1], v)
        }
        val posMasks = listOf(
            Pair(intArrayOf(R.AR_PHY_BIN_MASK2_1, R.AR_PHY_MASK2_P_15_01), (15 downTo 1).toList().toIntArray()),
            Pair(intArrayOf(R.AR_PHY_BIN_MASK2_2, R.AR_PHY_MASK2_P_30_16), (30 downTo 16).toList().toIntArray()),
            Pair(intArrayOf(R.AR_PHY_BIN_MASK2_3, R.AR_PHY_MASK2_P_45_31), (45 downTo 31).toList().toIntArray()),
            Pair(intArrayOf(R.AR_PHY_BIN_MASK2_4, R.AR_PHY_MASK2_P_61_45), (61 downTo 46).toList().toIntArray())
        )
        for ((regs, idx) in posMasks) {
            val shifts = (if (idx.size == 16) 30 downTo 0 step 2 else 28 downTo 0 step 2).toList().toIntArray()
            val v = packMask(maskP, idx, shifts)
            hw.write(regs[0], v); hw.write(regs[1], v)
        }
    }

    fun spurMitigate(hw: AthHw, chan: Channel) {
        val eep = Map4k(hw.eeprom)
        var bbSpur = R.AR_NO_SPUR
        for (i in 0 until 5) {
            var cur = eep.getSpurChannel(i)
            if (cur == R.AR_NO_SPUR) break
            cur = cdiv(cur, 10) + R.AR_BASE_FREQ_2GHZ - chan.centerFreq
            if (cur > -R.AR_SPUR_FEEQ_BOUND_HT20 && cur < R.AR_SPUR_FEEQ_BOUND_HT20) { bbSpur = cur; break }
        }
        hw.rmw(R.AR_PHY_FORCE_CLKEN_CCK, 0, R.AR_PHY_FORCE_CLKEN_CCK_MRC_MUX)
        if (bbSpur == R.AR_NO_SPUR) return
        val binValue = bbSpur * 320
        val timing = hw.read(R.AR_PHY_TIMING_CTRL4_0)
        hw.enableWriteBuffer()
        hw.write(R.AR_PHY_TIMING_CTRL4_0, timing or R.AR_PHY_TIMING_CTRL4_ENABLE_SPUR_RSSI or
            R.AR_PHY_TIMING_CTRL4_ENABLE_SPUR_FILTER or R.AR_PHY_TIMING_CTRL4_ENABLE_CHAN_MASK or
            R.AR_PHY_TIMING_CTRL4_ENABLE_PILOT_MASK)
        hw.write(R.AR_PHY_SPUR_REG, R.AR_PHY_SPUR_REG_MASK_RATE_CNTL or R.AR_PHY_SPUR_REG_ENABLE_MASK_PPM or
            R.AR_PHY_SPUR_REG_MASK_RATE_SELECT or R.AR_PHY_SPUR_REG_ENABLE_VIT_SPUR_RSSI or
            sm(R.SPUR_RSSI_THRESH, R.AR_PHY_SPUR_REG_SPUR_RSSI_THRESH))
        val deltaPhase = cdiv(bbSpur * 524288, 10) and R.AR_PHY_TIMING11_SPUR_DELTA_PHASE
        val freqSd = cdiv(bbSpur * 2048, 44) and 0x3FF
        hw.write(R.AR_PHY_TIMING11, R.AR_PHY_TIMING11_USE_SPUR_IN_AGC or
            sm(freqSd, R.AR_PHY_TIMING11_SPUR_FREQ_SD) or sm(deltaPhase, R.AR_PHY_TIMING11_SPUR_DELTA_PHASE))
        hw.write(R.AR_PHY_SFCORR_EXT, 0 shl R.AR_PHY_SFCORR_SPUR_SUBCHNL_SD_S)
        commonSpurMitigate(hw, binValue)
        hw.writeFlush()
    }

    fun initBb(hw: AthHw, chan: Channel) {
        hw.read(R.AR_PHY_RX_DELAY)
        hw.write(R.AR_PHY_ACTIVE, R.AR_PHY_ACTIVE_EN)
    }

    fun rfbusReq(hw: AthHw): Boolean {
        hw.write(R.AR_PHY_RFBUS_REQ, R.AR_PHY_RFBUS_REQ_EN)
        return hw.wait(R.AR_PHY_RFBUS_GRANT, R.AR_PHY_RFBUS_GRANT_EN, R.AR_PHY_RFBUS_GRANT_EN)
    }

    fun rfbusDone(hw: AthHw) {
        hw.read(R.AR_PHY_RX_DELAY)
        hw.write(R.AR_PHY_RFBUS_REQ, 0)
    }

    fun loadAniReg(hw: AthHw, chan: Channel) {
        val modesIndex = if (chan.is5ghz()) (if (chan.isHt40()) 2 else 1) else (if (chan.isHt40()) 3 else 4)
        hw.enableWriteBuffer()
        for (row in I.MODES_9271_ANI_reg) {
            val reg = row[0]
            var v = row[modesIndex]
            if (reg == R.AR_PHY_CCK_DETECT) {
                val orig = hw.read(reg)
                v = (v and R.AR_PHY_CCK_DETECT_WEAK_SIG_THR_CCK) or (orig and R.AR_PHY_CCK_DETECT_WEAK_SIG_THR_CCK.inv())
            }
            hw.write(reg, v)
        }
        hw.writeFlush()
    }

    fun rfSetFreq(hw: AthHw, chan: Channel) {
        val freq = chan.centerFreq
        var reg32 = hw.read(R.AR_PHY_SYNTH_CONTROL) and 0xC0000000.toInt()
        if (freq >= 4800) throw NotImplementedError("5 GHz synthesizer not ported")
        val bMode = 1; val fracMode = 1; val amodeRefSel = 0
        val channelSel = chansel2g(freq)
        val txctl = hw.read(R.AR_PHY_CCK_TX_CTRL)
        if (freq == 2484) hw.write(R.AR_PHY_CCK_TX_CTRL, txctl or R.AR_PHY_CCK_TX_CTRL_JAPAN)
        else hw.write(R.AR_PHY_CCK_TX_CTRL, txctl and R.AR_PHY_CCK_TX_CTRL_JAPAN.inv())
        reg32 = reg32 or (bMode shl 29) or (fracMode shl 28) or (amodeRefSel shl 26) or channelSel
        hw.write(R.AR_PHY_SYNTH_CONTROL, reg32)
        hw.curchan = chan
    }

    fun initChainMasks(hw: AthHw) {
        val rx = hw.rxchainmask; val tx = hw.txchainmask
        if (rx == 0x5) hw.rmw(R.AR_PHY_ANALOG_SWAP, R.AR_PHY_SWAP_ALT_CHAIN, 0)
        hw.enableWriteBuffer()
        if (rx in intArrayOf(0x1, 0x2, 0x3, 0x5, 0x7)) {
            hw.write(R.AR_PHY_RX_CHAINMASK, rx)
            hw.write(R.AR_PHY_CAL_CHAINMASK, rx)
        }
        hw.write(R.AR_SELFGEN_MASK, tx)
        hw.writeFlush()
        if (tx == 0x5) hw.rmw(R.AR_PHY_ANALOG_SWAP, R.AR_PHY_SWAP_ALT_CHAIN, 0)
    }

    fun overrideIni(hw: AthHw, chan: Channel) {
        hw.rmw(R.AR_DIAG_SW, R.AR_DIAG_RX_DIS or R.AR_DIAG_RX_ABORT, 0)
        var v = hw.read(R.AR_PCU_MISC_MODE2) and R.AR_ADHOC_MCAST_KEYID_ENABLE.inv()
        v = v or R.AR_PCU_MISC_MODE2_CFP_IGNORE
        hw.write(R.AR_PCU_MISC_MODE2, v)
    }

    fun setChannelRegs(hw: AthHw, chan: Channel) {
        val enableDacFifo = hw.read(R.AR_PHY_TURBO) and R.AR_PHY_FC_ENABLE_DAC_FIFO
        val phymode = R.AR_PHY_FC_HT_EN or R.AR_PHY_FC_SHORT_GI_40 or R.AR_PHY_FC_SINGLE_HT_LTF1 or
            R.AR_PHY_FC_WALSH or enableDacFifo
        hw.enableWriteBuffer()
        hw.write(R.AR_PHY_TURBO, phymode)
        hw.write(R.AR_2040_MODE, 0)
        hw.write(R.AR_GTXTO, 25 shl R.AR_GTXTO_TIMEOUT_LIMIT_S)
        hw.write(R.AR_CST, 0xF shl R.AR_CST_TIMEOUT_LIMIT_S)
        hw.writeFlush()
    }

    fun computePllControl(ah: AthHw, chan: Channel?): Int {
        val refDiv = 5
        var pllDiv = 0x2c
        if (chan != null && chan.is5ghz()) pllDiv = 0x28
        var pll = sm(refDiv, R.AR_RTC_9160_PLL_REFDIV)
        pll = pll or sm(pllDiv, R.AR_RTC_9160_PLL_DIV)
        if (chan != null && chan.isHalfRate()) pll = pll or sm(1, R.AR_RTC_9160_PLL_CLKSEL)
        else if (chan != null && chan.isQuarterRate()) pll = pll or sm(2, R.AR_RTC_9160_PLL_CLKSEL)
        return pll
    }

    fun reverseBits(valueIn: Int, n: Int): Int {
        var v = valueIn; var ret = 0
        repeat(n) { ret = (ret shl 1) or (v and 1); v = v ushr 1 }
        return ret
    }

    fun getRadiorev(hw: AthHw): Int {
        hw.enableWriteBuffer()
        hw.write(arPhy(0x36), 0x00007058)
        repeat(8) { hw.write(arPhy(0x20), 0x00010000) }
        hw.writeFlush()
        var v = (hw.read(arPhy(256)) ushr 24) and 0xFF
        v = ((v and 0xf0) ushr 4) or ((v and 0x0f) shl 4)
        return reverseBits(v, 8)
    }

    fun rfClaim(hw: AthHw) {
        hw.write(arPhy(0), 0x00000007)
        var v = getRadiorev(hw)
        val major = v and R.AR_RADIO_SREV_MAJOR
        if (major == 0) v = R.AR_RAD5133_SREV_MAJOR
        else if (major == R.AR_RAD5133_SREV_MAJOR || major == R.AR_RAD5122_SREV_MAJOR ||
            major == R.AR_RAD2133_SREV_MAJOR || major == R.AR_RAD2122_SREV_MAJOR) { }
        else throw RuntimeException("unsupported radio chip rev 0x%02x".format(major))
        hw.analog5GhzRev = v
    }
}
