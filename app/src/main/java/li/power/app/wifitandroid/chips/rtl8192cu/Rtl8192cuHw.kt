package li.power.app.wifitandroid.chips.rtl8192cu

/**
 * rtlwifi rtl8192cu/hw.c: MAC init, rtl92cu_hw_init, hw register get/set, card disable.
 */

/** hw.c:24: high-PA boards take the _HP PHY_REG_PG, PHY_REG_1T, RADIOA_1T and AGCTAB_1T tables. */
private fun rtl92cuPhyParamTabInit(priv: Rtl8192cuPriv) {
    val tables = priv.phy.hwparamTables
    val highPa = isHightPa(priv.efuse.boardType)
    tables[MAC_REG] = Rtl8192cuTables.RTL8192CUMAC_2T_ARRAY
    tables[PHY_REG_PG] = if (highPa) Rtl8192cuTables.RTL8192CUPHY_REG_ARRAY_PG_HP
    else Rtl8192cuTables.RTL8192CUPHY_REG_ARRAY_PG
    tables[PHY_REG_2T] = Rtl8192cuTables.RTL8192CUPHY_REG_2TARRAY
    tables[RADIOA_2T] = Rtl8192cuTables.RTL8192CURADIOA_2TARRAY
    tables[RADIOB_2T] = Rtl8192cuTables.RTL8192CU_RADIOB_2TARRAY
    tables[AGCTAB_2T] = Rtl8192cuTables.RTL8192CUAGCTAB_2TARRAY
    if (highPa) {
        tables[PHY_REG_1T] = Rtl8192cuTables.RTL8192CUPHY_REG_1T_HPARRAY
        tables[RADIOA_1T] = Rtl8192cuTables.RTL8192CURADIOA_1T_HPARRAY
        tables[RADIOB_1T] = Rtl8192cuTables.RTL8192CU_RADIOB_1TARRAY
        tables[AGCTAB_1T] = Rtl8192cuTables.RTL8192CUAGCTAB_1T_HPARRAY
    } else {
        tables[PHY_REG_1T] = Rtl8192cuTables.RTL8192CUPHY_REG_1TARRAY
        tables[RADIOA_1T] = Rtl8192cuTables.RTL8192CU_RADIOA_1TARRAY
        tables[RADIOB_1T] = Rtl8192cuTables.RTL8192CU_RADIOB_1TARRAY
        tables[AGCTAB_1T] = Rtl8192cuTables.RTL8192CUAGCTAB_1TARRAY
    }
}

/** hw.c:416. */
private fun rtl92cuInitPowerOn(priv: Rtl8192cuPriv): Int {
    val io = priv.io
    var pollingcount = 0
    while (true) {
        if ((io.read8(REG_APS_FSMCO) and PFM_ALDN) != 0) break
        if (pollingcount > 100) {
            Rtl8192cuLog.e("Failed to polling REG_APS_FSMCO[PFM_ALDN] done!")
            return -19 // -ENODEV
        }
        pollingcount += 1
    }
    io.write8(REG_RSV_CTRL, 0x0)
    io.write8(REG_SPS0_CTRL, 0x2b)
    sleepUs(100)
    var value8 = io.read8(REG_LDOV12D_CTRL)
    if ((value8 and LDV12_EN) == 0) {
        value8 = value8 or LDV12_EN
        io.write8(REG_LDOV12D_CTRL, value8)
        sleepUs(100)
        value8 = io.read8(REG_SYS_ISO_CTRL)
        value8 = value8 and ISO_MD2PP.inv()
        io.write8(REG_SYS_ISO_CTRL, value8)
    }
    pollingcount = 0
    var value16 = io.read16(REG_APS_FSMCO)
    value16 = value16 or APFM_ONMAC
    io.write16(REG_APS_FSMCO, value16)
    while (true) {
        if ((io.read16(REG_APS_FSMCO) and APFM_ONMAC) == 0) {
            Rtl8192cuLog.i("MAC auto ON okay!")
            break
        }
        if (pollingcount > 1000) {
            Rtl8192cuLog.e("Failed to polling REG_APS_FSMCO[APFM_ONMAC] done!")
            return -19 // -ENODEV
        }
        pollingcount += 1
    }
    io.write16(REG_APS_FSMCO, 0x0812)
    value16 = io.read16(REG_SYS_ISO_CTRL)
    value16 = value16 and ISO_DIOR.inv()
    io.write16(REG_SYS_ISO_CTRL, value16)
    pollingcount = 0
    io.write8(REG_APSD_CTRL, io.read8(REG_APSD_CTRL) and BIT(6).inv() and 0xFF)
    while (true) {
        pollingcount += 1
        if (!(pollingcount < 200 && (io.read8(REG_APSD_CTRL) and BIT(7)) != 0)) break
    }
    value16 = io.read16(REG_CR)
    value16 = value16 or (HCI_TXDMA_EN or HCI_RXDMA_EN or TXDMA_EN or RXDMA_EN or PROTOCOL_EN or
        SCHEDULE_EN or MACTXEN or MACRXEN or ENSEC)
    io.write16(REG_CR, value16)
    return 0
}

