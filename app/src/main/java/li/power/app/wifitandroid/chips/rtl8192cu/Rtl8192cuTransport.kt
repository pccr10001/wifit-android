package li.power.app.wifitandroid.chips.rtl8192cu

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbInterface
import li.power.app.wifitandroid.chips.common.UsbGoneException
import li.power.app.wifitandroid.chips.common.UsbHandle
import li.power.app.wifitandroid.chips.common.UsbPresence
import java.io.IOException

/**
 * rtlwifi usb.c transport: the synchronous vendor control requests and the bulk IN/OUT paths.
 *
 * Ported from wifit3 chips/rtl8192cu/transport.py (`_usbctrl_vendorreq_sync` usb.c:28 and the
 * read/write accessors built on it). The register slots `usb_data[]` rotate exactly as usb.c:68-88
 * so a failed read returns the previous slot's bytes.
 */
open class Rtl8192cuTransport(val handle: UsbHandle?) : Rtl8192cuRegisterIo {
    constructor() : this(null)

    companion object {
        const val USB_DIR_IN = 0x80
        const val USB_ENDPOINT_NUMBER_MASK = 0x0F
        const val USB_ENDPOINT_XFERTYPE_MASK = 0x03
        const val USB_ENDPOINT_XFER_BULK = 2
    }

    @Volatile
    var removed: Boolean = false

    private val usbData: Array<ByteArray> = Array(RTL_USB_MAX_RX_COUNT) { ByteArray(4) }
    private var usbDataIndex: Int = 0
    var errorCount: Int = 0
        private set

    private fun nextUsbData(): ByteArray {
        usbDataIndex += 1
        if (usbDataIndex >= RTL_USB_MAX_RX_COUNT) usbDataIndex = 0
        return usbData[usbDataIndex]
    }

    private fun deviceGone(h: UsbHandle): Boolean = h.detached || !UsbPresence.isAttached(h.device)

    /**
     * usb.c:28-58: up to 10 tries, with a break inside the firmware window (0x1000..0x1FFF);
     * a failure is logged (the first 4 only) and dropped.
     */
    open fun usbctrlVendorreqSync(reqtype: Int, value: Int, pdata: ByteArray, length: Int) {
        if (removed) throw UsbGoneException()
        val h = handle ?: throw IOException("no USB handle")
        val isRead = reqtype == REALTEK_USB_VENQT_READ
        val writeBuf = if (isRead) null else ByteArray(length).also {
            System.arraycopy(pdata, 0, it, 0, minOf(length, pdata.size))
        }
        var status = 0
        for (attempt in 0 until MAX_USBCTRL_VENDORREQ_TIMES) {
            try {
                if (isRead) {
                    val tmp = ByteArray(length)
                    val received = h.controlTransfer(
                        reqtype, REALTEK_USB_VENQT_CMD_REQ, value, REALTEK_USB_VENQT_CMD_IDX,
                        tmp, 0, length, USB_CONTROL_MSG_TIMEOUT
                    )
                    if (received < 0) {
                        status = received
                        if (!UsbPresence.isAttached(h.device) || h.detached) {
                            removed = true
                            throw UsbGoneException()
                        }
                    } else {
                        System.arraycopy(tmp, 0, pdata, 0, minOf(received, length, pdata.size))
                        return
                    }
                } else {
                    val sent = h.controlTransfer(
                        reqtype, REALTEK_USB_VENQT_CMD_REQ, value, REALTEK_USB_VENQT_CMD_IDX,
                        writeBuf, 0, length, USB_CONTROL_MSG_TIMEOUT
                    )
                    if (sent < 0) {
                        status = sent
                        if (!UsbPresence.isAttached(h.device) || h.detached) {
                            removed = true
                            throw UsbGoneException()
                        }
                    } else {
                        return
                    }
                }
            } catch (e: UsbGoneException) {
                removed = true
                throw e
            } catch (e: Exception) {
                if (deviceGone(h)) {
                    removed = true
                    throw UsbGoneException()
                }
                status = -1
            }
            if (FW_8192C_START_ADDRESS <= value && value <= FW_8192C_END_ADDRESS) break
        }
        if (errorCount < 4) {
            Rtl8192cuLog.e(
                "reg 0x%x, usbctrl_vendorreq TimeOut! status:0x%x reqtype=0x%x".format(value, status, reqtype)
            )
        }
        errorCount += 1
    }

    override fun read8(addr: Int): Int {
        val data = nextUsbData()
        usbctrlVendorreqSync(REALTEK_USB_VENQT_READ, addr and 0xFFFF, data, 1)
        return data[0].toInt() and 0xFF
    }

