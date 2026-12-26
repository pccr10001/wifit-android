package li.power.app.wifitandroid.chips.rtl8821cu

import li.power.app.wifitandroid.chips.common.SetChannelException
import li.power.app.wifitandroid.chips.common.UsbGoneException

/** RTL8821CU channel tune (ported from wifit3 chan.py / rtl8821c_phy.c). */
object Rtl8821cuChan {
    private val MASKDWORD = 0xFFFFFFFF.toInt()
    private val KFREE_GAIN_BMASK = 0x7C000
    private const val BAND_2_4G = 0
    private const val BAND_5G = 1
    const val BAND_MAX = 2
    private const val SWITCH_TO_BTG = 0
    private const val SWITCH_TO_WLG = 1
    private const val SWITCH_TO_WLA = 2
    private const val ODM_CUT_A = 0

    private fun setBb(t: Rtl8821cuTransport, addr: Int, mask: Int, value: Int) =
        Rtl8821cuBb.setBbReg(t, addr, mask, value)

    private fun needSwitchBand(t: Rtl8821cuTransport, channel: Int): Boolean {
        val bandToSw = if (channel > 14) BAND_5G else BAND_2_4G
        if (bandToSw != t.currentBand) { t.currentBand = bandToSw; return true }
        return false
    }

    private fun switchRfSet(t: Rtl8821cuTransport, rfSet: Int) {
        setBb(t, 0x1080, 1 shl 16, 1)
        setBb(t, 0x0000, 1 shl 26, 1)
        var bb = t.read32(0x0CB8)
        when (rfSet) {
            SWITCH_TO_BTG -> {
                bb = (bb or (1 shl 16)) and ((1 shl 18) or (1 shl 20) or (1 shl 21) or (1 shl 22) or (1 shl 23)).inv()
                setBb(t, 0x0A84, 0x00FF0000, 0xE)
                setBb(t, 0x0A80, 0x0000FFFF, 0xFC84)
            }
            SWITCH_TO_WLG -> {
                bb = (bb or (1 shl 20) or (1 shl 21) or (1 shl 22)) and ((1 shl 16) or (1 shl 18) or (1 shl 23)).inv()
                setBb(t, 0x0A84, 0x00FF0000, 0x12)
                setBb(t, 0x0A80, 0x0000FFFF, 0x7532)
            }
            else -> {
                bb = (bb or (1 shl 20) or (1 shl 22) or (1 shl 23)) and ((1 shl 16) or (1 shl 18) or (1 shl 21)).inv()
            }
        }
        setBb(t, 0x0CB8, MASKDWORD, bb)
    }

    private fun switchBand(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, centralCh: Int): Boolean {
        var rf18 = Rtl8821cuRf.readRf(t, 0x18)
        val rfRegStatus = Rtl8821cuRf.configPhydmReadRfCheck8821c(rf18)
        setBb(t, 0x0808, 1 shl 28, 1)
        setBb(t, 0x0454, 1 shl 7, 0)
        setBb(t, 0x0A80, 1 shl 18, 0)
        setBb(t, 0x0814, 0x0000FC00, 15)
        rf18 = (rf18 and ((1 shl 16) or (1 shl 9) or (1 shl 8)).inv() and 0xFF.inv()) or centralCh
        switchRfSet(t, info.defaultRfSet)
        Rtl8821cuRf.writeRfMasked(t, 0xDF, 1 shl 6, 1)
        Rtl8821cuRf.writeRfMasked(t, 0x64, 0xF, 0xF)
        Rtl8821cuDm.stopIcTrx(t, true)
        Rtl8821cuRf.writeRf(t, 0x18, rf18)
        Rtl8821cuDm.stopIcTrx(t, false)
        return rfRegStatus
    }

    private fun switchBand5g(t: Rtl8821cuTransport, centralCh: Int): Boolean {
        var rf18 = Rtl8821cuRf.readRf(t, 0x18)
        val rfRegStatus = Rtl8821cuRf.configPhydmReadRfCheck8821c(rf18)
        setBb(t, 0x0A80, 1 shl 18, 1)
        setBb(t, 0x0454, 1 shl 7, 1)
        setBb(t, 0x0808, 1 shl 28, 0)
        setBb(t, 0x0814, 0x0000FC00, 15)
        rf18 = (rf18 and ((1 shl 16) or (1 shl 9) or (1 shl 8)).inv()) or (1 shl 8) or (1 shl 16)
        rf18 = (rf18 and 0xFF.inv()) or centralCh
        switchRfSet(t, SWITCH_TO_WLA)
        Rtl8821cuRf.writeRfMasked(t, 0xDF, 1 shl 6, 0)
        Rtl8821cuDm.stopIcTrx(t, true)
        Rtl8821cuRf.writeRf(t, 0x18, rf18)
        Rtl8821cuDm.stopIcTrx(t, false)
        return rfRegStatus
    }

