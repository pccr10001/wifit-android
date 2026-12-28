package li.power.app.wifitandroid.chips.rtl8192cu

/**
 * rtlwifi rtl8192cu/phy.c: RF register access, MAC/BB/RF table config, BW switch, LCK.
 */

/** phy.c:18. */
fun rtl92cuPhyQueryRfReg(priv: Rtl8192cuPriv, rfpath: Int, regaddr: Int, bitmask: Int): Int {
    val originalValue = if (priv.phy.rfMode != RF_OP_BY_FW) {
        rtl92cPhyRfSerialRead(priv, rfpath, regaddr)
    } else {
        rtl92cPhyFwRfSerialRead(priv, rfpath, regaddr)
    }
    val bitshift = calculateBitShift(bitmask)
    return (originalValue and bitmask) ushr bitshift
}

/** phy.c:43. A masked write folds `data` in unmasked, as in C. */
fun rtl92cuPhySetRfReg(priv: Rtl8192cuPriv, rfpath: Int, regaddr: Int, bitmask: Int, dataIn: Int) {
    var data = dataIn
    if (priv.phy.rfMode != RF_OP_BY_FW) {
        if (bitmask != RFREG_OFFSET_MASK) {
            val originalValue = rtl92cPhyRfSerialRead(priv, rfpath, regaddr)
            val bitshift = calculateBitShift(bitmask)
            data = (originalValue and bitmask.inv()) or (data shl bitshift)
        }
        rtl92cPhyRfSerialWrite(priv, rfpath, regaddr, data)
    } else {
        if (bitmask != RFREG_OFFSET_MASK) {
            val originalValue = rtl92cPhyFwRfSerialRead(priv, rfpath, regaddr)
            val bitshift = calculateBitShift(bitmask)
            data = (originalValue and bitmask.inv()) or (data shl bitshift)
        }
        rtl92cPhyFwRfSerialWrite(priv, rfpath, regaddr, data)
    }
}

fun rtl92cuPhyMacConfig(priv: Rtl8192cuPriv): Boolean = rtl92cuPhyConfigMacWithHeaderfile(priv)

/** phy.c:90. */
fun rtl92cuPhyBbConfig(priv: Rtl8192cuPriv): Boolean {
    val io = priv.io
    val bRegHwparafile = 1
    var rtstatus = true
    rtl92cPhyInitBbRfRegisterDefinition(priv)
    val regval = io.read16(REG_SYS_FUNC_EN)
    io.write16(REG_SYS_FUNC_EN, regval or BIT(13) or BIT(0) or BIT(1))
    io.write8(REG_AFE_PLL_CTRL, 0x83)
    io.write8(REG_AFE_PLL_CTRL + 1, 0xdb)
    io.write8(REG_RF_CTRL, RF_EN or RF_RSTB or RF_SDMRSTB)
    io.write8(REG_SYS_FUNC_EN, FEN_USBA or FEN_USBD or FEN_BB_GLB_RSTN or FEN_BBRSTB)
    val regval32 = io.read32(RFPGA0_XCD_RFPARAMETER)
    io.write32(RFPGA0_XCD_RFPARAMETER, regval32 and BIT(31).inv())
    io.write8(REG_LDOHCI12_CTRL, 0x0f)
    io.write8(REG_AFE_XTAL_CTRL + 1, 0x80)
    if (bRegHwparafile == 1) {
        rtstatus = rtl92cPhyBb8192cConfigParafile(priv)
    }
    return rtstatus
}

/** phy.c:116. */
private fun rtl92cuPhyConfigMacWithHeaderfile(priv: Rtl8192cuPriv): Boolean {
    val ptrarray = priv.phy.hwparamTables[MAC_REG]
    var i = 0
    while (i + 1 < ptrarray.size) {
        priv.io.write8(ptrarray[i], ptrarray[i + 1] and 0xFF)
        i += 2
    }
    return true
}

/**
 * phy.c:133. PHY_REG rows still write their address after rtl_addr_delay, as in C.
 */
