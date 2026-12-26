package li.power.app.wifitandroid.chips.ar9271

import li.power.app.wifitandroid.dot11.*

import li.power.app.wifitandroid.chips.common.*

class TxQueued(val cookie: Int, val timestampMs: Long)
class TxEvent(val cookie: Int, val epid: Int, var count: Int = 0)

object Ar9271Tx {
    const val HIF_TX_STREAM_TAG = 0x697e
    const val HTC_FRAME_HDR_LEN = 8
    const val ATH9K_HTC_AMPDU = 1
    const val ATH9K_HTC_NORMAL = 2
    const val ATH9K_HTC_BEACON = 3
    const val ATH9K_HTC_MGMT = 4
    const val ATH9K_TXKEYIX_INVALID = 0xff
    const val ATH9K_KEY_TYPE_CLEAR = 0
    const val TX_MGMT_HDR_LEN = 8
    const val TX_FRAME_HDR_LEN = 12
    const val MAX_TX_BUF_NUM = 256
    const val WMI_TXSTATUS_EVENTID = 0x1007
    const val HTC_MAX_TX_STATUS = 12
    const val ATH9K_HTC_TXSTAT_EPID = 0xf0
    const val ATH9K_HTC_TXSTAT_EPID_S = 4
    const val ATH9K_HTC_TX_CLEANUP_INTERVAL = 50
    const val ATH9K_HTC_TX_TIMEOUT_INTERVAL = 3000
    const val ATH9K_HTC_TX_TIMEOUT_COUNT = 40

    fun hifHtcWrap(epid: Int, htcPayload: ByteArray): ByteArray {
        val htc = ByteArray(8 + htcPayload.size)
        htc[0] = epid.toByte(); htc[1] = 0
        htc[2] = ((htcPayload.size ushr 8) and 0xFF).toByte()
        htc[3] = (htcPayload.size and 0xFF).toByte()
        htcPayload.copyInto(htc, 8)
        val out = ByteArray(4 + htc.size)
        val pktLen = htc.size
        out[0] = (pktLen and 0xFF).toByte(); out[1] = ((pktLen ushr 8) and 0xFF).toByte()
        out[2] = (HIF_TX_STREAM_TAG and 0xFF).toByte(); out[3] = ((HIF_TX_STREAM_TAG ushr 8) and 0xFF).toByte()
        htc.copyInto(out, 4)
        return out
    }

    fun isDataFrame(dot11: ByteArray): Boolean {
        if (dot11.size < 2) return false
        val fc = u16le(dot11, 0)
        return (fc and 0x000C) == 0x0008
    }

    fun buildMgmtTx(epid: Int, dot11: ByteArray, slot: Int): ByteArray {
        val hdr = byteArrayOf(0, 0, 0, 0, ATH9K_KEY_TYPE_CLEAR.toByte(), ATH9K_TXKEYIX_INVALID.toByte(), (slot and 0xFF).toByte(), 0)
        return hifHtcWrap(epid, hdr + dot11)
    }

    fun buildDataTx(epid: Int, dot11: ByteArray, slot: Int): ByteArray {
        val hdr = byteArrayOf(ATH9K_HTC_NORMAL.toByte(), 0, 0, 0, 0, 0, 0, 0,
            ATH9K_KEY_TYPE_CLEAR.toByte(), ATH9K_TXKEYIX_INVALID.toByte(), (slot and 0xFF).toByte(), 0)
        return hifHtcWrap(epid, hdr + dot11)
    }
}

class Ar9271HtcTx(epids: List<Int>) {
    private val txSlot = BooleanArray(Ar9271Tx.MAX_TX_BUF_NUM)
    private val epidQueues = HashMap<Int, ArrayList<TxQueued>>().apply { epids.forEach { put(it, ArrayList()) } }
    private val pendingTxEvents = ArrayList<TxEvent>()
    private val txLock = Any()
    private var warned = false

    fun getSlot(): Int = synchronized(txLock) {
        for (i in 0 until Ar9271Tx.MAX_TX_BUF_NUM) {
            if (!txSlot[i]) { txSlot[i] = true; return i }
        }
        return -1
    }

    fun clearSlot(slot: Int) = synchronized(txLock) { if (slot in 0 until Ar9271Tx.MAX_TX_BUF_NUM) txSlot[slot] = false }

    fun txep(epid: Int, cookie: Int) {
        synchronized(txLock) { epidQueues.getOrPut(epid) { ArrayList() }.add(TxQueued(cookie, System.currentTimeMillis())) }
    }

    private fun getPacket(cookie: Int, epid: Int): TxQueued? {
        val q = epidQueues[epid] ?: return null
        val it = q.iterator()
        while (it.hasNext()) {
            val queued = it.next()
            if (queued.cookie == cookie) { it.remove(); return queued }
        }
        return null
    }

    fun txstatus(event: ByteArray) {
        val cnt = if (event.isNotEmpty()) event.u8(0) else 0
        if (cnt > Ar9271Tx.HTC_MAX_TX_STATUS) {
            if (!warned) warned = true
            return
        }
        val need = 1 + 3 * cnt
        val ev = if (event.size >= need) event else event + ByteArray(need - event.size)
        synchronized(txLock) {
            for (i in 0 until cnt) {
                val cookie = ev.u8(1 + i * 3)
                val tsRate = ev.u8(2 + i * 3)
                val epid = (tsRate and Ar9271Tx.ATH9K_HTC_TXSTAT_EPID) ushr Ar9271Tx.ATH9K_HTC_TXSTAT_EPID_S
                if (getPacket(cookie, epid) == null) {
                    pendingTxEvents.add(TxEvent(cookie, epid))
                    continue
                }
                txSlot[cookie] = false
            }
        }
    }

    fun cleanupTimer() {
        val now = System.currentTimeMillis()
        synchronized(txLock) {
            val it = pendingTxEvents.iterator()
            while (it.hasNext()) {
                val ev = it.next()
                if (getPacket(ev.cookie, ev.epid) != null) {
                    it.remove(); txSlot[ev.cookie] = false; continue
                }
                ev.count += 1
                if (ev.count >= Ar9271Tx.ATH9K_HTC_TX_TIMEOUT_COUNT) it.remove()
            }
            for (q in epidQueues.values) {
                val qi = q.iterator()
                while (qi.hasNext()) {
                    val queued = qi.next()
                    if (now > queued.timestampMs + Ar9271Tx.ATH9K_HTC_TX_TIMEOUT_INTERVAL) {
                        qi.remove(); txSlot[queued.cookie] = false
                    }
                }
            }
        }
    }

    fun txDrain() {
        synchronized(txLock) {
            for (q in epidQueues.values) {
                for (queued in q) txSlot[queued.cookie] = false
                q.clear()
            }
            pendingTxEvents.clear()
        }
    }
}
