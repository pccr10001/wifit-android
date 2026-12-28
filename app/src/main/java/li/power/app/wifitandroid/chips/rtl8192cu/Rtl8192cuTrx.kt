package li.power.app.wifitandroid.chips.rtl8192cu

/**
 * rtlwifi rtl8192cu/trx.c: USB endpoint mapping, the RX descriptor parse, and the TX
 * descriptor fill/checksum.
 */

/** rtl8192cu/trx.c:17, test-chip endpoint config. */
private fun configvertoutep(priv: Rtl8192cuPriv): Int {
    val rtlusb = priv.usb
    var epNums = 0
    rtlusb.outQueueSel = 0
    var epCfg = priv.io.read8(REG_TEST_SIE_OPTIONAL)
    epCfg = (epCfg and USB_TEST_EP_MASK) ushr USB_TEST_EP_SHIFT
    if (epCfg == 0 || epCfg == 3) {
        rtlusb.outQueueSel = TX_SELE_HQ or TX_SELE_LQ
        epNums = 2
    } else if (epCfg == 1 || epCfg == 2) {
        val txqsele = priv.io.read8(REG_TEST_USB_TXQS)
        if ((txqsele and 0x0F) != 0) {
            rtlusb.outQueueSel = TX_SELE_HQ
        } else if ((txqsele and 0xF0) != 0) {
            rtlusb.outQueueSel = TX_SELE_LQ
        }
        epNums = 1
    }
    return if (rtlusb.outEpNums == epNums) 0 else -22
}

/** rtl8192cu/trx.c:50, normal-chip endpoint config. */
private fun configvernoutep(priv: Rtl8192cuPriv): Int {
    val rtlusb = priv.usb
    var epNums = 0
    rtlusb.outQueueSel = 0
    var epCfg = priv.io.read8(REG_NORMAL_SIE_EP + 1)
    if ((epCfg and USB_NORMAL_SIE_EP_MASK) != 0) {
        rtlusb.outQueueSel = rtlusb.outQueueSel or TX_SELE_HQ
        epNums += 1
    }
    if (((epCfg ushr USB_NORMAL_SIE_EP_SHIFT) and USB_NORMAL_SIE_EP_MASK) != 0) {
        rtlusb.outQueueSel = rtlusb.outQueueSel or TX_SELE_NQ
        epNums += 1
    }
    epCfg = priv.io.read8(REG_NORMAL_SIE_EP + 2)
    if ((epCfg and USB_NORMAL_SIE_EP_MASK) != 0) {
        rtlusb.outQueueSel = rtlusb.outQueueSel or TX_SELE_LQ
        epNums += 1
    }
    return if (rtlusb.outEpNums == epNums) 0 else -22
}

/** rtl8192cu/trx.c:79. */
private fun twooutepmapping(rtlusb: Rtl8192cuUsb, isChip8: Boolean, bwificfg: Boolean) {
    val epMap = rtlusb.epMapping
    if (bwificfg) {
        epMap[RTL_TXQ_BE] = rtlusb.outEps[0]
        epMap[RTL_TXQ_BK] = rtlusb.outEps[1]
        epMap[RTL_TXQ_VI] = rtlusb.outEps[1]
        epMap[RTL_TXQ_VO] = rtlusb.outEps[0]
        epMap[RTL_TXQ_MGT] = rtlusb.outEps[0]
        epMap[RTL_TXQ_BCN] = rtlusb.outEps[0]
        epMap[RTL_TXQ_HI] = rtlusb.outEps[0]
    } else {
        epMap[RTL_TXQ_BE] = rtlusb.outEps[1]
        epMap[RTL_TXQ_BK] = rtlusb.outEps[1]
        epMap[RTL_TXQ_VI] = rtlusb.outEps[0]
        epMap[RTL_TXQ_VO] = rtlusb.outEps[0]
        epMap[RTL_TXQ_MGT] = rtlusb.outEps[0]
        epMap[RTL_TXQ_BCN] = rtlusb.outEps[0]
        epMap[RTL_TXQ_HI] = rtlusb.outEps[0]
    }
}

