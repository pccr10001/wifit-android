package li.power.app.wifitandroid.chips.rtl8821cu

import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuTransport.Companion.HALMAC_QSEL_BE
import li.power.app.wifitandroid.chips.rtl8821cu.Rtl8821cuTransport.Companion.HALMAC_QSEL_MGNT

/** USB TX descriptor for management / reserved-page frames (wifit3 tx.py). */
object Rtl8821cuTx {
    const val TXDESC_SIZE = 48
    const val PACKET_OFFSET_SZ = 8
    const val RETRY_COUNT = 6
    const val RATEID_IDX_B = 8
    const val RATEID_IDX_VHT_1SS = 10
    const val QSEL_BEACON = 0x10
    const val QSEL_MGNT = HALMAC_QSEL_MGNT

    private fun setField(buf: ByteArray, off: Int, start: Int, length: Int, value: Int) {
        var word = (buf[off].toInt() and 0xFF) or ((buf[off + 1].toInt() and 0xFF) shl 8) or
            ((buf[off + 2].toInt() and 0xFF) shl 16) or ((buf[off + 3].toInt() and 0xFF) shl 24)
        val mask = ((1 shl length) - 1) shl start
        word = (word and mask.inv()) or ((value shl start) and mask)
        buf[off] = (word and 0xFF).toByte()
        buf[off + 1] = ((word ushr 8) and 0xFF).toByte()
        buf[off + 2] = ((word ushr 16) and 0xFF).toByte()
        buf[off + 3] = ((word ushr 24) and 0xFF).toByte()
    }

    fun fillChecksum(buf: ByteArray) {
        setField(buf, 0x1C, 0, 16, 0)
        var chksum = 0
        for (i in 0 until 16) {
            chksum = chksum xor ((buf[2 * i].toInt() and 0xFF) or ((buf[2 * i + 1].toInt() and 0xFF) shl 8))
        }
        setField(buf, 0x1C, 0, 16, chksum and 0xFFFF)
    }

    fun buildMgntTxdesc(
        transport: Rtl8821cuTransport, payload: ByteArray,
        qsel: Int = QSEL_MGNT, rateHw: Int = 0, macId: Int = 1, raid: Int = RATEID_IDX_B,
        retryCtrl: Boolean = true, mbssid: Int = 0, hwPort: Int = 0, hwSsnSel: Int = 0,
        qosEn: Boolean = false, seqnum: Int = 0
    ): ByteArray {
        val size = payload.size
        val pktOffset = 1
        val pull = (TXDESC_SIZE + size) % transport.usbBulkOutSize != 0
        val pad = if (pull) 0 else PACKET_OFFSET_SZ
        val buf = ByteArray(TXDESC_SIZE + pad + size)
        System.arraycopy(payload, 0, buf, TXDESC_SIZE + pad, size)

        setField(buf, 0x00, 26, 1, 1)
        setField(buf, 0x00, 0, 16, size)
        setField(buf, 0x00, 16, 8, TXDESC_SIZE)
        if ((payload[4].toInt() and 0x01) != 0) setField(buf, 0x00, 24, 1, 1)

        setField(buf, 0x14, 21, 3, hwPort)
        setField(buf, 0x14, 18, 3, hwPort)

        val effectivePktOffset = if (pull && pktOffset > 0) pktOffset - 1 else pktOffset
        if (effectivePktOffset > 0) setField(buf, 0x04, 24, 5, effectivePktOffset)

        setField(buf, 0x04, 0, 7, macId)
        setField(buf, 0x04, 16, 5, raid)
        setField(buf, 0x04, 8, 5, qsel)

        if (!qosEn) {
            setField(buf, 0x00, 31, 1, 1)
            setField(buf, 0x20, 15, 1, 1)
            setField(buf, 0x0C, 6, 2, hwSsnSel)
            setField(buf, 0x20, 14, 1, 0)
        } else {
            setField(buf, 0x24, 12, 12, seqnum)
        }
        setField(buf, 0x18, 12, 4, mbssid and 0xF)
        setField(buf, 0x0C, 8, 1, 1)
        setField(buf, 0x10, 0, 7, rateHw)
        setField(buf, 0x10, 17, 1, 1)
        setField(buf, 0x10, 18, 6, if (retryCtrl) RETRY_COUNT else 0)
        setField(buf, 0x18, 0, 12, 0x01)
        fillChecksum(buf)
        return buf
    }
}
