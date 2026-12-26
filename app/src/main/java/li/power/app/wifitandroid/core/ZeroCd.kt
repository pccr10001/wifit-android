package li.power.app.wifitandroid.core

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque

/** ZeroCD USB mass-storage stub handling (ported from wifit3 device/zerocd.py). */
object ZeroCd {
    const val EJECT_TAG = 0x77696669 // "wifi"
    val SCSI_START_STOP_UNIT = byteArrayOf(0x1B, 0, 0, 0, 0x02, 0)
    const val CSW_LEN = 13
    const val IO_TIMEOUT_MS = 1000
    const val MAX_ATTEMPTS = 3
    const val WINDOW_S = 60.0

    /** 31-byte USB Bulk-Only Mass Storage CBW wrapping SCSI START STOP UNIT (eject). */
    fun startStopUnitCbw(): ByteArray {
        val buf = ByteBuffer.allocate(31).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("USBC".toByteArray(Charsets.US_ASCII))
        buf.putInt(EJECT_TAG)
        buf.putInt(0)          // data transfer length
        buf.put(0)             // flags
        buf.put(0)             // LUN
        buf.put(SCSI_START_STOP_UNIT.size.toByte()) // CDB length = 6
        buf.put(SCSI_START_STOP_UNIT)
        buf.put(ByteArray(10))
        return buf.array()
    }

    fun isZeroCd(vid: Int, pid: Int): Boolean = SupportedDevices.isZeroCd(vid, pid)

    /** Send the eject command over the mass-storage interface; never pops a UI prompt here. */
    fun eject(usbManager: UsbManager, device: UsbDevice): Boolean {
        return try {
            if (!usbManager.hasPermission(device)) return false
            val conn = usbManager.openDevice(device) ?: return false
            try {
                val intf = (0 until device.interfaceCount).map { device.getInterface(it) }.firstOrNull()
                    ?: return false
                if (!conn.claimInterface(intf, true)) return false
                try {
                    var outEp: android.hardware.usb.UsbEndpoint? = null
                    var inEp: android.hardware.usb.UsbEndpoint? = null
                    for (i in 0 until intf.endpointCount) {
                        val ep = intf.getEndpoint(i)
                        val dirIn = (ep.address and UsbConstants.USB_ENDPOINT_DIR_MASK) == UsbConstants.USB_DIR_IN
                        if (dirIn) inEp = ep else outEp = ep
                    }
                    val out = outEp ?: return false
                    conn.bulkTransfer(out, startStopUnitCbw(), 31, IO_TIMEOUT_MS)
                    val csw = ByteArray(CSW_LEN)
                    inEp?.let { try { conn.bulkTransfer(it, csw, CSW_LEN, IO_TIMEOUT_MS) } catch (_: Exception) { } }
                    true
                } finally { try { conn.releaseInterface(intf) } catch (_: Exception) { } }
            } finally { try { conn.close() } catch (_: Exception) { } }
        } catch (_: Exception) { false }
    }
}

/** Rate limiter (3 attempts per physical port per 60 s) with exhausted warnings. */
class ZeroCdEjector(private val clock: () -> Double = { System.currentTimeMillis() / 1000.0 }) {
    private val attempts = HashMap<String, ArrayDeque<Double>>()
    private val exhausted = HashSet<String>()
    var onLog: ((String) -> Unit)? = null

    fun allow(portKey: String): Boolean {
        val now = clock()
        val hist = attempts.getOrPut(portKey) { ArrayDeque() }
        while (hist.isNotEmpty() && now - hist.first() > ZeroCd.WINDOW_S) hist.removeFirst()
        if (hist.size >= ZeroCd.MAX_ATTEMPTS) {
            if (exhausted.add(portKey)) onLog?.invoke("ZeroCD stub on port $portKey not switching after ${ZeroCd.MAX_ATTEMPTS} attempts; giving up")
            return false
        }
        hist.addLast(now)
        exhausted.remove(portKey)
        return true
    }

    fun reset() { attempts.clear(); exhausted.clear() }
}