/** hw.c:491; the remainder pages go to the high queue. */
private fun rtl92cuInitQueueReservedPage(priv: Rtl8192cuPriv, outEpNum: Int, queueSel: Int) {
    val io = priv.io
    val ischipn = isNormalChip(priv.rtlhal.version)
    val outepnum = outEpNum
    var numhq = 0
    var numlq = 0
    var numnq = 0
    val numpubq = if (ischipn) CHIP_B_PAGE_NUM_PUBQ else CHIP_A_PAGE_NUM_PUBQ
    val txqpagenum = TX_TOTAL_PAGE_NUMBER - numpubq
    val txqpageunit = txqpagenum / outepnum
    val txqremaininpage = txqpagenum % outepnum
    if ((queueSel and TX_SELE_HQ) != 0) numhq = txqpageunit
    if ((queueSel and TX_SELE_LQ) != 0) numlq = txqpageunit
    if (outepnum > 1 && txqremaininpage != 0) numhq += txqremaininpage
    if (ischipn) {
        if ((queueSel and TX_SELE_NQ) != 0) numnq = txqpageunit
        io.write8(REG_RQPN_NPQ, _NPQ(numnq))
    }
    val value32 = _HPQ(numhq) or _LPQ(numlq) or _PUBQ(numpubq) or LD_RQPN
    io.write32(REG_RQPN, value32)
}

/** hw.c:534. */
private fun rtl92cInitTrxBuffer(priv: Rtl8192cuPriv) {
    val io = priv.io
    val txpktbufBndy = TX_PAGE_BOUNDARY
    io.write8(REG_TXPKTBUF_BCNQ_BDNY, txpktbufBndy)
    io.write8(REG_TXPKTBUF_MGQ_BDNY, txpktbufBndy)
    io.write8(REG_TXPKTBUF_WMAC_LBK_BF_HD, txpktbufBndy)
    io.write8(REG_TRXFF_BNDY, txpktbufBndy)
    io.write8(REG_TDECTRL + 1, txpktbufBndy)
    io.write16(REG_TRXFF_BNDY + 2, 0x27FF)
    val value8 = _PSRX(RX_PAGE_SIZE_REG_VALUE) or _PSTX(PBP_128)
    io.write8(REG_PBP, value8)
}

/** hw.c:550. */
private fun rtl92cInitChipnRegPriority(
    priv: Rtl8192cuPriv,
    beq: Int,
    bkq: Int,
    viq: Int,
    voq: Int,
    mgtq: Int,
    hiq: Int
) {
    var value16 = priv.io.read16(REG_TRXDMA_CTRL) and 0x7
    value16 = value16 or (_TXDMA_BEQ_MAP(beq) or _TXDMA_BKQ_MAP(bkq) or _TXDMA_VIQ_MAP(viq) or
        _TXDMA_VOQ_MAP(voq) or _TXDMA_MGQ_MAP(mgtq) or _TXDMA_HIQ_MAP(hiq))
    priv.io.write16(REG_TRXDMA_CTRL, value16)
}

/** hw.c:563. */
private fun rtl92cuInitChipnOneOutEpPriority(priv: Rtl8192cuPriv, queueSel: Int) {
    val value = when (queueSel) {
        TX_SELE_HQ -> QUEUE_HIGH
        TX_SELE_LQ -> QUEUE_LOW
        TX_SELE_NQ -> QUEUE_NORMAL
        else -> {
            Rtl8192cuLog.w("_rtl92cu_init_chipn_one_out_ep_priority: queue_sel 0x%02x".format(queueSel))
            return
        }
    }
    rtl92cInitChipnRegPriority(priv, value, value, value, value, value, value)
    Rtl8192cuLog.i("Tx queue select: 0x%02x".format(queueSel))
}

/** hw.c:587; an unknown selection falls through to HQ|LQ. */
private fun rtl92cuInitChipnTwoOutEpPriority(priv: Rtl8192cuPriv, queueSel: Int) {
    val valuehi: Int
    val valuelow: Int
    if (queueSel == (TX_SELE_NQ or TX_SELE_LQ)) {
        valuehi = QUEUE_NORMAL
        valuelow = QUEUE_LOW
    } else if (queueSel == (TX_SELE_HQ or TX_SELE_NQ)) {
        valuehi = QUEUE_HIGH
        valuelow = QUEUE_NORMAL
    } else {
        if (queueSel != (TX_SELE_HQ or TX_SELE_LQ)) {
            Rtl8192cuLog.w("_rtl92cu_init_chipn_two_out_ep_priority: queue_sel 0x%02x".format(queueSel))
        }
        valuehi = QUEUE_HIGH
        valuelow = QUEUE_LOW
    }
    val beq = valuelow
    val bkq = valuelow
    val viq = valuehi
    val voq = valuehi
    val mgtq = valuehi
    val hiq = valuehi
    rtl92cInitChipnRegPriority(priv, beq, bkq, viq, voq, mgtq, hiq)
    Rtl8192cuLog.i("Tx queue select: 0x%02x".format(queueSel))
}