/** rtl8192cu/trx.c:109. */
private fun threeoutepmapping(rtlusb: Rtl8192cuUsb, bwificfg: Boolean) {
    val epMap = rtlusb.epMapping
    if (bwificfg) {
        epMap[RTL_TXQ_BE] = rtlusb.outEps[2]
        epMap[RTL_TXQ_BK] = rtlusb.outEps[1]
        epMap[RTL_TXQ_VI] = rtlusb.outEps[1]
        epMap[RTL_TXQ_VO] = rtlusb.outEps[0]
        epMap[RTL_TXQ_MGT] = rtlusb.outEps[0]
        epMap[RTL_TXQ_BCN] = rtlusb.outEps[0]
        epMap[RTL_TXQ_HI] = rtlusb.outEps[0]
    } else {
        epMap[RTL_TXQ_BE] = rtlusb.outEps[2]
        epMap[RTL_TXQ_BK] = rtlusb.outEps[2]
        epMap[RTL_TXQ_VI] = rtlusb.outEps[1]
        epMap[RTL_TXQ_VO] = rtlusb.outEps[0]
        epMap[RTL_TXQ_MGT] = rtlusb.outEps[0]
        epMap[RTL_TXQ_BCN] = rtlusb.outEps[0]
        epMap[RTL_TXQ_HI] = rtlusb.outEps[0]
    }
}

/** rtl8192cu/trx.c:139. */
private fun oneoutepmapping(rtlusb: Rtl8192cuUsb) {
    for (queue in intArrayOf(
        RTL_TXQ_BE, RTL_TXQ_BK, RTL_TXQ_VI, RTL_TXQ_VO,
        RTL_TXQ_MGT, RTL_TXQ_BCN, RTL_TXQ_HI
    )) {
        rtlusb.epMapping[queue] = rtlusb.outEps[0]
    }
}

/** rtl8192cu/trx.c:153. The 3-EP case passes ischipn as bwificfg, as the source does. */
private fun outEpMapping(priv: Rtl8192cuPriv): Int {
    val rtlusb = priv.usb
    val bwificfg = false
    val ischipn = isNormalChip(priv.rtlhal.version)
    when (rtlusb.outEpNums) {
        2 -> twooutepmapping(rtlusb, ischipn, bwificfg)
        3 -> {
            if (!ischipn) return -22
            threeoutepmapping(rtlusb, ischipn)
        }
        1 -> oneoutepmapping(rtlusb)
        else -> return -22
    }
    return 0
}

/** rtl8192cu/trx.c:188. */
fun rtl8192cuEndpointMapping(priv: Rtl8192cuPriv): Int {
    val error = if (isNormalChip(priv.rtlhal.version)) {
        configvernoutep(priv)
    } else {
        configvertoutep(priv)
    }
    if (error != 0) return error
    return outEpMapping(priv)
}

/** trx.c:206, except beacons go on MGT: an injected beacon on the beacon queue never airs. */
fun rtl8192cuMqToHwq(fc: Int, mac80211QueueIndex: Int): Int {
    if (ieee80211IsMgmt(fc)) return RTL_TXQ_MGT
    return when (mac80211QueueIndex) {
        0 -> RTL_TXQ_VO
        1 -> RTL_TXQ_VI
        2 -> RTL_TXQ_BE
        3 -> RTL_TXQ_BK
        else -> RTL_TXQ_BE
    }
}

/** trx.c:241, except beacons go on MGNT, as in rtl8192cu_mq_to_hwq. */
private fun rtl8192cuMqToDescq(fc: Int, mac80211QueueIndex: Int): Int {
    if (ieee80211IsMgmt(fc)) return QSLT_MGNT
    return when (mac80211QueueIndex) {
        0 -> QSLT_VO
        1 -> QSLT_VI
        3 -> QSLT_BK
        else -> QSLT_BE
    }
}

private fun le32GetBits(desc: ByteArray, word: Int, mask: Int): Int {
    val value = u32LeAt(desc, word * 4)
    val shift = Integer.numberOfTrailingZeros(mask)
    return (value and mask) ushr shift
}

fun getRxDescPktLen(pdesc: ByteArray): Int = le32GetBits(pdesc, 0, GENMASK(13, 0))

fun getRxDescCrc32(pdesc: ByteArray): Int = le32GetBits(pdesc, 0, BIT(14))

fun getRxDescIcv(pdesc: ByteArray): Int = le32GetBits(pdesc, 0, BIT(15))

