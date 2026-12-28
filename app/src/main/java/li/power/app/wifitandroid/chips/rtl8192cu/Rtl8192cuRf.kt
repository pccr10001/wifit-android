package li.power.app.wifitandroid.chips.rtl8192cu

/**
 * rtlwifi rtl8192cu/rf.c: RF6052 bring-up, bandwidth, and CCK/OFDM TX power.
 */

/** rf.c:13. */
fun rtl92cuPhyRf6052SetBandwidth(priv: Rtl8192cuPriv, bandwidth: Int) {
    val rtlphy = priv.phy
    if (bandwidth == HT_CHANNEL_WIDTH_20) {
        rtlphy.rfregChnlval[0] = (rtlphy.rfregChnlval[0] and 0xfffff3ff.toInt()) or 0x0400
        rtlSetRfReg(priv, RF90_PATH_A, RF_CHNLBW, RFREG_OFFSET_MASK, rtlphy.rfregChnlval[0])
    } else if (bandwidth == HT_CHANNEL_WIDTH_20_40) {
        rtlphy.rfregChnlval[0] = rtlphy.rfregChnlval[0] and 0xfffff3ff.toInt()
        rtlSetRfReg(priv, RF90_PATH_A, RF_CHNLBW, RFREG_OFFSET_MASK, rtlphy.rfregChnlval[0])
    } else {
        Rtl8192cuLog.e("unknown bandwidth: %#X".format(bandwidth))
    }
}

/** rf.c:91-97: clamp each byte of a TX AGC word to RF6052_MAX_TX_PWR. */
private fun clampTxAgcBytes(value: Int): Int {
    var out = 0
    for (idx2 in 0 until 4) {
        val byte = (value ushr (idx2 * 8)) and 0xFF
        out = out or (minOf(byte, RF6052_MAX_TX_PWR) shl (idx2 * 8))
    }
    return out
}

private fun replicateByte(level: Int): Int =
    level or (level shl 8) or (level shl 16) or (level shl 24)

/** rf.c:36. rtlphy->mcs_offset is never filled for rtl8192cu, so its terms add 0. */
fun rtl92cuPhyRf6052SetCckTxpower(priv: Rtl8192cuPriv, ppowerlevel: IntArray) {
    val rtlphy = priv.phy
    val mac = priv.mac80211
    val rtlefuse = priv.efuse
    val txAgc = IntArray(2)
    if (mac.actScanning) {
        for (idx1 in RF90_PATH_A..RF90_PATH_B) {
            txAgc[idx1] = replicateByte(ppowerlevel[idx1])
            if (Integer.compareUnsigned(txAgc[idx1], 0x20) > 0 && rtlefuse.externalPa != 0) {
                txAgc[idx1] = 0x20
            }
        }
    } else if (priv.dm.dynamicTxhighpowerLvl == TXHIGHPWRLEVEL_LEVEL1) {
        txAgc[RF90_PATH_A] = 0x10101010
        txAgc[RF90_PATH_B] = 0x10101010
    } else if (priv.dm.dynamicTxhighpowerLvl == TXHIGHPWRLEVEL_LEVEL2) {
        txAgc[RF90_PATH_A] = 0x00000000
        txAgc[RF90_PATH_B] = 0x00000000
    } else {
        for (idx1 in RF90_PATH_A..RF90_PATH_B) {
            txAgc[idx1] = replicateByte(ppowerlevel[idx1])
        }
        if (rtlefuse.eepromRegulatory == 0) {
            var tmpval = rtlphy.mcsOffset[0][6] + (rtlphy.mcsOffset[0][7] shl 8)
            txAgc[RF90_PATH_A] = txAgc[RF90_PATH_A] + tmpval
            tmpval = rtlphy.mcsOffset[0][14] + (rtlphy.mcsOffset[0][15] shl 24)
            txAgc[RF90_PATH_B] = txAgc[RF90_PATH_B] + tmpval
        }
    }
    for (idx1 in RF90_PATH_A..RF90_PATH_B) {
        txAgc[idx1] = clampTxAgcBytes(txAgc[idx1])
    }
    var tmpval = txAgc[RF90_PATH_A] and 0xff
    rtlSetBbReg(priv, RTXAGC_A_CCK1_MCS32, MASKBYTE1, tmpval)
    tmpval = txAgc[RF90_PATH_A] ushr 8
    if (mac.mode == WIRELESS_MODE_B) {
        tmpval = tmpval and 0xff00ffff.toInt()
    }
    rtlSetBbReg(priv, RTXAGC_B_CCK11_A_CCK2_11, 0xffffff00.toInt(), tmpval)
    tmpval = txAgc[RF90_PATH_B] ushr 24
    rtlSetBbReg(priv, RTXAGC_B_CCK11_A_CCK2_11, MASKBYTE0, tmpval)
    tmpval = txAgc[RF90_PATH_B] and 0x00ffffff
    rtlSetBbReg(priv, RTXAGC_B_CCK1_55_MCS32, 0xffffff00.toInt(), tmpval)
}

