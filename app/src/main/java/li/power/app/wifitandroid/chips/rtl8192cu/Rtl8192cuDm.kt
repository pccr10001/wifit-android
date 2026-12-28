package li.power.app.wifitandroid.chips.rtl8192cu

/**
 * rtlwifi rtl8192c/dm_common.c: dynamic-mechanism init and the rtl92c_dm_watchdog tick.
 */

private val powerIndexReg: IntArray = intArrayOf(0xc90, 0xc91, 0xc92, 0xc98, 0xc99, 0xc9a)

/** dm_common.c:160. */
fun dmSavepowerindex(priv: Rtl8192cuPriv) {
    for (index in 0 until 6) {
        priv.dm.powerindexBackup[index] = priv.io.read8(powerIndexReg[index])
    }
}

/**
 * dm_common.c:520; tests rtlhal.board_type, which rtl8192cu never sets
 * (efuse.board_type is separate).
 */
fun rtl92cDmInitDynamicTxpower(priv: Rtl8192cuPriv) {
    if (priv.rtlhal.interfaceType == INTF_USB && (priv.rtlhal.boardType and 0x1) != 0) {
        dmSavepowerindex(priv)
        priv.dm.dynamicTxpowerEnable = true
    } else {
        priv.dm.dynamicTxpowerEnable = false
    }
    priv.dm.lastDtpLvl = TXHIGHPWRLEVEL_NORMAL
    priv.dm.dynamicTxhighpowerLvl = TXHIGHPWRLEVEL_NORMAL
}

fun rtl92cDmInitEdcaTurbo(priv: Rtl8192cuPriv) {
    priv.dm.currentTurboEdca = false
    priv.dm.isAnyNonbepkts = false
    priv.dm.isCurRdlstate = false
}

/** dm_common.c:1131 via rtl92c_dm_initialize_txpower_tracking_thermalmeter. */
fun rtl92cDmInitializeTxpowerTracking(priv: Rtl8192cuPriv) {
    priv.dm.txpowerTracking = true
    priv.dm.txpowerTrackinginit = false
}

/** dm_common.c:1141: alternate between triggering the thermal meter and acting on its reading. */
fun rtl92cDmCheckTxpowerTracking(priv: Rtl8192cuPriv) {
    if (!priv.dm.txpowerTracking) return
    if (priv.dm.tmTrigger == 0) {
        rtlSetRfReg(priv, RF90_PATH_A, RF_T_METER, RFREG_OFFSET_MASK, 0x60)
        priv.dm.tmTrigger = 1
        return
    }
    rtl92cDmTxpowerTrackingCallbackThermalmeter(priv)
    priv.dm.tmTrigger = 0
}

/**
 * dm_common.c:698. Index arithmetic wraps as the C u8/s8 types do; the out-of-loop
 * txpwr_level[i] read after the per-path loop (i == rf) is kept, it reads 0.
 */
