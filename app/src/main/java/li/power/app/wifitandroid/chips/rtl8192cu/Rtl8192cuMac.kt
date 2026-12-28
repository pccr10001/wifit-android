package li.power.app.wifitandroid.chips.rtl8192cu

/**
 * rtlwifi rtl8192cu/mac.c: chip version, LLT table, MAC init helpers, and the rtl8192c RX
 * PHY-status translation (mac.c:570-735).
 */

fun chipBondingIdentifier(value: Int): Int = (value ushr 22) and 0x3

fun isNormalChip(version: Int): Boolean = (version and NORMAL_CHIP) != 0

fun is2T2R(version: Int): Boolean = (version and RF_TYPE_MASK) == CHIP_92C_BITMASK

/** fw_common.h:34; false for a 1T2R version (RF type bits 0b11). */
fun is92cSerial(version: Int): Boolean = is2T2R(version)

fun is92c1T2R(version: Int): Boolean = (version and CHIP_92C_1T2R) == CHIP_92C_1T2R

fun isVendorUmc(version: Int): Boolean = (version and CHIP_VENDOR_UMC) != 0

fun isVendorUmcACut(version: Int): Boolean = isVendorUmc(version) && (version and CUT_VERSION_MASK) == 0

fun is81xxcVendorUmcBCut(version: Int): Boolean =
    isVendorUmc(version) && (version and CUT_VERSION_MASK) == CHIP_VENDOR_UMC_B_CUT

/** rtl8192cu/mac.c:27. */
fun rtl92cReadChipVersion(priv: Rtl8192cuPriv) {
    val rtlhal = priv.rtlhal
    val rtlphy = priv.phy
    var value32 = priv.io.read32(REG_SYS_CFG)
    var chipVersion: Int
    if ((value32 and TRP_VAUX_EN) != 0) {
        chipVersion = if ((value32 and TYPE_ID) != 0) VERSION_TEST_CHIP_92C else VERSION_TEST_CHIP_88C
    } else {
        chipVersion = NORMAL_CHIP
        if ((value32 and TYPE_ID) != 0) chipVersion = chipVersion or CHIP_92C
        if ((value32 and VENDOR_ID) != 0) chipVersion = chipVersion or CHIP_VENDOR_UMC
        if (isVendorUmc(chipVersion) && (value32 and CHIP_VER_RTL_MASK) != 0) {
            chipVersion = chipVersion or CHIP_VENDOR_UMC_B_CUT
        }
        if (is92cSerial(chipVersion)) {
            value32 = priv.io.read32(REG_HPON_FSM)
            if (chipBondingIdentifier(value32) == CHIP_BONDING_92C_1T2R) {
                chipVersion = chipVersion or CHIP_92C_1T2R
            }
        }
    }
    rtlhal.version = chipVersion

    if (is92cSerial(rtlhal.version)) {
        rtlphy.rfType = if (is92c1T2R(rtlhal.version)) RF_1T2R else RF_2T2R
    } else {
        rtlphy.rfType = RF_1T1R
    }
    if (rtlphy.rfType == RF_1T1R) {
        priv.dm.rfpathRxenable[0] = true
    } else {
        priv.dm.rfpathRxenable[0] = true
        priv.dm.rfpathRxenable[1] = true
    }
}

/** rtl8192cu/mac.c:124. */
private fun rtl92cLltWrite(priv: Rtl8192cuPriv, address: Int, data: Int): Boolean {
    val io = priv.io
    var status = true
    var count = 0
    var value = lltInitAddr(address) or lltInitData(data) or lltOp(_LLT_WRITE_ACCESS)
    io.write32(REG_LLT_INIT, value)
    while (true) {
        value = io.read32(REG_LLT_INIT)
        if (lltOpValue(value) == _LLT_NO_ACTIVE) break
        if (count > POLLING_LLT_THRESHOLD) {
            Rtl8192cuLog.e(
                "Failed to polling write LLT done at address %d! _LLT_OP_VALUE(%x)".format(
                    address, lltOpValue(value)
                )
            )
            status = false
            break
        }
        count += 1
    }
    return status
}