/** hw.c:623. */
private fun rtl92cuInitChipnThreeOutEpPriority(priv: Rtl8192cuPriv, queueSel: Int) {
    val beq = QUEUE_LOW
    val bkq = QUEUE_LOW
    val viq = QUEUE_NORMAL
    val voq = QUEUE_HIGH
    val mgtq = QUEUE_HIGH
    val hiq = QUEUE_HIGH
    rtl92cInitChipnRegPriority(priv, beq, bkq, viq, voq, mgtq, hiq)
    Rtl8192cuLog.i("Tx queue select :0x%02x..".format(queueSel))
}

private fun rtl92cuInitChipnQueuePriority(priv: Rtl8192cuPriv, outEpNum: Int, queueSel: Int) {
    when (outEpNum) {
        1 -> rtl92cuInitChipnOneOutEpPriority(priv, queueSel)
        2 -> rtl92cuInitChipnTwoOutEpPriority(priv, queueSel)
        3 -> rtl92cuInitChipnThreeOutEpPriority(priv, queueSel)
        else -> Rtl8192cuLog.w("_rtl92cu_init_chipn_queue_priority: out_ep_num $outEpNum")
    }
}

/** hw.c:659: the test chip maps queues through REG_TRXDMA_CTRL+1. */
private fun rtl92cuInitChiptQueuePriority(priv: Rtl8192cuPriv, outEpNum: Int, queueSel: Int) {
    var hqSele = 0
    if (outEpNum == 2) {
        hqSele = HQSEL_VOQ or HQSEL_VIQ or HQSEL_MGTQ or HQSEL_HIQ
    } else if (outEpNum == 1) {
        if (queueSel == TX_SELE_LQ) {
            hqSele = 0
        } else if (queueSel == TX_SELE_HQ) {
            hqSele = HQSEL_VOQ or HQSEL_VIQ or HQSEL_BEQ or HQSEL_BKQ or HQSEL_MGTQ or HQSEL_HIQ
        }
    } else {
        Rtl8192cuLog.w("_rtl92cu_init_chipt_queue_priority: out_ep_num $outEpNum")
    }
    priv.io.write8(REG_TRXDMA_CTRL + 1, hqSele)
    Rtl8192cuLog.i("Tx queue select :0x%02x..".format(hqSele))
}

private fun rtl92cuInitQueuePriority(priv: Rtl8192cuPriv, outEpNum: Int, queueSel: Int) {
    if (isNormalChip(priv.rtlhal.version)) {
        rtl92cuInitChipnQueuePriority(priv, outEpNum, queueSel)
    } else {
        rtl92cuInitChiptQueuePriority(priv, outEpNum, queueSel)
    }
}

/** hw.c:700. */
private fun rtl92cuInitWmacSetting(priv: Rtl8192cuPriv) {
    val io = priv.io
    val value32 = RCR_APM or RCR_AM or RCR_ADF or RCR_AB or RCR_APPFCS or RCR_APP_ICV or RCR_AMF or
        RCR_HTC_LOC_CTRL or RCR_APP_MIC or RCR_APP_PHYSTS or RCR_ACRC32
    priv.ops.setHwReg(priv, HW_VAR_RCR, value32)
    io.write32(REG_MAR, -1)
    io.write32(REG_MAR + 4, -1)
    priv.ops.setHwReg(priv, HW_VAR_MGT_FILTER, 0xFFFF)
    priv.ops.setHwReg(priv, HW_VAR_CTRL_FILTER, 0x0)
    priv.ops.setHwReg(priv, HW_VAR_DATA_FILTER, 0xFFFF)
}

/** hw.c:727; the source's own TODO calls 0x6404 and 0x660F/0x66FF magic numbers. */
private fun rtl92cuInitBeaconParameters(priv: Rtl8192cuPriv) {
    val io = priv.io
    io.write16(REG_BCN_CTRL, 0x1010)
    io.write16(REG_TBTT_PROHIBIT, 0x6404)
    io.write8(REG_DRVERLYINT, DRIVER_EARLY_INT_TIME)
    io.write8(REG_BCNDMATIM, BCN_DMA_ATIME_INT_TIME)
    if (isNormalChip(priv.rtlhal.version)) {
        io.write16(REG_BCNTCFG, 0x660F)
    } else {
        io.write16(REG_BCNTCFG, 0x66FF)
    }
}

