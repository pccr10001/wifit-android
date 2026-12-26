package li.power.app.wifitandroid.chips.mt7601u

import li.power.app.wifitandroid.dot11.*

import android.hardware.usb.UsbInterface
import li.power.app.wifitandroid.chips.Mt7601uConstants as C
import li.power.app.wifitandroid.chips.common.*
import li.power.app.wifitandroid.dot11.Packet
import li.power.app.wifitandroid.dot11.WlanFrameParser
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

class Mt7601uDriver(
    val handle: UsbHandle,
    val intf: UsbInterface,
    private val firmwareProvider: () -> ByteArray
) : WifiDriver {
    override val currentUsbDevice get() = handle.device
    override val chipset = "MT7601U"
    override val supportedChannels: List<Int> = (1..14).toList()
    override var macAddress: String? = null
        private set
    override val supports5G = false

    private val tp = Mt7601uTransport(handle, intf)
    private val mcu = Mt7601uMcu(tp)
    private val ee = Mt7601uEepromParams()
    private val eepromDev = Mt7601uEeprom(tp, ee)
    private val phy = Mt7601uPhy(tp, mcu, ee)
    private val chipInit = Mt7601uInit(tp, mcu, phy)
    private val stats = Mt7601uMacStats()
    private var txQueues = Mt7601uTxQueues(tp)
    private val ioLock = Any()
    private var channel = 1
    private var txSeqno = 0
    private var rxCb: ((Packet) -> Unit)? = null
    @Volatile private var rawCb: ((ByteArray) -> Unit)? = null
    private var lostCb: ((Throwable) -> Unit)? = null
    @Volatile private var running = false
    @Volatile private var closedByUser = false
    private var rxThread: Thread? = null
    private var scheduler: ScheduledExecutorService? = null
    private var isWarm = false

    override fun setFrameSink(cb: (Packet) -> Unit) { rxCb = cb }
    override fun setRawFrameListener(cb: ((ByteArray) -> Unit)?) { rawCb = cb }
    override fun setDisconnectListener(cb: (Throwable) -> Unit) { lostCb = cb }

    private fun requireLiveChip() {
        val probe = tp.rr(C.MT_USB_DMA_CFG)
        if (probe == -1) throw BringUpException("probe", "MT7601U: no response from 0x%06x".format(C.MT_USB_DMA_CFG))
    }

    @Throws(Exception::class)
    override fun connect(progress: (Float, String) -> Unit) {
        closedByUser = false
        try {
            tp.claim()
            tp.assignPipes()
            requireLiveChip()
            bringup(progress)
        } catch (e: Exception) {
            try { stopRx() } catch (_: Exception) { }
            try { chipInit.chipOnOff(false) } catch (_: Exception) { }
            throw e
        }
    }

    private fun bringup(progress: (Float, String) -> Unit) {
        progress(0.10f, "Probing ASIC")
        chipInit.waitAsicReady()
        val asicRev = tp.rr(C.MT_ASIC_VERSION)
        val macRev = tp.rr(C.MT_MAC_CSR0)
        if ((asicRev ushr 16) != 0x7601) throw BringUpException("asic_id", "ASIC revision 0x%08x is not an MT7601U".format(asicRev))
        tp.rr(C.MT_EFUSE_CTRL) // presence check

        progress(0.35f, "Powering up chip")
        chipInit.chipOnOff(true)
        chipInit.waitAsicReady()

        progress(0.60f, "Downloading firmware")
        isWarm = Mt7601uFirmware.loadFirmware(tp, mcu, firmwareProvider())
        chipInit.pollDmaIdle(100)
        chipInit.waitAsicReady()
        chipInit.resetCsrBbp()
        chipInit.initUsbDma()
        chipInit.mcuCmdInit()
        startRx()
        chipInit.writeMacInitvals()
        chipInit.pollMacIdle()
        chipInit.initBbp()
        Mt7601uWcid.initStationMemory(mcu)
        chipInit.prePhyFinalise()

        progress(0.80f, "Reading EEPROM")
        eepromDev.read()
        macAddress = eepromDev.macaddr.joinToString(":") { "%02x".format(it.toInt() and 0xFF) }

        phy.phyInit()
        chipInit.finalise()
        chipInit.macStart()

        progress(0.90f, "Tuning to channel $channel")
        phy.setChannel(channel)

        txQueues = Mt7601uTxQueues(tp)
        scheduler = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "mt7601u-work").apply { isDaemon = true } }
        scheduler?.scheduleWithFixedDelay({
            try { Mt7601uCal.phyCalibrate(phy) } catch (_: Exception) { }
        }, 4, 4, TimeUnit.SECONDS)
        scheduler?.scheduleWithFixedDelay({
            try { Mt7601uMac.macWork(tp, stats) } catch (_: Exception) { }
        }, 10, 10, TimeUnit.SECONDS)
        progress(1.0f, "Ready")
    }

    private fun startRx() {
        running = true
        rxThread = Thread({
            var lastErr: Throwable? = null
            while (running && !tp.removed && !closedByUser) {
                try {
                    val buf = tp.bulkInRx(32768, 200)
                    if (buf.isNotEmpty()) dispatch(buf)
                } catch (e: UsbGoneException) {
                    lastErr = e; break
                } catch (e: Exception) {
                    if (tp.removed || !UsbPresence.isAttached(handle.device)) { lastErr = e; break }
                    lastErr = e
                    try { Thread.sleep(5) } catch (_: InterruptedException) { break }
                }
            }
            if (!closedByUser && running) {
                lostCb?.invoke(lastErr ?: UsbGoneException())
            }
        }, "mt7601u-rx").apply { isDaemon = true; start() }
    }

    private fun stopRx() {
        running = false
        rxThread?.join(1500)
        rxThread = null
    }

    private fun dispatch(buf: ByteArray) {
        val gain = if (ee.rssiOffset.isNotEmpty()) ee.rssiOffset[0] else 0
        for (frame in Mt7601uRx.iterFrames(buf, ee.lnaGain, gain)) {
            val raw = frame.frame
            try { rawCb?.invoke(raw) } catch (_: Exception) { }
            if (raw.size == 10 && (raw[0].toInt() and 0xFF) == 0xD4) continue
            val cb = rxCb ?: continue
            WlanFrameParser.parse80211Frame(raw, frame.rssi)?.let { cb(it) }
        }
    }

    @Throws(Exception::class)
    override fun setChannel(channel: Int, scan: Boolean) {
        if (channel !in supportedChannels) throw SetChannelException("MT7601U: channel $channel not supported")
        synchronized(ioLock) {
            if (scan) phy.agcSave() else phy.agcRestore()
            phy.setChannel(channel, scan = scan)
            this.channel = channel
        }
    }

    @Throws(Exception::class)
    override fun injectFrame(frame: ByteArray) {
        val stamped = stampTxSeq(frame)
        val bmc = (stamped[4].toInt() and 0x01) != 0
        synchronized(ioLock) {
            txQueues[Mt7601uTx.TX_QUEUE_INJECT].submit(stamped, ack = !bmc)
        }
    }

    private fun stampTxSeq(frame: ByteArray): ByteArray {
        val buf = frame.copyOf()
        txSeqno = Mt7601uTx.stampSeqCtrl(buf, txSeqno)
        return buf
    }

    override fun enableActiveMonitor(mac: ByteArray, bssid: ByteArray?): ByteArray {
        synchronized(ioLock) { writeSelfMac(mac) }
        return mac
    }

    override fun exitActiveMonitor() {
        val mac = macAddress ?: return
        val bytes = mac.split(":").map { it.toInt(16).toByte() }.toByteArray()
        synchronized(ioLock) { writeSelfMac(bytes) }
    }

    private fun writeSelfMac(mac: ByteArray) {
        tp.wr(C.MT_MAC_ADDR_DW0, u32le(mac, 0))
        tp.wr(C.MT_MAC_ADDR_DW1, u16le(mac, 4) or C.MT_MAC_ADDR_DW1_U2ME_MASK)
    }

    override fun close() {
        closedByUser = true
        try { scheduler?.shutdownNow() } catch (_: Exception) { }
        scheduler = null
        try { synchronized(ioLock) { chipInit.macStopHw() } } catch (_: Exception) { }
        stopRx()
        try { txQueues.close() } catch (_: Exception) { }
        try { chipInit.chipOnOff(false) } catch (_: Exception) { }
        try { tp.release() } catch (_: Exception) { }
        try { handle.close() } catch (_: Exception) { }
    }
}