fun rtl92cDmTxpowerTrackingCallbackThermalmeter(priv: Rtl8192cuPriv) {
    val dm = priv.dm
    val rtlphy = priv.phy
    val rtlefuse = priv.efuse
    val io = priv.io
    val is2t = is92cSerial(priv.rtlhal.version)
    val ofdmIndex = IntArray(2)
    val ofdmIndexOld = IntArray(2)
    var cckIndexOld = 0
    var cckIndex = 0
    val txpwrLevel = IntArray(3)
    val ofdmMinIndex = 6

    dm.txpowerTrackinginit = true
    val thermalvalue = u8(rtlGetRfReg(priv, RF90_PATH_A, RF_T_METER, 0x1f))
    rtl92cPhyApCalibrate(priv, s8(thermalvalue - rtlefuse.eepromThermalmeter))
    val rf = if (is2t) 2 else 1

    if (thermalvalue == 0) return
    var eleD = rtlGetBbReg(priv, ROFDM0_XATXIQIMBALANCE, MASKDWORD) and MASKOFDM_D
    for (i in 0 until OFDM_TABLE_LENGTH) {
        if (eleD == (Rtl8192cuDmTables.OFDMSWING_TABLE[i] and MASKOFDM_D)) {
            ofdmIndexOld[0] = i
            break
        }
    }
    if (is2t) {
        eleD = rtlGetBbReg(priv, ROFDM0_XBTXIQIMBALANCE, MASKDWORD) and MASKOFDM_D
        for (i in 0 until OFDM_TABLE_LENGTH) {
            if (eleD == (Rtl8192cuDmTables.OFDMSWING_TABLE[i] and MASKOFDM_D)) {
                ofdmIndexOld[1] = i
                break
            }
        }
    }
    val tempCck = rtlGetBbReg(priv, RCCK0_TXFILTER2, MASKDWORD) and MASKCCK
    val cckTable = if (dm.cckInch14) Rtl8192cuDmTables.CCKSWING_TABLE_CH14 else Rtl8192cuDmTables.CCKSWING_TABLE_CH1CH13
    for (i in 0 until CCK_TABLE_LENGTH) {
        val row = cckTable[i]
        val rowVal = row[2] or (row[3] shl 8) or (row[4] shl 16) or (row[5] shl 24)
        if (tempCck == rowVal) {
            cckIndexOld = i
            break
        }
    }

    if (dm.thermalvalue == 0) {
        dm.thermalvalue = rtlefuse.eepromThermalmeter
        dm.thermalvalueLck = thermalvalue
        dm.thermalvalueIqk = thermalvalue
        for (i in 0 until rf) {
            dm.ofdmIndex[i] = s8(ofdmIndexOld[i])
        }
        dm.cckIndex = s8(cckIndexOld)
    }

    val delta = kotlin.math.abs(thermalvalue - dm.thermalvalue)
    val deltaLck = kotlin.math.abs(thermalvalue - dm.thermalvalueLck)
    val deltaIqk = kotlin.math.abs(thermalvalue - dm.thermalvalueIqk)

    if (deltaLck > 1) {
        dm.thermalvalueLck = thermalvalue
        rtl92cPhyLcCalibrate(priv)
    }

    if (delta > 0 && dm.txpowerTrackControl) {
        if (thermalvalue > dm.thermalvalue) {
            for (i in 0 until rf) dm.ofdmIndex[i] = s8(dm.ofdmIndex[i] - delta)
            dm.cckIndex = s8(dm.cckIndex - delta)
        } else {
            for (i in 0 until rf) dm.ofdmIndex[i] = s8(dm.ofdmIndex[i] + delta)
            dm.cckIndex = s8(dm.cckIndex + delta)
        }

        if (thermalvalue > rtlefuse.eepromThermalmeter) {
            for (i in 0 until rf) ofdmIndex[i] = u8(dm.ofdmIndex[i] + 1)
            cckIndex = s8(dm.cckIndex + 1)
        } else {
            for (i in 0 until rf) ofdmIndex[i] = u8(dm.ofdmIndex[i])
            cckIndex = dm.cckIndex
        }

        val hotter = thermalvalue > rtlefuse.eepromThermalmeter
        val colder = thermalvalue < rtlefuse.eepromThermalmeter
        for (i in 0 until rf) {
            if (txpwrLevel[i] in 0..26) {
                if (hotter) {
                    ofdmIndex[i] = u8(ofdmIndex[i] - (if (delta < 5) 1 else 2))
                } else if (delta > 5 && colder) {
                    ofdmIndex[i] = u8(ofdmIndex[i] + 1)
                }
            } else if (txpwrLevel[i] in 27..32 && hotter) {
                ofdmIndex[i] = u8(ofdmIndex[i] - (if (delta < 5) 1 else 2))
            } else if (txpwrLevel[i] in 32..38 && hotter && delta > 5) {
                ofdmIndex[i] = u8(ofdmIndex[i] - 1)
            }
        }
        val idx = rf
        if (txpwrLevel[idx] in 0..26) {
            if (hotter) {
                cckIndex = s8(cckIndex - (if (delta < 5) 1 else 2))
            } else if (delta > 5 && colder) {
                cckIndex = s8(cckIndex + 1)
            }
        } else if (txpwrLevel[idx] in 27..32 && hotter) {
            cckIndex = s8(cckIndex - (if (delta < 5) 1 else 2))
        } else if (txpwrLevel[idx] in 32..38 && hotter && delta > 5) {
            cckIndex = s8(cckIndex - 1)
        }

        for (i in 0 until rf) {
            if (ofdmIndex[i] > OFDM_TABLE_SIZE - 1) {
                ofdmIndex[i] = OFDM_TABLE_SIZE - 1
            } else if (ofdmIndex[i] < ofdmMinIndex) {
                ofdmIndex[i] = ofdmMinIndex
            }
        }
        if (cckIndex > CCK_TABLE_SIZE - 1) {
            cckIndex = CCK_TABLE_SIZE - 1
        } else if (cckIndex < 0) {
            cckIndex = 0
        }
    }

    if (dm.txpowerTrackControl && delta != 0) {
        rtl92cDmWriteOfdmSwing(
            priv, ofdmIndex[0], rtlphy.regE94, rtlphy.regE9c,
            ROFDM0_XATXIQIMBALANCE, ROFDM0_XCTXAFE, BIT(31), BIT(29)
        )
        val cckRow = if (dm.cckInch14) Rtl8192cuDmTables.CCKSWING_TABLE_CH14[cckIndex]
        else Rtl8192cuDmTables.CCKSWING_TABLE_CH1CH13[cckIndex]
        for (offset in 0 until 8) {
            io.write8(0xa22 + offset, cckRow[offset])
        }
        if (is2t) {
            rtl92cDmWriteOfdmSwing(
                priv, ofdmIndex[1], rtlphy.regEb4, rtlphy.regEbc,
                ROFDM0_XBTXIQIMBALANCE, ROFDM0_XDTXAFE, BIT(27), BIT(25)
            )
        }
    }

    if (deltaIqk > 3) {
        dm.thermalvalueIqk = thermalvalue
        rtl92cPhyIqCalibrate(priv, false)
    }
    if (dm.txpowerTrackControl) {
        dm.thermalvalue = thermalvalue
    }
}