/** rtl8192cu/mac.c:154. */
fun rtl92cInitLltTable(priv: Rtl8192cuPriv, boundary: Int): Boolean {
    for (i in 0 until (boundary - 1)) {
        if (!rtl92cLltWrite(priv, i, i + 1)) {
            Rtl8192cuLog.e("===> rtl92c_init_llt_table #1 fail")
            return false
        }
    }
    if (!rtl92cLltWrite(priv, boundary - 1, 0xFF)) {
        Rtl8192cuLog.e("===> rtl92c_init_llt_table #2 fail")
        return false
    }
    for (i in boundary until LLT_LAST_ENTRY_OF_TX_PKT_BUFFER) {
        if (!rtl92cLltWrite(priv, i, i + 1)) {
            Rtl8192cuLog.e("===> rtl92c_init_llt_table #3 fail")
            return false
        }
    }
    if (!rtl92cLltWrite(priv, LLT_LAST_ENTRY_OF_TX_PKT_BUFFER, boundary)) {
        Rtl8192cuLog.e("===> rtl92c_init_llt_table #4 fail")
        return false
    }
    return true
}

/** rtl8192cu/mac.c:331. */
private fun rtl92cEnableInterrupt(priv: Rtl8192cuPriv) {
    priv.io.write32(REG_HIMR, priv.usb.irqMask[0])
    priv.io.write32(REG_HIMRE, priv.usb.irqMask[1])
}

fun rtl92cInitInterrupt(priv: Rtl8192cuPriv) {
    rtl92cEnableInterrupt(priv)
}

fun rtl92cDisableInterrupt(priv: Rtl8192cuPriv) {
    priv.io.write32(REG_HIMR, IMR8190_DISABLED)
    priv.io.write32(REG_HIMRE, IMR8190_DISABLED)
}

fun rtl92cInitDriverInfoSize(priv: Rtl8192cuPriv, size: Int) {
    priv.io.write8(REG_RX_DRVINFO_SZ, size)
}

/** rtl8192cu/mac.c:378. */
fun rtl92cSetNetworkType(priv: Rtl8192cuPriv, type: Int): Int {
    val value = when (type) {
        NL80211_IFTYPE_UNSPECIFIED -> NT_NO_LINK
        NL80211_IFTYPE_ADHOC -> NT_LINK_AD_HOC
        NL80211_IFTYPE_STATION -> NT_LINK_AP
        NL80211_IFTYPE_AP -> NT_AS_AP
        else -> return -95 // -EOPNOTSUPP
    }
    priv.io.write8(MSR, value)
    return 0
}

fun rtl92cInitNetworkType(priv: Rtl8192cuPriv) {
    rtl92cSetNetworkType(priv, NL80211_IFTYPE_UNSPECIFIED)
}

/** rtl8192cu/mac.c:418. */
fun rtl92cInitAdaptiveCtrl(priv: Rtl8192cuPriv) {
    val io = priv.io
    var value32 = io.read32(REG_RRSR)
    value32 = value32 and RATE_BITMAP_ALL.inv()
    value32 = value32 or RATE_RRSR_CCK_ONLY_1M
    io.write32(REG_RRSR, value32)
    var value16 = specSifsCck(0x10) or specSifsOfdm(0x10)
    io.write16(REG_SPEC_SIFS, value16)
    value16 = _LRL(0x30) or _SRL(0x30)
    io.write32(REG_RL, value16)
}

/** rtl8192cu/mac.c:437. */
fun rtl92cInitRateFallback(priv: Rtl8192cuPriv) {
    val io = priv.io
    io.write32(REG_DARFRC, 0x00000000)
    io.write32(REG_DARFRC + 4, 0x10080404)
    io.write32(REG_RARFRC, 0x04030201)
    io.write32(REG_RARFRC + 4, 0x08070605)
}

private fun specSifsCck(v: Int): Int = v and 0xFF
private fun specSifsOfdm(v: Int): Int = (v and 0xFF) shl 8

fun rtl92cSetCckSifs(priv: Rtl8192cuPriv, trxSifs: Int, ctxSifs: Int) {
    priv.io.write8(REG_SIFS_CCK, trxSifs)
    priv.io.write8(REG_SIFS_CCK + 1, ctxSifs)
}

fun rtl92cSetOfdmSifs(priv: Rtl8192cuPriv, trxSifs: Int, ctxSifs: Int) {
    priv.io.write8(REG_SIFS_OFDM, trxSifs)
    priv.io.write8(REG_SIFS_OFDM + 1, ctxSifs)
}