/** hw.c:747. */
private fun rtl92cuInitMac(priv: Rtl8192cuPriv): Int {
    val rtlusb = priv.usb
    val boundary = TX_PAGE_BOUNDARY
    val outEpNums = rtlusb.outEpNums
    val queueSel = rtlusb.outQueueSel

    val err = rtl92cuInitPowerOn(priv)
    if (err != 0) {
        Rtl8192cuLog.e("Failed to init power on!")
        return err
    }
    if (!rtl92cInitLltTable(priv, boundary)) {
        Rtl8192cuLog.e("Failed to init LLT Table!")
        return -22 // -EINVAL
    }
    rtl92cuInitQueueReservedPage(priv, outEpNums, queueSel)
    rtl92cInitTrxBuffer(priv)
    rtl92cuInitQueuePriority(priv, outEpNums, queueSel)
    rtl92cInitDriverInfoSize(priv, RTL92C_DRIVER_INFO_SIZE)
    rtl92cInitInterrupt(priv)
    rtl92cInitNetworkType(priv)
    rtl92cuInitWmacSetting(priv)
    rtl92cInitAdaptiveCtrl(priv)
    rtl92cInitEdca(priv)
    rtl92cInitRateFallback(priv)
    rtl92cInitRetryFunction(priv)
    priv.ops.setBwMode(priv, NL80211_CHAN_HT20)
    rtl92cSetMinSpace(priv, is92cSerial(priv.rtlhal.version))
    rtl92cuInitBeaconParameters(priv)
    rtl92cInitAmpduAggregation(priv)
    rtl92cInitBeaconMaxError(priv)
    return err
}

/** hw.c:788. */
private fun rtl92cuEnableHwSecurityConfig(priv: Rtl8192cuPriv) {
    if (Rtl8192cuModParams.SW_CRYPTO || priv.sec.useSwSec) return
    var secRegValue = SCR_TXENCENABLE or SCR_RXDECENABLE
    if (priv.sec.useDefaultkey) {
        secRegValue = secRegValue or SCR_TXUSEDK
        secRegValue = secRegValue or SCR_RXUSEDK
    }
    if (isNormalChip(priv.rtlhal.version)) {
        secRegValue = secRegValue or SCR_RXBCUSEDK or SCR_TXBCUSEDK
    }
    priv.io.write8(REG_CR + 1, 0x02)
    priv.ops.setHwReg(priv, HW_VAR_WPA_CONFIG, secRegValue)
}

/** hw.c:816; 0x15 and 0xfe40-0xfe42 are unnamed in the source (loopback and USB interference fixes). */
private fun rtl92cuHwConfigure(priv: Rtl8192cuPriv) {
    val io = priv.io
    io.write8(REG_LDOHCI12_CTRL, 0x0f)
    io.write8(0x15, 0xe9)
    io.write8(REG_HWSEQ_CTRL, 0xFF)
    io.write8(0xfe40, 0xe0)
    io.write8(0xfe41, 0x8d)
    io.write8(0xfe42, 0x80)
    priv.usb.regBcnCtrlVal = 0x18
    io.write8(REG_BCN_CTRL, priv.usb.regBcnCtrlVal and 0xFF)
}

/** hw.c:835: EFUSE byte 0x1FA clears a bit per path that needs the PA current fix. */
private fun initpabias(priv: Rtl8192cuPriv) {
    val paSetting = efuseRead1byte(priv, 0x1FA)
    val version = priv.rtlhal.version
    if ((paSetting and BIT(0)) == 0) {
        rtlSetRfReg(priv, RF90_PATH_A, 0x15, 0x0FFFFF, 0x0F406)
        rtlSetRfReg(priv, RF90_PATH_A, 0x15, 0x0FFFFF, 0x4F406)
        rtlSetRfReg(priv, RF90_PATH_A, 0x15, 0x0FFFFF, 0x8F406)
        rtlSetRfReg(priv, RF90_PATH_A, 0x15, 0x0FFFFF, 0xCF406)
    }
    if ((paSetting and BIT(1)) == 0 && isNormalChip(version) && is92cSerial(version)) {
        rtlSetRfReg(priv, RF90_PATH_B, 0x15, 0x0FFFFF, 0x0F406)
        rtlSetRfReg(priv, RF90_PATH_B, 0x15, 0x0FFFFF, 0x4F406)
        rtlSetRfReg(priv, RF90_PATH_B, 0x15, 0x0FFFFF, 0x8F406)
        rtlSetRfReg(priv, RF90_PATH_B, 0x15, 0x0FFFFF, 0xCF406)
    }
    if ((paSetting and BIT(4)) == 0) {
        var v = priv.io.read8(0x16)
        v = v and 0x0F
        priv.io.write8(0x16, v or 0x90)
    }
}

