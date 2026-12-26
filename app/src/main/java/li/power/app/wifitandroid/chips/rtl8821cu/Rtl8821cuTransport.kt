package li.power.app.wifitandroid.chips.rtl8821cu

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbInterface
import li.power.app.wifitandroid.chips.common.*

/** RTL8821CU USB transport: Realtek vendor control transfers + 8821c ON-section 0x4E0 mirror. */
open class Rtl8821cuTransport(
    val handle: UsbHandle?,
    var wlanIntf: UsbInterface?
) {
    constructor() : this(null, null)
    companion object {
        const val REALTEK_USB_VENQT_READ = 0xC0
        const val REALTEK_USB_VENQT_WRITE = 0x40
        const val REALTEK_USB_VENQT_CMD_REQ = 0x05
        const val REALTEK_USB_VENQT_CMD_IDX = 0x0000
        const val MAX_VENDOR_REQ_CMD_SIZE = 254
        const val FW_START_ADDRESS = 0x1000
        const val REG_PAGE_SWITCH_CONFIRM = 0x04E0
        const val CTRL_TIMEOUT_MS = 500
        const val MAX_USBCTRL_VENDORREQ_TIMES = 10
        const val MAX_CONTINUAL_IO_ERR = 4
        const val RX_BUF_SIZE = 0x8000
        const val RX_TIMEOUT_MS = 200
        const val BULK_TIMEOUT_MS = 1000
        const val WIFI_INTF_CLASS = 0xFF
        const val RTW_USB_SPEED_UNKNOWN = 0
        const val RTW_USB_SPEED_1_1 = 1
        const val RTW_USB_SPEED_2 = 2
        const val RTW_USB_SPEED_3 = 3
        const val USB_SUPER_SPEED_BULK_SIZE = 1024
        const val USB_HIGH_SPEED_BULK_SIZE = 512
        const val USB_FULL_SPEED_BULK_SIZE = 64
        const val HALMAC_DMA_MAPPING_EXTRA = 0
        const val HALMAC_DMA_MAPPING_LOW = 1
        const val HALMAC_DMA_MAPPING_NORMAL = 2
        const val HALMAC_DMA_MAPPING_HIGH = 3
        const val HALMAC_PQ_MAP_VO = 0
        const val HALMAC_PQ_MAP_VI = 1
        const val HALMAC_PQ_MAP_BE = 2
        const val HALMAC_PQ_MAP_BK = 3
        const val HALMAC_PQ_MAP_MG = 4
        const val HALMAC_PQ_MAP_HI = 5
        const val HALMAC_PQ_MAP_NUM = 6
        const val HALMAC_QSEL_VO = 6
        const val HALMAC_QSEL_VI = 4
        const val HALMAC_QSEL_BE = 0
        const val HALMAC_QSEL_BK = 1
        const val HALMAC_QSEL_VO_V2 = 7
        const val HALMAC_QSEL_VI_V2 = 5
        const val HALMAC_QSEL_BE_V2 = 3
        const val HALMAC_QSEL_BK_V2 = 2
        const val HALMAC_QSEL_BCN = 0x10
        const val HALMAC_QSEL_HIGH = 0x11
        const val HALMAC_QSEL_MGNT = 0x12
        const val HALMAC_QSEL_CMD = 0x13
        fun isOnSec(addr: Int): Boolean = addr <= 0xFF || (addr in 0x1000..0x10FF)
    }

    private var inEp: Int? = null
    var rtOutPipe: MutableList<Int> = ArrayList()
    var usbSpeed: Int = RTW_USB_SPEED_UNKNOWN
    var usbBulkOutSize: Int = 0
    val pqMap: IntArray = IntArray(HALMAC_PQ_MAP_NUM) { HALMAC_DMA_MAPPING_EXTRA }
    var lastHmeBox: Int = 0
    var currentBand: Int? = null
    var currentChannel: Int? = null
    var bChnlBWInitialized: Boolean = false
    var CurrentCenterFrequencyIndex1: Int = 0
    var bSwChnl: Boolean = false
    var bSetChnlBW: Boolean = false
    var bScanInProcess: Boolean = false
    val apiTable = Rtl8821cuTrxStop()
    val rfCalibrateInfo = Rtl8821cuRfCalibration()
    var cckNewAgc: Boolean = false
    var cckAgcReportType: Int = 1
    var continualIoError: Int = 0
    val trafficStat = Rtl8821cuTrafficStatistics()
    @Volatile var surpriseRemoved: Boolean = false
    @Volatile var drvStopped: Boolean = false
    var rega24: Int = 0
    var rega28: Int = 0
    var regaac: Int = 0
    var info: Rtl8821cuEfuseInfo? = null
    var dmState: Rtl8821cuDmState? = null
    var chipVersion: Rtl8821cuChipVersion? = null

    fun usbDvobjInit() {
        rtOutPipe = ArrayList()
        val h = handle ?: throw BringUpException("usb_dvobj_init", "no USB handle")
        val intf = wlanIntf ?: h.findInterface(vendorClassOnly = true)
            ?: throw BringUpException("usb_dvobj_init", "no WiFi interface")
        wlanIntf = intf
        for (ep in h.endpointsOf(intf)) {
            val dirIn = (ep.address and UsbConstants.USB_ENDPOINT_DIR_MASK) == UsbConstants.USB_DIR_IN
            if (!dirIn && ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) rtOutPipe.add(ep.address)
        }
        if (rtOutPipe.isEmpty()) throw BringUpException("usb_dvobj_init", "no bulk-OUT endpoint")
        // Android UsbDevice has no portable speed field; assume high speed unless unavailable.
        val speed = try {
            val m = h.device.javaClass.getMethod("getSpeed")
            m.invoke(h.device) as Int
        } catch (_: Exception) { 2 }
        // USB_SPEED_LOW=1, FULL=2, HIGH=3, SUPER=4 in android.hardware.usb.UsbManager? map heuristically.
        usbSpeed = when (speed) {
            1 -> RTW_USB_SPEED_1_1
            2 -> RTW_USB_SPEED_1_1
            3 -> RTW_USB_SPEED_2
            4 -> RTW_USB_SPEED_3
            else -> RTW_USB_SPEED_2
        }
        interfaceConfigure()
    }

    fun interfaceConfigure() {
        usbBulkOutSize = when (usbSpeed) {
            RTW_USB_SPEED_3 -> USB_SUPER_SPEED_BULK_SIZE
            RTW_USB_SPEED_2 -> USB_HIGH_SPEED_BULK_SIZE
            else -> USB_FULL_SPEED_BULK_SIZE
        }
    }

    private fun mirror(lowByte: Int) {
        val h = handle ?: return
        try {
            val r = h.controlTransfer(REALTEK_USB_VENQT_WRITE, REALTEK_USB_VENQT_CMD_REQ,
                REG_PAGE_SWITCH_CONFIRM, REALTEK_USB_VENQT_CMD_IDX, byteArrayOf(lowByte.toByte()), 0, 1, CTRL_TIMEOUT_MS)
            if (r == 1) continualIoError = 0
        } catch (_: Exception) { }
    }

    open fun usbctrlVendorreq(reqtype: Int, addr: Int, pdata: ByteArray): Int {
        if (surpriseRemoved) throw UsbGoneException()
        val h = handle ?: throw BringUpException("vendorreq", "no USB handle")
        val value = addr and 0xFFFF
        val isRead = reqtype == REALTEK_USB_VENQT_READ
        val length = pdata.size
        val ioBuf = ByteArray(length)
        if (!isRead) System.arraycopy(pdata, 0, ioBuf, 0, length)
        var status = -1
        var done = false
        for (attempt in 1..MAX_USBCTRL_VENDORREQ_TIMES) {
            try {
                if (isRead) {
                    val tmp = ByteArray(length)
                    val r = h.controlTransfer(reqtype, REALTEK_USB_VENQT_CMD_REQ, value, REALTEK_USB_VENQT_CMD_IDX, tmp, 0, length, CTRL_TIMEOUT_MS)
                    status = r
                    if (r > 0) System.arraycopy(tmp, 0, ioBuf, 0, minOf(r, length))
                } else {
                    status = h.controlTransfer(reqtype, REALTEK_USB_VENQT_CMD_REQ, value, REALTEK_USB_VENQT_CMD_IDX, ioBuf, 0, length, CTRL_TIMEOUT_MS)
                }
                if (status == length) {
                    if (isRead) System.arraycopy(ioBuf, 0, pdata, 0, length)
                    continualIoError = 0
                    done = true
                    break
                }
            } catch (e: UsbGoneException) { surpriseRemoved = true; throw e
            } catch (e: Exception) {
                status = -1
                if (handle == null || !UsbPresence.isAttached(handle.device)) { surpriseRemoved = true; throw UsbGoneException() }
            }
            if (isRead && status > 0) System.arraycopy(ioBuf, 0, pdata, 0, length)
            continualIoError += 1
            if (continualIoError > MAX_CONTINUAL_IO_ERR) { surpriseRemoved = true; break }
            if (value >= FW_START_ADDRESS) break
        }
        if (isOnSec(value)) mirror(ioBuf[0].toInt() and 0xFF)
        if (surpriseRemoved && !done) throw UsbGoneException()
        return status
    }

    open fun read(addr: Int, length: Int): ByteArray {
        val p = ByteArray(length)
        usbctrlVendorreq(REALTEK_USB_VENQT_READ, addr, p)
        return p
    }
    open fun read8(addr: Int): Int = read(addr, 1)[0].toInt() and 0xFF
    open fun read16(addr: Int): Int = read(addr, 2).let { (it[0].toInt() and 0xFF) or ((it[1].toInt() and 0xFF) shl 8) }
    open fun read32(addr: Int): Int = read(addr, 4).let { (it[0].toInt() and 0xFF) or ((it[1].toInt() and 0xFF) shl 8) or ((it[2].toInt() and 0xFF) shl 16) or ((it[3].toInt() and 0xFF) shl 24) }
    open fun writeN(addr: Int, data: ByteArray) {
        if (data.size > MAX_VENDOR_REQ_CMD_SIZE) throw IllegalArgumentException("vendor write ${data.size} > $MAX_VENDOR_REQ_CMD_SIZE B")
        usbctrlVendorreq(REALTEK_USB_VENQT_WRITE, addr, data.copyOf())
    }
    open fun write8(addr: Int, v: Int) = writeN(addr, byteArrayOf((v and 0xFF).toByte()))
    open fun write16(addr: Int, v: Int) = writeN(addr, byteArrayOf((v and 0xFF).toByte(), ((v ushr 8) and 0xFF).toByte()))
    open fun write32(addr: Int, v: Int) = writeN(addr, byteArrayOf((v and 0xFF).toByte(), ((v ushr 8) and 0xFF).toByte(), ((v ushr 16) and 0xFF).toByte(), ((v ushr 24) and 0xFF).toByte()))

    open fun bulkOut(pipeIndex: Int, data: ByteArray) {
        if (surpriseRemoved || drvStopped) throw UsbGoneException()
        val h = handle ?: throw BringUpException("bulk_out", "no USB handle")
        if (pipeIndex !in rtOutPipe.indices) throw BringUpException("bulk_out", "pipe $pipeIndex out of range")
        val r = h.bulkOut(rtOutPipe[pipeIndex], data, 0, data.size, BULK_TIMEOUT_MS)
        if (r < 0 && !UsbPresence.isAttached(handle.device)) { surpriseRemoved = true; throw UsbGoneException() }
    }

    open fun usbWritePort(bulkoutId: Int, data: ByteArray) {
        if (surpriseRemoved || drvStopped) throw UsbGoneException()
        val h = handle ?: throw BringUpException("usb_write_port", "no USB handle")
        try {
            val idx = if (bulkoutId in rtOutPipe.indices) bulkoutId else 0
            h.bulkOut(rtOutPipe[idx], data, 0, data.size, BULK_TIMEOUT_MS)
        } catch (e: UsbGoneException) { surpriseRemoved = true; throw e
        } catch (e: Exception) {
            if (handle == null || !UsbPresence.isAttached(handle.device)) { surpriseRemoved = true; throw UsbGoneException() }
        }
    }

    private fun bulkInEp(): Int {
        inEp?.let { return it }
        val h = handle ?: throw BringUpException("usb_dvobj_init", "no USB handle")
        val intf = wlanIntf ?: h.findInterface(vendorClassOnly = true) ?: throw BringUpException("bulk_in", "no interface")
        for (ep in h.endpointsOf(intf)) {
            val dirIn = (ep.address and UsbConstants.USB_ENDPOINT_DIR_MASK) == UsbConstants.USB_DIR_IN
            if (dirIn && ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) { inEp = ep.address; return ep.address }
        }
        throw BringUpException("bulk_in", "no bulk-IN endpoint on the WiFi interface")
    }

    fun bulkIn(size: Int = RX_BUF_SIZE, timeoutMs: Int = RX_TIMEOUT_MS): ByteArray? {
        if (surpriseRemoved || drvStopped) throw UsbGoneException()
        val h = handle ?: throw BringUpException("bulk_in", "no USB handle")
        val buf = ByteArray(size)
        try {
            val r = h.bulkIn(bulkInEp(), buf, size, timeoutMs)
            if (r < 0) return null
            val out = buf.copyOfRange(0, r)
            if (out.size >= 24) continualIoError = 0
            return out
        } catch (e: UsbGoneException) { throw e
        } catch (e: Exception) {
            if (handle == null || !UsbPresence.isAttached(handle.device)) { surpriseRemoved = true; throw UsbGoneException() }
            continualIoError++
            if (continualIoError > MAX_CONTINUAL_IO_ERR) surpriseRemoved = true
            return null
        }
    }

    fun close() { try { handle?.close() } catch (_: Exception) { } }

    fun rtwHalMacUsbGetBulkoutId(buf: ByteArray): Int {
        if (buf.size < 8) return 0
        val queueSel = ((buf[4].toInt() and 0xFF) or ((buf[5].toInt() and 0xFF) shl 8) or
            ((buf[6].toInt() and 0xFF) shl 16) or ((buf[7].toInt() and 0xFF) shl 24) ushr 8) and 0x1F
        val dma = when (queueSel) {
            HALMAC_QSEL_VO, HALMAC_QSEL_VO_V2 -> pqMap[HALMAC_PQ_MAP_VO]
            HALMAC_QSEL_VI, HALMAC_QSEL_VI_V2 -> pqMap[HALMAC_PQ_MAP_VI]
            HALMAC_QSEL_BE, HALMAC_QSEL_BE_V2 -> pqMap[HALMAC_PQ_MAP_BE]
            HALMAC_QSEL_BK, HALMAC_QSEL_BK_V2 -> pqMap[HALMAC_PQ_MAP_BK]
            HALMAC_QSEL_MGNT -> pqMap[HALMAC_PQ_MAP_MG]
            HALMAC_QSEL_HIGH, HALMAC_QSEL_BCN, HALMAC_QSEL_CMD -> HALMAC_DMA_MAPPING_HIGH
            else -> return 0
        }
        return when (dma) {
            HALMAC_DMA_MAPPING_HIGH -> 0
            HALMAC_DMA_MAPPING_NORMAL -> 1
            HALMAC_DMA_MAPPING_LOW -> 2
            HALMAC_DMA_MAPPING_EXTRA -> 3
            else -> 0
        }
    }
}
