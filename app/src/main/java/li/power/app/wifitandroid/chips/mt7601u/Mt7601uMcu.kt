package li.power.app.wifitandroid.chips.mt7601u

import li.power.app.wifitandroid.dot11.*

import li.power.app.wifitandroid.chips.Mt7601uConstants as C
import li.power.app.wifitandroid.chips.common.*

class Mt7601uMcu(val tp: Mt7601uTransport) {
    var msgSeq = 0
    var mcuRunning = false

    companion object {
        const val MCU_FW_URB_MAX_PAYLOAD = 0x3800
        const val MCU_RESP_URB_SIZE = 1024
        const val MCU_MSG_TIMEOUT_MS = 500
        const val MCU_RESP_TIMEOUT_MS = 300
        const val MCU_RESP_RETRIES = 5
        const val FW_POLL_TIMEOUT_MS = 500
        const val FW_CHUNK_POLL_BIT = 1 shl 31
        const val FW_RUNNING_POLL_TRIES = 100

        fun wrapMcuMsg(payload: ByteArray, seq: Int, cmd: Int): ByteArray {
            val padded = (payload.size + 3) and 3.inv()
            val info = fieldPrep(C.MT_TXD_CMD_INFO_SEQ, seq) or
                fieldPrep(C.MT_TXD_CMD_INFO_TYPE, cmd) or
                fieldPrep(C.MT_TXD_INFO_LEN, padded) or
                fieldPrep(C.MT_TXD_INFO_D_PORT, C.CPU_TX_PORT) or
                fieldPrep(C.MT_TXD_INFO_TYPE, C.DMA_COMMAND)
            val out = ByteArray(4 + padded + 4)
            putLe32K(out, 0, info)
            System.arraycopy(payload, 0, out, 4, payload.size)
            return out
        }

        private fun putLe32K(b: ByteArray, off: Int, v: Int) {
            b[off] = (v and 0xFF).toByte(); b[off + 1] = ((v ushr 8) and 0xFF).toByte()
            b[off + 2] = ((v ushr 16) and 0xFF).toByte(); b[off + 3] = ((v ushr 24) and 0xFF).toByte()
        }
    }

    fun msgSend(payload: ByteArray, cmd: Int, waitResp: Boolean) {
        if (!mcuRunning) throw McuTimeoutException("MCU not running")
        var seq = 0
        if (waitResp) {
            while (seq == 0) {
                msgSeq = (msgSeq + 1) and 0xF
                seq = msgSeq
            }
        }
        val msg = wrapMcuMsg(payload, seq, cmd)
        tp.bulkOutCmd(msg, MCU_MSG_TIMEOUT_MS)
        if (waitResp) waitResp(seq)
    }

    fun waitResp(seq: Int) {
        for (attempt in 0 until MCU_RESP_RETRIES) {
            val data = try {
                tp.bulkInResp(MCU_RESP_URB_SIZE, MCU_RESP_TIMEOUT_MS)
            } catch (e: java.util.concurrent.TimeoutException) {
                continue
            } catch (e: Exception) {
                throw e
            }
            if (data.size < 4) continue
            val rxfce = u32le(data, 0)
            if (fieldGet(C.MT_RXD_CMD_INFO_CMD_SEQ, rxfce) == seq &&
                fieldGet(C.MT_RXD_CMD_INFO_EVT_TYPE, rxfce) == C.CMD_DONE) return
        }
        throw McuTimeoutException("MCU response for seq $seq timed out")
    }

    fun functionSelect(func: Int, value: Int) {
        val payload = ByteArray(8)
        payload[0] = (func and 0xFF).toByte(); payload[1] = ((func ushr 8) and 0xFF).toByte()
        payload[2] = ((func ushr 16) and 0xFF).toByte(); payload[3] = ((func ushr 24) and 0xFF).toByte()
        payload[4] = (value and 0xFF).toByte(); payload[5] = ((value ushr 8) and 0xFF).toByte()
        payload[6] = ((value ushr 16) and 0xFF).toByte(); payload[7] = ((value ushr 24) and 0xFF).toByte()
        msgSend(payload, C.CMD_FUN_SET_OP, func == 5)
    }

    fun calibrate(cal: Int, value: Int) {
        val payload = ByteArray(8)
        payload[0] = (cal and 0xFF).toByte(); payload[1] = ((cal ushr 8) and 0xFF).toByte()
        payload[2] = ((cal ushr 16) and 0xFF).toByte(); payload[3] = ((cal ushr 24) and 0xFF).toByte()
        payload[4] = (value and 0xFF).toByte(); payload[5] = ((value ushr 8) and 0xFF).toByte()
        payload[6] = ((value ushr 16) and 0xFF).toByte(); payload[7] = ((value ushr 24) and 0xFF).toByte()
        msgSend(payload, C.CMD_CALIBRATION_OP, true)
    }

    fun tssiReadKick(useHvga: Int) {
        if (!mcuRunning) return
        functionSelect(C.ATOMIC_TSSI_SETTING, useHvga)
    }