/** hw.c:863. Returns 0, a negative errno from init_mac, or 1 when the firmware download fails. */
fun rtl92cuHwInit(priv: Rtl8192cuPriv): Int {
    val rtlhal = priv.rtlhal
    val rtlphy = priv.phy
    val ppsc = priv.psc

    rtlhal.fwReady = false
    rtlhal.hwType = HARDWARE_TYPE_RTL8192CU
    var err = rtl92cuInitMac(priv)
    if (err != 0) {
        Rtl8192cuLog.e("init mac failed!")
        return err
    }
    err = rtl92cDownloadFw(priv)
    if (err != 0) {
        Rtl8192cuLog.w("Failed to download FW. Init HW without FW now..")
        return 1
    }

    rtlhal.fwReady = true
    rtlhal.lastHmeboxnum = 0
    rtl92cuPhyParamTabInit(priv)
    rtl92cuPhyMacConfig(priv)
    rtl92cuPhyBbConfig(priv)
    rtlphy.rfMode = RF_OP_BY_SW_3WIRE
    rtl92cPhyRfConfig(priv)
    if (isVendorUmcACut(rtlhal.version) && !is92cSerial(rtlhal.version)) {
        rtlSetRfReg(priv, RF90_PATH_A, RF_RX_G1, MASKDWORD, 0x30255)
        rtlSetRfReg(priv, RF90_PATH_A, RF_RX_G2, MASKDWORD, 0x50a00)
    }
    rtlphy.rfregChnlval[0] = rtlGetRfReg(priv, RF90_PATH_A, RF_CHNLBW, RFREG_OFFSET_MASK)
    rtlphy.rfregChnlval[1] = rtlGetRfReg(priv, RF90_PATH_B, RF_CHNLBW, RFREG_OFFSET_MASK)
    rtl92cuBbBlockOn(priv)
    rtlCamResetAllEntry(priv)
    rtl92cuEnableHwSecurityConfig(priv)
    ppsc.rfpwrState = ERFON
    priv.ops.setHwRegBytes(priv, HW_VAR_ETHER_ADDR, priv.mac80211.macAddr)
    if (ppsc.rfpwrState == ERFON) {
        rtl92cPhySetRfpathSwitch(priv, true)
        if (rtlphy.iqkInitialized) {
            rtl92cPhyIqCalibrate(priv, true)
        } else {
            rtl92cPhyIqCalibrate(priv, false)
            rtlphy.iqkInitialized = true
        }
        rtl92cDmCheckTxpowerTracking(priv)
        rtl92cPhyLcCalibrate(priv)
    }
    rtl92cuHwConfigure(priv)
    initpabias(priv)
    rtl92cDmInit(priv)
    return 0
}

/** hw.c:1126. */
private fun rtl92cuSetBcnCtrlReg(priv: Rtl8192cuPriv, setBits: Int, clearBits: Int) {
    val rtlusb = priv.usb
    rtlusb.regBcnCtrlVal = rtlusb.regBcnCtrlVal or setBits
    rtlusb.regBcnCtrlVal = rtlusb.regBcnCtrlVal and clearBits.inv()
    priv.io.write8(REG_BCN_CTRL, rtlusb.regBcnCtrlVal and 0xFF)
}

/** hw.c:1137. */
private fun rtl92cuStopTxBeacon(priv: Rtl8192cuPriv) {
    val io = priv.io
    if (isNormalChip(priv.rtlhal.version)) {
        var tmp1byte = io.read8(REG_FWHW_TXQ_CTRL + 2)
        io.write8(REG_FWHW_TXQ_CTRL + 2, tmp1byte and BIT(6).inv() and 0xFF)
        io.write8(REG_TBTT_PROHIBIT + 1, 0x64)
        tmp1byte = io.read8(REG_TBTT_PROHIBIT + 2)
        tmp1byte = tmp1byte and BIT(0).inv() and 0xFF
        io.write8(REG_TBTT_PROHIBIT + 2, tmp1byte)
    } else {
        io.write8(REG_TXPAUSE, io.read8(REG_TXPAUSE) or BIT(6))
    }
}

/** hw.c:1177. */
private fun rtl92cuEnableBcnSubFunc(priv: Rtl8192cuPriv) {
    if (isNormalChip(priv.rtlhal.version)) {
        rtl92cuSetBcnCtrlReg(priv, 0, BIT(1))
    } else {
        rtl92cuSetBcnCtrlReg(priv, 0, BIT(4))
    }
}

/** hw.c:1199, NO LINK and STATION only: the ADHOC/AP beacon paths are not ported. */
private fun rtl92cuSetMediaStatus(priv: Rtl8192cuPriv, type: Int): Int {
    val io = priv.io
    var btMsr = io.read8(MSR)
    btMsr = btMsr and 0xfc
    if (type == NL80211_IFTYPE_UNSPECIFIED || type == NL80211_IFTYPE_STATION) {
        rtl92cuStopTxBeacon(priv)
        rtl92cuEnableBcnSubFunc(priv)
    } else {
        Rtl8192cuLog.w("Set HW_VAR_MEDIA_STATUS:No such media status(%x)".format(type))
    }
    if (type == NL80211_IFTYPE_UNSPECIFIED) {
        btMsr = btMsr or MSR_NOLINK
    } else if (type == NL80211_IFTYPE_STATION) {
        btMsr = btMsr or MSR_INFRA
    } else {
        Rtl8192cuLog.e("Network type $type not supported!")
        return 1
    }
    io.write8(MSR, btMsr)
    if ((btMsr and MSR_MASK) == MSR_AP) {
        io.write8(REG_BCNTCFG + 1, 0x00)
    } else {
        io.write8(REG_BCNTCFG + 1, 0x66)
    }
    return 0
}

