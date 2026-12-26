package li.power.app.wifitandroid.chips.ar9271

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import li.power.app.wifitandroid.chips.Ar9271Constants as C
import li.power.app.wifitandroid.chips.common.*
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class Ar9271Transport(val handle: UsbHandle, val intf: UsbInterface) {
    @Volatile var removed = false
    private val regInFrames = LinkedBlockingQueue<ByteArray>()
    @Volatile var htcRxMsg: ((ByteArray) -> Unit)? = null
    @Volatile private var regInThread: Thread? = null
    @Volatile private var regInStop = false
    private val epByAddress: Map<Int, UsbEndpoint> = handle.endpointsOf(intf).associateBy { it.address }

    private fun findEp(address: Int, dir: Int, type: Int): Int {
        epByAddress[address]?.let { return it.address }
        // match by endpoint number + direction
        val num = address and 0x0F
        val ep = handle.endpointsOf(intf).firstOrNull {
            (it.address and UsbConstants.USB_ENDPOINT_NUMBER_MASK) == num &&
                (it.address and UsbConstants.USB_ENDPOINT_DIR_MASK) == dir
        }
        return ep?.address ?: address
    }

    fun controlOut(bRequest: Int, wValue: Int, data: ByteArray?): Int {
        if (removed) throw UsbGoneException()
        val payload = data ?: ByteArray(0)
        return handle.controlTransfer(C.BMREQ_VENDOR_OUT, bRequest, wValue, 0, payload, 0, payload.size, C.USB_MSG_TIMEOUT)
    }

    fun regOut(data: ByteArray): Int {
        if (removed) throw UsbGoneException()
        try {
            return handle.bulkOut(findEp(C.EP_REG_OUT, UsbConstants.USB_DIR_OUT, UsbConstants.USB_ENDPOINT_XFER_INT), data, 0, data.size, C.USB_MSG_TIMEOUT)
        } catch (e: UsbGoneException) { removed = true; throw e }
        catch (e: Exception) {
            if (!UsbPresence.isAttached(handle.device)) { removed = true; throw UsbGoneException() }
            throw e
        }
    }

    fun reboot() {
        try {
            handle.bulkOut(findEp(C.EP_REG_OUT, UsbConstants.USB_DIR_OUT, UsbConstants.USB_ENDPOINT_XFER_INT), byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()), 0, 4, C.USB_MSG_TIMEOUT)
        } catch (_: Exception) { }
    }

    fun regInThreadOrNull(): Thread? = regInThread

    fun allocRegInUrbs() {
        if (regInThread != null) return
        regInStop = false
        regInThread = Thread({
            val ep = findEp(C.EP_REG_IN, UsbConstants.USB_DIR_IN, UsbConstants.USB_ENDPOINT_XFER_INT)
            val buf = ByteArray(64)
            while (!regInStop && !removed) {
                val r = try {
                    handle.bulkIn(ep, buf, 64, C.USB_MSG_TIMEOUT)
                } catch (e: UsbGoneException) { removed = true; break }
                catch (e: Exception) {
                    if (!UsbPresence.isAttached(handle.device)) { removed = true; break }
                    continue
                }
                if (r > 0) {
                    val frame = buf.copyOfRange(0, r)
                    val cb = htcRxMsg
                    if (cb != null) cb(frame) else regInFrames.offer(frame)
                }
            }
        }, "ar9271-reg-in").apply { isDaemon = true; start() }
    }

    fun deallocRegInUrbs() {
        val t = regInThread
        regInThread = null
        regInStop = true
        try { t?.join(C.USB_MSG_TIMEOUT + 500L) } catch (_: InterruptedException) { }
    }

    fun regIn(timeoutMs: Int = C.USB_MSG_TIMEOUT, length: Int = 64): ByteArray {
        if (removed) throw UsbGoneException()
        if (regInThread != null) {
            val frame = regInFrames.poll(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                ?: throw UsbTimeoutException("Operation timed out")
            return frame
        }
        val buf = ByteArray(length)
        val ep = findEp(C.EP_REG_IN, UsbConstants.USB_DIR_IN, UsbConstants.USB_ENDPOINT_XFER_INT)
        val r = try {
            handle.bulkIn(ep, buf, length, timeoutMs)
        } catch (e: UsbGoneException) { removed = true; throw e }
        catch (e: Exception) {
            if (!UsbPresence.isAttached(handle.device)) { removed = true; throw UsbGoneException() }
            throw e
        }
        if (r < 0) throw UsbTimeoutException("Operation timed out")
        return buf.copyOfRange(0, r)
    }

    fun wlanOut(data: ByteArray): Int {
        if (removed) throw UsbGoneException()
        return handle.bulkOut(findEp(C.EP_WLAN_TX, UsbConstants.USB_DIR_OUT, UsbConstants.USB_ENDPOINT_XFER_BULK), data, 0, data.size, C.USB_MSG_TIMEOUT)
    }

    fun wlanIn(length: Int = 16384, timeoutMs: Int = C.USB_MSG_TIMEOUT): ByteArray {
        if (removed) throw UsbGoneException()
        val buf = ByteArray(length)
        val r = handle.bulkIn(findEp(C.EP_WLAN_RX, UsbConstants.USB_DIR_IN, UsbConstants.USB_ENDPOINT_XFER_BULK), buf, length, timeoutMs)
        if (r < 0) throw UsbTimeoutException("wlan_rx timeout")
        return buf.copyOfRange(0, r)
    }
}
