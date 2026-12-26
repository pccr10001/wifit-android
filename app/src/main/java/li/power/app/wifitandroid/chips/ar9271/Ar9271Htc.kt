package li.power.app.wifitandroid.chips.ar9271

import li.power.app.wifitandroid.dot11.*

import li.power.app.wifitandroid.chips.Ar9271Constants as C
import li.power.app.wifitandroid.chips.common.*

class HTCReadyException(val raw: ByteArray) : Exception("expected HTC_READY, got ${raw.hex()}")

object Ar9271Htc {
    fun frame(epid: Int, payload: ByteArray, flags: Int = 0): ByteArray {
        val out = ByteArray(8 + payload.size)
        out[0] = epid.toByte(); out[1] = flags.toByte()
        out[2] = ((payload.size ushr 8) and 0xFF).toByte(); out[3] = (payload.size and 0xFF).toByte()
        payload.copyInto(out, 8)
        return out
    }

    private fun be16(v: Int): ByteArray = byteArrayOf(((v ushr 8) and 0xFF).toByte(), (v and 0xFF).toByte())

    private fun u16be(b: ByteArray, off: Int): Int = (b.u8(off) shl 8) or b.u8(off + 1)
    private fun u32be(b: ByteArray, off: Int): Int =
        (b.u8(off) shl 24) or (b.u8(off + 1) shl 16) or (b.u8(off + 2) shl 8) or b.u8(off + 3)

    private fun connSvcMsg(serviceId: Int): ByteArray {
        val pipes = if (serviceId == C.WMI_CONTROL_SVC) Pair(C.USB_REG_OUT_PIPE, C.USB_REG_IN_PIPE)
        else Pair(C.USB_WLAN_TX_PIPE, C.USB_WLAN_RX_PIPE)
        val out = ByteArray(10)
        be16(C.HTC_MSG_CONNECT_SERVICE_ID).copyInto(out, 0)
        be16(serviceId).copyInto(out, 2)
        be16(0).copyInto(out, 4)
        out[6] = pipes.second.toByte() // dl
        out[7] = pipes.first.toByte() // ul
        return out
    }

    class HTCState {
        var creditSize = 0
        var credits = C.HTC_CREDITS_AR9271
        val endpoints = LinkedHashMap<Int, Int>()
    }

    fun processReady(t: Ar9271Transport, st: HTCState) {
        val msg = t.regIn()
        val payload = msg.copyOfRange(minOf(8, msg.size), msg.size)
        if (payload.size < 6 || u16be(payload, 0) != C.HTC_MSG_READY_ID) throw HTCReadyException(msg)
        st.creditSize = u16be(payload, 4)
    }

    fun connectService(t: Ar9271Transport, st: HTCState, serviceId: Int): Int {
        t.regOut(frame(C.ENDPOINT0, connSvcMsg(serviceId)))
        val rspFull = t.regIn()
        val rsp = rspFull.copyOfRange(minOf(8, rspFull.size), rspFull.size)
        if (rsp.size < 6) throw IllegalStateException("short connect_svc response")
        val msgId = u16be(rsp, 0)
        val status = rsp.u8(4)
        val epid = rsp.u8(5)
        if (msgId != C.HTC_MSG_CONNECT_SERVICE_RESPONSE_ID || status != C.HTC_SERVICE_SUCCESS) {
            throw IllegalStateException("connect svc 0x%04x failed: msg=0x%04x status=%d".format(serviceId, msgId, status))
        }
        if (!(C.ENDPOINT0 < epid && epid < C.ENDPOINT_MAX)) throw IllegalStateException("bad endpoint id $epid")
        st.endpoints[serviceId] = epid
        return epid
    }

    fun configPipeCredits(t: Ar9271Transport, st: HTCState) {
        val msg = byteArrayOf(0, C.HTC_MSG_CONFIG_PIPE_ID.toByte(), C.USB_WLAN_TX_PIPE.toByte(), st.credits.toByte())
        t.regOut(frame(C.ENDPOINT0, msg))
        val rspFull = t.regIn()
        val rsp = rspFull.copyOfRange(minOf(8, rspFull.size), rspFull.size)
        if (rsp.size < 2) throw IllegalStateException("short config_pipe response")
        val msgId = u16be(rsp, 0)
        if (msgId != C.HTC_MSG_CONFIG_PIPE_RESPONSE_ID) throw IllegalStateException("config-pipe response expected, got msg=0x%04x".format(msgId))
    }

    fun setupComplete(t: Ar9271Transport) {
        t.regOut(frame(C.ENDPOINT0, be16(C.HTC_MSG_SETUP_COMPLETE_ID)))
    }

    fun rxMsg(msgIn: ByteArray, ctrlEpid: Int, ctrlRx: (ByteArray) -> Unit) {
        var msg = msgIn
        if (msg.size < C.HTC_FRAME_HDR_LEN) return
        if (msg.u8(0) == C.HTC_PANIC_EPID) return
        if (msg.u8(0) != ctrlEpid) return
        if ((msg.u8(1) and C.HTC_FLAGS_RECV_TRAILER) != 0) {
            val trailer = msg.u8(4)
            if (trailer <= msg.size) msg = msg.copyOfRange(0, msg.size - trailer)
        }
        if (msg.size < C.HTC_FRAME_HDR_LEN) return
        ctrlRx(msg.copyOfRange(C.HTC_FRAME_HDR_LEN, msg.size))
    }

    fun handshake(t: Ar9271Transport): HTCState {
        val st = HTCState()
        processReady(t, st)
        for (svc in C.SERVICE_CONNECT_ORDER) connectService(t, st, svc)
        configPipeCredits(t, st)
        setupComplete(t)
        return st
    }
}
