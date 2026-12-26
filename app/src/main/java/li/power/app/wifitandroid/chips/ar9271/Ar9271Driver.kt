package li.power.app.wifitandroid.chips.ar9271

import li.power.app.wifitandroid.dot11.*

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbInterface
import li.power.app.wifitandroid.chips.Ar9271Constants as C
import li.power.app.wifitandroid.chips.Ar9271Reg as R
import li.power.app.wifitandroid.chips.common.*
import li.power.app.wifitandroid.dot11.Packet
import li.power.app.wifitandroid.dot11.WlanFrameParser

class Ar9271Driver(
    handleIn: UsbHandle,
    intfIn: UsbInterface,
    private val firmwareProvider: () -> ByteArray,
    private val reconnector: DeviceReconnector?
) : WifiDriver {
    override val currentUsbDevice get() = handle.device
    override val chipset = "AR9271"
    override val supportedChannels: List<Int> = (1..14).toList()
    override var macAddress: String? = null
        private set
    override val supports5G = false

    private var handle: UsbHandle = handleIn
    private var intf: UsbInterface = intfIn
    private var transport = Ar9271Transport(handleIn, intfIn)
    private var wmi: Ar9271Wmi? = null
    private var hw: AthHw? = null
    private var endpoints: Map<Int, Int> = emptyMap()
    private var htcTx: Ar9271HtcTx? = null
    private var mgmtEpid = 5
    private var dataBeEpid = 6
    private var txStopped = false
    private val opLock = Any()
    @Volatile private var rxCb: ((Packet) -> Unit)? = null
    @Volatile private var rawCb: ((ByteArray) -> Unit)? = null
    @Volatile private var lostCb: ((Throwable) -> Unit)? = null
    @Volatile private var running = false
    @Volatile private var closedByUser = false
    private var rxThread: Thread? = null
    private var isWarm = false
    private var cleanupThread: Thread? = null
    @Volatile private var cleanupRunning = false

    override fun setFrameSink(cb: (Packet) -> Unit) { rxCb = cb }
    override fun setRawFrameListener(cb: ((ByteArray) -> Unit)?) { rawCb = cb }
    override fun setDisconnectListener(cb: (Throwable) -> Unit) { lostCb = cb }

    private fun rxEndpoint(): Int {
        val eps = handle.endpointsOf(intf)
        return eps.firstOrNull {
            it.address == C.EP_WLAN_RX || ((it.address and 0x0F) == 2 && (it.address and UsbConstants.USB_ENDPOINT_DIR_MASK) == UsbConstants.USB_DIR_IN)
        }?.address ?: C.EP_WLAN_RX
    }

    private fun claimWithRetry(progress: (String) -> Unit) {
        var lastErr: Exception? = null
        for (i in 0 until 40) {
            try {
                if (handle.claimInterface(intf, true)) return
            } catch (e: Exception) { lastErr = e }
            progress("Claiming USB interface...")
            try { Thread.sleep(150) } catch (_: InterruptedException) { }
        }
        throw BringUpException("claim", "interface not claimable after re-enumeration: $lastErr")
    }

    private fun isChipWarm(): Boolean {
        try {
            handle.claimInterface(intf, true)
        } catch (e: Exception) {
            return false
        }
        val ep = rxEndpoint()
        val buf = ByteArray(16384)
        try {
            for (i in 0 until 64) {
                val r = try { handle.bulkIn(ep, buf, 16384, 150) } catch (e: UsbGoneException) { throw e } catch (e: Exception) { break }
                if (r < 0) break
            }
            for (i in 0 until 6) {
                val r = try { handle.bulkIn(ep, buf, 16384, 200) } catch (e: UsbGoneException) { throw e } catch (e: Exception) { continue }
                if (r >= 4 && u16le(buf, 2) == Ar9271RxDecode.HIF_RX_STREAM_TAG) return true
            }
        } catch (e: UsbGoneException) { throw e }
        return false
    }

    private fun clearPipeHalts() {
        for (ep in intArrayOf(C.EP_WLAN_TX, C.EP_WLAN_RX, C.EP_REG_IN, C.EP_REG_OUT)) {
            try { handle.controlTransfer(0x02, 0x01, 0, ep, null, 0, 0, 200) } catch (_: Exception) { }
        }
    }

    @Throws(Exception::class)
    override fun connect(progress: (Float, String) -> Unit) {
        closedByUser = false
        try {
            handle.claimInterface(intf, true)
            if (isChipWarm()) {
                isWarm = true
                progress(0.10f, "Card warm, re-attaching to running firmware…")
                clearPipeHalts()
                transport.allocRegInUrbs()
                startRx()
                val res = Ar9271Bringup.warmReattach(transport)
                adopt(res)
                startCleanupTimer()
                progress(1.0f, "AR9271 re-attached warm (${macAddress})")
                return
            }
            progress(0.10f, "Downloading AR9271 firmware...")
            val fw = firmwareProvider()
            Ar9271Firmware.download(transport, fw)
            val oldDevice = handle.device
            try { handle.close() } catch (_: Exception) { }
            progress(0.30f, "Waiting for AR9271 to re-enumerate...")
            val rc = reconnector ?: throw BringUpException("re-enumeration", "no reconnector available")
            val newHandle = rc.awaitReenumeration(oldDevice, 6000, { msg -> progress(0.32f, msg) })
                ?: throw BringUpException("re-enumeration", "card did not re-enumerate after firmware download; please replug and retry.")
            handle = newHandle
            intf = handle.findInterface() ?: throw BringUpException("claim", "no interface on re-enumerated device")
            transport = Ar9271Transport(handle, intf)
            progress(0.40f, "Claiming USB interface...")
            claimWithRetry { }
            transport.allocRegInUrbs()
            progress(0.45f, "Starting RX reader + HTC/WMI init...")
            startRx()
            val res = Ar9271Bringup.coldBringup(transport)
            adopt(res)
            startCleanupTimer()
            progress(1.0f, "AR9271 monitor up (ch 1, ${macAddress})")
        } catch (e: Exception) {
            try { stopRx() } catch (_: Exception) { }
            try { transport.deallocRegInUrbs() } catch (_: Exception) { }
            if (e is BringUpException) throw e
            throw BringUpException("bring-up", e.message ?: e.javaClass.simpleName)
        }
    }

    private fun adopt(res: Ar9271BringupResult) {
        wmi = res.wmi
        hw = res.hw
        transport = res.wmi.t
        endpoints = res.endpoints
        macAddress = res.hw.macaddr.joinToString(":") { "%02x".format(it.toInt() and 0xFF) }
        mgmtEpid = endpoints[C.WMI_MGMT_SVC] ?: 5
        dataBeEpid = endpoints[C.WMI_DATA_BE_SVC] ?: 6
        val epids = listOf(C.WMI_MGMT_SVC, C.WMI_CAB_SVC, C.WMI_DATA_BE_SVC, C.WMI_DATA_BK_SVC, C.WMI_DATA_VI_SVC, C.WMI_DATA_VO_SVC)
            .map { endpoints[it] ?: 5 }
        htcTx = Ar9271HtcTx(epids)
        txStopped = false
        res.wmi.eventTasklet = { cmdId, event ->
            if (cmdId == Ar9271Tx.WMI_TXSTATUS_EVENTID) htcTx?.txstatus(event)
        }
    }

    private fun startCleanupTimer() {
        cleanupRunning = true
        cleanupThread = Thread({
            while (cleanupRunning) {
                try { Thread.sleep(50) } catch (_: InterruptedException) { break }
                try { htcTx?.cleanupTimer() } catch (_: Exception) { }
            }
        }, "ar9271-tx-cleanup").apply { isDaemon = true; start() }
    }

    private fun startRx() {
        running = true
        rxThread = Thread({
            var lastErr: Throwable? = null
            val parser = WlanFrameParser
            while (running && !closedByUser && !transport.removed) {
                val buf: ByteArray
                try {
                    buf = transport.wlanIn(16384, 1000)
                } catch (e: UsbTimeoutException) {
                    continue
                } catch (e: UsbGoneException) {
                    lastErr = e; break
                } catch (e: Exception) {
                    if (transport.removed || !UsbPresence.isAttached(handle.device)) { lastErr = e; break }
                    lastErr = e
                    try { Thread.sleep(5) } catch (_: InterruptedException) { break }
                    continue
                }
                if (buf.isEmpty()) continue
                val cb = rxCb
                for ((frame, rssi) in Ar9271RxDecode.iterFrames(buf)) {
                    try { rawCb?.invoke(frame) } catch (_: Exception) { }
                    if (frame.size == 10 && (frame[0].toInt() and 0xFF) == 0xD4) continue
                    if (cb != null) parser.parse80211Frame(frame, rssi)?.let { cb(it) }
                }
            }
            if (!closedByUser && running) lostCb?.invoke(lastErr ?: UsbGoneException())
        }, "ar9271-rx").apply { isDaemon = true; start() }
    }

    private fun stopRx() {
        running = false
        rxThread?.join(2000)
        rxThread = null
    }

    private fun requireHw(): AthHw = hw ?: throw SetChannelException("AR9271 not connected")

    @Throws(Exception::class)
    override fun setChannel(channel: Int, scan: Boolean) {
        if (channel !in supportedChannels) throw SetChannelException("channel $channel is not a 2.4 GHz channel (1-14)")
        val ch = channel2ghz(channel)
        val h = requireHw()
        val w = wmi ?: throw SetChannelException("AR9271 not connected")
        val fastcc = scan && h.curchan != null && h.curchan?.channel != ch.channel
        synchronized(opLock) {
            txStopped = true
            htcTx?.txDrain()
            try {
                if (fastcc) Ar9271Bringup.fastChannelChange(w, h, ch)
                else Ar9271Bringup.fullChannelChange(w, h, ch)
            } finally {
                txStopped = false
            }
        }
    }

    @Throws(Exception::class)
    override fun injectFrame(frame: ByteArray) {
        emitFrame(frame)
    }

    private fun emitFrame(dot11: ByteArray) {
        if (txStopped) return
        val w = wmi ?: return
        synchronized(opLock) {
            if (txStopped) return
            val tx = htcTx ?: return
            val slot = tx.getSlot()
            if (slot < 0) return
            val isData = Ar9271Tx.isDataFrame(dot11)
            val epid = if (isData) dataBeEpid else mgmtEpid
            val frame = if (isData) Ar9271Tx.buildDataTx(epid, dot11, slot) else Ar9271Tx.buildMgmtTx(epid, dot11, slot)
            try {
                w.t.wlanOut(frame)
            } catch (e: UsbGoneException) {
                tx.clearSlot(slot); throw e
            } catch (e: Exception) {
                tx.clearSlot(slot)
                if (transport.removed) throw UsbGoneException()
                return
            }
            tx.txep(epid, slot)
        }
    }

    override fun enableActiveMonitor(mac: ByteArray, bssid: ByteArray?): ByteArray {
        val h = hw ?: return mac
        synchronized(opLock) {
            h.write(R.AR_STA_ID0, u32le(mac, 0))
            var id1 = h.read(R.AR_STA_ID1) and R.AR_STA_ID1_SADH_MASK.inv()
            id1 = id1 or u16le(mac, 4)
            h.write(R.AR_STA_ID1, id1)
        }
        return mac
    }

    override fun exitActiveMonitor() {
        val h = hw ?: return
        synchronized(opLock) {
            h.write(R.AR_STA_ID0, u32le(h.macaddr, 0))
            var id1 = h.read(R.AR_STA_ID1) and R.AR_STA_ID1_SADH_MASK.inv()
            id1 = id1 or u16le(h.macaddr, 4)
            h.write(R.AR_STA_ID1, id1)
        }
    }

    override fun close() {
        closedByUser = true
        cleanupRunning = false
        try { cleanupThread?.join(300) } catch (_: Exception) { }
        cleanupThread = null
        stopRx()
        val w = wmi
        if (w != null && !transport.removed) {
            synchronized(opLock) {
                txStopped = true
                try {
                    w.cmdOrNone(Ar9271Wmi.WMI_DISABLE_INTR_CMDID, ByteArray(0))
                    w.cmdOrNone(Ar9271Wmi.WMI_DRAIN_TXQ_ALL_CMDID, ByteArray(0))
                    w.cmdOrNone(Ar9271Wmi.WMI_STOP_RECV_CMDID, ByteArray(0))
                } catch (_: Exception) { }
                try { htcTx?.txDrain() } catch (_: Exception) { }
            }
        }
        try { transport.deallocRegInUrbs() } catch (_: Exception) { }
        if (w != null && !transport.removed) { try { transport.reboot() } catch (_: Exception) { } }
        try { handle.close() } catch (_: Exception) { }
    }
}
