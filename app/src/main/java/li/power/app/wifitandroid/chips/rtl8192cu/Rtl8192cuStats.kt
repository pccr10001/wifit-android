package li.power.app.wifitandroid.chips.rtl8192cu

/** rtlwifi stats.c: RX power/EVM percentages and the per-BSSID signal smoothing. */

fun rtlQueryRxpwrpercentage(antpower: Int): Int {
    if (antpower <= -100 || antpower >= 20) return 0
    if (antpower >= 0) return 100
    return 100 + antpower
}

fun rtlEvmDbToPercentage(value: Int): Int {
    var retVal = (-value).coerceIn(0, 33) * 3
    if (retVal == 99) retVal = 100
    return retVal
}

fun rtlTranslateTodbm(signalStrengthIndex: Int): Int {
    var signalPower = (signalStrengthIndex + 1) shr 1
    signalPower -= 95
    return signalPower
}

fun rtlSignalScaleMapping(currsig: Int): Int {
    if (currsig in 61..100) return 90 + (currsig - 60) / 4
    if (currsig in 41..60) return 78 + (currsig - 40) / 2
    if (currsig in 31..40) return 66 + (currsig - 30)
    if (currsig in 21..30) return 54 + (currsig - 20)
    if (currsig in 5..20) return 42 + ((currsig - 5) * 2) / 3
    if (currsig == 4) return 36
    if (currsig == 3) return 27
    if (currsig == 2) return 18
    if (currsig == 1) return 9
    return currsig
}

/** C integer division: truncates toward zero (Kotlin `/` matches). */
private fun cDiv(numerator: Int, denominator: Int): Int = numerator / denominator

/** stats.c:69. */
fun rtlProcessUiRssi(priv: Rtl8192cuPriv, pstatus: Rtl8192cuStats) {
    val stats = priv.stats
    val rtlphy = priv.phy
    if (!pstatus.packetToself && !pstatus.packetBeacon) return
    stats.pwdbAllCnt += pstatus.rxPwdbAll
    stats.rssiCalculateCnt += 1
    val uiRssi = stats.uiRssi
    val totalNum = uiRssi.totalNum
    uiRssi.totalNum += 1
    if (totalNum >= PHY_RSSI_SLID_WIN_MAX) {
        uiRssi.totalNum = PHY_RSSI_SLID_WIN_MAX
        val lastRssi = uiRssi.elements[uiRssi.index]
        uiRssi.totalVal -= lastRssi
    }
    uiRssi.totalVal += pstatus.signalstrength
    uiRssi.elements[uiRssi.index] = pstatus.signalstrength
    uiRssi.index += 1
    if (uiRssi.index >= PHY_RSSI_SLID_WIN_MAX) uiRssi.index = 0
    val tmpval = uiRssi.totalVal / uiRssi.totalNum
    stats.signalStrength = rtlTranslateTodbm(tmpval and 0xFF)
    pstatus.rssi = stats.signalStrength
    if (pstatus.isCck) return
    for (rfpath in RF90_PATH_A until rtlphy.numTotalRfpath) {
        if (stats.rxRssiPercentage[rfpath] == 0) {
            stats.rxRssiPercentage[rfpath] = pstatus.rxMimoSignalstrength[rfpath]
        }
        if (pstatus.rxMimoSignalstrength[rfpath] > stats.rxRssiPercentage[rfpath]) {
            stats.rxRssiPercentage[rfpath] =
                (stats.rxRssiPercentage[rfpath] * (RX_SMOOTH_FACTOR - 1) +
                    pstatus.rxMimoSignalstrength[rfpath]) / RX_SMOOTH_FACTOR
            stats.rxRssiPercentage[rfpath] = (stats.rxRssiPercentage[rfpath] + 1) and 0xFF
        } else {
            stats.rxRssiPercentage[rfpath] =
                (stats.rxRssiPercentage[rfpath] * (RX_SMOOTH_FACTOR - 1) +
                    pstatus.rxMimoSignalstrength[rfpath]) / RX_SMOOTH_FACTOR
        }
        stats.rxSnrDb[rfpath] = pstatus.rxSnr[rfpath]
        stats.rxEvmDbm[rfpath] = pstatus.rxMimoEvmDbm[rfpath]
        stats.rxCfoShort[rfpath] = pstatus.cfoShort[rfpath]
        stats.rxCfoTail[rfpath] = pstatus.cfoTail[rfpath]
    }
}