    private fun phyGetTxBbswing(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, band: Int): Int {
        val caliInfo = t.rfCalibrateInfo
        val swing = if (band == BAND_2_4G) info.txBbswing2g else info.txBbswing5g
        val onePathSwing = swing and 0x3
        return when (onePathSwing) {
            0x0 -> {
                if (band == BAND_2_4G) caliInfo.bbSwingDiff2g = 0 else caliInfo.bbSwingDiff5g = 0
                0x200
            }
            0x1 -> {
                if (band == BAND_2_4G) caliInfo.bbSwingDiff2g = -3 else caliInfo.bbSwingDiff5g = -3
                0x16A
            }
            0x2 -> {
                if (band == BAND_2_4G) caliInfo.bbSwingDiff2g = -6 else caliInfo.bbSwingDiff5g = -6
                0x101
            }
            else -> {
                if (band == BAND_2_4G) caliInfo.bbSwingDiff2g = -9 else caliInfo.bbSwingDiff5g = -9
                0x0B6
            }
        }
    }

    private fun phySetBbSwingByBand(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, band: Int, previousBand: Int?) {
        setBb(t, 0x0C1C, 0xFFE00000.toInt(), phyGetTxBbswing(t, info, band))
        val caliInfo = t.rfCalibrateInfo
        if (band != previousBand) {
            var bbDiff = caliInfo.bbSwingDiff2g - caliInfo.bbSwingDiff5g
            if (band != BAND_2_4G) bbDiff = -bbDiff
            caliInfo.defaultOfdmIndex += bbDiff * 2
        }
        Rtl8821cuDm.odmClearTxpowertrackingState(t, info)
    }

    private fun csiMaskEnable(t: Rtl8821cuTransport, enable: Boolean) {
        setBb(t, 0x0874, 1, if (enable) 1 else 0)
    }

    private fun csiMaskDisable(t: Rtl8821cuTransport) {
        var reg = 0x0880
        while (reg < 0x0880 + 0x20) { setBb(t, reg, MASKDWORD, 0); reg += 4 }
        csiMaskEnable(t, false)
    }

    private fun setCsiMask(t: Rtl8821cuTransport, toneIn: Int, positive: Boolean) {
        var toneIdx = toneIn
        if (toneIdx % 10 >= 5) toneIdx += 10
        toneIdx /= 10
        val target: Int
        if (positive) {
            toneIdx = minOf(toneIdx, 127)
            target = 0x0880 + (toneIdx shr 3)
        } else {
            toneIdx = 128 - minOf(toneIdx, 128)
            target = 0x0890 + (toneIdx shr 3)
        }
        t.write8(target, t.read8(target) or (1 shl (toneIdx and 0x7)))
    }

    private fun csiMaskSetting5760(t: Rtl8821cuTransport, centralCh: Int) {
        val fc = 5180 + (centralCh - 36) * 5
        if (!(fc - 10 <= 5760 && 5760 <= fc + 10)) { csiMaskEnable(t, false); return }
        val toneIdx = kotlin.math.abs(fc - 5760) shl 5
        setCsiMask(t, toneIdx, 5760 >= fc)
        csiMaskEnable(t, true)
    }

    private fun switchChannel5g(t: Rtl8821cuTransport, centralCh: Int, cut: Int): Boolean {
        var rf18 = Rtl8821cuRf.readRf(t, 0x18)
        var rfRegStatus = Rtl8821cuRf.configPhydmReadRfCheck8821c(rf18)
        var rfB8 = 0
        if (cut == ODM_CUT_A) {
            rfB8 = Rtl8821cuRf.readRf(t, 0xB8)
            rfRegStatus = rfRegStatus && Rtl8821cuRf.configPhydmReadRfCheck8821c(rfB8)
        }
        rf18 = (rf18 and ((1 shl 18) or (1 shl 17) or 0xFF).inv()) or centralCh
        if (centralCh in 100..140) rf18 = rf18 or (1 shl 17)
        else if (centralCh > 140) rf18 = rf18 or (1 shl 18)
        when {
            centralCh in 36..64 -> setBb(t, 0x0C1C, 0x00000F00, 0x1)
            centralCh in 100..144 -> setBb(t, 0x0C1C, 0x00000F00, 0x2)
            else -> setBb(t, 0x0C1C, 0x00000F00, 0x3)
        }
        val fc = when {
            centralCh in 36..48 -> 0x494
            centralCh in 52..64 -> 0x453
            centralCh in 100..116 -> 0x452
            else -> 0x412
        }
        setBb(t, 0x0860, 0x1FFE0000, fc)
        if (cut == ODM_CUT_A) {
            rfB8 = if (centralCh in 57..75) rfB8 and (1 shl 19).inv() else rfB8 or (1 shl 19)
        }
        if (centralCh == 153) csiMaskSetting5760(t, centralCh) else csiMaskDisable(t)
        Rtl8821cuDm.stopIcTrx(t, true)
        Rtl8821cuRf.writeRf(t, 0x18, rf18)
        Rtl8821cuDm.stopIcTrx(t, false)
        if (cut == ODM_CUT_A) Rtl8821cuRf.writeRf(t, 0xB8, rfB8)
        return rfRegStatus
    }

