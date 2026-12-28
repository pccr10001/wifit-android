package li.power.app.wifitandroid.chips.common

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import li.power.app.wifitandroid.dot11.Packet
import java.io.IOException

class UsbGoneException(message: String = "device removed") : IOException(message)
class BringUpException(val stage: String, val detail: String) : Exception("$stage: $detail")
class SetChannelException(message: String) : Exception(message)
class McuTimeoutException(message: String) : Exception(message)
class FirmwareException(message: String) : Exception(message)

object UsbPresence {
    @Volatile private var attachedIds: Set<String> = emptySet()

    fun key(device: UsbDevice): String = "${device.deviceId}:${device.vendorId}:${device.productId}:${device.deviceName}"

    fun refresh(manager: UsbManager) {
        attachedIds = manager.deviceList.values.map { key(it) }.toSet()
    }

    fun markDetached(device: UsbDevice) {
        attachedIds = attachedIds - key(device)
    }

    fun markAttached(device: UsbDevice) {
        attachedIds = attachedIds + key(device)
    }

    fun isAttached(device: UsbDevice): Boolean = key(device) in attachedIds
}

class UsbHandle(
    val manager: UsbManager,
    val device: UsbDevice,
    val connection: UsbDeviceConnection
) {
    private val endpointByAddress: Map<Int, UsbEndpoint> = run {
        val map = HashMap<Int, UsbEndpoint>()
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            for (j in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(j)
                map[ep.address] = ep
            }
        }
        map
    }
    @Volatile var detached: Boolean = false
        private set
    @Volatile var lastErrorCode: Int = 0

    fun markDetached() { detached = true }
    private fun checkAlive() {
        if (detached || !UsbPresence.isAttached(device)) {
            detached = true
            throw UsbGoneException()
        }
    }

    fun controlTransfer(
        requestType: Int, request: Int, value: Int, index: Int,
        buffer: ByteArray?, offset: Int = 0, length: Int = buffer?.size ?: 0, timeout: Int = 500
    ): Int {
        checkAlive()
        val r = try {
            if (buffer == null || length == 0) connection.controlTransfer(requestType, request, value, index, null, 0, timeout)
            else connection.controlTransfer(requestType, request, value, index, buffer, offset, length, timeout)
        } catch (e: Exception) {
            if (!UsbPresence.isAttached(device)) { detached = true; throw UsbGoneException() }
            throw IOException(e.message, e)
        }
        if (r < 0) {
            if (!UsbPresence.isAttached(device)) { detached = true; throw UsbGoneException() }
            lastErrorCode = r
        }
        return r
    }

    fun bulkOut(endpoint: Int, data: ByteArray, offset: Int = 0, length: Int = data.size, timeout: Int = 500): Int {
        checkAlive()
        val r = try {
            connection.bulkTransfer(endpointByAddress[endpoint] ?: throw IOException("unknown endpoint 0x%02x".format(endpoint)), data, offset, length, timeout)
        } catch (e: Exception) {
            if (!UsbPresence.isAttached(device)) { detached = true; throw UsbGoneException() }
            throw IOException(e.message, e)
        }
        if (r < 0) {
            if (!UsbPresence.isAttached(device)) { detached = true; throw UsbGoneException() }
        }
        return r
    }

    fun bulkIn(endpoint: Int, buffer: ByteArray, length: Int, timeout: Int = 200): Int {
        checkAlive()
        val r = try {
            connection.bulkTransfer(endpointByAddress[endpoint] ?: throw IOException("unknown endpoint 0x%02x".format(endpoint)), buffer, 0, length, timeout)
        } catch (e: Exception) {
            if (!UsbPresence.isAttached(device)) { detached = true; throw UsbGoneException() }
            throw IOException(e.message, e)
        }
        if (r < 0) {
            if (!UsbPresence.isAttached(device)) { detached = true; throw UsbGoneException() }
        }
        return r
    }

    fun claimInterface(intf: UsbInterface, force: Boolean = true): Boolean {
        checkAlive()
        // Permission-grant / system USB-stack settle can make the first claim fail transiently.
        for (attempt in 0 until 4) {
            try {
                if (connection.claimInterface(intf, force)) return true
            } catch (_: Exception) { }
            checkAlive()
            if (attempt < 3) try { Thread.sleep(80L * (attempt + 1)) } catch (_: InterruptedException) { break }
        }
        return false
    }

    fun releaseInterface(intf: UsbInterface) {
        try { connection.releaseInterface(intf) } catch (_: Exception) { }
    }

    fun findInterface(vendorClassOnly: Boolean = false): UsbInterface? {
        val list = (0 until device.interfaceCount).map { device.getInterface(it) }
        if (vendorClassOnly) {
            return list.firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC } ?: list.firstOrNull()
        }
        return list.firstOrNull()
    }

    fun endpointsOf(intf: UsbInterface): List<UsbEndpoint> =
        (0 until intf.endpointCount).map { intf.getEndpoint(it) }

    fun close() {
        try { connection.close() } catch (_: Exception) { }
    }
}

interface WifiDriver {
    val currentUsbDevice: UsbDevice? get() = null
    val chipset: String
    val supportedChannels: List<Int>
    val macAddress: String?
    val supports5G: Boolean
    fun setFrameSink(cb: (Packet) -> Unit)
    fun setRawFrameListener(cb: ((ByteArray) -> Unit)?) {}
    fun setDisconnectListener(cb: (Throwable) -> Unit)
    @Throws(Exception::class)
    fun connect(progress: (Float, String) -> Unit)
    @Throws(Exception::class)
    fun setChannel(channel: Int, scan: Boolean = false)
    @Throws(Exception::class)
    fun injectFrame(frame: ByteArray)
    @Throws(Exception::class)
    fun enableActiveMonitor(mac: ByteArray, bssid: ByteArray? = null): ByteArray
    @Throws(Exception::class)
    fun exitActiveMonitor()
    /** Admit/stop admitting 802.11 ACK control frames to RX for TX-ACK tallying (drivers that filter them). */
    fun enableRxAcks(admit: Boolean) {}
    fun close()
}

class UsbTimeoutException(message: String = "timeout") : IOException(message)

interface DeviceReconnector {
    fun awaitReenumeration(oldDevice: UsbDevice, timeoutMs: Long, progress: (String) -> Unit): UsbHandle?
}