/** dm_common.c:952-986 (path A) and 1036-1074 (path B), which differ only in registers. */
private fun rtl92cDmWriteOfdmSwing(
    priv: Rtl8192cuPriv,
    ofdmIndex: Int,
    valXIn: Int,
    valYIn: Int,
    txiqReg: Int,
    txafeReg: Int,
    xBit: Int,
    yBit: Int
) {
    var valX = valXIn
    var valY = valYIn
    val eleD = (Rtl8192cuDmTables.OFDMSWING_TABLE[ofdmIndex] ushr 22) and 0x3FF
    if (valX != 0) {
        if ((valX and 0x00000200) != 0) valX = valX or 0xFFFFFC00.toInt()
        val eleA = ((valX * eleD) ushr 8) and 0x000003FF
        if ((valY and 0x00000200) != 0) valY = valY or 0xFFFFFC00.toInt()
        val eleC = ((valY * eleD) ushr 8) and 0x000003FF
        val value32 = (eleD shl 22) or ((eleC and 0x3F) shl 16) or eleA
        rtlSetBbReg(priv, txiqReg, MASKDWORD, value32)
        rtlSetBbReg(priv, txafeReg, MASKH4BITS, (eleC and 0x000003C0) ushr 6)
        rtlSetBbReg(priv, ROFDM0_ECCATHRESHOLD, xBit, ((valX * eleD) ushr 7) and 0x01)
        rtlSetBbReg(priv, ROFDM0_ECCATHRESHOLD, yBit, ((valY * eleD) ushr 7) and 0x01)
    } else {
        rtlSetBbReg(priv, txiqReg, MASKDWORD, Rtl8192cuDmTables.OFDMSWING_TABLE[ofdmIndex])
        rtlSetBbReg(priv, txafeReg, MASKH4BITS, 0x00)
        rtlSetBbReg(priv, ROFDM0_ECCATHRESHOLD, xBit or yBit, 0x00)
    }
}

/** dm_common.c:1170. */
fun rtl92cDmInitRateAdaptiveMask(priv: Rtl8192cuPriv) {
    val pRa = priv.ra
    pRa.ratrState = DM_RATR_STA_INIT
    pRa.preRatrState = DM_RATR_STA_INIT
    priv.dm.useramask = priv.dm.dmType == DM_TYPE_BYDRIVER
}

fun rtl92cDmInitDynamicBbPowersaving(priv: Rtl8192cuPriv) {
    val dmPstable = priv.dmPstable
    dmPstable.preCcastate = CCA_MAX
    dmPstable.curCcasate = CCA_MAX
    dmPstable.preRfstate = RF_MAX
    dmPstable.curRfstate = RF_MAX
    dmPstable.rssiValMin = 0
}

/** dm_common.c:1311. */
fun rtl92cDmInit(priv: Rtl8192cuPriv) {
    val dm = priv.dm
    dm.dmType = DM_TYPE_BYDRIVER
    dm.dmFlag = DYNAMIC_FUNC_DISABLE or DYNAMIC_FUNC_DIG
    dm.undecSmPwdb = -1
    dm.undecSmCck = -1
    dm.dmInitialgainEnable = true
    rtlDmDiginit(priv, 0x20)
    dm.dmFlag = dm.dmFlag or HAL_DM_HIPWR_DISABLE
    rtl92cDmInitDynamicTxpower(priv)
    rtl92cDmInitEdcaTurbo(priv)
    rtl92cDmInitRateAdaptiveMask(priv)
    dm.dmFlag = dm.dmFlag or DYNAMIC_FUNC_SS
    rtl92cDmInitializeTxpowerTracking(priv)
    rtl92cDmInitDynamicBbPowersaving(priv)
    dm.ofdmPktCnt = 0
    dm.dmRssiSel = RSSI_DEFAULT
}

/** dm_common.c:139. */
fun dmRestorepowerindex(priv: Rtl8192cuPriv) {
    for (index in 0 until 6) {
        priv.io.write8(powerIndexReg[index], priv.dm.powerindexBackup[index])
    }
}

/** dm_common.c:150. */
fun dmWritepowerindex(priv: Rtl8192cuPriv, value: Int) {
    for (index in 0 until 6) {
        priv.io.write8(powerIndexReg[index], value)
    }
}

/** dm_common.c:173. */
fun rtl92cDmInitialGainMinPwdb(priv: Rtl8192cuPriv): Int {
    val dmDigtable = priv.dmDigtable
    val dm = priv.dm
    var rssiValMin = 0
    if (dmDigtable.curmultistaCstate == DIG_MULTISTA_CONNECT &&
        dmDigtable.curstaCstate == DIG_STA_CONNECT
    ) {
        rssiValMin = if (dm.entryMinUndecSmPwdb != 0) {
            if (dm.entryMinUndecSmPwdb > dm.undecSmPwdb) dm.undecSmPwdb else dm.entryMinUndecSmPwdb
        } else {
            dm.undecSmPwdb
        }
    } else if (dmDigtable.curstaCstate == DIG_STA_CONNECT ||
        dmDigtable.curstaCstate == DIG_STA_BEFORE_CONNECT
    ) {
        rssiValMin = dm.undecSmPwdb
    } else if (dmDigtable.curmultistaCstate == DIG_MULTISTA_CONNECT) {
        rssiValMin = dm.entryMinUndecSmPwdb
    }
    if (rssiValMin > 100) rssiValMin = 100
    return rssiValMin and 0xFF
}

