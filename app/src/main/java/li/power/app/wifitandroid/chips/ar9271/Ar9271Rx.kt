package li.power.app.wifitandroid.chips.ar9271

import li.power.app.wifitandroid.dot11.*

import li.power.app.wifitandroid.chips.Ar9271Reg as R
import li.power.app.wifitandroid.chips.common.*

object Ar9271Rx {
    fun rxena(hw: AthHw) { hw.write(R.AR_CR, R.AR_CR_RXE) }

    fun getrxfilter(hw: AthHw): Int {
        var bits = hw.read(R.AR_RX_FILTER)
        val phybits = hw.read(R.AR_PHY_ERR)
        if ((phybits and R.AR_PHY_ERR_RADAR) != 0) bits = bits or R.ATH9K_RX_FILTER_PHYRADAR
        if ((phybits and (R.AR_PHY_ERR_OFDM_TIMING or R.AR_PHY_ERR_CCK_TIMING)) != 0) bits = bits or R.ATH9K_RX_FILTER_PHYERR
        return bits
    }

    fun setrxfilter(hw: AthHw, bits: Int) {
        hw.enableWriteBuffer()
        hw.write(R.AR_RX_FILTER, bits)
        var phybits = 0
        if ((bits and R.ATH9K_RX_FILTER_PHYRADAR) != 0) phybits = phybits or R.AR_PHY_ERR_RADAR
        if ((bits and R.ATH9K_RX_FILTER_PHYERR) != 0) phybits = phybits or R.AR_PHY_ERR_OFDM_TIMING or R.AR_PHY_ERR_CCK_TIMING
        hw.write(R.AR_PHY_ERR, phybits)
        if (phybits != 0) hw.rmw(R.AR_RXCFG, R.AR_RXCFG_ZLFDMA, 0)
        else hw.rmw(R.AR_RXCFG, 0, R.AR_RXCFG_ZLFDMA)
        hw.writeFlush()
    }

    fun setmcastfilter(hw: AthHw, filter0: Int, filter1: Int) {
        hw.write(R.AR_MCAST_FIL0, filter0)
        hw.write(R.AR_MCAST_FIL1, filter1)
    }

    fun calcrxfilter(hw: AthHw, flagsIn: Ar9271FilterFlags? = null, nvifsIn: Int? = null, confIsHtIn: Boolean? = null): Int {
        val flags = flagsIn ?: hw.rxfilterFlags ?: Ar9271FilterFlags()
        val nvifs = nvifsIn ?: hw.nvifs
        val confIsHt = confIsHtIn ?: hw.confIsHt
        val preserve = R.ATH9K_RX_FILTER_PHYERR or R.ATH9K_RX_FILTER_PHYRADAR
        var rfilt = (getrxfilter(hw) and preserve) or R.ATH9K_RX_FILTER_UCAST or R.ATH9K_RX_FILTER_BCAST or R.ATH9K_RX_FILTER_MCAST
        if (flags.probeReq) rfilt = rfilt or R.ATH9K_RX_FILTER_PROBEREQ
        if (hw.isMonitoring) rfilt = rfilt or R.ATH9K_RX_FILTER_PROM
        if (flags.control) rfilt = rfilt or R.ATH9K_RX_FILTER_CONTROL
        if (hw.opmode == R.IFTYPE_STATION && nvifs <= 1 && !flags.bcnPrbrespPromisc) rfilt = rfilt or R.ATH9K_RX_FILTER_MYBEACON
        else rfilt = rfilt or R.ATH9K_RX_FILTER_BEACON
        if (confIsHt) rfilt = rfilt or R.ATH9K_RX_FILTER_COMP_BAR or R.ATH9K_RX_FILTER_UNCOMP_BA_BAR
        if (flags.pspoll) rfilt = rfilt or R.ATH9K_RX_FILTER_PSPOLL
        if (nvifs > 1 || flags.otherBss || flags.mcastAction) rfilt = rfilt or R.ATH9K_RX_FILTER_MCAST_BCAST_ALL
        return rfilt
    }

    fun configureFilter(hw: AthHw, flags: Ar9271FilterFlags) {
        hw.rxfilterFlags = flags
        setrxfilter(hw, calcrxfilter(hw))
    }

    fun opmodeInit(hw: AthHw) {
        setrxfilter(hw, calcrxfilter(hw))
        setmcastfilter(hw, -1, -1)
    }

    fun startpcureceive(hw: AthHw, isScanning: Boolean = false) {
        Ar9271Ani.enableMibCounters(hw)
        Ar9271Ani.aniReset(hw, isScanning)
        hw.rmw(R.AR_DIAG_SW, 0, R.AR_DIAG_RX_DIS or R.AR_DIAG_RX_ABORT)
    }

    fun hostRxInit(hw: AthHw) {
        rxena(hw)
        opmodeInit(hw)
        startpcureceive(hw)
    }
}

object Ar9271RxDecode {
    const val HIF_RX_STREAM_TAG = 0x4E00
    private const val HTC_FRAME_HDR_LEN = 8
    private const val RX_STATUS_LEN = 40
    private const val FCS_LEN = 4
    private const val RXERR_CRC = 0x01
    private const val RXERR_PHY = 0x02
    private const val RXERR_FIFO = 0x04
    private const val RXERR_CORRUPT_DESC = 0x40
    private const val DROP_STATUS = RXERR_CRC or RXERR_PHY or RXERR_FIFO or RXERR_CORRUPT_DESC
    private const val DEFAULT_NF_DBM = -95

    fun iterFrames(buf: ByteArray): List<Pair<ByteArray, Int>> {
        val out = ArrayList<Pair<ByteArray, Int>>()
        var i = 0
        val n = buf.size
        while (i + 4 <= n) {
            val pktLen = u16le(buf, i)
            val tag = u16le(buf, i + 2)
            if (tag != HIF_RX_STREAM_TAG) break
            val start = i + 4
            val end = start + pktLen
            if (end > n) break
            val body = buf.copyOfRange(start, end)
            i = end + ((4 - (pktLen and 3)) and 3)
            if (pktLen < HTC_FRAME_HDR_LEN + RX_STATUS_LEN) continue
            val rxs = body.copyOfRange(HTC_FRAME_HDR_LEN, HTC_FRAME_HDR_LEN + RX_STATUS_LEN)
            val dot11 = body.copyOfRange(HTC_FRAME_HDR_LEN + RX_STATUS_LEN, body.size)
            val datalen = ((rxs.u8(8) shl 8) or rxs.u8(9))
            val status = rxs.u8(10)
            val keyix = rxs.u8(19)
            val rssi = rxs[12].toInt() // signed byte
            if ((status and DROP_STATUS) != 0) continue
            if (datalen != dot11.size || datalen < 10) continue
            if (keyix >= 128 && keyix != 0xFF) continue
            val signal = if (rssi in 1..127) DEFAULT_NF_DBM + rssi else DEFAULT_NF_DBM
            if (datalen - FCS_LEN < 0) continue
            out.add(Pair(dot11.copyOfRange(0, datalen - FCS_LEN), signal))
        }
        return out
    }
}