fun getRxDescDrvinfoSize(pdesc: ByteArray): Int = le32GetBits(pdesc, 0, GENMASK(19, 16))

fun getRxDescShift(pdesc: ByteArray): Int = le32GetBits(pdesc, 0, GENMASK(25, 24))

fun getRxDescPhyStatus(pdesc: ByteArray): Int = le32GetBits(pdesc, 0, BIT(26))

fun getRxDescSwdec(pdesc: ByteArray): Int = le32GetBits(pdesc, 0, BIT(27))

fun getRxDescPaggr(pdesc: ByteArray): Int = le32GetBits(pdesc, 1, BIT(14))

fun getRxDescFaggr(pdesc: ByteArray): Int = le32GetBits(pdesc, 1, BIT(15))

fun getRxDescRxMcs(pdesc: ByteArray): Int = le32GetBits(pdesc, 3, GENMASK(5, 0))

fun getRxDescRxHt(pdesc: ByteArray): Int = le32GetBits(pdesc, 3, BIT(6))

fun getRxDescSplcp(pdesc: ByteArray): Int = le32GetBits(pdesc, 3, BIT(8))

fun getRxDescBw(pdesc: ByteArray): Int = le32GetBits(pdesc, 3, BIT(9))

fun getRxDescTsfl(pdesc: ByteArray): Int = le32GetBits(pdesc, 5, MASKDWORD)

/** trx.c:289. `skb` starts after the RX descriptor (usb.c pulls RTL_RX_DESC_SIZE first). */
fun rtl92cuRxQueryDesc(
    priv: Rtl8192cuPriv,
    stats: Rtl8192cuStats,
    rxStatus: Ieee80211RxStatus,
    pdesc: ByteArray,
    skb: ByteArray
): Boolean {
    val phystatus = getRxDescPhyStatus(pdesc)
    stats.length = getRxDescPktLen(pdesc)
    stats.rxDrvinfoSize = getRxDescDrvinfoSize(pdesc) * RX_DRV_INFO_SIZE_UNIT
    stats.rxBufshift = getRxDescShift(pdesc) and 0x03
    stats.icv = getRxDescIcv(pdesc)
    stats.crc = getRxDescCrc32(pdesc)
    stats.hwerror = stats.crc or stats.icv
    stats.decrypted = getRxDescSwdec(pdesc) == 0
    stats.rate = getRxDescRxMcs(pdesc)
    stats.shortpreamble = getRxDescSplcp(pdesc)
    stats.isampdu = getRxDescPaggr(pdesc) == 1
    stats.isfirstAmpdu = getRxDescPaggr(pdesc) == 1 && getRxDescFaggr(pdesc) == 1
    stats.timestampLow = getRxDescTsfl(pdesc)
    stats.rxIs40mhzpacket = getRxDescBw(pdesc) != 0
    stats.isHt = getRxDescRxHt(pdesc) != 0
    rxStatus.freq = priv.confCenterFreq
    if (getRxDescCrc32(pdesc) != 0) {
        rxStatus.failedFcsCrc = true
    }
    if (getRxDescSwdec(pdesc) == 0) {
        rxStatus.decrypted = true
    }
    if (getRxDescBw(pdesc) != 0) {
        rxStatus.bw = RATE_INFO_BW_40
    }
    if (getRxDescRxHt(pdesc) != 0) {
        rxStatus.encoding = RX_ENC_HT
    }
    if (stats.decrypted) {
        rxStatus.decrypted = true
    }
    rxStatus.rateIdx = rtlwifiRateMapping(stats.isHt, stats.rate)
    rxStatus.mactime = getRxDescTsfl(pdesc)
    if (phystatus != 0) {
        val frameOff = stats.rxDrvinfoSize + stats.rxBufshift
        // Short control frames (e.g. ACK) may carry only the header + FCS; skip PHY parsing.
        if (skb.size >= frameOff + 22) {
            val pDrvinfo = byteSliceFrom(skb, stats.rxBufshift)
            rtl92cTranslateRxSignalStuff(priv, skb, stats, getRxDescRxMcs(pdesc), pDrvinfo)
        }
    }
    rxStatus.signal = stats.recvsignalpower + 10
    return true
}