fun rtl92cuPhyConfigBbWithHeaderfile(priv: Rtl8192cuPriv, configtype: Int): Boolean {
    val rtlphy = priv.phy
    val agctabArrayTable: IntArray
    val phyRegarrayTable: IntArray
    if (is92cSerial(priv.rtlhal.version)) {
        agctabArrayTable = rtlphy.hwparamTables[AGCTAB_2T]
        phyRegarrayTable = rtlphy.hwparamTables[PHY_REG_2T]
    } else {
        agctabArrayTable = rtlphy.hwparamTables[AGCTAB_1T]
        phyRegarrayTable = rtlphy.hwparamTables[PHY_REG_1T]
    }
    if (configtype == BASEBAND_CONFIG_PHY_REG) {
        var i = 0
        while (i + 1 < phyRegarrayTable.size) {
            rtlAddrDelay(phyRegarrayTable[i])
            rtlSetBbReg(priv, phyRegarrayTable[i], MASKDWORD, phyRegarrayTable[i + 1])
            sleepUs(1)
            i += 2
        }
    } else if (configtype == BASEBAND_CONFIG_AGC_TAB) {
        var i = 0
        while (i + 1 < agctabArrayTable.size) {
            rtlSetBbReg(priv, agctabArrayTable[i], MASKDWORD, agctabArrayTable[i + 1])
            sleepUs(1)
            i += 2
        }
    }
    return true
}

/** phy.c:180. */
fun rtl92cuPhyConfigBbWithPgheaderfile(priv: Rtl8192cuPriv, configtype: Int): Boolean {
    val rtlphy = priv.phy
    rtlphy.pwrgroupCnt = 0
    val phyRegarrayTablePg = rtlphy.hwparamTables[PHY_REG_PG]
    if (configtype == BASEBAND_CONFIG_PHY_REG) {
        var i = 0
        while (i + 2 < phyRegarrayTablePg.size) {
            rtlAddrDelay(phyRegarrayTablePg[i])
            rtl92cStorePwrindexDiffrateOffset(
                priv, phyRegarrayTablePg[i], phyRegarrayTablePg[i + 1], phyRegarrayTablePg[i + 2]
            )
            i += 3
        }
    }
    return true
}

/** phy.c:207. */
fun rtl92cuPhyConfigRfWithHeaderfile(priv: Rtl8192cuPriv, rfpath: Int): Boolean {
    val rtlphy = priv.phy
    val radioaArrayTable: IntArray
    val radiobArrayTable: IntArray
    if (is92cSerial(priv.rtlhal.version)) {
        radioaArrayTable = rtlphy.hwparamTables[RADIOA_2T]
        radiobArrayTable = rtlphy.hwparamTables[RADIOB_2T]
    } else {
        radioaArrayTable = rtlphy.hwparamTables[RADIOA_1T]
        radiobArrayTable = rtlphy.hwparamTables[RADIOB_1T]
    }
    if (rfpath == RF90_PATH_A) {
        var i = 0
        while (i + 1 < radioaArrayTable.size) {
            rtlRfregDelay(priv, rfpath, radioaArrayTable[i], RFREG_OFFSET_MASK, radioaArrayTable[i + 1])
            i += 2
        }
    } else if (rfpath == RF90_PATH_B) {
        var i = 0
        while (i + 1 < radiobArrayTable.size) {
            rtlRfregDelay(priv, rfpath, radiobArrayTable[i], RFREG_OFFSET_MASK, radiobArrayTable[i + 1])
            i += 2
        }
    } else if (rfpath == RF90_PATH_C || rfpath == RF90_PATH_D) {
        Rtl8192cuLog.e("switch case %#x not processed".format(rfpath))
    }
    return true
}