/** dm_common.c:201. */
fun rtl92cDmFalseAlarmCounterStatistics(priv: Rtl8192cuPriv) {
    val falsealmCnt = priv.falsealmCnt
    var retValue = rtlGetBbReg(priv, ROFDM_PHYCOUNTER1, MASKDWORD)
    falsealmCnt.cntParityFail = (retValue ushr 16) and 0xffff
    retValue = rtlGetBbReg(priv, ROFDM_PHYCOUNTER2, MASKDWORD)
    falsealmCnt.cntRateIllegal = retValue and 0xffff
    falsealmCnt.cntCrc8Fail = (retValue ushr 16) and 0xffff
    retValue = rtlGetBbReg(priv, ROFDM_PHYCOUNTER3, MASKDWORD)
    falsealmCnt.cntMcsFail = retValue and 0xffff
    retValue = rtlGetBbReg(priv, ROFDM0_FRAMESYNC, MASKDWORD)
    falsealmCnt.cntFastFsyncFail = retValue and 0xffff
    falsealmCnt.cntSbSearchFail = (retValue ushr 16) and 0xffff
    falsealmCnt.cntOfdmFail = falsealmCnt.cntParityFail + falsealmCnt.cntRateIllegal +
        falsealmCnt.cntCrc8Fail + falsealmCnt.cntMcsFail +
        falsealmCnt.cntFastFsyncFail + falsealmCnt.cntSbSearchFail

    rtlSetBbReg(priv, RCCK0_FALSEALARMREPORT, BIT(14), 1)
    retValue = rtlGetBbReg(priv, RCCK0_FACOUNTERLOWER, MASKBYTE0)
    falsealmCnt.cntCckFail = retValue
    retValue = rtlGetBbReg(priv, RCCK0_FACOUNTERUPPER, MASKBYTE3)
    falsealmCnt.cntCckFail += (retValue and 0xff) shl 8
    falsealmCnt.cntAll = falsealmCnt.cntParityFail + falsealmCnt.cntRateIllegal +
        falsealmCnt.cntCrc8Fail + falsealmCnt.cntMcsFail + falsealmCnt.cntCckFail

    rtlSetBbReg(priv, ROFDM1_LSTF, 0x08000000, 1)
    rtlSetBbReg(priv, ROFDM1_LSTF, 0x08000000, 0)
    rtlSetBbReg(priv, RCCK0_FALSEALARMREPORT, 0x0000c000, 0)
    rtlSetBbReg(priv, RCCK0_FALSEALARMREPORT, 0x0000c000, 2)
}

/** dm_common.c:257; value_igi is a u8 local, cur_igvalue a u32. */
fun rtl92cDmCtrlInitgainByFa(priv: Rtl8192cuPriv) {
    val dmDigtable = priv.dmDigtable
    val cntAll = priv.falsealmCnt.cntAll
    var valueIgi = dmDigtable.curIgvalue and 0xFF
    if (cntAll < DM_DIG_FA_TH0) {
        valueIgi = (valueIgi - 1) and 0xFF
    } else if (cntAll < DM_DIG_FA_TH1) {
        valueIgi += 0
    } else if (cntAll < DM_DIG_FA_TH2) {
        valueIgi = (valueIgi + 1) and 0xFF
    } else if (cntAll >= DM_DIG_FA_TH2) {
        valueIgi = (valueIgi + 2) and 0xFF
    }
    if (valueIgi > DM_DIG_FA_UPPER) {
        valueIgi = DM_DIG_FA_UPPER
    } else if (valueIgi < DM_DIG_FA_LOWER) {
        valueIgi = DM_DIG_FA_LOWER
    }
    if (cntAll > 10000) {
        valueIgi = DM_DIG_FA_UPPER
    }
    dmDigtable.curIgvalue = valueIgi
    rtl92cDmWriteDig(priv)
}