private fun le32pReplaceBits(desc: ByteArray, word: Int, value: Int, mask: Int) {
    val offset = word * 4
    val current = u32LeAt(desc, offset)
    val shift = Integer.numberOfTrailingZeros(mask)
    val merged = (current and mask.inv()) or ((value shl shift) and mask)
    putU32Le(desc, offset, merged)
}

fun setTxDescPktSize(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 0, value, GENMASK(15, 0))
fun setTxDescOffset(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 0, value, GENMASK(23, 16))
fun setTxDescBmc(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 0, value, BIT(24))
fun setTxDescHtc(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 0, value, BIT(25))
fun setTxDescLastSeg(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 0, value, BIT(26))
fun setTxDescFirstSeg(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 0, value, BIT(27))
fun setTxDescLinip(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 0, value, BIT(28))
fun setTxDescOwn(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 0, value, BIT(31))
fun setTxDescMacid(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 1, value, GENMASK(4, 0))
fun setTxDescAggEnable(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 1, value, BIT(5))
fun setTxDescAggBreak(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 1, value, BIT(6))
fun setTxDescRdgEnable(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 1, value, BIT(7))
fun setTxDescQueueSel(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 1, value, GENMASK(12, 8))
fun setTxDescRateId(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 1, value, GENMASK(19, 16))
fun setTxDescSecType(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 1, value, GENMASK(23, 22))
fun setTxDescPktOffset(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 1, value, GENMASK(30, 26))
fun setTxDescMoreFrag(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 2, value, BIT(17))
fun setTxDescSeq(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 3, value, GENMASK(27, 16))
fun setTxDescPktId(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 3, value, GENMASK(31, 28))
fun setTxDescRtsRate(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 4, value, GENMASK(4, 0))
fun setTxDescHwseqEn(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 4, value, BIT(7))
fun setTxDescUseRate(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 4, value, BIT(8))
fun setTxDescDisableFb(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 4, value, BIT(10))
fun setTxDescCts2self(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 4, value, BIT(11))
fun setTxDescRtsEnable(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 4, value, BIT(12))
fun setTxDescHwRtsEnable(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 4, value, BIT(13))
fun setTxDescDataSc(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 4, value, GENMASK(21, 20))
fun setTxDescDataBw(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 4, value, BIT(25))
fun setTxDescRtsShort(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 4, value, BIT(26))
fun setTxDescRtsBw(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 4, value, BIT(27))
fun setTxDescRtsSc(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 4, value, GENMASK(29, 28))
fun setTxDescRtsStbc(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 4, value, GENMASK(31, 30))
fun setTxDescTxRate(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 5, value, GENMASK(5, 0))
fun setTxDescDataShortgi(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 5, value, BIT(6))
fun setTxDescDataRateFbLimit(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 5, value, GENMASK(12, 8))
fun setTxDescRtsRateFbLimit(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 5, value, GENMASK(16, 13))
fun setTxDescTxDescChecksum(txdesc: ByteArray, value: Int) = le32pReplaceBits(txdesc, 7, value, GENMASK(15, 0))

/** trx.c:451. */
private fun rtlFillUsbTxDesc(txdesc: ByteArray) {
    setTxDescOwn(txdesc, 1)
    setTxDescLastSeg(txdesc, 1)
    setTxDescFirstSeg(txdesc, 1)
}

/** trx.c:461: XOR of the first 16 little-endian u16s, with the checksum field cleared first. */
fun rtlTxDescChecksum(txdesc: ByteArray) {
    setTxDescTxDescChecksum(txdesc, 0)
    var checksum = 0
    for (index in 0 until 16) {
        checksum = checksum xor u16LeAt(txdesc, index * 2)
    }
    setTxDescTxDescChecksum(txdesc, checksum and 0xFFFF)
}

/**
 * trx.c:474 with no STA, so A-MPDU aggregation stays off (agg_state RTL_AGG_STOP), and no
 * hw_key (sec_type 0). Returns the skb after skb_push: descriptor, then the frame.
 */
