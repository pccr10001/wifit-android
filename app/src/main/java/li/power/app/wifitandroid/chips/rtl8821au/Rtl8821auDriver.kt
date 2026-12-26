package li.power.app.wifitandroid.chips.rtl8821au

import android.hardware.usb.UsbInterface
import li.power.app.wifitandroid.chips.Rtl8821auConstants as C
import li.power.app.wifitandroid.chips.common.*
import li.power.app.wifitandroid.dot11.Packet
import li.power.app.wifitandroid.dot11.WlanFrameParser

class Rtl8821auDriver(
    val handle: UsbHandle,
    val intf: UsbInterface,
    private val firmwareProvider: () -> ByteArray
) : WifiDriver {
    override val currentUsbDevice get() = handle.device
    override val chipset = "RTL8821AU/8811AU"
    override val supportedChannels: List<Int> = (1..14).toList() + (36..64 step 4).toList() +
        (100..144 step 4).toList() + listOf(149, 153, 157, 161, 165)
    override var macAddress: String? = null
        private set
    override val supports5G = true

    private val transport = Rtl8821auTransport(handle, intf)
    private val ioLock = Any()
    private var crystalCap = 0x20
    private var txPower: PathTxPwr? = null
    private var txPower5g: PathTxPwr? = null
    private var bbSwing2g = Rtl8821auChan.BB_SWING_DEFAULT
    private var bbSwing5g = Rtl8821auChan.BB_SWING_DEFAULT
    private var extLna2g = false
    private var btCoexist = false
    private var drvAntBandSwitch = true
    private var interfaceSel = 0
    private var jaguarParams = JaguarParams()
    private var isMpChip = true
    private var currentChannel = 0
    private var currentChannelBw = C.CHANNEL_WIDTH_20
    private var nCur40MhzPrimeSC = C.HAL_PRIME_CHNL_OFFSET_DONT_CARE
    private var nCur80MhzPrimeSC = C.HAL_PRIME_CHNL_OFFSET_DONT_CARE
    private var currentCenterFrequencyIndex1 = 0
    private var bChnlBWInitialized = false
    private var bSwChnl = false
    private var bSetChnlBW = false
    private var isWarm = false
    private var bFWReady = false
    private var bup = false
    private val adaptivity = PhydmAdaptivity()
    private val falseAlmCnt = PhydmCckpd()
    private val dmDigTable = PhydmDig()
    private val dmCckpdTable = PhydmCckpd()
    private val dmCcxInfo = PhydmCcx()
    private val dmRaTable = RaTable()
    private val rfTable = HalRf()
    private val rfCalibrateInfo = DmRfCalibration()
    private var rxCb: ((Packet) -> Unit)? = null
    @Volatile private var rawCb: ((ByteArray) -> Unit)? = null
    private var lostCb: ((Throwable) -> Unit)? = null
    @Volatile private var running = false
    @Volatile private var closedByUser = false
    private var rxThread: Thread? = null

    override fun setFrameSink(cb: (Packet) -> Unit) { rxCb = cb }
    override fun setRawFrameListener(cb: ((ByteArray) -> Unit)?) { rawCb = cb }
    override fun setDisconnectListener(cb: (Throwable) -> Unit) { lostCb = cb }

    @Throws(Exception::class)
    override fun connect(progress: (Float, String) -> Unit) {
        closedByUser = false
        try {
            if (!handle.claimInterface(intf, true)) throw BringUpException("claim", "cannot claim WLAN interface")
            bringup(progress)
        } catch (e: Exception) {
            try { stopRx() } catch (_: Exception) { }
            if (e is BringUpException) throw e
            throw BringUpException("bring-up", e.message ?: e.javaClass.simpleName)
        }
    }

    private fun bringup(progress: (Float, String) -> Unit) {
        progress(0.0f, "Reading EFUSE / chip parameters")
        val params = Rtl8821auEfuse.readChipParams(transport)
        macAddress = params.macAddress
        crystalCap = params.crystalCap
        txPower = params.txPower
        txPower5g = params.txPower5g
        bbSwing2g = params.bbSwing2g
        bbSwing5g = params.bbSwing5g
        extLna2g = params.extLna2g
        btCoexist = params.btCoexist
        if (params.btCoexist && params.btAntNum == C.Ant_x1) drvAntBandSwitch = false
        interfaceSel = params.interfaceSel
        jaguarParams = Rtl8821auEfuse.buildJaguarParams(params)
        isMpChip = params.versionId.chipType == C.NORMAL_CHIP
        rfTable.eepromThermal = params.thermalMeter

        progress(0.2f, "Uploading firmware")
        bFWReady = Rtl8821auFirmware.bringUp(transport, firmwareProvider(), params.versionId.chipType)

        progress(0.6f, "Configuring MAC / BB / RF + channel tune + TX power + phydm seed")
        Rtl8821auMac.phyMacConfig(transport)
        Rtl8821auMac.macInitMisc(transport)
        Rtl8821auBb.phyBbConfig(transport, crystalCap, jaguarParams)
        Rtl8821auRf.phyRfConfig(transport, jaguarParams)
        Rtl8821auRf.odmConfigRfWithTxPwrTrackHeaderFile(rfCalibrateInfo)
        Rtl8821auChan.setChnlBw(transport, 1, bbSwing2g, extLna2g, isMpChip, drvAntBandSwitch, dmRaTable, rfTable, rfCalibrateInfo)
        txPower?.let { Rtl8821auTxPower.setTxPower(transport, 1, it, isMpChip, rfCalibrateInfo) }
        Rtl8821auMac.halInitMiscPre(transport)
        Rtl8821auDig.initHalDm(transport, adaptivity, dmDigTable, dmCckpdTable, dmCcxInfo, dmRaTable, rfTable, rfCalibrateInfo, bbSwing2g, true)
        Rtl8821auMac.halInitMiscPost(transport)
        monitorWriteMac()
        currentChannel = 0
        currentChannelBw = C.CHANNEL_WIDTH_MAX
        val map1 = li.power.app.wifitandroid.chips.Rtl8821auMonitorConst.REG_RXFLTMAP1
        transport.write16(map1, transport.read16(map1) or C.BIT(8))

        setChannel(1)
        dmRaTable.dynamicRrsrEn = true
        startRx()
        Rtl8821auMonitor.enterMonitor(transport)
        bup = true
        progress(1.0f, "Tuned to channel 1 @ 20 MHz (monitor)")
    }

    private fun monitorWriteMac() {
        val mac = macAddress ?: return
        val bytes = mac.split(":").map { it.toInt(16).toByte() }.toByteArray()
        Rtl8821auMonitor.writeMacAddr(transport, bytes)
    }

    private fun startRx() {
        running = true
        rxThread = Thread({
            var lastErr: Throwable? = null
            while (running && !closedByUser && !transport.surpriseRemoved && !transport.drvStopped) {
                val buf = try {
                    transport.bulkIn(Rtl8821auRx.MAX_RECVBUF_SZ, Rtl8821auTransport.RX_TIMEOUT_MS)
                } catch (e: UsbGoneException) { lastErr = e; break }
                catch (e: Exception) {
                    if (!UsbPresence.isAttached(handle.device)) { lastErr = e; break }
                    transport.continualIoError++
                    if (transport.continualIoError > Rtl8821auTransport.MAX_CONTINUAL_IO_ERR) {
                        transport.surpriseRemoved = true; lastErr = e; break
                    }
                    try { Thread.sleep(5) } catch (_: InterruptedException) { break }
                    continue
                } ?: continue
                if (buf.size < Rtl8821auRx.RXDESC_SIZE) continue
                transport.continualIoError = 0
                val frames = Rtl8821auRx.iterFrames(buf, isMpChip)
                val cb = rxCb
                for ((frame, rssi) in frames) {
                    try { rawCb?.invoke(frame) } catch (_: Exception) { }
                    if (frame.size == 10 && (frame[0].toInt() and 0xFF) == 0xD4) continue
                    if (cb != null) WlanFrameParser.parse80211Frame(frame, rssi)?.let { cb(it) }
                }
            }
            if (!closedByUser && running) lostCb?.invoke(lastErr ?: UsbGoneException())
        }, "rtl8821au-rx").apply { isDaemon = true; start() }
    }

    private fun stopRx() {
        running = false
        rxThread?.join(1500)
        rxThread = null
    }

    @Throws(Exception::class)
    override fun setChannel(channel: Int, scan: Boolean) {
        if (channel !in supportedChannels) throw SetChannelException("RTL8821AU: channel $channel not supported")
        synchronized(ioLock) {
            if (currentChannel != channel) bSwChnl = true
            if (!bChnlBWInitialized) { bChnlBWInitialized = true; bSetChnlBW = true }
            else if (currentChannelBw != C.CHANNEL_WIDTH_20 || nCur40MhzPrimeSC != C.HAL_PRIME_CHNL_OFFSET_DONT_CARE ||
                nCur80MhzPrimeSC != C.HAL_PRIME_CHNL_OFFSET_DONT_CARE || currentCenterFrequencyIndex1 != channel) bSetChnlBW = true
            if (!bSetChnlBW && !bSwChnl) return
            if (bSwChnl) { currentChannel = channel; currentCenterFrequencyIndex1 = channel }
            if (bSetChnlBW) {
                currentChannelBw = C.CHANNEL_WIDTH_20
                nCur40MhzPrimeSC = C.HAL_PRIME_CHNL_OFFSET_DONT_CARE
                nCur80MhzPrimeSC = C.HAL_PRIME_CHNL_OFFSET_DONT_CARE
                currentCenterFrequencyIndex1 = channel
            }
            Rtl8821auChan.setChannelBw(transport, channel, bSwChnl, bSetChnlBW, bbSwing2g, bbSwing5g, extLna2g, isMpChip, drvAntBandSwitch, dmRaTable, rfTable, rfCalibrateInfo)
            bSwChnl = false; bSetChnlBW = false
            if (channel <= 14) txPower?.let { Rtl8821auTxPower.setTxPower(transport, channel, it, isMpChip, rfCalibrateInfo) }
            else txPower5g?.let { Rtl8821auTxPower.setTxPower5g(transport, channel, it, isMpChip, rfCalibrateInfo) }
        }
    }

    @Throws(Exception::class)
    override fun injectFrame(frame: ByteArray) {
        if (frame.size < 10) return
        val bmc = (frame[4].toInt() and 0x01) != 0
        val (hwRate, rateId) = if (currentChannel > 14) Pair(Rtl8821auTx.DESC_RATE6M, Rtl8821auTx.RATEID_IDX_G)
        else Pair(Rtl8821auTx.DESC_RATE1M, Rtl8821auTx.RATEID_IDX_B)
        val payload = Rtl8821auTx.buildMgmtTxdesc(frame.size, hwRate = hwRate, rateId = rateId, bmc = bmc) + frame
        synchronized(ioLock) { transport.bulkOut(payload) }
    }

    override fun enableActiveMonitor(mac: ByteArray, bssid: ByteArray?): ByteArray {
        synchronized(ioLock) { Rtl8821auMonitor.writeMacAddr(transport, mac) }
        return mac
    }

    override fun exitActiveMonitor() {
        val mac = macAddress ?: return
        val real = mac.split(":").map { it.toInt(16).toByte() }.toByteArray()
        synchronized(ioLock) { Rtl8821auMonitor.writeMacAddr(transport, real) }
    }

    override fun close() {
        closedByUser = true
        stopRx()
        synchronized(ioLock) {
            if (bup && !transport.surpriseRemoved) {
                try { Rtl8821auFirmware.halDeinit(transport, btCoexist, bFWReady) } catch (_: Exception) { }
                bFWReady = false
                transport.surpriseRemoved = true
            }
            bup = false
            transport.close()
        }
    }
}
