package li.power.app.wifitandroid.chips.rtl8192cu

import android.hardware.usb.UsbInterface
import li.power.app.wifitandroid.chips.common.BringUpException
import li.power.app.wifitandroid.chips.common.SetChannelException
import li.power.app.wifitandroid.chips.common.UsbGoneException
import li.power.app.wifitandroid.chips.common.UsbHandle
import li.power.app.wifitandroid.chips.common.UsbPresence
import li.power.app.wifitandroid.chips.common.WifiDriver
import li.power.app.wifitandroid.dot11.Packet
import li.power.app.wifitandroid.dot11.WlanFrameParser

data class Rtl8192cuUsbId(val vid: Int, val pid: Int, val chipset: String)

/**
 * RTL8192CU / RTL8188CUS USB driver (2.4 GHz, monitor mode), ported from wifit3
 * chips/rtl8192cu/driver.py (mainline rtlwifi rtl8192cu).
 *
 * Bring-up: rtl_usb_probe (chip version, EFUSE map, hw info, endpoint mapping, firmware
 * selection/load) -> rtl_usb_start (rtl92cu_hw_init: power-on, MAC init, firmware download,
 * MAC/BB/RF tables, IQK/LCK, DM init) -> monitor RCR -> channel 1 tune -> 2 s watchdog.
 *
 * @param firmwareProvider resolves the filename chosen by [selectFirmwareName] from the chip
 * version (sw.c:48): "rtl8192cufw_A.bin" (UMC A-cut 1T), "rtl8192cufw_B.bin" (UMC B-cut) or
 * "rtl8192cufw_TMSC.bin" (all other cases, including the 88C TSMC parts). It must return the
 * blob including its 32-byte rtlwifi firmware header (stripped in rtl92c_download_fw). Throwing
 * signals a missing asset and falls back to "rtl8192cufw.bin", mirroring request_firmware.
 */