/** stats.c:135. */
fun rtlUpdateRxsignalstatistics(priv: Rtl8192cuPriv, pstatus: Rtl8192cuStats) {
    val stats = priv.stats
    var weighting = 0
    if (stats.recvSignalPower == 0) {
        stats.recvSignalPower = pstatus.recvsignalpower
    }
    if (pstatus.recvsignalpower > stats.recvSignalPower) {
        weighting = 5
    } else if (pstatus.recvsignalpower < stats.recvSignalPower) {
        weighting = -5
    }
    stats.recvSignalPower = cDiv(stats.recvSignalPower * 5 + pstatus.recvsignalpower + weighting, 6)
}

/** stats.c:151. rtl_find_sta finds no station: this port keeps no station table. */
fun rtlProcessPwdb(priv: Rtl8192cuPriv, pstatus: Rtl8192cuStats) {
    var undecSmPwdb = priv.dm.undecSmPwdb
    if (undecSmPwdb < 0) {
        undecSmPwdb = pstatus.rxPwdbAll
    }
    if (pstatus.rxPwdbAll > undecSmPwdb) {
        undecSmPwdb = (undecSmPwdb * (RX_SMOOTH_FACTOR - 1) + pstatus.rxPwdbAll) / RX_SMOOTH_FACTOR
        undecSmPwdb += 1
    } else {
        undecSmPwdb = (undecSmPwdb * (RX_SMOOTH_FACTOR - 1) + pstatus.rxPwdbAll) / RX_SMOOTH_FACTOR
    }
    priv.dm.undecSmPwdb = undecSmPwdb
    rtlUpdateRxsignalstatistics(priv, pstatus)
}

/** stats.c:193. */
fun rtlProcessUiLinkQuality(priv: Rtl8192cuPriv, pstatus: Rtl8192cuStats) {
    val stats = priv.stats
    if (pstatus.signalquality == 0) return
    val quality = stats.uiLinkQuality
    val totalNum = quality.totalNum
    quality.totalNum += 1
    if (totalNum >= PHY_LINKQUALITY_SLID_WIN_MAX) {
        quality.totalNum = PHY_LINKQUALITY_SLID_WIN_MAX
        val lastEvm = quality.elements[quality.index]
        quality.totalVal -= lastEvm
    }
    quality.totalVal += pstatus.signalquality
    quality.elements[quality.index] = pstatus.signalquality
    quality.index += 1
    if (quality.index >= PHY_LINKQUALITY_SLID_WIN_MAX) quality.index = 0
    val tmpval = quality.totalVal / quality.totalNum
    stats.signalQuality = tmpval
    stats.lastSigstrengthInpercent = tmpval
    for (nStream in 0 until 2) {
        if (pstatus.rxMimoSigQual[nStream] != -1) {
            if (stats.rxEvmPercentage[nStream] == 0) {
                stats.rxEvmPercentage[nStream] = pstatus.rxMimoSigQual[nStream] and 0xFF
            }
            stats.rxEvmPercentage[nStream] =
                ((stats.rxEvmPercentage[nStream] * (RX_SMOOTH_FACTOR - 1) +
                    pstatus.rxMimoSigQual[nStream]) / RX_SMOOTH_FACTOR) and 0xFF
        }
    }
}

/** stats.c:236. */
fun rtlProcessPhyinfo(priv: Rtl8192cuPriv, pstatus: Rtl8192cuStats) {
    if (!pstatus.packetMatchbssid) return
    rtlProcessUiRssi(priv, pstatus)
    rtlProcessPwdb(priv, pstatus)
    rtlProcessUiLinkQuality(priv, pstatus)
}