/** hw.c:939. */
private fun disableRfafeandresetbb(priv: Rtl8192cuPriv) {
    val io = priv.io
    val erfpath = 0
    io.write8(REG_TXPAUSE, 0xFF)
    rtlSetRfReg(priv, erfpath, 0x0, MASKBYTE0, 0x0)
    var value8 = APSDOFF
    io.write8(REG_APSD_CTRL, value8)
    value8 = FEN_USBD or FEN_USBA or FEN_BB_GLB_RSTN
    io.write8(REG_SYS_FUNC_EN, value8)
    value8 = value8 and FEN_BB_GLB_RSTN.inv()
    io.write8(REG_SYS_FUNC_EN, value8)
}

/** hw.c:963. */
private fun resetdigitalprocedure1(priv: Rtl8192cuPriv, withouthwsm: Boolean) {
    val io = priv.io
    if (priv.rtlhal.fwVersion <= 0x20) {
        io.write8(REG_MCUFWDL, 0)
        var valu16 = io.read16(REG_SYS_FUNC_EN)
        io.write16(REG_SYS_FUNC_EN, valu16 and FEN_CPUEN.inv())
        valu16 = io.read16(REG_SYS_FUNC_EN) and 0x0FFF
        io.write16(REG_SYS_FUNC_EN, valu16 or FEN_HWPDN or FEN_ELDR)
        valu16 = io.read16(REG_SYS_FUNC_EN)
        io.write16(REG_SYS_FUNC_EN, valu16 or FEN_CPUEN)
    } else {
        var retryCnts = 0
        if ((io.read8(REG_MCUFWDL) and BIT(1)) != 0) {
            io.write8(REG_MCUFWDL, 0)
            io.write8(REG_HMETFR + 3, 0x20)
            while (true) {
                retryCnts += 1
                val keepGoing = (retryCnts - 1 < 100) && ((FEN_CPUEN and io.read16(REG_SYS_FUNC_EN)) != 0)
                if (!keepGoing) break
                sleepUs(50)
            }
            if (retryCnts >= 100) {
                Rtl8192cuLog.e("8051 reset failed!.........................")
                io.write8(REG_SYS_FUNC_EN + 1, 0x50)
                sleepUs(100)
            }
        }
        io.write8(REG_SYS_FUNC_EN + 1, 0x54)
        io.write8(REG_MCUFWDL, 0)
    }
    if (withouthwsm) {
        io.write16(REG_SYS_CLKR, 0x70A3)
        io.write8(REG_AFE_PLL_CTRL, 0x80)
        io.write16(REG_AFE_XTAL_CTRL, 0x880F)
        io.write8(REG_SYS_ISO_CTRL, 0xF9)
    }
}

/** hw.c:1029. */
private fun resetdigitalprocedure2(priv: Rtl8192cuPriv) {
    priv.io.write16(REG_SYS_CLKR, 0x70A3)
    priv.io.write8(REG_SYS_ISO_CTRL + 1, 0x82)
}

/** hw.c:1041. Step 2 writes the GPIO_MUXCFG value to REG_GPIO_PIN_CTRL+2, as the source does. */
private fun disablegpio(priv: Rtl8192cuPriv) {
    val io = priv.io
    io.write16(REG_GPIO_PIN_CTRL + 2, 0x0000)
    var value32 = io.read32(REG_GPIO_PIN_CTRL) and 0xFFFF00FF.toInt()
    val value8 = value32 and 0x000000FF
    value32 = value32 or (value8 shl 8) or 0x00FF0000
    io.write32(REG_GPIO_PIN_CTRL, value32)
    io.write8(REG_GPIO_MUXCFG + 3, 0x00)
    var value16 = io.read16(REG_GPIO_MUXCFG + 2) and 0xFF0F
    val value8b = value16 and 0x000F
    value16 = value16 or (value8b shl 4) or 0x0780
    io.write16(REG_GPIO_PIN_CTRL + 2, value16)
    io.write16(REG_LEDCFG0, 0x8080)
}

