package li.power.app.wifitandroid.chips.rtl8821au

import li.power.app.wifitandroid.dot11.*

import li.power.app.wifitandroid.chips.common.*

object Rtl8821auRx {
    const val RXDESC_SIZE = 24
    const val MAX_RECVBUF_SZ = 32768
    const val NR_RECVFRAME = 256
    private const val FCS_LEN = 4

    private fun cckRssi8821a(lnaIdx: Int, vgaIdx: Int): Int {
        val base = when (lnaIdx) { 5 -> -38; 4 -> -30; 2 -> -17; 1 -> -1; 0 -> 15; else -> return 0 }
        return base - 2 * vgaIdx
    }

    private fun rnd8(x: Int): Int = (x + 7) and 7.inv()

    fun iterFrames(buf: ByteArray, isMpChip: Boolean): List<Pair<ByteArray, Int>> {
        val out = ArrayList<Pair<ByteArray, Int>>()
        var transferLen = buf.size
        var off = 0
        while (transferLen >= RXDESC_SIZE) {
            if (off + 16 > buf.size) break
            val dw0 = u32le(buf, off)
            val dw2 = u32le(buf, off + 8)
            val dw3 = u32le(buf, off + 12)
            if ((dw0 and 0xC000) != 0) break
            val pktLen = dw0 and 0x3FFF
            val drvinfoSz = ((dw0 ushr 16) and 0xF) * 8
            val shiftSz = (dw0 ushr 24) and 0x3
            var pktOffset = RXDESC_SIZE + drvinfoSz + shiftSz + pktLen
            if (pktLen <= 0 || pktOffset > transferLen || off + pktOffset > buf.size) break
            val phyStart = off + RXDESC_SIZE
            val start = phyStart + drvinfoSz + shiftSz
            if ((dw2 and 0x10000000) == 0) {
                if (pktLen > FCS_LEN && start + pktLen <= buf.size) {
                    var rssi = 0
                    if ((dw0 and (1 shl 26)) != 0 && drvinfoSz >= 6 && phyStart + 5 < buf.size) {
                        val dataRate = dw3 and 0x7F
                        if (dataRate <= 3) {
                            val cckAgcRpt = buf.u8(phyStart + 5)
                            rssi = cckRssi8821a((cckAgcRpt and 0xE0) ushr 5, cckAgcRpt and 0x1F)
                        } else {
                            val valRssi = if (isMpChip) buf.u8(phyStart + 4) ushr 1 else buf.u8(phyStart + 4)
                            rssi = (valRssi and 0x7F) - 110
                        }
                    }
                    out.add(Pair(buf.copyOfRange(start, start + pktLen - FCS_LEN), rssi))
                }
            }
            pktOffset = rnd8(pktOffset)
            off += pktOffset
            transferLen -= pktOffset
        }
        return out
    }
}