/** rtl8192cu/mac.c:483. */
fun rtl92cInitEdca(priv: Rtl8192cuPriv) {
    val io = priv.io
    var value16 = io.read16(REG_RD_CTRL)
    value16 = value16 or DIS_EDCA_CNT_DWN
    io.write16(REG_RD_CTRL, value16)
    rtl92cSetCckSifs(priv, 0xa, 0xa)
    rtl92cSetOfdmSifs(priv, 0xe, 0xe)
    io.write16(REG_SIFS_CCK, 0x0a0a)
    io.write16(REG_SIFS_OFDM, 0x1010)
    io.write16(REG_PROT_MODE_CTRL, 0x0204)
    io.write32(REG_BAR_MODE_CTRL, 0x014004)
    io.write32(REG_EDCA_BE_PARAM, 0x005EA42B)
    io.write32(REG_EDCA_BK_PARAM, 0x0000A44F)
    io.write32(REG_EDCA_VI_PARAM, 0x005EA324)
    io.write32(REG_EDCA_VO_PARAM, 0x002FA226)
    io.write8(REG_PIFS, 0x1C)
    io.write8(REG_AGGR_BREAK_TIME, 0x16)
    io.write16(REG_NAV_PROT_LEN, 0x0040)
    io.write8(REG_BCNDMATIM, 0x02)
    io.write8(REG_ATIMWND, 0x02)
}

/** rtl8192cu/mac.c:515; 0x4CA is unnamed in the source. */
fun rtl92cInitAmpduAggregation(priv: Rtl8192cuPriv) {
    val io = priv.io
    io.write32(REG_AGGLEN_LMT, 0x99997631.toInt())
    io.write8(REG_AGGR_BREAK_TIME, 0x16)
    io.write16(0x4CA, 0x0708)
}

fun rtl92cInitBeaconMaxError(priv: Rtl8192cuPriv) {
    priv.io.write8(REG_BCN_MAX_ERR, 0xFF)
}

/** rtl8192cu/mac.c:541. */
fun rtl92cInitRetryFunction(priv: Rtl8192cuPriv) {
    val io = priv.io
    var value8 = io.read8(REG_FWHW_TXQ_CTRL)
    value8 = value8 or EN_AMPDU_RTY_NEW
    io.write8(REG_FWHW_TXQ_CTRL, value8)
    io.write8(REG_ACKTO, 0x40)
}

fun rtl92cSetMinSpace(priv: Rtl8192cuPriv, is2T: Boolean) {
    val value = if (is2T) MAX_MSS_DENSITY_2T else MAX_MSS_DENSITY_1T
    priv.io.write8(REG_AMPDU_MIN_SPACE, value)
}

fun rxHalIsCckRate(rxmcs: Int): Boolean =
    rxmcs == DESC_RATE1M || rxmcs == DESC_RATE2M || rxmcs == DESC_RATE5_5M || rxmcs == DESC_RATE11M

/**
 * mac.c:570. `rxmcs` is the descriptor's rx_desc_92c.rxmcs (word 3 [5:0]); `drvinfo` is the
 * PHY-status slice starting at rx_bufshift (struct rx_fwinfo_92c / phy_sts_cck_8192s_t).
 */
