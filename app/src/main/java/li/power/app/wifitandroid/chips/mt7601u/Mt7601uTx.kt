package li.power.app.wifitandroid.chips.mt7601u

import li.power.app.wifitandroid.chips.Mt7601uConstants as C
import li.power.app.wifitandroid.chips.common.*

object Mt7601uTx {
    const val TXWI_LEN = 20
    const val DMA_INFO_LEN = 4
    const val TRAILER_LEN = 4
    const val TX_NO_STATION = 0xFF
    const val TX_RING_ENTRIES = 64
    const val TX_QUEUE_COUNT = 6
    const val TX_QUEUE_INBAND_CMD = 0
    const val TX_QUEUE_AC_VO = 4
    const val TX_QUEUE_HCCA = 5
    const val TX_QUEUE_INJECT = TX_QUEUE_AC_VO
    const val C_MAX_BYTE_CNT = 0xFFF
    const val RATE_CONTROLLED = -1
    const val PROBE_PKTID_BASE = 8
    const val MIN_FRAME_LEN = 10

    fun dmaQueueForEndpoint(endpoint: Int): Int {
        if (endpoint !in 0 until TX_QUEUE_COUNT) throw IllegalArgumentException("endpoint index outside OUT endpoints")
        return if (endpoint == TX_QUEUE_HCCA) C.MT_QSEL_MGMT else C.MT_QSEL_EDCA
    }

    fun packetId(rate: Int, isProbe: Boolean): Int {
        if (rate !in 0..7) throw IllegalArgumentException("rate index outside 3-bit MCS field")
        val encoded = (rate + 1) + (if (isProbe) PROBE_PKTID_BASE else 0)
        if (isProbe && rate == 7) return encoded - 7
        return encoded
    }

    fun headerPadLen(hdrLen: Int): Int = if (hdrLen % 4 != 0) 2 else 0

    fun buildTxwi(
        ack: Boolean = false, wcid: Int = TX_NO_STATION, length: Int = 0, rate: Int = 0,
        assignSeq: Boolean = false, isProbe: Boolean = false
    ): ByteArray {
        if (wcid !in 0..0xFF) throw IllegalArgumentException("wcid does not fit u8")
        if (length !in 0..C_MAX_BYTE_CNT) throw IllegalArgumentException("frame length exceeds 12-bit byte count")
        if (rate != RATE_CONTROLLED && rate !in 0..C.MT_TXWI_RATE_MCS) throw IllegalArgumentException("rate_ctl outside MT_TXWI_RATE_MCS")
        val rateCtl = if (rate == RATE_CONTROLLED) 0 else rate
        var ackCtl = 0
        if (ack) ackCtl = ackCtl or C.MT_TXWI_ACK_CTL_REQ
        if (assignSeq) ackCtl = ackCtl or C.MT_TXWI_ACK_CTL_NSEQ
        val pktId = packetId(rateCtl and 0x7, isProbe)
        val lenCtl = fieldPrep(C.MT_TXWI_LEN_BYTE_CNT, length) or fieldPrep(C.MT_TXWI_LEN_PKTID, pktId)
        val out = ByteArray(20)
        out[0] = 0; out[1] = 0
        out[2] = (rateCtl and 0xFF).toByte(); out[3] = ((rateCtl ushr 8) and 0xFF).toByte()
        out[4] = ackCtl.toByte(); out[5] = (wcid and 0xFF).toByte()
        out[6] = (lenCtl and 0xFF).toByte(); out[7] = ((lenCtl ushr 8) and 0xFF).toByte()
        return out
    }

    fun buildTxDma(
        frame: ByteArray, ack: Boolean = false, wcid: Int = TX_NO_STATION, rate: Int = 0,
        assignSeq: Boolean = false, queue: Int = TX_QUEUE_INJECT
    ): ByteArray {
        if (queue !in 0 until TX_QUEUE_COUNT) throw IllegalArgumentException("queue outside OUT endpoints")
        if (queue == TX_QUEUE_INBAND_CMD) throw IllegalArgumentException("endpoint 0 is the MCU inband command pipe")
        if (frame.size < MIN_FRAME_LEN) throw IllegalArgumentException("frame too short")
        val hdrLen = Mt7601uRx.hdrlenFromBuf(frame)
        if (hdrLen == 0) throw IllegalArgumentException("frame control names header longer than frame")
        val pad = ByteArray(headerPadLen(hdrLen))
        val body = frame.copyOfRange(0, hdrLen) + pad + frame.copyOfRange(hdrLen, frame.size)
        val txwi = buildTxwi(ack = ack, wcid = wcid, length = frame.size, rate = rate, assignSeq = assignSeq)
        var payload = txwi + body
        val padTo4 = (4 - (payload.size % 4)) % 4
        payload += ByteArray(padTo4)
        val info = fieldPrep(C.MT_TXD_INFO_LEN, payload.size) or
            fieldPrep(C.MT_TXD_INFO_D_PORT, C.WLAN_PORT) or
            fieldPrep(C.MT_TXD_INFO_TYPE, C.DMA_PACKET) or
            fieldPrep(C.MT_TXD_PKT_INFO_QSEL, dmaQueueForEndpoint(queue)) or
            C.MT_TXD_PKT_INFO_80211 or C.MT_TXD_PKT_INFO_WIV
        val out = ByteArray(4 + payload.size + TRAILER_LEN)
        out[0] = (info and 0xFF).toByte(); out[1] = ((info ushr 8) and 0xFF).toByte()
        out[2] = ((info ushr 16) and 0xFF).toByte(); out[3] = ((info ushr 24) and 0xFF).toByte()
        payload.copyInto(out, 4)
        return out
    }