/** rf.c:126. The s8 diffs land in u8 locals; powerlevel[] is u8, so the HT20 add wraps. */
fun rtl92cPhyGetPowerBase(
    priv: Rtl8192cuPriv,
    ppowerlevel: IntArray,
    channel: Int,
    ofdmbase: IntArray,
    mcsbase: IntArray
) {
    val rtlefuse = priv.efuse
    val powerlevel = IntArray(2)
    for (i in 0 until 2) {
        powerlevel[i] = ppowerlevel[i]
        val legacyPwrdiff = rtlefuse.txpwrLegacyhtdiff[i][channel - 1] and 0xFF
        val powerbase0 = powerlevel[i] + legacyPwrdiff
        ofdmbase[i] = (powerbase0 shl 24) or (powerbase0 shl 16) or (powerbase0 shl 8) or powerbase0
    }
    for (i in 0 until 2) {
        if (priv.phy.currentChanBw == HT_CHANNEL_WIDTH_20) {
            val ht20Pwrdiff = rtlefuse.txpwrHt20diff[i][channel - 1] and 0xFF
            powerlevel[i] = (powerlevel[i] + ht20Pwrdiff) and 0xFF
        }
        mcsbase[i] = replicateByte(powerlevel[i])
    }
}

/** rf.c:162. */
private fun rtl92cGetTxpowerWritevalByRegulatory(
    priv: Rtl8192cuPriv,
    channel: Int,
    index: Int,
    powerbase0: IntArray,
    powerbase1: IntArray,
    pOutwriteval: IntArray
) {
    val rtlphy = priv.phy
    val rtlefuse = priv.efuse
    var chnlgroup = 0
    for (rf in 0 until 2) {
        val base = if (index < 2) powerbase0[rf] else powerbase1[rf]
        val column = index + (if (rf != 0) 8 else 0)
        var writeval: Int
        if (rtlefuse.eepromRegulatory == 0) {
            chnlgroup = 0
            writeval = rtlphy.mcsOffset[chnlgroup][column] + base
        } else if (rtlefuse.eepromRegulatory == 1) {
            if (rtlphy.pwrgroupCnt == 1) chnlgroup = 0
            if (rtlphy.pwrgroupCnt >= 3) {
                chnlgroup = when {
                    channel <= 3 -> 0
                    channel in 4..9 -> 1
                    channel > 9 -> 2
                    else -> 0
                }
                if (rtlphy.currentChanBw == HT_CHANNEL_WIDTH_20) chnlgroup += 1
                else chnlgroup += 4
            }
            writeval = rtlphy.mcsOffset[chnlgroup][column] + base
        } else if (rtlefuse.eepromRegulatory == 2) {
            writeval = base
        } else if (rtlefuse.eepromRegulatory == 3) {
            chnlgroup = 0
            val limit = if (rtlphy.currentChanBw == HT_CHANNEL_WIDTH_20_40) {
                rtlefuse.pwrgroupHt40[rf][channel - 1]
            } else {
                rtlefuse.pwrgroupHt20[rf][channel - 1]
            }
            val pwrDiffLimit = IntArray(4)
            for (i in 0 until 4) {
                pwrDiffLimit[i] = (rtlphy.mcsOffset[chnlgroup][column] and (0x7f shl (i * 8))) ushr (i * 8)
                if (pwrDiffLimit[i] > limit) pwrDiffLimit[i] = limit
            }
            val customerLimit = (pwrDiffLimit[3] shl 24) or (pwrDiffLimit[2] shl 16) or
                (pwrDiffLimit[1] shl 8) or pwrDiffLimit[0]
            writeval = customerLimit + base
        } else {
            chnlgroup = 0
            writeval = rtlphy.mcsOffset[chnlgroup][column] + base
        }
        if (priv.dm.dynamicTxhighpowerLvl == TXHIGHPWRLEVEL_LEVEL1) {
            writeval = 0x14141414
        } else if (priv.dm.dynamicTxhighpowerLvl == TXHIGHPWRLEVEL_LEVEL2) {
            writeval = 0x00000000
        }
        if (priv.dm.dynamicTxhighpowerLvl == TXHIGHPWRLEVEL_BT1) {
            writeval = writeval - 0x06060606
        }
        pOutwriteval[rf] = writeval
    }
}