    private fun switchChannel(t: Rtl8821cuTransport, centralCh: Int, cut: Int): Boolean {
        var rf18 = Rtl8821cuRf.readRf(t, 0x18)
        var rfRegStatus = Rtl8821cuRf.configPhydmReadRfCheck8821c(rf18)
        var rfB8 = 0
        if (cut == ODM_CUT_A) {
            rfB8 = Rtl8821cuRf.readRf(t, 0xB8)
            rfRegStatus = rfRegStatus && Rtl8821cuRf.configPhydmReadRfCheck8821c(rfB8)
        }
        rf18 = (rf18 and ((1 shl 18) or (1 shl 17) or 0xFF).inv()) or centralCh
        setBb(t, 0x0C1C, 0x00000F00, 0x0)
        setBb(t, 0x0860, 0x1FFE0000, 0x96A)
        if (cut == ODM_CUT_A) rfB8 = rfB8 or (1 shl 19)
        if (centralCh == 14) {
            setBb(t, 0x0A24, MASKDWORD, 0x0000b81c)
            setBb(t, 0x0A28, 0x0000FFFF, 0x0000)
            setBb(t, 0x0AAC, MASKDWORD, 0x00003667)
        } else {
            setBb(t, 0x0A24, MASKDWORD, t.rega24)
            setBb(t, 0x0A28, 0x0000FFFF, t.rega28 and 0xFFFF)
            setBb(t, 0x0AAC, MASKDWORD, t.regaac)
        }
        Rtl8821cuDm.stopIcTrx(t, true)
        Rtl8821cuRf.writeRf(t, 0x18, rf18)
        Rtl8821cuDm.stopIcTrx(t, false)
        if (cut == ODM_CUT_A) Rtl8821cuRf.writeRf(t, 0xB8, rfB8)
        return rfRegStatus
    }

    private fun setKfreeToRf2g(t: Rtl8821cuTransport, data: Int) {
        Rtl8821cuRf.writeRfMasked(t, 0xDE, 1 shl 0, 1)
        Rtl8821cuRf.writeRfMasked(t, 0xDE, 1 shl 5, 1)
        Rtl8821cuRf.writeRfMasked(t, 0x55, 1 shl 6, 1)
        Rtl8821cuRf.writeRfMasked(t, 0x65, 1 shl 6, 1)
        val wlg = data and 0xF; val btg = (data and 0xF0) shr 4
        Rtl8821cuRf.writeRfMasked(t, 0x55, 1 shl 19, wlg and 1)
        Rtl8821cuRf.writeRfMasked(t, 0x55, KFREE_GAIN_BMASK, wlg shr 1)
        Rtl8821cuRf.writeRfMasked(t, 0x65, 1 shl 19, btg and 1)
        Rtl8821cuRf.writeRfMasked(t, 0x65, KFREE_GAIN_BMASK, btg shr 1)
    }

    private fun setKfreeToRf5g(t: Rtl8821cuTransport, data: Int) {
        Rtl8821cuRf.writeRfMasked(t, 0xDE, 1 shl 0, 1)
        Rtl8821cuRf.writeRfMasked(t, 0xDE, 1 shl 5, 1)
        Rtl8821cuRf.writeRfMasked(t, 0x55, 1 shl 6, 1)
        Rtl8821cuRf.writeRfMasked(t, 0x65, 1 shl 6, 1)
        Rtl8821cuRf.writeRfMasked(t, 0x55, 1 shl 19, data and 1)
        Rtl8821cuRf.writeRfMasked(t, 0x55, KFREE_GAIN_BMASK, (data and 0x1F) shr 1)
    }

    private fun configKfree(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, channel: Int) {
        val g2 = Rtl8821cuEfuse.kfree2gGain(info) ?: return
        if (channel <= 14) setKfreeToRf2g(t, g2) else setKfreeToRf5g(t, Rtl8821cuEfuse.kfree5gGain(info, channel))
    }