fun rtl92cuTxFillDesc(
    priv: Rtl8192cuPriv,
    skb: ByteArray,
    info: Ieee80211TxInfo,
    tcbDesc: Rtl8192cuTcbDesc
): ByteArray {
    val mac = priv.mac80211
    val ppsc = priv.psc
    val hdr = skb
    val fc = u16LeAt(hdr, 0)
    val rateFlag = info.rateFlags
    val pktlen = skb.size
    val fwQsel = rtl8192cuMqToDescq(fc, info.queueMapping)
    val seqNumber = (u16LeAt(hdr, 22) and IEEE80211_SCTL_SEQ) ushr 4
    rtlGetTcbDesc(priv, info, hdr, tcbDesc)
    val txdesc = ByteArray(RTL_TX_HEADER_SIZE)
    setTxDescPktSize(txdesc, pktlen)
    setTxDescLinip(txdesc, 0)
    setTxDescPktOffset(txdesc, RTL_DUMMY_OFFSET)
    setTxDescOffset(txdesc, RTL_TX_HEADER_SIZE)
    setTxDescTxRate(txdesc, tcbDesc.hwRate)
    if (tcbDesc.useShortgi || tcbDesc.useShortpreamble) {
        setTxDescDataShortgi(txdesc, 1)
    }
    setTxDescAggBreak(txdesc, 1)
    setTxDescSeq(txdesc, seqNumber)
    setTxDescRtsEnable(txdesc, if (tcbDesc.rtsEnable && !tcbDesc.ctsEnable) 1 else 0)
    setTxDescHwRtsEnable(txdesc, if (tcbDesc.rtsEnable || tcbDesc.ctsEnable) 1 else 0)
    setTxDescCts2self(txdesc, if (tcbDesc.ctsEnable) 1 else 0)
    setTxDescRtsStbc(txdesc, if (tcbDesc.rtsStbc) 1 else 0)
    setTxDescRtsRate(txdesc, tcbDesc.rtsRate)
    setTxDescRtsBw(txdesc, 0)
    setTxDescRtsSc(txdesc, tcbDesc.rtsSc)
    if (tcbDesc.rtsRate <= DESC_RATE54M) {
        setTxDescRtsShort(txdesc, if (tcbDesc.rtsUseShortpreamble) 1 else 0)
    } else {
        setTxDescRtsShort(txdesc, if (tcbDesc.rtsUseShortgi) 1 else 0)
    }
    if (mac.bw40) {
        if ((rateFlag and IEEE80211_TX_RC_DUP_DATA) != 0) {
            setTxDescDataBw(txdesc, 1)
            setTxDescDataSc(txdesc, 3)
        } else if ((rateFlag and IEEE80211_TX_RC_40_MHZ_WIDTH) != 0) {
            setTxDescDataBw(txdesc, 1)
            setTxDescDataSc(txdesc, mac.cur40PrimeSc)
        } else {
            setTxDescDataBw(txdesc, 0)
            setTxDescDataSc(txdesc, 0)
        }
    } else {
        setTxDescDataBw(txdesc, 0)
        setTxDescDataSc(txdesc, 0)
    }
    setTxDescPktId(txdesc, 0)
    setTxDescQueueSel(txdesc, fwQsel)
    setTxDescDataRateFbLimit(txdesc, 0x1F)
    setTxDescRtsRateFbLimit(txdesc, 0xF)
    setTxDescDisableFb(txdesc, 0)
    setTxDescUseRate(txdesc, if (tcbDesc.useDriverRate) 1 else 0)
    if (ieee80211IsDataQos(fc) && mac.rdgEn) {
        setTxDescRdgEnable(txdesc, 1)
        setTxDescHtc(txdesc, 1)
    }
    if (priv.dm.useramask) {
        setTxDescRateId(txdesc, tcbDesc.ratrIndex)
        setTxDescMacid(txdesc, tcbDesc.macId)
    } else {
        setTxDescRateId(txdesc, 0xC + tcbDesc.ratrIndex)
        setTxDescMacid(txdesc, tcbDesc.ratrIndex)
    }
    if (!ieee80211IsDataQos(fc) && ppsc.leisurePs && ppsc.fwctrlLps) {
        setTxDescHwseqEn(txdesc, 1)
        setTxDescPktId(txdesc, 8)
    }
    if ((fc and IEEE80211_FCTL_MOREFRAGS) != 0) {
        setTxDescMoreFrag(txdesc, 1)
    }
    val da = ieee80211GetDA(hdr)
    if (isMulticastEtherAddr(da) || isBroadcastEtherAddr(da)) {
        setTxDescBmc(txdesc, 1)
    }
    rtlFillUsbTxDesc(txdesc)
    rtlTxDescChecksum(txdesc)
    return txdesc + skb
}