/** rf.c:293. */
private fun rtl92cWriteOfdmPowerReg(priv: Rtl8192cuPriv, index: Int, value: IntArray) {
    val regoffsetA = intArrayOf(
        RTXAGC_A_RATE18_06, RTXAGC_A_RATE54_24, RTXAGC_A_MCS03_MCS00, RTXAGC_A_MCS07_MCS04,
        RTXAGC_A_MCS11_MCS08, RTXAGC_A_MCS15_MCS12
    )
    val regoffsetB = intArrayOf(
        RTXAGC_B_RATE18_06, RTXAGC_B_RATE54_24, RTXAGC_B_MCS03_MCS00, RTXAGC_B_MCS07_MCS04,
        RTXAGC_B_MCS11_MCS08, RTXAGC_B_MCS15_MCS12
    )
    val is2t2r = priv.phy.rfType == RF_2T2R
    val pwrVal = IntArray(4)
    for (rf in 0 until 2) {
        var writeval = value[rf]
        for (i in 0 until 4) {
            pwrVal[i] = (writeval ushr (i * 8)) and 0x7f
            if (pwrVal[i] > RF6052_MAX_TX_PWR) pwrVal[i] = RF6052_MAX_TX_PWR
        }
        writeval = (pwrVal[3] shl 24) or (pwrVal[2] shl 16) or (pwrVal[1] shl 8) or pwrVal[0]
        var regoffset = if (rf == 0) regoffsetA[index] else regoffsetB[index]
        rtlSetBbReg(priv, regoffset, MASKDWORD, writeval)
        val mcs15 = regoffset == RTXAGC_A_MCS15_MCS12 || regoffset == RTXAGC_B_MCS15_MCS12
        val mcs04 = regoffset == RTXAGC_A_MCS07_MCS04 || regoffset == RTXAGC_B_MCS07_MCS04
        if ((is2t2r && mcs15) || (!is2t2r && mcs04)) {
            writeval = pwrVal[3]
            if (regoffset == RTXAGC_A_MCS15_MCS12 || regoffset == RTXAGC_A_MCS07_MCS04) regoffset = 0xc90
            if (regoffset == RTXAGC_B_MCS15_MCS12 || regoffset == RTXAGC_B_MCS07_MCS04) regoffset = 0xc98
            for (i in 0 until 3) {
                if (i != 2) {
                    writeval = if (writeval > 8) writeval - 8 else 0
                } else {
                    writeval = if (writeval > 6) writeval - 6 else 0
                }
                priv.io.write8(regoffset + i, writeval)
            }
        }
    }
}

/** rf.c:345. */
fun rtl92cuPhyRf6052SetOfdmTxpower(priv: Rtl8192cuPriv, ppowerlevel: IntArray, channel: Int) {
    val writeval = IntArray(2)
    val powerbase0 = IntArray(2)
    val powerbase1 = IntArray(2)
    rtl92cPhyGetPowerBase(priv, ppowerlevel, channel, powerbase0, powerbase1)
    for (index in 0 until 6) {
        rtl92cGetTxpowerWritevalByRegulatory(priv, channel, index, powerbase0, powerbase1, writeval)
        rtl92cWriteOfdmPowerReg(priv, index, writeval)
    }
}

/** rf.c:362. */
fun rtl92cuPhyRf6052Config(priv: Rtl8192cuPriv): Boolean {
    val rtlphy = priv.phy
    val bRegHwparafile = 1
    var rtstatus = true
    rtlphy.numTotalRfpath = if (rtlphy.rfType == RF_1T1R) 1 else 2
    if (bRegHwparafile == 1) {
        rtstatus = rtl92cPhyRf6052ConfigParafile(priv)
    }
    return rtstatus
}

/** rf.c:378. */
private fun rtl92cPhyRf6052ConfigParafile(priv: Rtl8192cuPriv): Boolean {
    val rtlphy = priv.phy
    var u4Regvalue = 0
    var rtstatus = true
    for (rfpath in 0 until rtlphy.numTotalRfpath) {
        val pphyreg = rtlphy.phyregDef[rfpath]
        if (rfpath == RF90_PATH_A || rfpath == RF90_PATH_C) {
            u4Regvalue = rtlGetBbReg(priv, pphyreg.rfintfs, BRFSI_RFENV)
        } else if (rfpath == RF90_PATH_B || rfpath == RF90_PATH_D) {
            u4Regvalue = rtlGetBbReg(priv, pphyreg.rfintfs, BRFSI_RFENV shl 16)
        }
        rtlSetBbReg(priv, pphyreg.rfintfe, BRFSI_RFENV shl 16, 0x1)
        sleepUs(1)
        rtlSetBbReg(priv, pphyreg.rfintfo, BRFSI_RFENV, 0x1)
        sleepUs(1)
        rtlSetBbReg(priv, pphyreg.rfhssiPara2, B3WIREADDREAALENGTH, 0x0)
        sleepUs(1)
        rtlSetBbReg(priv, pphyreg.rfhssiPara2, B3WIREDATALENGTH, 0x0)
        sleepUs(1)
        if (rfpath == RF90_PATH_A || rfpath == RF90_PATH_B) {
            rtstatus = rtl92cuPhyConfigRfWithHeaderfile(priv, rfpath)
        }
        if (rfpath == RF90_PATH_A || rfpath == RF90_PATH_C) {
            rtlSetBbReg(priv, pphyreg.rfintfs, BRFSI_RFENV, u4Regvalue)
        } else if (rfpath == RF90_PATH_B || rfpath == RF90_PATH_D) {
            rtlSetBbReg(priv, pphyreg.rfintfs, BRFSI_RFENV shl 16, u4Regvalue)
        }
        if (!rtstatus) break
    }
    return rtstatus
}
