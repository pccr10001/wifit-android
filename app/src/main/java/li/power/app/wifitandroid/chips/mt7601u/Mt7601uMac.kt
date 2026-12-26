package li.power.app.wifitandroid.chips.mt7601u

import li.power.app.wifitandroid.chips.Mt7601uConstants as C
import li.power.app.wifitandroid.chips.common.*

class Mt7601uMacStats {
    val rxStat = IntArray(6)
    val txStat = IntArray(6)
    val aggrStat = IntArray(2)
    val zeroLenDel = IntArray(2)
    val aggrN = IntArray(32)
    var avgAmpduLen = 1
}

object Mt7601uMac {
    private const val MAC_ERR_STATUS = 0x10F4
    private const val MAC_ERR_ARMED = 1 shl 29
    private const val MAC_ERR_CONDITION = (1 shl 7) or (1 shl 5)

    fun macWork(tp: Mt7601uTransport, stats: Mt7601uMacStats) {
        val spans = arrayOf(
            intArrayOf(C.MT_RX_STA_CNT0, 3, 0, 0),
            intArrayOf(C.MT_TX_STA_CNT0, 3, 1, 0),
            intArrayOf(C.MT_TX_AGG_STAT, 1, 2, 0),
            intArrayOf(C.MT_MPDU_DENSITY_CNT, 1, 3, 0),
            intArrayOf(C.MT_TX_AGG_CNT_BASE0, 8, 4, 0),
            intArrayOf(C.MT_TX_AGG_CNT_BASE1, 8, 4, 16)
        )
        var k = 0
        var n = 0
        var total = 0
        for (span in spans) {
            val base = span[0]; val count = span[1]; val accId = span[2]; val first = span[3]
            val acc = when (accId) { 0 -> stats.rxStat; 1 -> stats.txStat; 2 -> stats.aggrStat; 3 -> stats.zeroLenDel; else -> stats.aggrN }
            for (j in 0 until count) {
                val v = tp.rr(base + j * 4)
                acc[first + j * 2] += v and 0xFFFF
                acc[first + j * 2 + 1] += (v ushr 16) and 0xFFFF
                if (base == C.MT_TX_AGG_CNT_BASE0 || base == C.MT_TX_AGG_CNT_BASE1) {
                    val lo = v and 0xFFFF
                    val hi = (v ushr 16) and 0xFFFF
                    n += hi + lo
                    total += lo * (1 + k * 2) + hi * (2 + k * 2)
                    k += 1
                }
            }
        }
        stats.avgAmpduLen = if (n != 0) (total + n / 2) / n else 1
        checkMacErr(tp)
    }

    fun checkMacErr(tp: Mt7601uTransport) {
        val v = tp.rr(MAC_ERR_STATUS)
        if ((v and MAC_ERR_ARMED) == 0 || (v and MAC_ERR_CONDITION) == 0) return
        tp.rmw(C.MT_MAC_SYS_CTRL, 0, C.MT_MAC_SYS_CTRL_RESET_CSR)
        try { Thread.sleep(0, 10_000) } catch (_: InterruptedException) { }
        tp.rmw(C.MT_MAC_SYS_CTRL, C.MT_MAC_SYS_CTRL_RESET_CSR, 0)
    }
}
