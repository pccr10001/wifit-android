package li.power.app.wifitandroid.chips.rtl8821cu

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbInterface
import li.power.app.wifitandroid.chips.common.*
import li.power.app.wifitandroid.dot11.Packet
import li.power.app.wifitandroid.dot11.WlanFrameParser
import li.power.app.wifitandroid.dot11.macBytesToStr

class Rtl8821cuDriver(
    val handle: UsbHandle,
    val intf: UsbInterface,
    private val firmwareProvider: () -> ByteArray
) : WifiDriver {
    companion object {
        const val CHIPSET = "RTL8821CU"
        val SUPPORTED_CHANNELS: List<Int> = (1..14).toList() +
            listOf(36, 40, 44, 48) + (52..64 step 4).toList() +
            (100..144 step 4).toList() + listOf(149, 153, 157, 161, 165)
    }
    override val currentUsbDevice get() = handle.device
    override val chipset = CHIPSET
    override val supportedChannels: List<Int> = SUPPORTED_CHANNELS
    override var macAddress: String? = null
        private set
    override val supports5G = true

    private val transport = Rtl8821cuTransport(handle, intf)
    private val ioLock = Any()
    private var info: Rtl8821cuEfuseInfo? = null
    private var dmState: Rtl8821cuDmState? = null
    private var wdState: Rtl8821cuWatchdogState? = null
    private var rxCb: ((Packet) -> Unit)? = null
    @Volatile private var rawCb: ((ByteArray) -> Unit)? = null
    private var lostCb: ((Throwable) -> Unit)? = null
    @Volatile private var running = false
    @Volatile private var closedByUser = false
    private var rxThread: Thread? = null
    private var watchdogThread: Thread? = null

    override fun setFrameSink(cb: (Packet) -> Unit) { rxCb = cb }
    override fun setRawFrameListener(cb: ((ByteArray) -> Unit)?) { rawCb = cb }
    override fun setDisconnectListener(cb: (Throwable) -> Unit) { lostCb = cb }

    @Throws(Exception::class)
    override fun connect(progress: (Float, String) -> Unit) {
        closedByUser = false
        try {
            if (!handle.claimInterface(intf, true)) throw BringUpException("claim", "cannot claim RTL8821CU WLAN interface")
            transport.wlanIntf = intf
            transport.usbDvobjInit()
            val fw = firmwareProvider()
            progress(0.05f, "Reading chip ID / EFUSE")
            val efuseInfo = Rtl8821cuBringup.phaseChipInfo(transport)
            info = efuseInfo
            transport.info = efuseInfo
            macAddress = Rtl8821cuEfuse.macAddress(efuseInfo).joinToString(":") { "%02x".format(it.toInt() and 0xFF) }
            progress(0.15f, "Powering on + downloading firmware")
            Rtl8821cuBringup.phaseFwCaps(transport, efuseInfo, fw)
            progress(0.35f, "MAC / BB / RF init")
            val dm = Rtl8821cuBringup.phaseHalInit(transport, efuseInfo, fw)
            dmState = dm
            transport.dmState = dm
            progress(0.75f, "Interface + channel tune")
            Rtl8821cuBringup.phaseIface(transport, efuseInfo)
            startRx()
            progress(0.85f, "Enabling monitor RX")
            Rtl8821cuBringup.phaseMonitor(transport, efuseInfo)
            wdState = Rtl8821cuWatchdogState(
                curIgValue = dm.curIgValue, cckNRx = dm.cckNRx, aaaDefault = dm.aaaDefault,
                nhmIgi = dm.nhmIgi, fahmIgi = dm.fahmIgi, rrsrValInit = dm.rrsrValInit,
                info = efuseInfo, eepromThermal = efuseInfo.eepromThermal,
                thermalOffset = Rtl8821cuEfuse.thermalOffset(efuseInfo)
            )
            startWatchdog()
            progress(1.0f, "RTL8821CU monitor up (ch 1 @ 20 MHz)")
        } catch (e: Exception) {
            try { stopRx() } catch (_: Exception) { }
            try { stopWatchdog() } catch (_: Exception) { }
            if (e is BringUpException) throw e
            throw BringUpException("bring-up", e.message ?: e.javaClass.simpleName)
        }
    }

    private fun startRx() {
        running = true
        rxThread = Thread({
            var lastErr: Throwable? = null
            while (running && !closedByUser && !transport.surpriseRemoved && !transport.drvStopped) {
                val buf = try {
                    transport.bulkIn(Rtl8821cuTransport.RX_BUF_SIZE, Rtl8821cuTransport.RX_TIMEOUT_MS)
                } catch (e: UsbGoneException) { lastErr = e; break
                } catch (e: Exception) { lastErr = e; break } ?: continue
                try {
                    val frames = Rtl8821cuRx.iterFrames(buf, transport.cckNewAgc, transport.cckAgcReportType)
                    val cb = rxCb
                    for ((frame, rssi) in frames) {
                        try { rawCb?.invoke(frame) } catch (_: Exception) { }
                        if (frame.size == 10 && (frame[0].toInt() and 0xFF) == 0xD4) continue
                        if (cb != null) WlanFrameParser.parse80211Frame(frame, rssi)?.let { cb(it) }
                    }
                } catch (e: Exception) { if (transport.surpriseRemoved) { lastErr = e; break } }
            }
            if (!closedByUser && running) lostCb?.invoke(lastErr ?: UsbGoneException())
        }, "rtl8821cu-rx").apply { isDaemon = true; start() }
    }

    private fun stopRx() {
        running = false
        rxThread?.join(1500)
        rxThread = null
    }

    private fun startWatchdog() {
        stopWatchdog()
        watchdogThread = Thread({
            while (running && !closedByUser && !transport.surpriseRemoved) {
                try { Thread.sleep(2000) } catch (_: InterruptedException) { break }
                val st = wdState ?: continue
                if (!running || closedByUser) break
                try {
                    synchronized(ioLock) { if (running && !transport.surpriseRemoved) Rtl8821cuWatchdog.tick(transport, st) }
                } catch (_: Exception) { }
            }
        }, "rtl8821cu-watchdog").apply { isDaemon = true; start() }
    }

    private fun stopWatchdog() {
        watchdogThread?.interrupt()
        try { watchdogThread?.join(500) } catch (_: Exception) { }
        watchdogThread = null
    }

    @Throws(Exception::class)
    override fun setChannel(channel: Int, scan: Boolean) {
        Rtl8821cuChan.validateChannel(channel)
        val efuseInfo = info ?: throw SetChannelException("RTL8821CU: not connected")
        synchronized(ioLock) {
            transport.bScanInProcess = scan
            Rtl8821cuChan.setChannel(transport, efuseInfo, channel)
        }
    }

    @Throws(Exception::class)
    override fun injectFrame(frame: ByteArray) {
        if (frame.size < 24) return
        val fc = (frame[0].toInt() and 0xFF) or ((frame[1].toInt() and 0xFF) shl 8)
        val raid = if ((fc and 0x000C) == 0x0008) Rtl8821cuTx.RATEID_IDX_VHT_1SS else Rtl8821cuTx.RATEID_IDX_B
        val pkt = Rtl8821cuTx.buildMgntTxdesc(transport, frame, qsel = Rtl8821cuTx.QSEL_MGNT, raid = raid)
        val bulkId = transport.rtwHalMacUsbGetBulkoutId(pkt)
        synchronized(ioLock) { transport.usbWritePort(bulkId, pkt) }
        transport.trafficStat.txBytes += frame.size
    }

    override fun enableActiveMonitor(mac: ByteArray, bssid: ByteArray?): ByteArray {
        synchronized(ioLock) {
            Rtl8821cuMac.setMacAddr(transport, mac)
            val v = transport.read16(Rtl8821cuMac.REG_RXFLTMAP1)
            transport.write16(Rtl8821cuMac.REG_RXFLTMAP1, v or Rtl8821cuMac.BIT_CTRLFLT13EN)
        }
        return mac
    }

    override fun exitActiveMonitor() {
        val efuseInfo = info ?: return
        synchronized(ioLock) {
            Rtl8821cuMac.setMacAddr(transport, Rtl8821cuEfuse.macAddress(efuseInfo))
            val v = transport.read16(Rtl8821cuMac.REG_RXFLTMAP1)
            transport.write16(Rtl8821cuMac.REG_RXFLTMAP1, v and Rtl8821cuMac.BIT_CTRLFLT13EN.inv())
        }
    }

    override fun close() {
        closedByUser = true
        stopWatchdog()
        stopRx()
        synchronized(ioLock) { transport.close() }
    }
}