/** dm_common.c:284; 0x4fd is the BT state byte, unnamed in the source. */
fun rtl92cDmCtrlInitgainByRssi(priv: Rtl8192cuPriv) {
    val digtable = priv.dmDigtable
    val cntAll = priv.falsealmCnt.cntAll
    if (cntAll > 10000) {
        digtable.largeFaHit = (digtable.largeFaHit + 1) and 0xFF
        if (digtable.forbiddenIgi < digtable.curIgvalue) {
            digtable.forbiddenIgi = digtable.curIgvalue and 0xFF
            digtable.largeFaHit = 1
        }
        if (digtable.largeFaHit >= 3) {
            if (digtable.forbiddenIgi + 1 > digtable.rxGainMax) {
                digtable.rxGainMin = digtable.rxGainMax
            } else {
                digtable.rxGainMin = (digtable.forbiddenIgi + 1) and 0xFF
            }
            digtable.recoverCnt = 3600
        }
    } else if (digtable.recoverCnt != 0) {
        digtable.recoverCnt -= 1
    } else if (digtable.largeFaHit == 0) {
        if (digtable.forbiddenIgi - 1 < DM_DIG_MIN) {
            digtable.forbiddenIgi = DM_DIG_MIN
            digtable.rxGainMin = DM_DIG_MIN
        } else {
            digtable.forbiddenIgi -= 1
            digtable.rxGainMin = (digtable.forbiddenIgi + 1) and 0xFF
        }
    } else if (digtable.largeFaHit == 3) {
        digtable.largeFaHit = 0
    }
    if (cntAll < 250) {
        val isbt = priv.io.read8(0x4fd) and 0x01
        if (isbt == 0) {
            if (cntAll > digtable.faLowthresh) {
                if (digtable.backVal - 2 < digtable.backRangeMin) {
                    digtable.backVal = digtable.backRangeMin
                } else {
                    digtable.backVal -= 2
                }
            } else if (cntAll < digtable.faLowthresh) {
                if (digtable.backVal + 2 > digtable.backRangeMax) {
                    digtable.backVal = digtable.backRangeMax
                } else {
                    digtable.backVal += 2
                }
            }
        } else {
            digtable.backVal = DM_DIG_BACKOFF_DEFAULT
        }
    } else if (cntAll > 1000) {
        digtable.curIgvalue = digtable.preIgvalue + 2
    } else if (cntAll > 750) {
        digtable.curIgvalue = digtable.preIgvalue + 1
    } else if (cntAll < 500) {
        digtable.curIgvalue = digtable.preIgvalue - 1
    }
    if (Integer.compareUnsigned(digtable.curIgvalue, digtable.rxGainMax) > 0) {
        digtable.curIgvalue = digtable.rxGainMax
    }
    if (Integer.compareUnsigned(digtable.curIgvalue, digtable.rxGainMin) < 0) {
        digtable.curIgvalue = digtable.rxGainMin
    }
    rtl92cDmWriteDig(priv)
}

/** dm_common.c:366; the C function-static initialized lives on rtlpriv->dm here. */
fun rtl92cDmInitialGainMultiSta(priv: Rtl8192cuPriv) {
    val dmDigtable = priv.dmDigtable
    val dm = priv.dm
    val rssiStrength = dm.entryMinUndecSmPwdb
    val multiSta = priv.mac80211.opmode == NL80211_IFTYPE_ADHOC
    if (!multiSta || dmDigtable.curstaCstate == DIG_STA_DISCONNECT) {
        dm.initialGainMultiStaInitialized = false
        dmDigtable.digExtPortStage = DIG_EXT_PORT_STAGE_MAX
        return
    }
    if (!dm.initialGainMultiStaInitialized) {
        dm.initialGainMultiStaInitialized = true
        dmDigtable.digExtPortStage = DIG_EXT_PORT_STAGE_0
        dmDigtable.curIgvalue = 0x20
        rtl92cDmWriteDig(priv)
    }
    if (dmDigtable.curmultistaCstate == DIG_MULTISTA_CONNECT) {
        if (rssiStrength < dmDigtable.rssiLowthresh && dmDigtable.digExtPortStage != DIG_EXT_PORT_STAGE_1) {
            if (dmDigtable.digExtPortStage == DIG_EXT_PORT_STAGE_2) {
                dmDigtable.curIgvalue = 0x20
                rtl92cDmWriteDig(priv)
            }
            dmDigtable.digExtPortStage = DIG_EXT_PORT_STAGE_1
        } else if (rssiStrength > dmDigtable.rssiHighthresh) {
            dmDigtable.digExtPortStage = DIG_EXT_PORT_STAGE_2
            rtl92cDmCtrlInitgainByFa(priv)
        }
    } else if (dmDigtable.digExtPortStage != DIG_EXT_PORT_STAGE_0) {
        dmDigtable.digExtPortStage = DIG_EXT_PORT_STAGE_0
        dmDigtable.curIgvalue = 0x20
        rtl92cDmWriteDig(priv)
    }
}

/** dm_common.c:417. */
fun rtl92cDmInitialGainSta(priv: Rtl8192cuPriv) {
    val dmDigtable = priv.dmDigtable
    if (dmDigtable.prestaCstate == dmDigtable.curstaCstate ||
        dmDigtable.curstaCstate == DIG_STA_BEFORE_CONNECT ||
        dmDigtable.curstaCstate == DIG_STA_CONNECT
    ) {
        if (dmDigtable.curstaCstate != DIG_STA_DISCONNECT) {
            dmDigtable.rssiValMin = rtl92cDmInitialGainMinPwdb(priv)
            if (dmDigtable.rssiValMin > 100) dmDigtable.rssiValMin = 100
            rtl92cDmCtrlInitgainByRssi(priv)
        }
    } else {
        dmDigtable.rssiValMin = 0
        dmDigtable.digExtPortStage = DIG_EXT_PORT_STAGE_MAX
        dmDigtable.backVal = DM_DIG_BACKOFF_DEFAULT
        dmDigtable.curIgvalue = 0x20
        dmDigtable.preIgvalue = 0
        rtl92cDmWriteDig(priv)
    }
}

