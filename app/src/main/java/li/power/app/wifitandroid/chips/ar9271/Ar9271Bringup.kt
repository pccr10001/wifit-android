package li.power.app.wifitandroid.chips.ar9271

import li.power.app.wifitandroid.chips.Ar9271Constants as C
import li.power.app.wifitandroid.chips.Ar9271Reg as R
import li.power.app.wifitandroid.chips.common.*

class Ar9271BringupResult(val wmi: Ar9271Wmi, val hw: AthHw, val endpoints: Map<Int, Int>)

object Ar9271Bringup {
    private val MODE_11NG = byteArrayOf(0x00, 0x01)

    private fun requireSupportedFw(major: Int, minor: Int) {
        if (major != C.FW_VERSION_MAJOR_REQ || minor < C.FW_VERSION_MINOR_REQ) {
            throw BringUpException("firmware", "AR9271 firmware $major.$minor is not supported ${C.FW_VERSION_MAJOR_REQ}.${C.FW_VERSION_MINOR_REQ}+ (unplug, wait, replug and try again)")
        }
    }

    fun hwResetBody(wmi: Ar9271Wmi, hw: AthHw, chan: Channel): Int {
        Ar9271Phy.processIni(hw, chan)
        Ar9271Phy.setRfmode(hw, chan)
        hw.initMfp()
        Ar9271Phy.setDeltaSlope(hw, chan)
        Ar9271Phy.spurMitigate(hw, chan)
        Ar9271PhyBoard.setBoardValues(hw, chan)
        hw.resetOpmode(hw.macStaId1, hw.saveDefAntenna)
        Ar9271Phy.rfSetFreq(hw, chan)
        if (hw.txq.isEmpty()) Ar9271MacQueue.initTxQueues(hw)
        Ar9271MacQueue.initQueues(hw)
        hw.initInterruptMasks()
        hw.aniCacheIniRegs()
        hw.initQos()
        hw.initGlobalSettings(chan)
        hw.resetDmaAndIntr()
        Ar9271Phy.initBb(hw, chan)
        if (!Ar9271Calib.initCal(hw, chan)) return -5
        hw.resetTail()
        return 0
    }

    fun coldBringup(t: Ar9271Transport): Ar9271BringupResult {
        val st = Ar9271Htc.handshake(t)
        val wmi = Ar9271Wmi(t, st.endpoints[C.WMI_CONTROL_SVC]!!)
        val hw = AthHw.initReset(wmi)
        Ar9271Phy.rfClaim(hw)
        Ar9271Eeprom.init(hw)
        Ar9271Ani.aniInit(hw)
        Ar9271Key.initCrypto(hw)
        val (major, minor) = wmi.getFwVersion()
        requireSupportedFw(major, minor)
        val chan = channel2ghz(1)
        hw.setResetReg(R.ATH9K_RESET_COLD)
        hw.initPll(chan)
        Ar9271Gpio.ledInit(hw)
        wmi.cmd(Ar9271Wmi.WMI_FLUSH_RECV_CMDID, ByteArray(0))
        val r0 = fullChannelChangeStopped(wmi, hw, chan)
        if (r0 != 0) throw BringUpException("start", "Unable to reset hardware; reset status $r0 (freq ${chan.centerFreq} MHz)")
        Ar9271PhyPower.updateTxpow(hw, chan, 0)
        wmi.cmd(Ar9271Wmi.WMI_SET_MODE_CMDID, MODE_11NG)
        wmi.cmd(Ar9271Wmi.WMI_ATH_INIT_CMDID, ByteArray(0))
        wmi.cmd(Ar9271Wmi.WMI_START_RECV_CMDID, ByteArray(0))
        Ar9271Rx.hostRxInit(hw)
        wmi.updateCapTarget(hw.txchainmask)
        val flags = Ar9271FilterFlags(control = true, pspoll = true, bcnPrbrespPromisc = true, otherBss = true)
        hw.rxfilterFlags = flags
        val rfilt = Ar9271Rx.calcrxfilter(hw)
        Ar9271Gpio.setGpio(hw, R.ATH_LED_PIN_9271, 0)
        Ar9271Rx.setrxfilter(hw, rfilt)
        wmi.vapCreate(0, Ar9271Wmi.HTC_M_MONITOR, hw.macaddr)
        wmi.nodeCreate(hw.macaddr, ByteArray(6), 0, 0, 1, 0xFFFF)
        hw.isMonitoring = true
        hw.opmode = R.IFTYPE_MONITOR
        hw.curchan = chan
        try { fullChannelChange(wmi, hw, chan) }
        catch (e: SetChannelException) { throw BringUpException("set channel", e.message ?: "") }
        Ar9271PhyPower.updateTxpow(hw, chan, 40)
        Ar9271Rx.configureFilter(hw, flags)
        return Ar9271BringupResult(wmi, hw, st.endpoints)
    }