    fun stampSeqCtrl(frame: ByteArray, seqnoIn: Int): Int {
        var seqno = seqnoIn
        if (frame.size < 24) return seqno
        val frag = frame[22].toInt() and 0x0F
        if (frag == 0) seqno = (seqno + 0x10) and 0xFFF0
        val sctl = seqno or frag
        frame[22] = (sctl and 0xFF).toByte()
        frame[23] = ((sctl ushr 8) and 0xFF).toByte()
        return seqno
    }
}

data class Mt7601uTxStatus(
    val success: Boolean, val aggregate: Boolean, val ackRequested: Boolean,
    val packetId: Int, val wcid: Int, val rate: Int
)

class Mt7601uTxStatusFifo(val tp: Mt7601uTransport) {
    fun fetch(): Mt7601uTxStatus? {
        val v = tp.rr(C.MT_TX_STAT_FIFO)
        if ((v and C.MT_TX_STAT_FIFO_VALID) == 0) return null
        return Mt7601uTxStatus(
            (v and C.MT_TX_STAT_FIFO_SUCCESS) != 0, (v and C.MT_TX_STAT_FIFO_AGGR) != 0,
            (v and C.MT_TX_STAT_FIFO_ACKREQ) != 0,
            fieldGet(C.MT_TX_STAT_FIFO_PID_TYPE, v), fieldGet(C.MT_TX_STAT_FIFO_WCID, v),
            fieldGet(C.MT_TX_STAT_FIFO_RATE, v)
        )
    }
    fun drain(limit: Int = 64): List<Mt7601uTxStatus> {
        val out = ArrayList<Mt7601uTxStatus>()
        repeat(limit) { out.add(fetch() ?: return out) }
        return out
    }
}

class Mt7601uTxQueue(val tp: Mt7601uTransport, val queue: Int, val entries: Int = Mt7601uTx.TX_RING_ENTRIES) {
    var end = 0
    var used = 0
    var closed = false
    val statuses = ArrayList<Mt7601uTxStatus>()

    fun freeEntries(): Int = entries - used

    fun submit(frame: ByteArray, ack: Boolean = true): Boolean {
        if (closed) return false
        val payload = Mt7601uTx.buildTxDma(frame, ack = ack, wcid = Mt7601uTx.TX_NO_STATION, queue = queue)
        if (used >= entries) return false
        try {
            tp.bulkOutTx(payload, queue, 300)
        } catch (e: UsbGoneException) {
            throw e
        } catch (e: Exception) {
            if (!UsbPresence.isAttached(tp.handle.device)) throw UsbGoneException()
            return false
        }
        end = (end + 1) % entries
        used += 1
        val st = Mt7601uTxStatusFifo(tp).drain()
        statuses.addAll(st)
        while (statuses.size > 64) statuses.removeAt(0)
        pump(1)
        return true
    }

    fun pump(completed: Int) {
        if (completed <= 0) return
        used -= minOf(completed, used)
    }

    fun close() { closed = true; used = 0; end = 0; statuses.clear() }
}

class Mt7601uTxQueues(val tp: Mt7601uTransport) {
    val queues = Array(Mt7601uTx.TX_QUEUE_COUNT) { Mt7601uTxQueue(tp, it) }
    operator fun get(i: Int): Mt7601uTxQueue = queues[i]
    fun close() { queues.forEach { it.close() } }
}

object Mt7601uWcid {
    const val WCID_COUNT = 128
    private const val WCID_ADDR_INVALID = -1
    private const val WCID_ADDR_MASK = 0x00FFFFFF
    const val WCID_MONITOR = 0xFF

    fun initStationMemory(mcu: Mt7601uMcu) {
        val pair = intArrayOf(WCID_ADDR_INVALID, WCID_ADDR_MASK)
        val vals = IntArray(WCID_COUNT * 2)
        for (i in 0 until WCID_COUNT) { vals[i * 2] = pair[0]; vals[i * 2 + 1] = pair[1] }
        mcu.burstWriteRegs(C.MT_WCID_ADDR_BASE, vals)
        mcu.burstWriteRegs(C.MT_SKEY_MODE_BASE_0, intArrayOf(0, 0, 0, 0))
        mcu.burstWriteRegs(C.MT_WCID_ATTR_BASE, IntArray(WCID_COUNT * 2) { 1 })
    }

    fun wcidDrop(idx: Int): Int = C.MT_WCID_DROP_BASE + idx * 4
    fun wcidDropMask(idx: Int): Int = 1 shl (idx and 31)
    fun wcidAttr(idx: Int): Int = C.MT_WCID_ATTR_BASE + idx * 8
    fun wcidAddr(idx: Int): Int = C.MT_WCID_ADDR_BASE + idx * 8
}