/** dm_common.c:445. */
fun rtl92cDmCckPacketDetectionThresh(priv: Rtl8192cuPriv) {
    val dmDigtable = priv.dmDigtable
    if (dmDigtable.curstaCstate == DIG_STA_CONNECT) {
        dmDigtable.rssiValMin = rtl92cDmInitialGainMinPwdb(priv)
        if (dmDigtable.rssiValMin > 100) dmDigtable.rssiValMin = 100
        val threshold = if (dmDigtable.preCckPdState == CCK_PD_STAGE_LOWRSSI) 25 else 20
        dmDigtable.curCckPdState = if (dmDigtable.rssiValMin <= threshold) {
            CCK_PD_STAGE_LOWRSSI
        } else {
            CCK_PD_STAGE_HIGHRSSI
        }
    } else {
        dmDigtable.curCckPdState = CCK_PD_STAGE_MAX
    }
    if (dmDigtable.preCckPdState != dmDigtable.curCckPdState) {
        if (dmDigtable.curCckPdState == CCK_PD_STAGE_LOWRSSI ||
            dmDigtable.curCckPdState == CCK_PD_STAGE_MAX
        ) {
            rtlSetBbReg(priv, RCCK0_CCA, MASKBYTE2, 0x83)
        } else {
            rtlSetBbReg(priv, RCCK0_CCA, MASKBYTE2, 0xcd)
        }
        dmDigtable.preCckPdState = dmDigtable.curCckPdState
    }
}

/** dm_common.c:485. */
fun rtl92cDmCtrlInitgainByTwoport(priv: Rtl8192cuPriv) {
    val dmDigtable = priv.dmDigtable
    val mac = priv.mac80211
    if (mac.actScanning) return
    if (mac.linkState >= MAC80211_LINKED) {
        dmDigtable.curstaCstate = DIG_STA_CONNECT
    } else {
        dmDigtable.curstaCstate = DIG_STA_DISCONNECT
    }
    dmDigtable.curmultistaCstate = DIG_MULTISTA_DISCONNECT
    rtl92cDmInitialGainSta(priv)
    rtl92cDmInitialGainMultiSta(priv)
    rtl92cDmCckPacketDetectionThresh(priv)
    dmDigtable.prestaCstate = dmDigtable.curstaCstate
}

/** dm_common.c:508. */
fun rtl92cDmDig(priv: Rtl8192cuPriv) {
    if (!priv.dm.dmInitialgainEnable) return
    if ((priv.dm.dmFlag and DYNAMIC_FUNC_DIG) == 0) return
    rtl92cDmCtrlInitgainByTwoport(priv)
}

/** dm_common.c:535; cur_igvalue is a u32 and wraps. */
fun rtl92cDmWriteDig(priv: Rtl8192cuPriv) {
    val dmDigtable = priv.dmDigtable
    if (priv.rtlhal.interfaceType == INTF_USB && !dmDigtable.digEnableFlag) {
        dmDigtable.preIgvalue = 0x17
        return
    }
    dmDigtable.curIgvalue -= 1
    if (Integer.compareUnsigned(dmDigtable.curIgvalue, DM_DIG_MIN) < 0) {
        dmDigtable.curIgvalue = DM_DIG_MIN
    }
    if (dmDigtable.preIgvalue != dmDigtable.curIgvalue) {
        rtlSetBbReg(priv, ROFDM0_XAAGCCORE1, 0x7f, dmDigtable.curIgvalue)
        rtlSetBbReg(priv, ROFDM0_XBAGCCORE1, 0x7f, dmDigtable.curIgvalue)
        dmDigtable.preIgvalue = dmDigtable.curIgvalue
    }
}

/** dm_common.c:571; the ADHOC/AP entry scan is a TODO in the source, so both extremes read 0. */
fun rtl92cDmPwdbMonitor(priv: Rtl8192cuPriv) {
    if (priv.mac80211.linkState != MAC80211_LINKED) return
    val tmpentryMaxPwdb = 0
    val tmpentryMinPwdb = 0xff
    priv.dm.entryMaxUndecSmPwdb = if (tmpentryMaxPwdb != 0) tmpentryMaxPwdb else 0
    priv.dm.entryMinUndecSmPwdb = if (tmpentryMinPwdb != 0xff) tmpentryMinPwdb else 0
}