private fun rtl92cQueryRxphystatus(
    priv: Rtl8192cuPriv,
    pstats: Rtl8192cuStats,
    rxmcs: Int,
    drvinfo: ByteArray,
    packetMatchBssid: Boolean,
    packetToself: Boolean,
    packetBeacon: Boolean
) {
    val rtlphy = priv.phy
    val data = ByteArray(28)
    System.arraycopy(drvinfo, 0, data, 0, minOf(28, drvinfo.size))
    val rxPwr = IntArray(4)
    var rfRxNum = 0
    var totalRssi = 0
    var pwdbAll = 0
    var rxPwrAll = 0
    val isCckRate = rxHalIsCckRate(rxmcs)
    pstats.packetMatchbssid = packetMatchBssid
    pstats.packetToself = packetToself
    pstats.packetBeacon = packetBeacon
    pstats.isCck = isCckRate
    pstats.rxMimoSigQual[0] = -1
    pstats.rxMimoSigQual[1] = -1
    if (isCckRate) {
        val cckAgcRpt = data[5].toInt() and 0xFF
        val cckHighpwr = rtlphy.cckHighPower
        if (!cckHighpwr) {
            val report = (cckAgcRpt and 0xc0) ushr 6
            rxPwrAll = when (report) {
                0x3 -> -46 - (cckAgcRpt and 0x3e)
                0x2 -> -26 - (cckAgcRpt and 0x3e)
                0x1 -> -12 - (cckAgcRpt and 0x3e)
                else -> 16 - (cckAgcRpt and 0x3e)
            }
        } else {
            val report = (data[5].toInt() and 0xFF and 0x60) ushr 5
            rxPwrAll = when (report) {
                0x3 -> -46 - ((cckAgcRpt and 0x1f) shl 1)
                0x2 -> -26 - ((cckAgcRpt and 0x1f) shl 1)
                0x1 -> -12 - ((cckAgcRpt and 0x1f) shl 1)
                else -> 16 - ((cckAgcRpt and 0x1f) shl 1)
            }
        }
        pwdbAll = rtlQueryRxpwrpercentage(rxPwrAll)
        pstats.rxPwdbAll = pwdbAll
        pstats.recvsignalpower = rxPwrAll
        if (packetMatchBssid) {
            var sq: Int
            if (pstats.rxPwdbAll > 40) {
                sq = 100
            } else {
                sq = data[4].toInt() and 0xFF
                sq = if (sq > 64) 0 else if (sq < 20) 100 else ((64 - sq) * 100) / 44
            }
            pstats.signalquality = sq
            pstats.rxMimoSigQual[0] = sq
            pstats.rxMimoSigQual[1] = -1
        }
    } else {
        priv.dm.rfpathRxenable[0] = true
        priv.dm.rfpathRxenable[1] = true
        for (i in RF90_PATH_A until RF90_PATH_MAX) {
            if (priv.dm.rfpathRxenable[i]) rfRxNum += 1
            rxPwr[i] = ((data[i].toInt() and 0xFF and 0x3f) * 2) - 110
            val rssi = rtlQueryRxpwrpercentage(rxPwr[i])
            totalRssi += rssi
            val snr = s8(data[15 + i].toInt() and 0xFF)
            priv.stats.rxSnrDb[i] = snr / 2
            if (packetMatchBssid) {
                pstats.rxMimoSignalstrength[i] = rssi
            }
        }
        rxPwrAll = (((data[4].toInt() and 0xFF) ushr 1) and 0x7f) - 110
        pwdbAll = rtlQueryRxpwrpercentage(rxPwrAll)
        pstats.rxPwdbAll = pwdbAll
        pstats.rxpower = rxPwrAll
        pstats.recvsignalpower = rxPwrAll
        val maxSpatialStream =
            if (rxmcs != 0 && rxmcs in DESC_RATEMCS8..DESC_RATEMCS15) 2 else 1
        for (i in 0 until maxSpatialStream) {
            val evm = rtlEvmDbToPercentage(s8(data[13 + i].toInt() and 0xFF))
            if (packetMatchBssid) {
                if (i == 0) pstats.signalquality = evm and 0xFF
                pstats.rxMimoSigQual[i] = evm and 0xFF
            }
        }
    }
    if (isCckRate) {
        pstats.signalstrength = rtlSignalScaleMapping(pwdbAll) and 0xFF
    } else if (rfRxNum != 0) {
        totalRssi /= rfRxNum
        pstats.signalstrength = rtlSignalScaleMapping(totalRssi) and 0xFF
    }
}

/** mac.c:710. `skb` starts after the RX descriptor, as in the source. */
fun rtl92cTranslateRxSignalStuff(
    priv: Rtl8192cuPriv,
    skb: ByteArray,
    pstats: Rtl8192cuStats,
    rxmcs: Int,
    drvinfo: ByteArray
) {
    val mac = priv.mac80211
    val rtlefuse = priv.efuse
    val tmpBuf = byteSliceFrom(skb, pstats.rxDrvinfoSize + pstats.rxBufshift)
    val cpuFc = u16LeAt(tmpBuf, 0)
    val type = cpuFc and IEEE80211_FCTL_FTYPE
    val addr1 = byteSlice(tmpBuf, 4, 10)
    val addr2 = byteSlice(tmpBuf, 10, 16)
    val addr3 = byteSlice(tmpBuf, 16, 22)
    val bssidAddr = when {
        (cpuFc and IEEE80211_FCTL_TODS) != 0 -> addr1
        (cpuFc and IEEE80211_FCTL_FROMDS) != 0 -> addr2
        else -> addr3
    }
    val packetMatchbssid = IEEE80211_FTYPE_CTL != type && mac.bssid.contentEquals(bssidAddr) &&
        pstats.hwerror == 0 && pstats.crc == 0 && pstats.icv == 0
    val packetToself = packetMatchbssid && addr1.contentEquals(rtlefuse.devAddr)
    val packetBeacon = (cpuFc and (IEEE80211_FCTL_FTYPE or IEEE80211_FCTL_STYPE)) ==
        (IEEE80211_FTYPE_MGMT or IEEE80211_STYPE_BEACON)
    rtl92cQueryRxphystatus(priv, pstats, rxmcs, drvinfo, packetMatchbssid, packetToself, packetBeacon)
    rtlProcessPhyinfo(priv, pstats)
}
