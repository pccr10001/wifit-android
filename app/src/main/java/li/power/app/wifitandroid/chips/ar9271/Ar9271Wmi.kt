package li.power.app.wifitandroid.chips.ar9271

import li.power.app.wifitandroid.dot11.*

import li.power.app.wifitandroid.chips.Ar9271Constants as C
import li.power.app.wifitandroid.chips.common.*

class Ar9271Wmi(val t: Ar9271Transport, val ctrlEpid: Int) {
    var txSeqId = 0
    var lastSeqId = 0
    private var cmdRspBuf = ByteArray(0)
    private val wmiLock = Object()
    private var cmdDone = false
    private val commandLock = Any()
    private val mwrite = ArrayList<IntArray>()
    private var mwriteEnabled = 0
    private val mrmw = ArrayList<IntArray>()
    private var mrmwEnabled = 0
    var eventTasklet: ((Int, ByteArray) -> Unit)? = null

    companion object {
        const val WMI_GET_FW_VERSION_CMDID = 0x0003
        const val WMI_DISABLE_INTR_CMDID = 0x0004
        const val WMI_ENABLE_INTR_CMDID = 0x0005
        const val WMI_ATH_INIT_CMDID = 0x0006
        const val WMI_DRAIN_TXQ_ALL_CMDID = 0x000b
        const val WMI_START_RECV_CMDID = 0x000c
        const val WMI_STOP_RECV_CMDID = 0x000d
        const val WMI_FLUSH_RECV_CMDID = 0x000e
        const val WMI_SET_MODE_CMDID = 0x000f
        const val WMI_NODE_CREATE_CMDID = 0x0010
        const val WMI_VAP_CREATE_CMDID = 0x0013
        const val WMI_REG_READ_CMDID = 0x0014
        const val WMI_REG_WRITE_CMDID = 0x0015
        const val WMI_TARGET_IC_UPDATE_CMDID = 0x0018
        const val WMI_REG_RMW_CMDID = 0x0020
        const val HTC_M_MONITOR = 8
        const val WMI_EVENT_BIT = 0x1000
        const val MAX_CMD_NUMBER = 62
        const val MAX_RMW_CMD_NUMBER = 15
        const val REG_TIMEOUT_MS = 400
        const val WMI_CMD_TIMEOUT_MS = 2000

        // struct ath9k_htc_target_cap: be32 ampdu_limit, u8 ampdu_subframes, u8 enable_coex,
        // u8 tx_chainmask, u8 pad — matches wifit3 WMI.update_cap_target's ">IBBBB" pack.
        fun capTargetPayload(txChainmask: Int, enableCoex: Int = 0): ByteArray =
            byteArrayOf(0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
                enableCoex.toByte(), txChainmask.toByte(), 0)
    }

    init {
        t.htcRxMsg = { msg -> Ar9271Htc.rxMsg(msg, ctrlEpid) { body -> ctrlRx(body) } }
    }

    private fun be16(v: Int) = byteArrayOf(((v ushr 8) and 0xFF).toByte(), (v and 0xFF).toByte())
    private fun be32(v: Int) = byteArrayOf(((v ushr 24) and 0xFF).toByte(), ((v ushr 16) and 0xFF).toByte(), ((v ushr 8) and 0xFF).toByte(), (v and 0xFF).toByte())

    fun cmd(commandId: Int, payload: ByteArray, timeoutMs: Int = WMI_CMD_TIMEOUT_MS): ByteArray {
        synchronized(commandLock) {
            txSeqId = (txSeqId + 1) and 0xFFFF
            val hdr = be16(commandId) + be16(txSeqId)
            synchronized(wmiLock) {
                cmdDone = false
                lastSeqId = txSeqId
            }
            t.regOut(Ar9271Htc.frame(ctrlEpid, hdr + payload))
            if (!waitForCompletion(timeoutMs)) {
                synchronized(wmiLock) { lastSeqId = 0 }
                if (t.removed) throw UsbGoneException()
                throw UsbTimeoutException("WMI command timeout")
            }
            synchronized(wmiLock) { return cmdRspBuf }
        }
    }

    fun ctrlRx(body: ByteArray) {
        if (body.size < 4) return
        val cmdId = (body.u8(0) shl 8) or body.u8(1)
        val seq = (body.u8(2) shl 8) or body.u8(3)
        if ((cmdId and WMI_EVENT_BIT) != 0) {
            eventTasklet?.invoke(cmdId, body.copyOfRange(4, body.size))
            return
        }
        synchronized(wmiLock) {
            if (seq != lastSeqId) return
            cmdRspBuf = body.copyOfRange(4, body.size)
            cmdDone = true
            wmiLock.notifyAll()
        }
    }