    fun writeRegPairs(base: Int, pairs: List<IntArray>) {
        val maxVals = C.INBAND_PACKET_MAX_LEN / 8
        var start = 0
        while (start < pairs.size) {
            val end = minOf(start + maxVals, pairs.size)
            val payload = ByteArray((end - start) * 8)
            for (i in start until end) {
                val off = (i - start) * 8
                val addr = base + pairs[i][0]
                val value = pairs[i][1]
                payload[off] = (addr and 0xFF).toByte(); payload[off + 1] = ((addr ushr 8) and 0xFF).toByte()
                payload[off + 2] = ((addr ushr 16) and 0xFF).toByte(); payload[off + 3] = ((addr ushr 24) and 0xFF).toByte()
                payload[off + 4] = (value and 0xFF).toByte(); payload[off + 5] = ((value ushr 8) and 0xFF).toByte()
                payload[off + 6] = ((value ushr 16) and 0xFF).toByte(); payload[off + 7] = ((value ushr 24) and 0xFF).toByte()
            }
            msgSend(payload, C.CMD_RANDOM_WRITE, end == pairs.size)
            start = end
        }
    }

    fun burstWriteRegs(offset: Int, values: IntArray) {
        val maxRegs = C.INBAND_PACKET_MAX_LEN / 4 - 1
        var done = 0
        while (done < values.size) {
            val end = minOf(done + maxRegs, values.size)
            val count = end - done
            val payload = ByteArray(4 + count * 4)
            val addr = C.MT_MCU_MEMMAP_WLAN + offset + done * 4
            payload[0] = (addr and 0xFF).toByte(); payload[1] = ((addr ushr 8) and 0xFF).toByte()
            payload[2] = ((addr ushr 16) and 0xFF).toByte(); payload[3] = ((addr ushr 24) and 0xFF).toByte()
            for (i in 0 until count) {
                val v = values[done + i]
                val off = 4 + i * 4
                payload[off] = (v and 0xFF).toByte(); payload[off + 1] = ((v ushr 8) and 0xFF).toByte()
                payload[off + 2] = ((v ushr 16) and 0xFF).toByte(); payload[off + 3] = ((v ushr 24) and 0xFF).toByte()
            }
            done = end
            msgSend(payload, C.CMD_BURST_WRITE, done == values.size)
        }
    }

    fun firmwareRunning(): Boolean = tp.rr(C.MT_MCU_COM_REG0) == 1

    private fun putLe32(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte(); b[off + 1] = ((v ushr 8) and 0xFF).toByte()
        b[off + 2] = ((v ushr 16) and 0xFF).toByte(); b[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun dmaFwChunk(data: ByteArray, dstAddr: Int) {
        val length = data.size
        val padded = (length + 3) and 3.inv()
        val reg = fieldPrep(C.MT_TXD_INFO_TYPE, C.DMA_PACKET) or
            fieldPrep(C.MT_TXD_INFO_D_PORT, C.CPU_TX_PORT) or
            fieldPrep(C.MT_TXD_INFO_LEN, length)
        val buf = ByteArray(4 + padded + 4)
        putLe32(buf, 0, reg)
        System.arraycopy(data, 0, buf, 4, length)
        tp.fceWr(C.MT_FCE_DMA_ADDR, dstAddr)
        tp.fceWr(C.MT_FCE_DMA_LEN, (padded shl 16))
        tp.bulkOutInbandFw(buf)
        val v = (tp.rr(C.MT_TX_CPU_FROM_FCE_CPU_DESC_IDX) + 1)
        tp.wr(C.MT_TX_CPU_FROM_FCE_CPU_DESC_IDX, v)
    }

    fun dmaFw(data: ByteArray, dstAddr: Int) {
        var off = 0
        while (off < data.size) {
            val n = minOf(MCU_FW_URB_MAX_PAYLOAD, data.size - off)
            dmaFwChunk(data.copyOfRange(off, off + n), dstAddr + off)
            if (!pollMcuComReg1()) throw McuTimeoutException("firmware chunk not consumed")
            off += n
        }
    }

    private fun pollMcuComReg1(): Boolean {
        var timeout = FW_POLL_TIMEOUT_MS / 10
        while (true) {
            if ((tp.rr(C.MT_MCU_COM_REG1) and FW_CHUNK_POLL_BIT) != 0) return true
            if (timeout <= 0) return false
            timeout -= 1
            try { Thread.sleep(10) } catch (_: InterruptedException) { }
        }
    }

    fun uploadFirmware(fw: ByteArray) {
        val ilmLen = u32le(fw, 0) - C.MT_MCU_IVB_SIZE
        val ivb = fw.copyOfRange(32, 32 + C.MT_MCU_IVB_SIZE)
        val dlmLen = u32le(fw, 4)
        dmaFw(fw.copyOfRange(32 + C.MT_MCU_IVB_SIZE, 32 + C.MT_MCU_IVB_SIZE + ilmLen), C.MT_MCU_IVB_SIZE)
        val ilmEnd = 32 + C.MT_MCU_IVB_SIZE + ilmLen
        dmaFw(fw.copyOfRange(ilmEnd, ilmEnd + dlmLen), C.MT_MCU_DLM_OFFSET)
        tp.vendorRequest(0x01, 0x00, 0x12, 0, ivb, ivb.size)
        for (i in 0 until FW_RUNNING_POLL_TRIES) {
            if (firmwareRunning()) return
            try { Thread.sleep(10) } catch (_: InterruptedException) { }
        }
        throw McuTimeoutException("firmware did not start")
    }
}
