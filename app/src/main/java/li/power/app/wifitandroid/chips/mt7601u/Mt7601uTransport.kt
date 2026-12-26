package li.power.app.wifitandroid.chips.mt7601u

import li.power.app.wifitandroid.dot11.*

import android.hardware.usb.UsbConstants
import li.power.app.wifitandroid.chips.common.*
import li.power.app.wifitandroid.chips.Mt7601uConstants as C

class Mt7601uTransport(val handle: UsbHandle, val intf: android.hardware.usb.UsbInterface, val timeoutMs: Int = C.MT_VEND_REQ_TOUT_MS) {
    @Volatile var removed = false
    private var interfaceClaimed = false
    val inEps = ArrayList<Int>()
    val outEps = ArrayList<Int>()
    var inMaxPacket: Int = 0
    private var inBuf = ByteArray(4)

    fun claim() {
        if (interfaceClaimed) return
        if (!handle.claimInterface(intf, true)) throw BringUpException("claim", "cannot claim interface 0")
        interfaceClaimed = true
    }

    fun assignPipes() {
        inEps.clear(); outEps.clear(); inMaxPacket = 0
        for (ep in handle.endpointsOf(intf)) {
            val dirIn = (ep.address and UsbConstants.USB_ENDPOINT_DIR_MASK) == UsbConstants.USB_DIR_IN
            val type = ep.type
            if (type != UsbConstants.USB_ENDPOINT_XFER_BULK) continue
            if (dirIn) {
                inMaxPacket = ep.maxPacketSize
                inEps.add(ep.address)
            } else outEps.add(ep.address)
        }
        if (inEps.size != 2 || outEps.size != 6) throw BringUpException("pipes", "wrong pipe number in:${inEps.size} out:${outEps.size}")
    }

    private fun failGone(e: Throwable? = null): Nothing {
        removed = true
        handle.markDetached()
        throw UsbGoneException(e?.message ?: "device removed")
    }

    fun vendorRequest(req: Int, direction: Int, v: Int, offset: Int, data: ByteArray? = null, buflen: Int = 0): Int {
        val reqType = (direction or 0x40 or 0x00)
        var lastError: Exception? = null
        for (attempt in 0 until C.MT_VEND_REQ_MAX_RETRY) {
            if (removed) failGone()
            try {
                if (data != null) {
                    return handle.controlTransfer(reqType, req, v, offset, data, 0, data.size, timeoutMs)
                } else if (direction == 0x80) {
                    val len = if (buflen != 0) buflen else C.MT_VEND_BUF
                    val buf = ByteArray(len)
                    val got = handle.controlTransfer(reqType, req, v, offset, buf, 0, len, timeoutMs)
                    if (got > 0) {
                        inBuf = buf
                        return got
                    }
                    if (got < 0) { lastError = Exception("ctrl error $got") } else return 0
                } else {
                    return handle.controlTransfer(reqType, req, v, offset, ByteArray(0), 0, 0, timeoutMs)
                }
            } catch (e: UsbGoneException) {
                removed = true; throw e
            } catch (e: Exception) {
                lastError = e
            }
            if (!UsbPresence.isAttached(handle.device)) failGone(lastError)
            if (attempt < C.MT_VEND_REQ_MAX_RETRY - 1) try { Thread.sleep(5) } catch (_: InterruptedException) { }
        }
        return 0
    }

    fun rr(offset: Int): Int {
        val got = vendorRequest(C.MT_VEND_MULTI_READ, 0x80, 0, offset, null, C.MT_VEND_BUF)
        if (got == C.MT_VEND_BUF) {
            return u32le(inBuf, 0)
        }
        return -1
    }

    fun vendorSingleWr(req: Int, offset: Int, value: Int) {
        vendorRequest(req, 0x00, value and 0xFFFF, offset)
        vendorRequest(req, 0x00, (value ushr 16) and 0xFFFF, offset + 2)
    }

    fun wr(offset: Int, value: Int) { vendorSingleWr(C.MT_VEND_WRITE, offset, value) }
    fun fceWr(offset: Int, value: Int) { vendorSingleWr(C.MT_VEND_WRITE_FCE, offset, value) }

    fun rmw(offset: Int, mask: Int, value: Int): Int {
        val v = value or (rr(offset) and mask.inv())
        wr(offset, v)
        return v
    }

    fun rmc(offset: Int, mask: Int, value: Int): Int {
        val reg = rr(offset)
        val v = value or (reg and mask.inv())
        if (reg != v) wr(offset, v)
        return v
    }

    fun addrWr(offset: Int, addr: ByteArray) {
        wr(offset, u32le(addr, 0))
        wr(offset + 4, (addr[4].toInt() and 0xFF) or ((addr[5].toInt() and 0xFF) shl 8))
    }

    fun reset() { vendorRequest(C.MT_VEND_DEV_MODE, 0x00, C.MT_VEND_DEV_MODE_RESET, 0, ByteArray(0), 0) }

    fun bulkOutCmd(data: ByteArray, timeoutMs: Int = 500): Int = bulkOut(outEps[C.MT_EP_OUT_INBAND_CMD], data, timeoutMs)
    fun bulkOutTx(data: ByteArray, queue: Int, timeoutMs: Int = 500): Int = bulkOut(outEps[queue], data, timeoutMs)

    private fun bulkOut(ep: Int, data: ByteArray, timeoutMs: Int): Int {
        if (removed) failGone()
        try {
            return handle.bulkOut(ep, data, 0, data.size, timeoutMs)
        } catch (e: UsbGoneException) { failGone(e) }
        catch (e: Exception) {
            if (!UsbPresence.isAttached(handle.device)) failGone(e)
            throw e
        }
    }

    fun bulkOutInbandFw(data: ByteArray, timeoutMs: Int = 1000): Int = bulkOutCmd(data, timeoutMs)

    fun bulkInResp(size: Int, timeoutMs: Int = 500): ByteArray {
        val buf = ByteArray(size)
        val ep = inEps[C.MT_EP_IN_CMD_RESP]
        val r = handle.bulkIn(ep, buf, size, timeoutMs)
        if (r < 0) throw java.util.concurrent.TimeoutException("mcu resp timeout")
        return buf.copyOfRange(0, r)
    }

    fun bulkInRx(size: Int, timeoutMs: Int = 200): ByteArray {
        val buf = ByteArray(size)
        val r = handle.bulkIn(inEps[C.MT_EP_IN_PKT_RX], buf, size, timeoutMs)
        if (r <= 0) return ByteArray(0)
        return buf.copyOfRange(0, r)
    }

    fun release() {
        if (!interfaceClaimed) return
        handle.releaseInterface(intf)
        interfaceClaimed = false
    }
}