    private fun waitForCompletion(timeoutMs: Int): Boolean {
        if (t.regInThreadOrNull() != null) {
            val deadline = System.currentTimeMillis() + timeoutMs
            synchronized(wmiLock) {
                while (!cmdDone) {
                    val remaining = deadline - System.currentTimeMillis()
                    if (remaining <= 0) return false
                    try { wmiLock.wait(remaining) } catch (_: InterruptedException) { return false }
                }
                return true
            }
        }
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            synchronized(wmiLock) { if (cmdDone) return true }
            val remaining = (deadline - System.currentTimeMillis()).toInt()
            if (remaining <= 0) return false
            try {
                val frame = t.regIn(remaining)
                Ar9271Htc.rxMsg(frame, ctrlEpid) { body -> ctrlRx(body) }
            } catch (e: UsbTimeoutException) {
                continue
            }
        }
    }

    fun cmdOrNone(commandId: Int, payload: ByteArray, timeoutMs: Int = WMI_CMD_TIMEOUT_MS): ByteArray? {
        return try {
            cmd(commandId, payload, timeoutMs)
        } catch (e: UsbTimeoutException) {
            null
        } catch (e: UsbGoneException) {
            throw e
        } catch (e: java.io.IOException) {
            if (t.removed) throw UsbGoneException()
            null
        }
    }

    private fun u32be(b: ByteArray, off: Int): Int {
        val v = ((b.u8(off).toLong() shl 24) or (b.u8(off + 1).toLong() shl 16) or (b.u8(off + 2).toLong() shl 8) or b.u8(off + 3).toLong())
        return v.toInt()
    }

    fun regRead(addr: Int): Int {
        val rsp = cmdOrNone(WMI_REG_READ_CMDID, be32(addr), REG_TIMEOUT_MS) ?: return -1
        if (rsp.size < 4) {
            val padded = ByteArray(4)
            rsp.copyInto(padded, 0, 0, minOf(4, rsp.size))
            return u32be(padded, 0)
        }
        return u32be(rsp, 0)
    }

    fun multiRegRead(addrs: List<Int>): IntArray {
        var payload = ByteArray(0)
        for (a in addrs) payload += be32(a)
        val rsp = cmdOrNone(WMI_REG_READ_CMDID, payload, REG_TIMEOUT_MS)
        if (rsp == null) return IntArray(addrs.size) { -1 }
        val out = IntArray(addrs.size) { -1 }
        for (i in addrs.indices) {
            val off = i * 4
            if (off + 4 <= rsp.size) out[i] = u32be(rsp, off)
        }
        return out
    }

    fun regWrite(addr: Int, value: Int) {
        if (mwriteEnabled > 0) {
            mwrite.add(intArrayOf(addr, value))
            if (mwrite.size == MAX_CMD_NUMBER) flushWrites()
        } else {
            cmdOrNone(WMI_REG_WRITE_CMDID, be32(addr) + be32(value), REG_TIMEOUT_MS)
        }
    }

    fun enableWriteBuffer() { mwriteEnabled++ }
    fun writeFlush() { mwriteEnabled--; if (mwrite.isNotEmpty()) flushWrites() }

    private fun flushWrites() {
        if (mwrite.isEmpty()) return
        var payload = ByteArray(0)
        for (p in mwrite) payload += be32(p[0]) + be32(p[1])
        mwrite.clear()
        cmdOrNone(WMI_REG_WRITE_CMDID, payload, REG_TIMEOUT_MS)
    }

    fun regRmw(addr: Int, setBits: Int, clrBits: Int) {
        if (mrmwEnabled > 0) {
            mrmw.add(intArrayOf(addr, setBits, clrBits))
            if (mrmw.size == MAX_RMW_CMD_NUMBER) flushRmw()
        } else {
            cmdOrNone(WMI_REG_RMW_CMDID, be32(addr) + be32(setBits) + be32(clrBits), REG_TIMEOUT_MS)
        }
    }

    fun enableRmwBuffer() { mrmwEnabled++ }
    fun rmwFlush() { mrmwEnabled--; if (mrmw.isNotEmpty()) flushRmw() }

    private fun flushRmw() {
        if (mrmw.isEmpty()) return
        var payload = ByteArray(0)
        for (p in mrmw) payload += be32(p[0]) + be32(p[1]) + be32(p[2])
        mrmw.clear()
        cmdOrNone(WMI_REG_RMW_CMDID, payload, REG_TIMEOUT_MS)
    }

    fun vapCreate(index: Int, opmode: Int, macaddr: ByteArray, athCap: Int = 0, rtsthreshold: Int = 0) {
        val hvif = ByteArray(12)
        hvif[0] = index.toByte(); hvif[1] = opmode.toByte()
        macaddr.copyInto(hvif, 2, 0, minOf(6, macaddr.size))
        hvif[8] = athCap.toByte()
        hvif[9] = ((rtsthreshold ushr 8) and 0xFF).toByte(); hvif[10] = (rtsthreshold and 0xFF).toByte()
        cmd(WMI_VAP_CREATE_CMDID, hvif)
    }

    fun nodeCreate(macaddr: ByteArray, bssid: ByteArray, staIndex: Int, vifIndex: Int, isVifSta: Int, maxampdu: Int, flags: Int = 0, htcap: Int = 0) {
        val tsta = ByteArray(22)
        macaddr.copyInto(tsta, 0, 0, minOf(6, macaddr.size))
        bssid.copyInto(tsta, 6, 0, minOf(6, bssid.size))
        tsta[12] = staIndex.toByte(); tsta[13] = vifIndex.toByte(); tsta[14] = isVifSta.toByte()
        tsta[15] = ((flags ushr 8) and 0xFF).toByte(); tsta[16] = (flags and 0xFF).toByte()
        tsta[17] = ((htcap ushr 8) and 0xFF).toByte(); tsta[18] = (htcap and 0xFF).toByte()
        tsta[19] = ((maxampdu ushr 8) and 0xFF).toByte(); tsta[20] = (maxampdu and 0xFF).toByte()
        cmd(WMI_NODE_CREATE_CMDID, tsta)
    }

    fun updateCapTarget(txChainmask: Int, enableCoex: Int = 0) {
        cmd(WMI_TARGET_IC_UPDATE_CMDID, capTargetPayload(txChainmask, enableCoex))
    }

    fun getFwVersion(): Pair<Int, Int> {
        val rsp = cmd(WMI_GET_FW_VERSION_CMDID, ByteArray(0))
        val padded = ByteArray(4)
        rsp.copyInto(padded, 0, 0, minOf(4, rsp.size))
        return Pair((padded.u8(0) shl 8) or padded.u8(1), (padded.u8(2) shl 8) or padded.u8(3))
    }
}