class Rtl8192cuDriver(
    private val handleIn: UsbHandle,
    private val intfIn: UsbInterface,
    private val firmwareProvider: (String) -> ByteArray
) : WifiDriver {
    companion object {
        const val CHIPSET = "RTL8192CU"

        val SUPPORTED_CHANNELS: List<Int> = (1..14).toList()

        /** rtl8192c_usb_ids[] (linux-stable v6.12.107 rtl8192cu/sw.c), in table order. */
        val USB_IDS: List<Rtl8192cuUsbId> = listOf(
            Rtl8192cuUsbId(0x0BDA, 0x8191, "RTL8192CU"),
            Rtl8192cuUsbId(0x0BDA, 0x018A, "RTL8188CTV"),
            Rtl8192cuUsbId(0x0BDA, 0x8170, "RTL8188CE-VAU"),
            Rtl8192cuUsbId(0x0BDA, 0x8176, "RTL8188CU"),
            Rtl8192cuUsbId(0x0BDA, 0x8177, "RTL8188CU"),
            Rtl8192cuUsbId(0x0BDA, 0x817A, "RTL8188CU"),
            Rtl8192cuUsbId(0x0BDA, 0x817B, "RTL8188CU"),
            Rtl8192cuUsbId(0x0BDA, 0x817D, "RTL8188RU"),
            Rtl8192cuUsbId(0x0BDA, 0x817E, "RTL8188CE-VAU"),
            Rtl8192cuUsbId(0x0BDA, 0x817F, "RTL8188RU"),
            Rtl8192cuUsbId(0x0BDA, 0x818A, "RTL8188CUS-VL"),
            Rtl8192cuUsbId(0x0BDA, 0x819A, "RTL8188CU"),
            Rtl8192cuUsbId(0x0BDA, 0x8754, "RTL8188CU"),
            Rtl8192cuUsbId(0x0BDA, 0x8178, "RTL8192CU"),
            Rtl8192cuUsbId(0x0BDA, 0x817C, "RTL8192CE-VAU"),
            Rtl8192cuUsbId(0x050D, 0x1102, "RTL8188CU"),
            Rtl8192cuUsbId(0x050D, 0x11F2, "RTL8188CU"),
            Rtl8192cuUsbId(0x06F8, 0xE033, "RTL8188CU"),
            Rtl8192cuUsbId(0x07B8, 0x8189, "RTL8188CU"),
            Rtl8192cuUsbId(0x0846, 0x9041, "RTL8188CU"),
            Rtl8192cuUsbId(0x0846, 0x9043, "RTL8188CU"),
            Rtl8192cuUsbId(0x0B05, 0x17BA, "RTL8188CU"),
            Rtl8192cuUsbId(0x0BDA, 0x5088, "RTL8188CU"),
            Rtl8192cuUsbId(0x0DF6, 0x0052, "RTL8188CU"),
            Rtl8192cuUsbId(0x0DF6, 0x005C, "RTL8188CU"),
            Rtl8192cuUsbId(0x0DF6, 0x0070, "RTL8188CU"),
            Rtl8192cuUsbId(0x0DF6, 0x0077, "RTL8188CU"),
            Rtl8192cuUsbId(0x0EB0, 0x9071, "RTL8188CU"),
            Rtl8192cuUsbId(0x4856, 0x0091, "RTL8188CU"),
            Rtl8192cuUsbId(0x103C, 0x1629, "RTL8188CUS"),
            Rtl8192cuUsbId(0x13D3, 0x3357, "RTL8188CU"),
            Rtl8192cuUsbId(0x2001, 0x3308, "RTL8188CU"),
            Rtl8192cuUsbId(0x2019, 0x4902, "RTL8188CU"),
            Rtl8192cuUsbId(0x2019, 0xAB2A, "RTL8188CU"),
            Rtl8192cuUsbId(0x2019, 0xAB2E, "RTL8188CU"),
            Rtl8192cuUsbId(0x2019, 0xED17, "RTL8188CU"),
            Rtl8192cuUsbId(0x20F4, 0x648B, "RTL8188CU"),
            Rtl8192cuUsbId(0x7392, 0x7811, "RTL8188CU"),
            Rtl8192cuUsbId(0x13D3, 0x3358, "RTL8188CE-VAU"),
            Rtl8192cuUsbId(0x13D3, 0x3359, "RTL8188CE-VAU"),
            Rtl8192cuUsbId(0x4855, 0x0090, "RTL8188CU"),
            Rtl8192cuUsbId(0x4855, 0x0091, "RTL8188CU"),
            Rtl8192cuUsbId(0x9846, 0x9041, "RTL8188CU"),
            Rtl8192cuUsbId(0x0BDA, 0x317F, "RTL8188RU"),
            Rtl8192cuUsbId(0x04F2, 0xAFF7, "RTL8188CUS"),
            Rtl8192cuUsbId(0x04F2, 0xAFF9, "RTL8188CUS"),
            Rtl8192cuUsbId(0x04F2, 0xAFFA, "RTL8188CUS"),
            Rtl8192cuUsbId(0x0846, 0x9042, "RTL8188CUS"),
            Rtl8192cuUsbId(0x04F2, 0xAFF8, "RTL8188CUS"),
            Rtl8192cuUsbId(0x04F2, 0xAFFB, "RTL8188CUS"),
            Rtl8192cuUsbId(0x04F2, 0xAFFC, "RTL8188CUS"),
            Rtl8192cuUsbId(0x2019, 0x1201, "RTL8188CUS"),
            Rtl8192cuUsbId(0x050D, 0x1004, "RTL8192CU"),
            Rtl8192cuUsbId(0x050D, 0x2102, "RTL8192CU"),
            Rtl8192cuUsbId(0x050D, 0x2103, "RTL8192CU"),
            Rtl8192cuUsbId(0x0586, 0x341F, "RTL8192CU"),
            Rtl8192cuUsbId(0x07AA, 0x0056, "RTL8192CU"),
            Rtl8192cuUsbId(0x07B8, 0x8178, "RTL8192CU"),
            Rtl8192cuUsbId(0x0846, 0x9021, "RTL8192CU"),
            Rtl8192cuUsbId(0x0846, 0xF001, "RTL8192CU"),
            Rtl8192cuUsbId(0x0B05, 0x17AB, "RTL8192CU"),
            Rtl8192cuUsbId(0x0BDA, 0x8186, "RTL8192CE-VAU"),
            Rtl8192cuUsbId(0x0DF6, 0x0061, "RTL8192CU"),
            Rtl8192cuUsbId(0x0E66, 0x0019, "RTL8192CU"),
            Rtl8192cuUsbId(0x2001, 0x3307, "RTL8192CU"),
            Rtl8192cuUsbId(0x2001, 0x3309, "RTL8192CU"),
            Rtl8192cuUsbId(0x2001, 0x330A, "RTL8192CU"),
            Rtl8192cuUsbId(0x2001, 0x330D, "RTL8192CU"),
            Rtl8192cuUsbId(0x2019, 0xAB2B, "RTL8192CU"),
            Rtl8192cuUsbId(0x20F4, 0x624D, "RTL8192CU"),
            Rtl8192cuUsbId(0x2357, 0x0100, "RTL8192CU"),
            Rtl8192cuUsbId(0x7392, 0x7822, "RTL8192CU")
        )

        val SUPPORTED_ID_PAIRS: List<Pair<Int, Int>> = USB_IDS.map { Pair(it.vid, it.pid) }

        /** What mac80211 hands configure_filter for a promiscuous monitor interface. */
        const val MONITOR_FILTER_FLAGS = FIF_ALLMULTI or FIF_CONTROL or FIF_OTHER_BSS
        /** mac80211's default chandef at interface up: the first 2.4 GHz channel. */
        const val FIRST_CHANNEL = 1
        /** mac80211's rate_control_send_low for a frame with no STA: rtl_ratetable_2g[0], 1 Mbps. */
        const val INJECTED_FRAME_RATE_IDX = 0
        const val RX_READ_TIMEOUT_MS = 100
        const val TX_WRITE_TIMEOUT_MS = 1000
        private const val MAX_RX_ERRORS = 5
    }

    override val currentUsbDevice get() = handleIn.device
    override val chipset = CHIPSET
    override val supportedChannels: List<Int> = SUPPORTED_CHANNELS
    override var macAddress: String? = null
        private set
    override val supports5G = false

    private val transport = Rtl8192cuTransport(handleIn)
    private val priv = Rtl8192cuPriv(transport)
    private val ioLock = Any()
    private val txSeqLock = Any()

    private var rxCb: ((Packet) -> Unit)? = null
    @Volatile private var rawCb: ((ByteArray) -> Unit)? = null
    @Volatile private var lostCb: ((Throwable) -> Unit)? = null

    @Volatile private var started = false
    @Volatile private var running = false
    @Volatile private var closedByUser = false
    @Volatile private var deviceGone = false
    private var rxThread: Thread? = null
    private var watchdogThread: Thread? = null
    private var txSequence = 0

    override fun setFrameSink(cb: (Packet) -> Unit) { rxCb = cb }
    override fun setRawFrameListener(cb: ((ByteArray) -> Unit)?) { rawCb = cb }
    override fun setDisconnectListener(cb: (Throwable) -> Unit) { lostCb = cb }

    @Throws(Exception::class)
    override fun connect(progress: (Float, String) -> Unit) {
        if (started) return
        closedByUser = false
        deviceGone = false
        try {
            progress(0.00f, "Claiming USB interface")
            if (!handleIn.claimInterface(intfIn, true)) {
                throw BringUpException("claim", "cannot claim RTL8192CU WLAN interface")
            }
            val endpoints = handleIn.endpointsOf(intfIn).map {
                UsbEndpointDescriptor(it.address, it.attributes)
            }
            val isHighSpeed = transport.isHighSpeed(intfIn)
            progress(0.05f, "Reading EFUSE, downloading firmware, initialising MAC/BB/RF")
            synchronized(ioLock) {
                val probeErr = rtlUsbProbe(priv, endpoints, isHighSpeed, firmwareProvider)
                if (probeErr != 0) {
                    throw BringUpException("RTL8192CU probe", "rtl_usb_probe failed ($probeErr)")
                }
                val addr = priv.efuse.devAddr
                macAddress = addr.joinToString(":") { "%02x".format(it.toInt() and 0xFF) }
                val startErr = rtlUsbStart(priv) {
                    startRx()
                    0
                }
                if (startErr != 0) {
                    throw BringUpException("RTL8192CU hw_init", "rtl92cu_hw_init failed ($startErr)")
                }
                rtlOpConfigureFilter(priv, MONITOR_FILTER_FLAGS, MONITOR_FILTER_FLAGS)
                tune(FIRST_CHANNEL)
            }
        } catch (e: Exception) {
            stopWatchdog()
            stopRx()
            try { handleIn.releaseInterface(intfIn) } catch (_: Exception) { }
            started = false
            if (e is BringUpException) throw e
            throw BringUpException("RTL8192CU bring-up", e.message ?: e.javaClass.simpleName)
        }
        started = true
        startWatchdog()
        progress(1.0f, "RTL8192CU online")
    }

    private fun tune(channel: Int) {
        val chandef = Rtl8192cuChanDef(
            hwValue = channel,
            centerFreq = ieee80211ChannelToFrequency(channel)
        )
        priv.confCenterFreq = chandef.centerFreq
        rtlOpConfig(priv, IEEE80211_CONF_CHANGE_CHANNEL, chandef)
    }

    private fun startRx() {
        if (rxThread != null) return
        running = true
        val t = Thread({
            var lastErr: Throwable? = null
            var consecErrors = 0
            while (running && !closedByUser && !transport.removed) {
                val buf = try {
                    transport.bulkRead(0x80 or priv.usb.inEp, priv.usb.rxMaxSize, RX_READ_TIMEOUT_MS)
                } catch (e: Exception) {
                    consecErrors += 1
                    val fatal = e is UsbGoneException || transport.removed || handleIn.detached ||
                        consecErrors >= MAX_RX_ERRORS
                    if (fatal) {
                        lastErr = e
                        break
                    }
                    Rtl8192cuLog.w("RX read failed ($consecErrors/$MAX_RX_ERRORS): ${e.message}")
                    sleepMs(10)
                    continue
                }
                consecErrors = 0
                if (buf == null || buf.isEmpty()) {
                    continue
                }
                if (transport.removed) break
                try {
                    dispatch(buf)
                } catch (e: Exception) {
                    Rtl8192cuLog.w("RX dispatch raised: ${e.message}")
                }
            }
            if (!closedByUser && running) {
                val err = lastErr ?: UsbGoneException()
                if (err is UsbGoneException || transport.removed || handleIn.detached) deviceGone = true
                try { lostCb?.invoke(err) } catch (_: Exception) { }
            }
        }, "rtl8192cu-rx")
        t.isDaemon = true
        rxThread = t
        t.start()
    }

    private fun stopRx() {
        running = false
        val t = rxThread
        rxThread = null
        if (t != null) {
            try { t.join(1500) } catch (_: InterruptedException) { }
        }
    }

    /**
     * _rtl_rx_completed, then the tasklet's _rtl_rx_work. mac80211 strips the FCS
     * (RX_INCLUDES_FCS, base.c:375); so does this, before the frame leaves the driver.
     */
    private fun dispatch(transfer: ByteArray) {
        val skb = rtlRxCompleted(priv, transfer) ?: return
        val received = rtlRxWork(priv, skb) ?: return
        val mpdu = received.first
        val rxStatus = received.second
        if (mpdu.size <= FCS_LEN) return
        val frame = mpdu.copyOfRange(0, mpdu.size - FCS_LEN)
        val isAck = frame.size >= 10 && (frame[0].toInt() and 0xFF) == 0xD4
        // record_ack: the engine counts ACKs through the raw-frame listener.
        try { rawCb?.invoke(frame) } catch (_: Exception) { }
        if (isAck) return
        val cb = rxCb ?: return
        try {
            WlanFrameParser.parse80211Frame(frame, rxStatus.signal)?.let { cb(it) }
        } catch (e: Exception) {
            Rtl8192cuLog.w("frame parse failed: ${e.message}")
        }
    }

    private fun startWatchdog() {
        stopWatchdog()
        val t = Thread({
            while (running && !closedByUser && !transport.removed) {
                try {
                    synchronized(ioLock) {
                        if (running && !closedByUser && !transport.removed) {
                            rtlWatchdogWqCallback(priv)
                        }
                    }
                } catch (e: Exception) {
                    if (e is UsbGoneException || transport.removed || handleIn.detached) {
                        deviceGone = true
                        break
                    }
                    if (closedByUser) break
                    Rtl8192cuLog.w("watchdog tick failed: ${e.message}")
                }
                try {
                    Thread.sleep(RTL_WATCH_DOG_TIME.toLong())
                } catch (_: InterruptedException) {
                    break
                }
            }
        }, "rtl8192cu-watchdog")
        t.isDaemon = true
        watchdogThread = t
        t.start()
    }

    private fun stopWatchdog() {
        val t = watchdogThread
        watchdogThread = null
        if (t != null) {
            t.interrupt()
            try { t.join(1000) } catch (_: InterruptedException) { }
        }
    }

    private fun stampTxSeq(frameBytes: ByteArray): ByteArray {
        synchronized(txSeqLock) {
            val (stamped, next) = rtlStampTxSeq(frameBytes, txSequence)
            txSequence = next
            return stamped
        }
    }

    @Throws(Exception::class)
    override fun setChannel(channel: Int, scan: Boolean) {
        if (channel !in SUPPORTED_CHANNELS) {
            throw SetChannelException("RTL8192CU: channel $channel not supported")
        }
        if (!started) {
            throw BringUpException("RTL8192CU channel", "driver is not connected")
        }
        synchronized(ioLock) {
            tune(channel)
        }
    }

    private fun onFatal(error: Throwable) {
        deviceGone = error is UsbGoneException || transport.removed || handleIn.detached
        try { lostCb?.invoke(error) } catch (_: Exception) { }
    }

    /**
     * rtl_op_tx for a monitor-injected frame: no STA, mac80211's queue pick, the lowest rate.
     * HWSEQ_EN is set only under firmware-controlled LPS (trx.c:600), never on USB, and mac80211
     * assigns no sequence to monitor-injected frames: the caller base stamps it here.
     */
    @Throws(Exception::class)
    override fun injectFrame(frame: ByteArray) {
        if (!started) {
            throw BringUpException("RTL8192CU TX", "driver is not connected")
        }
        val stamped = stampTxSeq(frame)
        val info = Ieee80211TxInfo(
            rateIdx = INJECTED_FRAME_RATE_IDX,
            queueMapping = ieee80211SelectQueue80211(stamped)
        )
        val urb = rtlOpTx(priv, stamped, info) { p, skb, i -> rtlUsbTx(p, skb, i) } ?: return
        try {
            transport.bulkWrite(urb.first, urb.second, priv.usb.maxBulkOutSize, TX_WRITE_TIMEOUT_MS)
        } catch (e: Exception) {
            if (e is UsbGoneException || transport.removed || handleIn.detached ||
                !UsbPresence.isAttached(handleIn.device)
            ) {
                onFatal(e)
            }
            throw e
        }
    }

    /**
     * rtl_op_add_interface as STATION: MSR to infra and REG_MACID to `mac`, so the MAC ACKs
     * frames to it. Unlinked, set_network_type keeps the RCR BSSID checks off. Also admits ACK
     * control frames in REG_RXFLTMAP1 (wifit3 calls _enable_rx_acks separately).
     */
    @Throws(Exception::class)
    override fun enableActiveMonitor(mac: ByteArray, bssid: ByteArray?): ByteArray {
        if (mac.size != 6) {
            throw IllegalArgumentException("RTL8192CU active-monitor MAC must be six bytes")
        }
        if (!started) {
            throw BringUpException("RTL8192CU active monitor", "driver is not connected")
        }
        synchronized(ioLock) {
            if (priv.mac80211.vif != null) {
                rtlOpRemoveInterface(priv)
            }
            val err = rtlOpAddInterface(priv, NL80211_IFTYPE_STATION, mac)
            if (err != 0) {
                throw BringUpException("RTL8192CU active monitor", "rtl_op_add_interface failed ($err)")
            }
            // The app's WifiDriver has no enable_rx_acks hook; admit ACK control frames while the
            // station interface is up so the raw-frame listener can tally them (driver.py:246).
            rtl92cuSetAckFilter(priv, true)
        }
        return mac.copyOf()
    }

    @Throws(Exception::class)
    override fun exitActiveMonitor() {
        if (!started || priv.mac80211.vif == null) return
        synchronized(ioLock) {
            rtlOpRemoveInterface(priv)
            rtl92cuSetAckFilter(priv, false)
        }
    }

    /**
     * RTL8192CU hw_init clears REG_RXFLTMAP1 ("reject all control frames"), so ACKs are filtered
     * out until the ACK subtype bit is admitted. wifit3's deauth path calls enable_rx_acks()
     * around its send_until_ack loop; expose the same hook through WifiDriver.
     */
    @Throws(Exception::class)
    override fun enableRxAcks(admit: Boolean) {
        if (!started) return
        synchronized(ioLock) {
            rtl92cuSetAckFilter(priv, admit)
        }
    }

    /**
     * rtl_op_stop: the watchdog is cancelled first (rtl_deinit_deferred_work), then
     * rtl_usb_stop idles the reader and rtl92cu_card_disable powers the chip down.
     */
    override fun close() {
        closedByUser = true
        stopWatchdog()
        try {
            if (started && !deviceGone) {
                synchronized(ioLock) {
                    rtlOpStop(priv) {
                        rtlUsbStop(priv) { stopRx() }
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            stopRx()
            try { handleIn.releaseInterface(intfIn) } catch (_: Exception) { }
            started = false
            deviceGone = false
        }
    }
}

/**
 * HWSEQ_EN is set only under firmware-controlled LPS (trx.c:600), never on USB, and mac80211
 * assigns no sequence to monitor-injected frames: stamp it here. Control frames have none.
 */
internal fun rtlStampTxSeq(frameBytes: ByteArray, sequence: Int): Pair<ByteArray, Int> {
    if (frameBytes.size < 24 || ieee80211IsCtl(u16LeAt(frameBytes, 0))) {
        return Pair(frameBytes, sequence)
    }
    val stamped = frameBytes.copyOf()
    val seqCtrl = ((sequence shl 4) or (stamped[22].toInt() and 0x0F)) and 0xFFFF
    stamped[22] = (seqCtrl and 0xFF).toByte()
    stamped[23] = ((seqCtrl ushr 8) and 0xFF).toByte()
    return Pair(stamped, (sequence + 1) and 0xFFF)
}
