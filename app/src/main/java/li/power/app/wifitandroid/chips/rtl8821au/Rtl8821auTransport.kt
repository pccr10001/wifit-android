package li.power.app.wifitandroid.chips.rtl8821au

import li.power.app.wifitandroid.dot11.*

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbInterface
import li.power.app.wifitandroid.chips.Rtl8821auConstants as C
import li.power.app.wifitandroid.chips.common.*

class Rtl8821auTransport(val handle: UsbHandle, val wlanIntf: UsbInterface) {
    private var inEp: Int? = null
    var outEpQueueSel: Int? = null
    var outEpNumber: Int? = null
    var rtOutPipe: MutableList<Int> = ArrayList()
    var queue2Pipe: IntArray = IntArray(C.HW_QUEUE_ENTRY)
    var continualIoError = 0
    @Volatile var surpriseRemoved = false
    @Volatile var drvStopped = false

    companion object {
        const val CTRL_TIMEOUT_MS = 500
        const val MAX_USBCTRL_VENDORREQ_TIMES = 10
        const val MAX_CONTINUAL_IO_ERR = 4
        const val FW_START_ADDRESS = 0x1000
        const val RX_TIMEOUT_MS = 200
        const val BULK_TIMEOUT_MS = 1000
        const val REALTEK_USB_VENQT_READ = 0xC0
        const val REALTEK_USB_VENQT_WRITE = 0x40
        const val REALTEK_USB_VENQT_CMD_REQ = 0x05
        const val REALTEK_USB_VENQT_CMD_IDX = 0x0000
    }

    private fun inputOffset(b: ByteArray, off: Int): Int = u32le(b, off)

    fun usbctrlVendorreq(reqtype: Int, addr: Int, pdata: ByteArray): Int {
        if (surpriseRemoved) throw UsbGoneException()
        val value = addr and 0xFFFF
        val isRead = reqtype == REALTEK_USB_VENQT_READ
        val length = pdata.size
        var status = -1
        for (times in 1..MAX_USBCTRL_VENDORREQ_TIMES) {
            try {
                if (isRead) {
                    val tmp = ByteArray(length)
                    val result = handle.controlTransfer(reqtype, REALTEK_USB_VENQT_CMD_REQ, value, REALTEK_USB_VENQT_CMD_IDX, tmp, 0, length, CTRL_TIMEOUT_MS)
                    status = result
                    if (result == length) {
                        tmp.copyInto(pdata, 0, 0, length)
                        continualIoError = 0
                        return result
                    }
                    if (result > 0) tmp.copyInto(pdata, 0, 0, minOf(result, length))
                } else {
                    val result = handle.controlTransfer(reqtype, REALTEK_USB_VENQT_CMD_REQ, value, REALTEK_USB_VENQT_CMD_IDX, pdata, 0, length, CTRL_TIMEOUT_MS)
                    status = result
                    if (result == length) {
                        continualIoError = 0
                        return result
                    }
                }
            } catch (e: UsbGoneException) {
                surpriseRemoved = true
                throw e
            } catch (e: Exception) {
                if (!UsbPresence.isAttached(handle.device)) {
                    surpriseRemoved = true
                    throw UsbGoneException()
                }
                status = -1
            }
            continualIoError += 1
            if (continualIoError > MAX_CONTINUAL_IO_ERR) {
                surpriseRemoved = true
                break
            }
            if (value >= FW_START_ADDRESS) break
        }
        if (surpriseRemoved) throw UsbGoneException()
        return status
    }

    private fun read(addr: Int, length: Int): ByteArray {
        val pdata = ByteArray(length)
        usbctrlVendorreq(REALTEK_USB_VENQT_READ, addr, pdata)
        return pdata
    }

    fun read8(addr: Int): Int = read(addr, 1)[0].toInt() and 0xFF
    fun read16(addr: Int): Int = u16le(read(addr, 2), 0)
    fun read32(addr: Int): Int = u32le(read(addr, 4), 0)

    fun writeN(addr: Int, dataIn: ByteArray): Boolean {
        if (dataIn.size > C.MAX_VENDOR_REQ_CMD_SIZE) throw IllegalArgumentException("vendor write too large")
        return usbctrlVendorreq(REALTEK_USB_VENQT_WRITE, addr, dataIn.copyOf()) >= 0
    }

