package li.power.app.wifitandroid.chips.rtl8821cu

import li.power.app.wifitandroid.chips.common.FirmwareException

/** RTL8821CU cold bring-up sequence (ported from wifit3 bringup.py). */
object Rtl8821cuBringup {
    const val REG_C2HEVT_MSG_NORMAL = 0x01A0
    const val C2H_DEFEATURE_RSVD = 0xFD
    const val C2H_MAC_HIDDEN_RPT = 0x19
    const val C2H_DBG = 0x00
    const val MAC_HIDDEN_RPT_LEN = 8 + 5

    fun powerOn(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, alreadyOn: Boolean): Boolean {
        if (!alreadyOn) {
            Rtl8821cuInit.preInitSystemCfg(t)
            Rtl8821cuPwrSeq.macPwrSwitch(t, info.chipVer, powerOn = true)
            Rtl8821cuInit.initSystemCfg(t)
        }
        return true
    }

    fun readMacHiddenRpt(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, fw: ByteArray) {
        var macHiddenRpt = ByteArray(MAC_HIDDEN_RPT_LEN)
        var cnt = 0
        var id = C2H_DEFEATURE_RSVD
        val on = powerOn(t, info, alreadyOn = false)
        t.write8(REG_C2HEVT_MSG_NORMAL, C2H_DEFEATURE_RSVD)
        var fwdlError: Exception? = null
        try {
            Rtl8821cuFirmware.fwDl(t, info, on, fw) { t2, i2, already -> powerOn(t2, i2, already) }
        } catch (e: Exception) {
            fwdlError = e
        }
        if (fwdlError == null) {
            val start = System.nanoTime()
            while (true) {
                cnt++
                id = t.read8(REG_C2HEVT_MSG_NORMAL)
                if (id == C2H_MAC_HIDDEN_RPT) break
                try { Thread.sleep(10) } catch (_: InterruptedException) { break }
                val elapsedMs = (System.nanoTime() - start) / 1_000_000L
                if (!(elapsedMs < 800L || cnt < 10)) break
            }
            if (id == C2H_MAC_HIDDEN_RPT) {
                macHiddenRpt = ByteArray(MAC_HIDDEN_RPT_LEN)
                for (i in 0 until MAC_HIDDEN_RPT_LEN) macHiddenRpt[i] = t.read8(REG_C2HEVT_MSG_NORMAL + 2 + i).toByte()
            }
            t.write8(REG_C2HEVT_MSG_NORMAL, C2H_DBG)
        }
        info.packageType = if (macHiddenRpt.size > 4) ((macHiddenRpt[4].toInt() and 0xFF) shr 4) and 0x07 else 0
        powerOff(t, info, on)
        if (fwdlError != null || id != C2H_MAC_HIDDEN_RPT) {
            throw FirmwareException("RTL8821CU: hal_read_mac_hidden_rpt Fail! (cnt=$cnt, id=0x%02x, fwdl=${fwdlError == null})".format(id))
        }
    }

    fun powerOff(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, on: Boolean) {
        if (!on) return
        try { Rtl8821cuPwrSeq.macPwrSwitch(t, info.chipVer, powerOn = false) } catch (_: Exception) { }
    }

    fun halInit(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, fw: ByteArray): Rtl8821cuDmState {
        powerOn(t, info, alreadyOn = false)
        val boundary = Rtl8821cuMac.txffPages()["boundary"] ?: 0
        Rtl8821cuFirmware.downloadFw(t, info, fw, full = true, rsvdBoundary = boundary)
        Rtl8821cuMac.initMacFlow(t, info)
        Rtl8821cuFirmware.sendGeneralInfo(t, info)
        Rtl8821cuMac.initMacRegister(t)
        Rtl8821cuMac.configRxInfo(t)
        val cfg = PhyCondConfig(cut = info.chipVer, rfe = info.phydmRfeType, packageType = info.phydmPackageType)
        Rtl8821cuBb.initBbRf(t)
        Rtl8821cuBb.phyParameterInit(t, post = false)
        Rtl8821cuBb.initBbReg(t, cfg, info.defaultRfSet, info.crystalCap)
        Rtl8821cuRf.configRadioa(t, cfg)
        Rtl8821cuRf.odmConfigRfWithTxPwrTrackHeaderFile(t, info)
        Rtl8821cuBb.phyParameterInit(t, post = true)
        Rtl8821cuMac.initInterfaceCfg(t)
        Rtl8821cuMac.halInitMisc(t, info)
        val dmState = Rtl8821cuDm.phyInitHaldm(t, info)
        Rtl8821cuMac.phyBfInit(t)
        Rtl8821cuBtCoex.hwConfig(t, info)
        Rtl8821cuLed.cfgWlLed(t)
        return dmState
    }

    fun ifaceInit(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo) {
        Rtl8821cuMac.setMacAddr(t, Rtl8821cuEfuse.macAddress(info))
        Rtl8821cuMac.hwPortEnable(t)
    }

    fun initHwMlmeExt(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo) {
        t.currentChannel = 0
        t.currentBand = Rtl8821cuChan.BAND_MAX
        Rtl8821cuMac.enableRxBar(t)
        Rtl8821cuChan.setChannel(t, info, 1)
    }

    fun setMonitorMode(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo) {
        Rtl8821cuMac.setOpmodeStation(t, Rtl8821cuEfuse.macAddress(info))
        Rtl8821cuMac.setOpmodeMonitor(t)
    }

    fun phaseChipInfo(t: Rtl8821cuTransport): Rtl8821cuEfuseInfo {
        val (_, chipVer) = Rtl8821cuChipId.mountGetChipInfo(t)
        Rtl8821cuChipId.phyCfgUsb8821c(chipVer)
        t.chipVersion = Rtl8821cuChipId.readChipVersion(t)
        t.interfaceConfigure()
        val info = Rtl8821cuEfuse.readEfuse(t)
        info.chipVer = chipVer
        return info
    }

    fun phaseFwCaps(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, fw: ByteArray) {
        readMacHiddenRpt(t, info, fw)
        Rtl8821cuEfuse.readPhyTrim(t, info.physMap)
        Rtl8821cuPhy.initHwInfoByRfe(t, info)
    }

    fun phaseHalInit(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo, fw: ByteArray): Rtl8821cuDmState =
        halInit(t, info, fw)

    fun phaseIface(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo) {
        ifaceInit(t, info)
        initHwMlmeExt(t, info)
    }

    fun phaseMonitor(t: Rtl8821cuTransport, info: Rtl8821cuEfuseInfo) = setMonitorMode(t, info)
}