/** dm_common.c:615; the C function-statics last_* live on rtlpriv->dm here. */
fun rtl92cDmCheckEdcaTurbo(priv: Rtl8192cuPriv) {
    val mac = priv.mac80211
    val dm = priv.dm
    val btcoexist = priv.btcoexist
    var edcaBeUl = 0x5ea42b
    var edcaBeDl = 0x5ea42b
    var btChangeEdca = false
    if (dm.lastBtEdcaUl != btcoexist.btEdcaUl || dm.lastBtEdcaDl != btcoexist.btEdcaDl) {
        dm.currentTurboEdca = false
        dm.lastBtEdcaUl = btcoexist.btEdcaUl
        dm.lastBtEdcaDl = btcoexist.btEdcaDl
    }
    if (btcoexist.btEdcaUl != 0) {
        edcaBeUl = btcoexist.btEdcaUl
        btChangeEdca = true
    }
    if (btcoexist.btEdcaDl != 0) {
        edcaBeDl = btcoexist.btEdcaDl
        btChangeEdca = true
    }
    if (mac.linkState != MAC80211_LINKED) {
        dm.currentTurboEdca = false
        return
    }
    if (!mac.htEnable && !btcoexist.btCoexistence) {
        if ((edcaBeUl and 0xffff0000.toInt()) == 0) edcaBeUl = edcaBeUl or 0x005e0000
        if ((edcaBeDl and 0xffff0000.toInt()) == 0) edcaBeDl = edcaBeDl or 0x005e0000
    }
    if (btChangeEdca || (!dm.isAnyNonbepkts && !dm.disableFramebursting)) {
        val curTxokCnt = priv.stats.txbytesunicast - dm.lastTxokCnt
        val curRxokCnt = priv.stats.rxbytesunicast - dm.lastRxokCnt
        if (curRxokCnt > 4 * curTxokCnt) {
            if (!dm.isCurRdlstate || !dm.currentTurboEdca) {
                priv.io.write32(REG_EDCA_BE_PARAM, edcaBeDl)
                dm.isCurRdlstate = true
            }
        } else if (dm.isCurRdlstate || !dm.currentTurboEdca) {
            priv.io.write32(REG_EDCA_BE_PARAM, edcaBeUl)
            dm.isCurRdlstate = false
        }
        dm.currentTurboEdca = true
    } else if (dm.currentTurboEdca) {
        priv.ops.setHwReg(priv, HW_VAR_AC_PARAM, AC0_BE)
        dm.currentTurboEdca = false
    }
    dm.isAnyNonbepkts = false
    dm.lastTxokCnt = priv.stats.txbytesunicast.toInt()
    dm.lastRxokCnt = priv.stats.rxbytesunicast.toInt()
}

/** dm_common.c:1198; 0xa74 and 0x818 are unnamed in the source. */
fun rtl92cDmRfSaving(priv: Rtl8192cuPriv, bforceInNormal: Boolean) {
    val dmPstable = priv.dmPstable
    if (!priv.regInit) {
        priv.reg874 = (rtlGetBbReg(priv, RFPGA0_XCD_RFINTERFACESW, MASKDWORD) and 0x1CC000) ushr 14
        priv.regC70 = (rtlGetBbReg(priv, ROFDM0_AGCPARAMETER1, MASKDWORD) and BIT(3)) ushr 3
        priv.reg85c = (rtlGetBbReg(priv, RFPGA0_XCD_SWITCHCONTROL, MASKDWORD) and 0xFF000000.toInt()) ushr 24
        priv.regA74 = (rtlGetBbReg(priv, 0xa74, MASKDWORD) and 0xF000) ushr 12
        priv.regInit = true
    }
    if (bforceInNormal) {
        dmPstable.curRfstate = RF_NORMAL
    } else if (dmPstable.rssiValMin != 0) {
        dmPstable.curRfstate = if (dmPstable.preRfstate == RF_NORMAL) {
            if (dmPstable.rssiValMin >= 30) RF_SAVE else RF_NORMAL
        } else {
            if (dmPstable.rssiValMin <= 25) RF_NORMAL else RF_SAVE
        }
    } else {
        dmPstable.curRfstate = RF_MAX
    }
    if (dmPstable.preRfstate != dmPstable.curRfstate) {
        if (dmPstable.curRfstate == RF_SAVE) {
            rtlSetBbReg(priv, RFPGA0_XCD_RFINTERFACESW, 0x1C0000, 0x2)
            rtlSetBbReg(priv, ROFDM0_AGCPARAMETER1, BIT(3), 0)
            rtlSetBbReg(priv, RFPGA0_XCD_SWITCHCONTROL, 0xFF000000.toInt(), 0x63)
            rtlSetBbReg(priv, RFPGA0_XCD_RFINTERFACESW, 0xC000, 0x2)
            rtlSetBbReg(priv, 0xa74, 0xF000, 0x3)
            rtlSetBbReg(priv, 0x818, BIT(28), 0x0)
            rtlSetBbReg(priv, 0x818, BIT(28), 0x1)
        } else {
            rtlSetBbReg(priv, RFPGA0_XCD_RFINTERFACESW, 0x1CC000, priv.reg874)
            rtlSetBbReg(priv, ROFDM0_AGCPARAMETER1, BIT(3), priv.regC70)
            rtlSetBbReg(priv, RFPGA0_XCD_SWITCHCONTROL, 0xFF000000.toInt(), priv.reg85c)
            rtlSetBbReg(priv, 0xa74, 0xF000, priv.regA74)
            rtlSetBbReg(priv, 0x818, BIT(28), 0x0)
        }
        dmPstable.preRfstate = dmPstable.curRfstate
    }
}

