package li.power.app.wifitandroid.chips.mt7601u

import li.power.app.wifitandroid.dot11.*

import li.power.app.wifitandroid.chips.Mt7601uConstants as C
import li.power.app.wifitandroid.chips.common.*

data class Mt7601uRxFrame(
    val frame: ByteArray, val rssi: Int, val snr: Int, val gain: Int,
    val ant: Int, val freqOff: Int, val rate: Int
)

object Mt7601uRx {
    private const val MT_DMA_HDR_LEN = 4
    private const val MT_FCE_INFO_LEN = 4
    private const val RXWI_LEN = 28
    private const val MIN_SEGMENT_LEN = MT_DMA_HDR_LEN + 4 + RXWI_LEN + MT_FCE_INFO_LEN

    fun hdrlenFromBuf(data: ByteArray): Int {
        if (data.size < 10) return 0
        val fc = u16le(data, 0)
        val ftype = fc and 0x000C
        val hl = when {
            ftype == 0x000C -> 4
            ftype == 0x0008 -> {
                var h = if ((fc and 0x0300) == 0x0300) 30 else 24
                if ((fc and 0x008C) == 0x0088) {
                    h += 2
                    if ((fc and 0x8000) != 0) h += 4
                }
                h
            }
            ftype == 0x0000 -> if ((fc and 0x8000) != 0) 28 else 24
            else -> if ((fc and 0x00E0) == 0x00C0) 10 else 16
        }
        return if (hl <= data.size) hl else 0
    }

    fun nextSegmentLen(buf: ByteArray, off: Int = 0): Int {
        val remaining = buf.size - off
        if (remaining < MIN_SEGMENT_LEN) return 0
        val dmaLen = u16le(buf, off)
        if (dmaLen == 0 || dmaLen + 8 > remaining || (dmaLen and 0x3) != 0 || dmaLen < MIN_SEGMENT_LEN) return 0
        return 8 + dmaLen
    }

    fun getRssi(rate: Int, ant: Int, gain: Int, lnaGain: Int, rssiOffset: Int): Int {
        val lna = arrayOf(
            arrayOf(intArrayOf(-2, 15, 33), intArrayOf(0, 16, 34)),
            arrayOf(intArrayOf(-2, 15, 33), intArrayOf(-2, 16, 34))
        )
        val bw = fieldGet(C.MT_RXWI_RATE_BW, rate)
        val auxLna = fieldGet(C.MT_RXWI_ANT_AUX_LNA, ant)
        var lnaId = fieldGet(C.MT_RXWI_GAIN_RSSI_LNA_ID, gain)
        if (lnaId != 0) lnaId -= 1
        return 8 - lna[auxLna][bw][lnaId] - fieldGet(C.MT_RXWI_GAIN_RSSI_VAL, gain) - lnaGain - rssiOffset
    }

    fun decodeSegment(seg: ByteArray, lnaGain: Int, rssiOffset: Int): Mt7601uRxFrame? {
        if (seg.size < MIN_SEGMENT_LEN) return null
        val rxType = fieldGet(C.MT_RXD_INFO_TYPE, u32le(seg, seg.size - 4))
        if (rxType != 0) return null
        val rxwiOff = MT_DMA_HDR_LEN
        val payloadStart = MT_DMA_HDR_LEN + RXWI_LEN
        val payloadEnd = seg.size - MT_FCE_INFO_LEN
        if (payloadEnd < payloadStart) return null
        val payload = seg.copyOfRange(payloadStart, payloadEnd)
        val rxinfo = u32le(seg, rxwiOff)
        if ((rxinfo and C.MT_RXINFO_CRCERR) != 0) return null
        val ctl = u32le(seg, rxwiOff + 4)
        val trueLen = fieldGet(C.MT_RXWI_CTL_MPDU_LEN, ctl)
        if (trueLen < 10 || trueLen > payload.size) return null
        val hdrLen = hdrlenFromBuf(payload.copyOfRange(0, trueLen))
        if (hdrLen == 0) return null
        val frame = if ((rxinfo and C.MT_RXINFO_L2PAD) != 0) {
            payload.copyOfRange(0, hdrLen) + payload.copyOfRange(hdrLen + 2, minOf(hdrLen + 2 + trueLen - hdrLen, payload.size))
        } else payload.copyOfRange(0, trueLen)
        val rate = u16le(seg, rxwiOff + 10)
        val snr = seg.u8(rxwiOff + 16)
        val ant = seg.u8(rxwiOff + 17)
        val gain = seg.u8(rxwiOff + 18)
        val freqOff = seg.u8(rxwiOff + 19)
        return Mt7601uRxFrame(frame, getRssi(rate, ant, gain, lnaGain, rssiOffset), snr, gain, ant, freqOff, rate)
    }

    fun iterFrames(buf: ByteArray, lnaGain: Int, rssiOffset: Int): List<Mt7601uRxFrame> {
        val out = ArrayList<Mt7601uRxFrame>()
        var off = 0
        while (true) {
            val segLen = nextSegmentLen(buf, off)
            if (segLen == 0) break
            decodeSegment(buf.copyOfRange(off, off + segLen), lnaGain, rssiOffset)?.let { out.add(it) }
            off += segLen
        }
        return out
    }
}