    override fun read16(addr: Int): Int {
        val data = nextUsbData()
        usbctrlVendorreqSync(REALTEK_USB_VENQT_READ, addr and 0xFFFF, data, 2)
        return (data[0].toInt() and 0xFF) or ((data[1].toInt() and 0xFF) shl 8)
    }

    override fun read32(addr: Int): Int {
        val data = nextUsbData()
        usbctrlVendorreqSync(REALTEK_USB_VENQT_READ, addr and 0xFFFF, data, 4)
        return (data[0].toInt() and 0xFF) or ((data[1].toInt() and 0xFF) shl 8) or
            ((data[2].toInt() and 0xFF) shl 16) or ((data[3].toInt() and 0xFF) shl 24)
    }

    override fun write8(addr: Int, value: Int) {
        val data = nextUsbData()
        putU32Le(data, 0, value and 0xFF)
        usbctrlVendorreqSync(REALTEK_USB_VENQT_WRITE, addr and 0xFFFF, data, 1)
    }

    override fun write16(addr: Int, value: Int) {
        val data = nextUsbData()
        putU32Le(data, 0, value and 0xFFFF)
        usbctrlVendorreqSync(REALTEK_USB_VENQT_WRITE, addr and 0xFFFF, data, 2)
    }

    override fun write32(addr: Int, value: Int) {
        val data = nextUsbData()
        putU32Le(data, 0, value)
        usbctrlVendorreqSync(REALTEK_USB_VENQT_WRITE, addr and 0xFFFF, data, 4)
    }

    override fun writeChunk(addr: Int, data: ByteArray) {
        usbctrlVendorreqSync(REALTEK_USB_VENQT_WRITE, addr and 0xFFFF, data, data.size)
    }

    /** One bulk-IN URB; null when nothing arrived within [timeoutMs]. */
    open fun bulkRead(endpoint: Int, size: Int, timeoutMs: Int): ByteArray? {
        if (removed) throw UsbGoneException()
        val h = handle ?: throw IOException("no USB handle")
        val buf = ByteArray(size)
        try {
            val r = h.bulkIn(endpoint, buf, size, timeoutMs)
            if (r < 0) {
                if (deviceGone(h)) {
                    removed = true
                    throw UsbGoneException()
                }
                return null
            }
            return buf.copyOf(r)
        } catch (e: UsbGoneException) {
            removed = true
            throw e
        } catch (e: IOException) {
            if (deviceGone(h)) {
                removed = true
                throw UsbGoneException()
            }
            throw e
        }
    }

    /**
     * One bulk-OUT URB with URB_ZERO_PACKET (usb.c:840): a ZLP follows a max_bulk_out_size
     * multiple. A failed URB drops the frame (usb.c:800-802, :820-824); device removal raises.
     */
    open fun bulkWrite(endpoint: Int, data: ByteArray, maxPacketSize: Int, timeoutMs: Int) {
        if (removed) throw UsbGoneException()
        val h = handle ?: throw IOException("no USB handle")
        try {
            val r = h.bulkOut(endpoint, data, 0, data.size, timeoutMs)
            if (r < 0) {
                if (deviceGone(h)) {
                    removed = true
                    throw UsbGoneException()
                }
                Rtl8192cuLog.e("Urb has error status (bulk out ep %d)".format(endpoint))
                return
            }
            if (data.isNotEmpty() && data.size % maxPacketSize == 0) {
                val zr = h.bulkOut(endpoint, ByteArray(0), 0, 0, timeoutMs)
                if (zr < 0 && deviceGone(h)) {
                    removed = true
                    throw UsbGoneException()
                }
            }
        } catch (e: UsbGoneException) {
            removed = true
            throw e
        } catch (e: IOException) {
            if (deviceGone(h)) {
                removed = true
                throw UsbGoneException()
            }
            Rtl8192cuLog.e("Urb has error status: %s".format(e.message))
        }
    }

    /** High-speed detection: bulk endpoints advertise 512-byte packets at USB 2.0 high speed. */
    fun isHighSpeed(intf: UsbInterface?): Boolean {
        val h = handle ?: return true
        if (intf != null) {
            val eps = h.endpointsOf(intf)
            val bulk = eps.filter { (it.attributes and USB_ENDPOINT_XFERTYPE_MASK) == USB_ENDPOINT_XFER_BULK }
            if (bulk.isNotEmpty()) return bulk.any { it.maxPacketSize >= USB_HIGH_SPEED_BULK_SIZE }
        }
        val speed = try {
            h.device.javaClass.getMethod("getSpeed").invoke(h.device) as Int
        } catch (_: Exception) { 0 }
        // USB_SPEED_HIGH == 3 in android.hardware.usb.UsbManager / Linux; unknown -> high speed.
        return when (speed) {
            2 -> false
            3 -> true
            else -> true
        }
    }
}