/** dm_common.c:1268; a 92C (2T) takes the commented-out 1R-CCA path, i.e. nothing. */
fun rtl92cDmDynamicBbPowersaving(priv: Rtl8192cuPriv) {
    val dmPstable = priv.dmPstable
    val mac = priv.mac80211
    if (mac.linkState == MAC80211_NOLINK && priv.dm.entryMinUndecSmPwdb == 0) {
        dmPstable.rssiValMin = 0
    }
    if (mac.linkState == MAC80211_LINKED) {
        if (mac.opmode == NL80211_IFTYPE_ADHOC) {
            dmPstable.rssiValMin = priv.dm.entryMinUndecSmPwdb
        } else {
            dmPstable.rssiValMin = priv.dm.undecSmPwdb
        }
    } else {
        dmPstable.rssiValMin = priv.dm.entryMinUndecSmPwdb
    }
    if (!is92cSerial(priv.rtlhal.version)) {
        rtl92cDmRfSaving(priv, false)
    }
}

/** dm_common.c:1336. */
fun rtl92cDmDynamicTxpower(priv: Rtl8192cuPriv) {
    val dm = priv.dm
    val mac = priv.mac80211
    if (!dm.dynamicTxpowerEnable) return
    if ((dm.dmFlag and HAL_DM_HIPWR_DISABLE) != 0) {
        dm.dynamicTxhighpowerLvl = TXHIGHPWRLEVEL_NORMAL
        return
    }
    if (mac.linkState < MAC80211_LINKED && dm.entryMinUndecSmPwdb == 0) {
        dm.dynamicTxhighpowerLvl = TXHIGHPWRLEVEL_NORMAL
        dm.lastDtpLvl = TXHIGHPWRLEVEL_NORMAL
        return
    }
    val undecSmPwdb: Int
    if (mac.linkState >= MAC80211_LINKED) {
        undecSmPwdb = if (mac.opmode == NL80211_IFTYPE_ADHOC) dm.entryMinUndecSmPwdb else dm.undecSmPwdb
    } else {
        undecSmPwdb = dm.entryMinUndecSmPwdb
    }
    if (undecSmPwdb >= TX_POWER_NEAR_FIELD_THRESH_LVL2) {
        dm.dynamicTxhighpowerLvl = TXHIGHPWRLEVEL_LEVEL2
    } else if (undecSmPwdb >= TX_POWER_NEAR_FIELD_THRESH_LVL1 &&
        undecSmPwdb < TX_POWER_NEAR_FIELD_THRESH_LVL2 - 3
    ) {
        dm.dynamicTxhighpowerLvl = TXHIGHPWRLEVEL_LEVEL1
    } else if (undecSmPwdb < TX_POWER_NEAR_FIELD_THRESH_LVL1 - 5) {
        dm.dynamicTxhighpowerLvl = TXHIGHPWRLEVEL_NORMAL
    }
    if (dm.dynamicTxhighpowerLvl != dm.lastDtpLvl) {
        rtl92cPhySetTxpowerLevel(priv, priv.phy.currentChannel)
        if (dm.dynamicTxhighpowerLvl == TXHIGHPWRLEVEL_NORMAL) {
            dmRestorepowerindex(priv)
        } else if (dm.dynamicTxhighpowerLvl == TXHIGHPWRLEVEL_LEVEL1) {
            dmWritepowerindex(priv, 0x14)
        } else if (dm.dynamicTxhighpowerLvl == TXHIGHPWRLEVEL_LEVEL2) {
            dmWritepowerindex(priv, 0x10)
        }
    }
    dm.lastDtpLvl = dm.dynamicTxhighpowerLvl
}

/** dm_common.c:1721; rtl8192cu never sets btcoexist.bt_coexistence, so the BC4 body is off the graph. */
fun rtl92cDmBtCoexist(priv: Rtl8192cuPriv) {
    if (priv.btcoexist.btCoexistence && priv.btcoexist.btCoexistType == BT_CSR_BC4) {
        throw UnsupportedOperationException("rtl92c BT_CSR_BC4 coexistence is not on the rtl8192cu graph")
    }
}

/** dm_common.c:1416; rtl92c_dm_refresh_rate_adaptive_mask is commented out in the source. */
fun rtl92cDmWatchdog(priv: Rtl8192cuPriv) {
    val ppsc = priv.psc
    val fwCurrentInpsmode = priv.ops.getHwReg(priv, HW_VAR_FW_PSMODE_STATUS)
    var fwPsAwake = priv.ops.getHwReg(priv, HW_VAR_FWLPS_RF_ON)
    if (ppsc.p2pPsMode != 0) fwPsAwake = 0
    if (ppsc.rfpwrState == ERFON && fwCurrentInpsmode == 0 && fwPsAwake != 0 && !ppsc.rfchangeInprogress) {
        rtl92cDmPwdbMonitor(priv)
        rtl92cDmDig(priv)
        rtl92cDmFalseAlarmCounterStatistics(priv)
        rtl92cDmDynamicBbPowersaving(priv)
        rtl92cDmDynamicTxpower(priv)
        rtl92cDmCheckTxpowerTracking(priv)
        rtl92cDmBtCoexist(priv)
        rtl92cDmCheckEdcaTurbo(priv)
    }
}