    fun warmReattach(t: Ar9271Transport): Ar9271BringupResult {
        val endpoints = HashMap<Int, Int>()
        C.SERVICE_CONNECT_ORDER.forEachIndexed { i, svc -> endpoints[svc] = i + 1 }
        val wmi = Ar9271Wmi(t, endpoints[C.WMI_CONTROL_SVC]!!)
        val hw = AthHw(wmi)
        hw.resetPowerOn = true
        hw.htcResetInit = false
        var lastErr: Exception? = null
        var ok = false
        for (i in 0 until 8) {
            try { if (hw.readRevisions()) { ok = true; break } }
            catch (e: Exception) { lastErr = e }
        }
        if (!ok) throw RuntimeException("warm reattach: WMI not responding after toggle resync ($lastErr)")
        if (!hw.is9271()) throw RuntimeException("warm reattach: unexpected macVersion 0x%x".format(hw.macVersion))
        val (major, minor) = wmi.getFwVersion()
        requireSupportedFw(major, minor)
        Ar9271Eeprom.init(hw)
        Ar9271MacQueue.initTxQueues(hw)
        hw.isMonitoring = true
        hw.opmode = R.IFTYPE_MONITOR
        hw.rxfilterFlags = Ar9271FilterFlags(control = true, pspoll = true, bcnPrbrespPromisc = true, otherBss = true)
        return Ar9271BringupResult(wmi, hw, endpoints)
    }

    private fun stopForChannelChange(wmi: Ar9271Wmi) {
        wmi.cmdOrNone(Ar9271Wmi.WMI_DISABLE_INTR_CMDID, ByteArray(0))
        wmi.cmdOrNone(Ar9271Wmi.WMI_DRAIN_TXQ_ALL_CMDID, ByteArray(0))
        wmi.cmdOrNone(Ar9271Wmi.WMI_STOP_RECV_CMDID, ByteArray(0))
    }

    private fun checkResetStatus(chan: Channel, r: Int) {
        if (r != 0) throw SetChannelException("Unable to reset channel (${chan.centerFreq} Mhz) reset status $r")
    }

    private fun restartAfterChannelChange(wmi: Ar9271Wmi, hw: AthHw) {
        try {
            wmi.cmd(Ar9271Wmi.WMI_START_RECV_CMDID, ByteArray(0))
            Ar9271Rx.hostRxInit(hw)
            wmi.cmd(Ar9271Wmi.WMI_SET_MODE_CMDID, MODE_11NG)
            wmi.cmd(Ar9271Wmi.WMI_ENABLE_INTR_CMDID, ByteArray(0))
        } catch (e: UsbGoneException) { throw e }
        catch (e: Exception) { throw SetChannelException("Unable to set channel: ${e.message}") }
    }

    private fun fullChannelChangeStopped(wmi: Ar9271Wmi, hw: AthHw, chan: Channel): Int {
        val r = hw.resetBegin(chan)
        if (r != 0) return r
        return hwResetBody(wmi, hw, chan)
    }

    fun fullChannelChange(wmi: Ar9271Wmi, hw: AthHw, chan: Channel) {
        stopForChannelChange(wmi)
        hw.getnf(chan)
        checkResetStatus(chan, fullChannelChangeStopped(wmi, hw, chan))
        restartAfterChannelChange(wmi, hw)
    }

    private fun channelChangeBody(wmi: Ar9271Wmi, hw: AthHw, chan: Channel): Boolean {
        for (q in 0 until R.AR_NUM_QCU) {
            if (hw.numtxpending(q) != 0) return false
        }
        if (!Ar9271Phy.rfbusReq(hw)) return false
        Ar9271Phy.setChannelRegs(hw, chan)
        Ar9271Phy.rfSetFreq(hw, chan)
        hw.setClockrate()
        Ar9271PhyPower.applyTxpower(hw, chan)
        Ar9271Phy.setDeltaSlope(hw, chan)
        Ar9271Phy.spurMitigate(hw, chan)
        Ar9271Phy.initBb(hw, chan)
        Ar9271Phy.rfbusDone(hw)
        return true
    }

    fun fastChannelChange(wmi: Ar9271Wmi, hw: AthHw, chan: Channel) {
        stopForChannelChange(wmi)
        hw.getnf(chan)
        if (hw.checkAlive() && channelChangeBody(wmi, hw, chan)) {
            Ar9271Calib.loadnf(hw, chan)
            Ar9271Calib.startNfcal(hw, true)
            Ar9271Phy.loadAniReg(hw, chan)
        } else {
            checkResetStatus(chan, fullChannelChangeStopped(wmi, hw, chan))
        }
        restartAfterChannelChange(wmi, hw)
    }
}