    private fun switchBandwidth20(t: Rtl8821cuTransport): Boolean {
        var rf18 = Rtl8821cuRf.readRf(t, 0x18)
        val rfRegStatus = Rtl8821cuRf.configPhydmReadRfCheck8821c(rf18)
        t.write32(0x08AC, (t.read32(0x08AC) and 0xFFCFFC00.toInt()) or 0x10010000)
        setBb(t, 0x08C4, 1 shl 30, 1)
        rf18 = rf18 or (1 shl 11) or (1 shl 10)
        Rtl8821cuDm.stopIcTrx(t, true)
        Rtl8821cuRf.writeRf(t, 0x18, rf18)
        Rtl8821cuDm.stopIcTrx(t, false)
        if (!rfRegStatus) return false
        setBb(t, 0x0948, (1 shl 29) or (1 shl 28), 2)
        setBb(t, 0x094C, (1 shl 29) or (1 shl 28), 2)
        setBb(t, 0x0C20, 1 shl 31, 1)
        setBb(t, 0x08F0, 1 shl 31, 0)
        setBb(t, 0x0840, 0xF, 0)
        setBb(t, 0x0840, 1 shl 4, 1)
        return true
    }

    private fun macSwitchBandwidth(t: Rtl8821cuTransport, channel: Int, priChIdx: Int) {
        val txsc40 = if (priChIdx == 1 || priChIdx == 3) 9 else 10
        t.write8(0x0483, (priChIdx and 0xF) or ((txsc40 and 0xF) shl 4))
        t.write32(0x0668, t.read32(0x0668) and ((1 shl 7) or (1 shl 8)).inv())
        t.write32(0x0024, t.read32(0x0024) and ((1 shl 20) or (1 shl 21)).inv())
        t.write8(0x055C, 0x50)
        t.write8(0x0638, 0x50)
        val cck = t.read8(0x0454) and 0x80.inv()
        t.write8(0x0454, cck or (if (channel > 35) 0x80 else 0))
    }

    fun switchChnlAndSetBw(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo) {
        if (t.surpriseRemoved || t.drvStopped) throw UsbGoneException()
        val centralCh = t.currentChannel ?: 1
        val is5g = centralCh > 14
        val currentBand = t.currentBand
        if (needSwitchBand(t, centralCh)) {
            Rtl8821cuBtCoex.switchAntenna(t, info, is5g)
            val ret = if (is5g) switchBand5g(t, centralCh) else switchBand(t, info, centralCh)
            if (ret) phySetBbSwingByBand(t, info, t.currentBand!!, currentBand)
        }
        if (t.bSwChnl) {
            val ret = if (is5g) switchChannel5g(t, centralCh, info.chipVer) else switchChannel(t, centralCh, info.chipVer)
            t.bSwChnl = false
            if (!ret) return
        }
        configKfree(t, info, centralCh)
        if (t.bSetChnlBW) {
            macSwitchBandwidth(t, centralCh, 0)
            val ret = switchBandwidth20(t)
            t.bSetChnlBW = false
            if (!ret) return
        }
        Rtl8821cuTxPower.setTxPowerLevel(t, info, centralCh)
    }

    fun setChannel(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, channel: Int) {
        val centralCh = channel
        val tmpChannel = t.currentChannel
        val tmpCenter = t.CurrentCenterFrequencyIndex1
        if (t.currentChannel != channel) t.bSwChnl = true
        if (!t.bChnlBWInitialized) { t.bChnlBWInitialized = true; t.bSetChnlBW = true }
        else if (t.CurrentCenterFrequencyIndex1 != centralCh) t.bSetChnlBW = true
        if (!t.bSetChnlBW && !t.bSwChnl) return
        if (t.bSwChnl) { t.currentChannel = channel; t.CurrentCenterFrequencyIndex1 = channel }
        if (t.bSetChnlBW) t.CurrentCenterFrequencyIndex1 = centralCh
        if (!(t.surpriseRemoved || t.drvStopped)) switchChnlAndSetBw(t, info)
        else {
            if (t.bSwChnl) { t.currentChannel = tmpChannel; t.CurrentCenterFrequencyIndex1 = tmpChannel ?: 0 }
            if (t.bSetChnlBW) t.CurrentCenterFrequencyIndex1 = tmpCenter
            throw UsbGoneException()
        }
    }

    fun validateChannel(channel: Int) {
        if (channel !in 1..14 && channel !in listOf(36, 40, 44, 48, 52, 56, 60, 64, 100, 104, 108, 112, 116, 120, 124, 128, 132, 136, 140, 149, 153, 157, 161, 165)) {
            throw SetChannelException("RTL8821CU: channel $channel not supported")
        }
    }
}