    fun write8(addr: Int, value: Int): Boolean = writeN(addr, byteArrayOf((value and 0xFF).toByte()))
    fun write16(addr: Int, value: Int): Boolean = writeN(addr, byteArrayOf((value and 0xFF).toByte(), ((value ushr 8) and 0xFF).toByte()))
    fun write32(addr: Int, value: Int): Boolean = writeN(addr, byteArrayOf((value and 0xFF).toByte(), ((value ushr 8) and 0xFF).toByte(), ((value ushr 16) and 0xFF).toByte(), ((value ushr 24) and 0xFF).toByte()))

    fun bulkOut(data: ByteArray) {
        if (surpriseRemoved || drvStopped) throw UsbGoneException("surprise removed or driver stopped")
        if (outEpQueueSel == null) outEpConfig()
        val ep = queue2Pipe[C.MGT_QUEUE_INX]
        try {
            handle.bulkOut(ep, data, 0, data.size, BULK_TIMEOUT_MS)
        } catch (e: UsbGoneException) {
            surpriseRemoved = true; throw e
        } catch (e: Exception) {
            if (!UsbPresence.isAttached(handle.device)) { surpriseRemoved = true; throw UsbGoneException() }
            // non-fatal write failure: frame dropped
        }
    }

    private fun bulkInEp(): Int {
        inEp?.let { return it }
        val eps = handle.endpointsOf(wlanIntf)
        for (ep in eps) {
            val dirIn = (ep.address and UsbConstants.USB_ENDPOINT_DIR_MASK) == UsbConstants.USB_DIR_IN
            if (dirIn && ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                inEp = ep.address
                return ep.address
            }
        }
        throw RuntimeException("RTL8821AU: no bulk-IN endpoint on the WLAN interface")
    }

    private fun configChipOutEp8812(numOutPipe: Int) {
        outEpQueueSel = 0
        outEpNumber = 0
        when (numOutPipe) {
            4 -> { outEpQueueSel = C.TX_SELE_HQ or C.TX_SELE_LQ or C.TX_SELE_NQ or C.TX_SELE_EQ; outEpNumber = 4 }
            3 -> { outEpQueueSel = C.TX_SELE_HQ or C.TX_SELE_LQ or C.TX_SELE_NQ; outEpNumber = 3 }
            2 -> { outEpQueueSel = C.TX_SELE_HQ or C.TX_SELE_NQ; outEpNumber = 2 }
            1 -> { outEpQueueSel = C.TX_SELE_HQ; outEpNumber = 1 }
        }
    }

    private fun halUsbSetQueuePipeMapping8812AUsb(numInPipe: Int, numOutPipe: Int) {
        configChipOutEp8812(numOutPipe)
        if (outEpNumber == 1 && numInPipe != 1) return
        val r = rtOutPipe
        when (numOutPipe) {
            4 -> queue2Pipe = intArrayOf(r[1], r[1], r[2], r[2], r[0], r[3], r[0], r[3])
            2 -> queue2Pipe = intArrayOf(r[0], r[0], r[1], r[1], r[0], r[0], r[0], r[0])
            3, 5, 6 -> queue2Pipe = intArrayOf(r[0], r[1], r[2], r[2], r[0], r[0], r[0], r[0])
            1 -> queue2Pipe = IntArray(C.HW_QUEUE_ENTRY) { r[0] }
        }
    }

    fun outEpConfig(): Pair<Int, Int> {
        if (outEpQueueSel == null || outEpNumber == null) {
            var numIn = 0
            rtOutPipe = ArrayList()
            for (ep in handle.endpointsOf(wlanIntf)) {
                val dirIn = (ep.address and UsbConstants.USB_ENDPOINT_DIR_MASK) == UsbConstants.USB_DIR_IN
                val type = ep.type
                if (dirIn && (type == UsbConstants.USB_ENDPOINT_XFER_BULK || type == UsbConstants.USB_ENDPOINT_XFER_INT)) numIn++
                else if (!dirIn && type == UsbConstants.USB_ENDPOINT_XFER_BULK) rtOutPipe.add(ep.address and 0x0F)
            }
            halUsbSetQueuePipeMapping8812AUsb(numIn, rtOutPipe.size)
        }
        return Pair(outEpQueueSel ?: 0, outEpNumber ?: 0)
    }

    fun bulkIn(size: Int = 32768, timeoutMs: Int = RX_TIMEOUT_MS): ByteArray? {
        if (surpriseRemoved || drvStopped) throw UsbGoneException("surprise removed or driver stopped")
        val buf = ByteArray(size)
        val r = handle.bulkIn(bulkInEp(), buf, size, timeoutMs)
        if (r < 0) return null
        return buf.copyOfRange(0, r)
    }

    fun close() {
        try { handle.close() } catch (_: Exception) { }
    }
}
