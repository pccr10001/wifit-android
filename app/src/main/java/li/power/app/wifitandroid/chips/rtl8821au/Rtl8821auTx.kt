package li.power.app.wifitandroid.chips.rtl8821au

import li.power.app.wifitandroid.chips.Rtl8821auConstants as C
import li.power.app.wifitandroid.chips.common.*

object Rtl8821auTx {
    const val QSLT_MGNT = 0x12
    const val RATEID_IDX_G = 7
    const val RATEID_IDX_B = 8
    const val DESC_RATE1M = 0x00
    const val DESC_RATE6M = 0x04

    private fun checksumFromWords(vararg words: Int): Int {
        var chk = 0
        for (w in words) { chk = chk xor (w and 0xFFFF); chk = chk xor ((w ushr 16) and 0xFFFF) }
        return chk
    }

    fun buildMgmtTxdesc(pktLen: Int, hwRate: Int = DESC_RATE1M, rateId: Int = RATEID_IDX_B, bmc: Boolean = false, retryLimit: Int? = null): ByteArray {
        if (pktLen !in 0..0xFFFF) throw IllegalArgumentException("pkt_len must fit 16 bits")
        var dw0 = pktLen or (C.TXDESC_SIZE shl 16) or (1 shl 26) or (1 shl 27) or (1 shl 31)
        if (bmc) dw0 = dw0 or (1 shl 24)
        val dw1 = (QSLT_MGNT shl 8) or ((rateId and 0x1F) shl 16)
        val dw3 = 1 shl 8
        var dw4 = hwRate and 0x7F
        if (retryLimit != null) {
            if (retryLimit !in 0..0x3F) throw IllegalArgumentException("retry_limit out of range")
            dw4 = dw4 or (1 shl 17) or ((retryLimit and 0x3F) shl 18)
        }
        val chk = checksumFromWords(dw0, dw1, 0, dw3, dw4, 0, 0, 0)
        val words = intArrayOf(dw0, dw1, 0, dw3, dw4, 0, 0, chk, 1 shl 15, 0)
        val out = ByteArray(40)
        for (i in words.indices) {
            out[i * 4] = (words[i] and 0xFF).toByte()
            out[i * 4 + 1] = ((words[i] ushr 8) and 0xFF).toByte()
            out[i * 4 + 2] = ((words[i] ushr 16) and 0xFF).toByte()
            out[i * 4 + 3] = ((words[i] ushr 24) and 0xFF).toByte()
        }
        return out
    }
}