/** hw.c:1071. */
private fun disableAnalog(priv: Rtl8192cuPriv, withouthwsm: Boolean) {
    val io = priv.io
    if (withouthwsm) {
        io.write8(REG_LDOA15_CTRL, 0x04)
        var value8 = io.read8(REG_LDOV12D_CTRL)
        value8 = value8 and LDV12_EN.inv() and 0xFF
        io.write8(REG_LDOV12D_CTRL, value8)
    }
    io.write8(REG_SPS0_CTRL, 0x23)
    val value16 = APDM_HOST or AFSM_HSUS or PFM_ALDN
    io.write16(REG_APS_FSMCO, value16)
    io.write8(REG_RSV_CTRL, 0x0E)
}

/** hw.c:1100. */
private fun carddisableHwsm(priv: Rtl8192cuPriv) {
    disableRfafeandresetbb(priv)
    resetdigitalprocedure1(priv, false)
    disablegpio(priv)
    disableAnalog(priv, false)
}

/** hw.c:1112. */
private fun carddisablewithoutHwsm(priv: Rtl8192cuPriv) {
    disableRfafeandresetbb(priv)
    resetdigitalprocedure1(priv, true)
    disablegpio(priv)
    resetdigitalprocedure2(priv)
    disableAnalog(priv, true)
}

/** hw.c:1257. led_control writes no register (led.c:63). */
fun rtl92cuCardDisable(priv: Rtl8192cuPriv) {
    priv.mac80211.linkState = MAC80211_NOLINK
    val opmode = NL80211_IFTYPE_UNSPECIFIED
    rtl92cuSetMediaStatus(priv, opmode)
    priv.psc.curPsLevel = priv.psc.curPsLevel or RT_RF_OFF_LEVL_HALT_NIC
    if (priv.usb.disablehwsm) {
        carddisableHwsm(priv)
    } else {
        carddisablewithoutHwsm(priv)
    }
    priv.phy.iqkInitialized = false
}

/** hw.c:1279. */
fun rtl92cuSetCheckBssid(priv: Rtl8192cuPriv, checkBssid: Boolean) {
    if (priv.psc.rfpwrState != ERFON) return
    var regRcr = priv.ops.getHwReg(priv, HW_VAR_RCR)
    val normalChip = isNormalChip(priv.rtlhal.version)
    if (checkBssid) {
        val tmp: Int
        if (normalChip) {
            regRcr = regRcr or RCR_CBSSID_DATA or RCR_CBSSID_BCN
            tmp = BIT(4)
        } else {
            regRcr = regRcr or RCR_CBSSID
            tmp = BIT(4) or BIT(5)
        }
        priv.ops.setHwReg(priv, HW_VAR_RCR, regRcr)
        rtl92cuSetBcnCtrlReg(priv, 0, tmp)
    } else {
        val tmp: Int
        if (normalChip) {
            regRcr = regRcr and (RCR_CBSSID_DATA or RCR_CBSSID_BCN).inv()
            tmp = BIT(4)
        } else {
            regRcr = regRcr and RCR_CBSSID.inv()
            tmp = BIT(4) or BIT(5)
        }
        regRcr = regRcr and (RCR_CBSSID_DATA or RCR_CBSSID_BCN).inv()
        priv.ops.setHwReg(priv, HW_VAR_RCR, regRcr)
        rtl92cuSetBcnCtrlReg(priv, tmp, 0)
    }
}

/** hw.c:1322; returns -EOPNOTSUPP for a type _rtl92cu_set_media_status rejects. */
fun rtl92cuSetNetworkType(priv: Rtl8192cuPriv, type: Int): Int {
    if (rtl92cuSetMediaStatus(priv, type) != 0) {
        return -95 // -EOPNOTSUPP
    }
    if (priv.mac80211.linkState == MAC80211_LINKED) {
        if (type != NL80211_IFTYPE_AP) {
            rtl92cuSetCheckBssid(priv, true)
        }
    } else {
        rtl92cuSetCheckBssid(priv, false)
    }
    return 0
}

/** hw.c:1403, minus HW_VAR_CORRECT_TSF (STA/IBSS TSF sync). */
fun rtl92cuGetHwReg(priv: Rtl8192cuPriv, variable: Int): Int {
    val mac = priv.mac80211
    val ppsc = priv.psc
    val io = priv.io
    when (variable) {
        HW_VAR_RCR -> return mac.rxConf
        HW_VAR_RF_STATE -> return ppsc.rfpwrState
        HW_VAR_FWLPS_RF_ON -> {
            val rfstate = priv.ops.getHwReg(priv, HW_VAR_RF_STATE)
            if (rfstate == ERFOFF) return 1
            var valRcr = io.read32(REG_RCR)
            valRcr = valRcr and 0x00070000
            return if (valRcr == 0) 1 else 0
        }
        HW_VAR_FW_PSMODE_STATUS -> return if (ppsc.fwCurrentInpsmode) 1 else 0
        HW_VAR_MGT_FILTER -> return io.read16(REG_RXFLTMAP0)
        HW_VAR_CTRL_FILTER -> return io.read16(REG_RXFLTMAP1)
        HW_VAR_DATA_FILTER -> return io.read16(REG_RXFLTMAP2)
        HAL_DEF_WOWLAN -> return 0
        else -> throw UnsupportedOperationException(
            "rtl92cu_get_hw_reg variable 0x%x is not ported".format(variable)
        )
    }
}