/** phy.c:263. */
fun rtl92cuPhySetBwModeCallback(priv: Rtl8192cuPriv) {
    val io = priv.io
    val rtlphy = priv.phy
    val mac = priv.mac80211
    if (isHalStop(priv.rtlhal)) {
        rtlphy.setBwmodeInprogress = false
        return
    }
    var regBwOpmode = io.read8(REG_BWOPMODE)
    var regPrsrRsc = io.read8(REG_RRSR + 2)
    if (rtlphy.currentChanBw == HT_CHANNEL_WIDTH_20) {
        regBwOpmode = regBwOpmode or BW_OPMODE_20MHZ
        io.write8(REG_BWOPMODE, regBwOpmode)
    } else if (rtlphy.currentChanBw == HT_CHANNEL_WIDTH_20_40) {
        regBwOpmode = regBwOpmode and BW_OPMODE_20MHZ.inv()
        io.write8(REG_BWOPMODE, regBwOpmode)
        regPrsrRsc = (regPrsrRsc and 0x90) or (mac.cur40PrimeSc shl 5)
        io.write8(REG_RRSR + 2, regPrsrRsc)
    } else {
        Rtl8192cuLog.e("unknown bandwidth: %#X".format(rtlphy.currentChanBw))
    }
    if (rtlphy.currentChanBw == HT_CHANNEL_WIDTH_20) {
        rtlSetBbReg(priv, RFPGA0_RFMOD, BRFMOD, 0x0)
        rtlSetBbReg(priv, RFPGA1_RFMOD, BRFMOD, 0x0)
        rtlSetBbReg(priv, RFPGA0_ANALOGPARAMETER2, BIT(10), 1)
    } else if (rtlphy.currentChanBw == HT_CHANNEL_WIDTH_20_40) {
        rtlSetBbReg(priv, RFPGA0_RFMOD, BRFMOD, 0x1)
        rtlSetBbReg(priv, RFPGA1_RFMOD, BRFMOD, 0x1)
        rtlSetBbReg(priv, RCCK0_SYSTEM, BCCK_SIDEBAND, mac.cur40PrimeSc ushr 1)
        rtlSetBbReg(priv, ROFDM1_LSTF, 0xC00, mac.cur40PrimeSc)
        rtlSetBbReg(priv, RFPGA0_ANALOGPARAMETER2, BIT(10), 0)
        rtlSetBbReg(
            priv, 0x818, BIT(26) or BIT(27),
            if (mac.cur40PrimeSc == HAL_PRIME_CHNL_OFFSET_LOWER) 2 else 1
        )
    } else {
        Rtl8192cuLog.e("unknown bandwidth: %#X".format(rtlphy.currentChanBw))
    }
    rtl92cuPhyRf6052SetBandwidth(priv, rtlphy.currentChanBw)
    rtlphy.setBwmodeInprogress = false
}

/** phy.c:325. */
fun rtl92cuBbBlockOn(priv: Rtl8192cuPriv) {
    rtlSetBbReg(priv, RFPGA0_RFMOD, BCCKEN, 0x1)
    rtlSetBbReg(priv, RFPGA0_RFMOD, BOFDMEN, 0x1)
}

/** phy.c:335; 0xd03 is unnamed in the source. */
fun rtl92cuPhyLcCalibrate(priv: Rtl8192cuPriv, is2t: Boolean) {
    val io = priv.io
    var rfAMode = 0
    var rfBMode = 0
    val tmpreg = io.read8(0xd03)
    if ((tmpreg and 0x70) != 0) {
        io.write8(0xd03, tmpreg and 0x8F)
    } else {
        io.write8(REG_TXPAUSE, 0xFF)
    }
    if ((tmpreg and 0x70) != 0) {
        rfAMode = rtlGetRfReg(priv, RF90_PATH_A, 0x00, MASK12BITS)
        if (is2t) {
            rfBMode = rtlGetRfReg(priv, RF90_PATH_B, 0x00, MASK12BITS)
        }
        rtlSetRfReg(priv, RF90_PATH_A, 0x00, MASK12BITS, (rfAMode and 0x8FFFF) or 0x10000)
        if (is2t) {
            rtlSetRfReg(priv, RF90_PATH_B, 0x00, MASK12BITS, (rfBMode and 0x8FFFF) or 0x10000)
        }
    }
    val lcCal = rtlGetRfReg(priv, RF90_PATH_A, 0x18, MASK12BITS)
    rtlSetRfReg(priv, RF90_PATH_A, 0x18, MASK12BITS, lcCal or 0x08000)
    sleepMs(100)
    if ((tmpreg and 0x70) != 0) {
        io.write8(0xd03, tmpreg)
        rtlSetRfReg(priv, RF90_PATH_A, 0x00, MASK12BITS, rfAMode)
        if (is2t) {
            rtlSetRfReg(priv, RF90_PATH_B, 0x00, MASK12BITS, rfBMode)
        }
    } else {
        io.write8(REG_TXPAUSE, 0x00)
    }
}