/** hw.c:1480: the variables the monitor-mode bring-up, channel switch and watchdog set. */
fun rtl92cuSetHwReg(priv: Rtl8192cuPriv, variable: Int, value: Int) {
    val io = priv.io
    val mac = priv.mac80211
    when (variable) {
        HW_VAR_SLOT_TIME -> {
            io.write8(REG_SLOT, value)
            for (eAci in 0 until AC_MAX) {
                priv.ops.setHwReg(priv, HW_VAR_AC_PARAM, eAci)
            }
        }
        HW_VAR_AC_PARAM -> {
            val eAci = value
            val ac = mac.ac[eAci]
            var u4bAcParam = ac.aifs
            u4bAcParam = u4bAcParam or ((ac.cwMin and 0xF) shl AC_PARAM_ECW_MIN_OFFSET)
            u4bAcParam = u4bAcParam or ((ac.cwMax and 0xF) shl AC_PARAM_ECW_MAX_OFFSET)
            u4bAcParam = u4bAcParam or (ac.txOp shl AC_PARAM_TXOP_OFFSET)
            when (eAci) {
                AC1_BK -> io.write32(REG_EDCA_BK_PARAM, u4bAcParam)
                AC0_BE -> io.write32(REG_EDCA_BE_PARAM, u4bAcParam)
                AC2_VI -> io.write32(REG_EDCA_VI_PARAM, u4bAcParam)
                AC3_VO -> io.write32(REG_EDCA_VO_PARAM, u4bAcParam)
                else -> Rtl8192cuLog.w("rtl8192cu: invalid aci: $eAci !")
            }
        }
        HW_VAR_RCR -> {
            io.write32(REG_RCR, value)
            mac.rxConf = value
        }
        HW_VAR_RETRY_LIMIT -> {
            io.write16(REG_RL, (value shl RETRY_LIMIT_SHORT_SHIFT) or (value shl RETRY_LIMIT_LONG_SHIFT))
        }
        HW_VAR_WPA_CONFIG -> io.write8(REG_SECCFG, value)
        HW_VAR_FW_PSMODE_STATUS -> priv.psc.fwCurrentInpsmode = value != 0
        HW_VAR_MGT_FILTER -> {
            io.write16(REG_RXFLTMAP0, value)
            mac.rxMgtFilter = value
        }
        HW_VAR_CTRL_FILTER -> {
            io.write16(REG_RXFLTMAP1, value)
            mac.rxCtrlFilter = value
        }
        HW_VAR_DATA_FILTER -> {
            io.write16(REG_RXFLTMAP2, value)
            mac.rxDataFilter = value
        }
        else -> throw UnsupportedOperationException(
            "rtl92cu_set_hw_reg variable 0x%x is not ported".format(variable)
        )
    }
}

/** hw.c:1480 byte-valued variables (HW_VAR_ETHER_ADDR, HW_VAR_SIFS). */
fun rtl92cuSetHwRegBytes(priv: Rtl8192cuPriv, variable: Int, value: ByteArray) {
    val io = priv.io
    when (variable) {
        HW_VAR_ETHER_ADDR -> {
            for (idx in 0 until 6) {
                io.write8(REG_MACID + idx, value[idx].toInt() and 0xFF)
            }
        }
        HW_VAR_SIFS -> {
            io.write8(REG_SIFS_CCK + 1, value[0].toInt() and 0xFF)
            io.write8(REG_SIFS_OFDM + 1, value[1].toInt() and 0xFF)
            io.write8(REG_SPEC_SIFS + 1, value[0].toInt() and 0xFF)
            io.write8(REG_MAC_SPEC_SIFS + 1, value[0].toInt() and 0xFF)
            io.write8(REG_R2T_SIFS + 1, value[0].toInt() and 0xFF)
            io.write8(REG_T2T_SIFS + 1, value[0].toInt() and 0xFF)
        }
        else -> throw UnsupportedOperationException(
            "rtl92cu_set_hw_reg variable 0x%x is not ported (bytes)".format(variable)
        )
    }
}

/** hw.c:2063. */
fun rtl92cuUpdateChannelAccessSetting(priv: Rtl8192cuPriv) {
    val mac = priv.mac80211
    priv.ops.setHwReg(priv, HW_VAR_SLOT_TIME, mac.slotTime)
    val sifsTimer = if (!mac.htEnable) 0x0a0a else 0x0e0e
    priv.ops.setHwRegBytes(
        priv, HW_VAR_SIFS,
        byteArrayOf((sifsTimer and 0xFF).toByte(), ((sifsTimer ushr 8) and 0xFF).toByte())
    )
}
