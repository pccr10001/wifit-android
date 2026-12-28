package li.power.app.wifitandroid.chips.rtl8192cu

/**
 * rtlwifi rtl8192c/phy_common.c: BB/RF register access, BB config, IQK, LCK, RF path switch.
 * RT_CANNOT_IO is the constant false (phy_common.h:13), so its early returns are not ported.
 */

fun calculateBitShift(bitmask: Int): Int = if (bitmask == 0) 0 else Integer.numberOfTrailingZeros(bitmask)

/** phy_common.c:12. */
fun rtl92cPhyQueryBbReg(priv: Rtl8192cuPriv, regaddr: Int, bitmask: Int): Int {
    val originalvalue = priv.io.read32(regaddr)
    val bitshift = calculateBitShift(bitmask)
    return (originalvalue and bitmask) ushr bitshift
}

/** phy_common.c:31. `data` is not masked: a value wider than `bitmask` spills, as in C. */
fun rtl92cPhySetBbReg(priv: Rtl8192cuPriv, regaddr: Int, bitmask: Int, data: Int) {
    var value = data
    if (bitmask != MASKDWORD) {
        val originalvalue = priv.io.read32(regaddr)
        val bitshift = calculateBitShift(bitmask)
        value = (originalvalue and bitmask.inv()) or (data shl bitshift)
    }
    priv.io.write32(regaddr, value)
}

/** phy_common.c:55: deprecated in the source, returns 0. */
internal fun rtl92cPhyFwRfSerialRead(priv: Rtl8192cuPriv, rfpath: Int, offset: Int): Int {
    Rtl8192cuLog.w("rtl8192c-common: _rtl92c_phy_fw_rf_serial_read deprecated!")
    return 0
}

/** phy_common.c:63: deprecated in the source, writes nothing. */
internal fun rtl92cPhyFwRfSerialWrite(priv: Rtl8192cuPriv, rfpath: Int, offset: Int, data: Int) {
    Rtl8192cuLog.w("rtl8192c-common: _rtl92c_phy_fw_rf_serial_write deprecated!")
}

/** phy_common.c:71. */
fun rtl92cPhyRfSerialRead(priv: Rtl8192cuPriv, rfpath: Int, offset: Int): Int {
    val pphyreg = priv.phy.phyregDef[rfpath]
    val newoffset = offset and 0x3f
    val tmplong = rtlGetBbReg(priv, RFPGA0_XA_HSSIPARAMETER2, MASKDWORD)
    val tmplong2Base = if (rfpath == RF90_PATH_A) tmplong
    else rtlGetBbReg(priv, pphyreg.rfhssiPara2, MASKDWORD)
    var tmplong2 = (tmplong2Base and BLSSIREADADDRESS.inv()) or (newoffset shl 23) or BLSSIREADEDGE
    rtlSetBbReg(priv, RFPGA0_XA_HSSIPARAMETER2, MASKDWORD, tmplong and BLSSIREADEDGE.inv())
    sleepMs(1)
    rtlSetBbReg(priv, pphyreg.rfhssiPara2, MASKDWORD, tmplong2)
    sleepMs(1)
    rtlSetBbReg(priv, RFPGA0_XA_HSSIPARAMETER2, MASKDWORD, tmplong or BLSSIREADEDGE)
    sleepMs(1)
    var rfpiEnable = 0
    if (rfpath == RF90_PATH_A) {
        rfpiEnable = rtlGetBbReg(priv, RFPGA0_XA_HSSIPARAMETER1, BIT(8)) and 0xFF
    } else if (rfpath == RF90_PATH_B) {
        rfpiEnable = rtlGetBbReg(priv, RFPGA0_XB_HSSIPARAMETER1, BIT(8)) and 0xFF
    }
    return if (rfpiEnable != 0) {
        rtlGetBbReg(priv, pphyreg.rfRbpi, BLSSIREADBACKDATA)
    } else {
        rtlGetBbReg(priv, pphyreg.rfRb, BLSSIREADBACKDATA)
    }
}

/** phy_common.c:122. */
fun rtl92cPhyRfSerialWrite(priv: Rtl8192cuPriv, rfpath: Int, offset: Int, data: Int) {
    val pphyreg = priv.phy.phyregDef[rfpath]
    val newoffset = offset and 0x3f
    val dataAndAddr = ((newoffset shl 20) or (data and 0x000fffff)) and 0x0fffffff
    rtlSetBbReg(priv, pphyreg.rf3wireOffset, MASKDWORD, dataAndAddr)
}

/** phy_common.c:146; the 0xe74-0xe88 registers are unnamed in the source. */
private fun rtl92cPhyBbConfig1t(priv: Rtl8192cuPriv) {
    rtlSetBbReg(priv, RFPGA0_TXINFO, 0x3, 0x2)
    rtlSetBbReg(priv, RFPGA1_TXINFO, 0x300033, 0x200022)
    rtlSetBbReg(priv, RCCK0_AFESETTING, MASKBYTE3, 0x45)
    rtlSetBbReg(priv, ROFDM0_TRXPATHENABLE, MASKBYTE0, 0x23)
    rtlSetBbReg(priv, ROFDM0_AGCPARAMETER1, 0x30, 0x1)
    rtlSetBbReg(priv, 0xe74, 0x0c000000, 0x2)
    rtlSetBbReg(priv, 0xe78, 0x0c000000, 0x2)
    rtlSetBbReg(priv, 0xe7c, 0x0c000000, 0x2)
    rtlSetBbReg(priv, 0xe80, 0x0c000000, 0x2)
    rtlSetBbReg(priv, 0xe88, 0x0c000000, 0x2)
}

fun rtl92cPhyRfConfig(priv: Rtl8192cuPriv): Boolean = priv.ops.phyRf6052Config(priv)

/** phy_common.c:168. */
internal fun rtl92cPhyBb8192cConfigParafile(priv: Rtl8192cuPriv): Boolean {
    val rtlphy = priv.phy
    var rtstatus = priv.ops.configBbWithHeaderfile(priv, BASEBAND_CONFIG_PHY_REG)
    if (!rtstatus) {
        Rtl8192cuLog.e("Write BB Reg Fail!!")
        return false
    }
    if (rtlphy.rfType == RF_1T2R) {
        rtl92cPhyBbConfig1t(priv)
    }
    if (!priv.efuse.autoloadFailflag) {
        rtlphy.pwrgroupCnt = 0
        rtstatus = priv.ops.configBbWithPgHeaderfile(priv, BASEBAND_CONFIG_PHY_REG)
    }
    if (!rtstatus) {
        Rtl8192cuLog.e("BB_PG Reg Fail!!")
        return false
    }
    rtstatus = priv.ops.configBbWithHeaderfile(priv, BASEBAND_CONFIG_AGC_TAB)
    if (!rtstatus) {
        Rtl8192cuLog.e("AGC Table Fail")
        return false
    }
    rtlphy.cckHighPower = rtlGetBbReg(priv, RFPGA0_XA_HSSIPARAMETER2, 0x200) != 0
    return true
}

// _rtl92c_store_pwrindex_diffrate_offset (phy_common.c:208): register -> origoffset column.
private val PWRINDEX_COLUMN: Map<Int, Int> = mapOf(
    RTXAGC_A_RATE18_06 to 0,
    RTXAGC_A_RATE54_24 to 1,
    RTXAGC_A_CCK1_MCS32 to 6,
    RTXAGC_A_MCS03_MCS00 to 2,
    RTXAGC_A_MCS07_MCS04 to 3,
    RTXAGC_A_MCS11_MCS08 to 4,
    RTXAGC_A_MCS15_MCS12 to 5,
    RTXAGC_B_RATE18_06 to 8,
    RTXAGC_B_RATE54_24 to 9,
    RTXAGC_B_CCK1_55_MCS32 to 14,
    RTXAGC_B_MCS03_MCS00 to 10,
    RTXAGC_B_MCS07_MCS04 to 11,
    RTXAGC_B_MCS11_MCS08 to 12,
    RTXAGC_B_MCS15_MCS12 to 13
)

/** phy_common.c:208; RTXAGC_B_CCK11_A_CCK2_11 picks its column by mask. */
fun rtl92cStorePwrindexDiffrateOffset(priv: Rtl8192cuPriv, regaddr: Int, bitmask: Int, data: Int) {
    val rtlphy = priv.phy
    val row = rtlphy.mcsTxpwrlevelOrigoffset[rtlphy.pwrgroupCnt]
    PWRINDEX_COLUMN[regaddr]?.let { row[it] = data }
    if (regaddr == RTXAGC_B_CCK11_A_CCK2_11 && bitmask == 0xffffff00.toInt()) row[7] = data
    if (regaddr == RTXAGC_B_CCK11_A_CCK2_11 && bitmask == 0x000000ff) row[15] = data
    if (regaddr == RTXAGC_B_MCS15_MCS12) rtlphy.pwrgroupCnt += 1
}

/** phy_common.c:395. */
fun rtl92cPhyInitBbRfRegisterDefinition(priv: Rtl8192cuPriv) {
    val a = priv.phy.phyregDef[0]
    val b = priv.phy.phyregDef[1]
    val c = priv.phy.phyregDef[2]
    val d = priv.phy.phyregDef[3]

    a.rfintfs = RFPGA0_XAB_RFINTERFACESW
    b.rfintfs = RFPGA0_XAB_RFINTERFACESW
    c.rfintfs = RFPGA0_XCD_RFINTERFACESW
    d.rfintfs = RFPGA0_XCD_RFINTERFACESW

    a.rfintfi = RFPGA0_XAB_RFINTERFACERB
    b.rfintfi = RFPGA0_XAB_RFINTERFACERB
    c.rfintfi = RFPGA0_XCD_RFINTERFACERB
    d.rfintfi = RFPGA0_XCD_RFINTERFACERB

    a.rfintfo = RFPGA0_XA_RFINTERFACEOE
    b.rfintfo = RFPGA0_XB_RFINTERFACEOE

    a.rfintfe = RFPGA0_XA_RFINTERFACEOE
    b.rfintfe = RFPGA0_XB_RFINTERFACEOE

    a.rf3wireOffset = RFPGA0_XA_LSSIPARAMETER
    b.rf3wireOffset = RFPGA0_XB_LSSIPARAMETER

    a.rflssiSelect = RFPGA0_XAB_RFPARAMETER
    b.rflssiSelect = RFPGA0_XAB_RFPARAMETER
    c.rflssiSelect = RFPGA0_XCD_RFPARAMETER
    d.rflssiSelect = RFPGA0_XCD_RFPARAMETER

    a.rftxgainStage = RFPGA0_TXGAINSTAGE
    b.rftxgainStage = RFPGA0_TXGAINSTAGE
    c.rftxgainStage = RFPGA0_TXGAINSTAGE
    d.rftxgainStage = RFPGA0_TXGAINSTAGE

    a.rfhssiPara1 = RFPGA0_XA_HSSIPARAMETER1
    b.rfhssiPara1 = RFPGA0_XB_HSSIPARAMETER1

    a.rfhssiPara2 = RFPGA0_XA_HSSIPARAMETER2
    b.rfhssiPara2 = RFPGA0_XB_HSSIPARAMETER2

    a.rfswCtrl = RFPGA0_XAB_SWITCHCONTROL
    b.rfswCtrl = RFPGA0_XAB_SWITCHCONTROL
    c.rfswCtrl = RFPGA0_XCD_SWITCHCONTROL
    d.rfswCtrl = RFPGA0_XCD_SWITCHCONTROL

    a.rfagcControl1 = ROFDM0_XAAGCCORE1
    b.rfagcControl1 = ROFDM0_XBAGCCORE1
    c.rfagcControl1 = ROFDM0_XCAGCCORE1
    d.rfagcControl1 = ROFDM0_XDAGCCORE1

    a.rfagcControl2 = ROFDM0_XAAGCCORE2
    b.rfagcControl2 = ROFDM0_XBAGCCORE2
    c.rfagcControl2 = ROFDM0_XCAGCCORE2
    d.rfagcControl2 = ROFDM0_XDAGCCORE2

    a.rfrxiqImbal = ROFDM0_XARXIQIMBALANCE
    b.rfrxiqImbal = ROFDM0_XBRXIQIMBALANCE
    c.rfrxiqImbal = ROFDM0_XCRXIQIMBANLANCE
    d.rfrxiqImbal = ROFDM0_XDRXIQIMBALANCE

    a.rfrxAfe = ROFDM0_XARXAFE
    b.rfrxAfe = ROFDM0_XBRXAFE
    c.rfrxAfe = ROFDM0_XCRXAFE
    d.rfrxAfe = ROFDM0_XDRXAFE

    a.rftxiqImbal = ROFDM0_XATXIQIMBALANCE
    b.rftxiqImbal = ROFDM0_XBTXIQIMBALANCE
    c.rftxiqImbal = ROFDM0_XCTXIQIMBALANCE
    d.rftxiqImbal = ROFDM0_XDTXIQIMBALANCE

    a.rftxAfe = ROFDM0_XATXAFE
    b.rftxAfe = ROFDM0_XBTXAFE
    c.rftxAfe = ROFDM0_XCTXAFE
    d.rftxAfe = ROFDM0_XDTXAFE

    a.rfRb = RFPGA0_XA_LSSIREADBACK
    b.rfRb = RFPGA0_XB_LSSIREADBACK
    c.rfRb = RFPGA0_XC_LSSIREADBACK
    d.rfRb = RFPGA0_XD_LSSIREADBACK

    a.rfRbpi = TRANSCEIVEA_HSPI_READBACK
    b.rfRbpi = TRANSCEIVEB_HSPI_READBACK
}

/** phy_common.c:652; `chType` is unused, the callback reads rtlphy->current_chan_bw. */
fun rtl92cPhySetBwMode(priv: Rtl8192cuPriv, chType: Int) {
    val rtlphy = priv.phy
    val tmpBw = rtlphy.currentChanBw
    if (rtlphy.setBwmodeInprogress) return
    rtlphy.setBwmodeInprogress = true
    if (!isHalStop(priv.rtlhal)) {
        priv.ops.phySetBwModeCallback(priv)
    } else {
        Rtl8192cuLog.d("false driver sleep or unload")
        rtlphy.setBwmodeInprogress = false
        rtlphy.currentChanBw = tmpBw
    }
}

/** phy_common.c:510. */
private fun rtl92cGetTxpowerIndex(
    priv: Rtl8192cuPriv,
    channel: Int,
    cckpowerlevel: IntArray,
    ofdmpowerlevel: IntArray
) {
    val rtlefuse = priv.efuse
    val rfType = priv.phy.rfType
    val index = channel - 1
    cckpowerlevel[RF90_PATH_A] = rtlefuse.txpwrlevelCck[RF90_PATH_A][index]
    cckpowerlevel[RF90_PATH_B] = rtlefuse.txpwrlevelCck[RF90_PATH_B][index]
    if (rfType == RF_1T2R || rfType == RF_1T1R) {
        ofdmpowerlevel[RF90_PATH_A] = rtlefuse.txpwrlevelHt40_1s[RF90_PATH_A][index]
        ofdmpowerlevel[RF90_PATH_B] = rtlefuse.txpwrlevelHt40_1s[RF90_PATH_B][index]
    } else if (rfType == RF_2T2R) {
        ofdmpowerlevel[RF90_PATH_A] = rtlefuse.txpwrlevelHt40_2s[RF90_PATH_A][index]
        ofdmpowerlevel[RF90_PATH_B] = rtlefuse.txpwrlevelHt40_2s[RF90_PATH_B][index]
    }
}

private fun rtl92cCcxpowerIndexCheck(
    priv: Rtl8192cuPriv,
    channel: Int,
    cckpowerlevel: IntArray,
    ofdmpowerlevel: IntArray
) {
    priv.phy.curCckTxpwridx = cckpowerlevel[0]
    priv.phy.curOfdm24gTxpwridx = ofdmpowerlevel[0]
}

/** phy_common.c:546. */
fun rtl92cPhySetTxpowerLevel(priv: Rtl8192cuPriv, channel: Int) {
    if (!priv.efuse.txpwrFromeprom) return
    val cckpowerlevel = IntArray(2)
    val ofdmpowerlevel = IntArray(2)
    rtl92cGetTxpowerIndex(priv, channel, cckpowerlevel, ofdmpowerlevel)
    rtl92cCcxpowerIndexCheck(priv, channel, cckpowerlevel, ofdmpowerlevel)
    priv.ops.phyRf6052SetCckTxpower(priv, cckpowerlevel)
    priv.ops.phyRf6052SetOfdmTxpower(priv, ofdmpowerlevel, channel)
}

/**
 * phy_common.c:674. The loop breaks after the first step with a delay (the RF_CHNLBW write,
 * 10 ms), so stage 2 (postcommoncmd) is never reached.
 */
private fun rtl92cPhySwChnlCallback(priv: Rtl8192cuPriv) {
    val rtlphy = priv.phy
    if (isHalStop(priv.rtlhal)) return
    while (true) {
        if (!rtlphy.swChnlInprogress) break
        val (done, delay) = rtl92cPhySwChnlStepByStep(priv, rtlphy.currentChannel)
        if (!done) {
            if (delay > 0) {
                sleepMs(delay)
            } else {
                continue
            }
        } else {
            rtlphy.swChnlInprogress = false
        }
        break
    }
}

/** phy_common.c:704. */
fun rtl92cPhySwChnl(priv: Rtl8192cuPriv): Int {
    val rtlphy = priv.phy
    if (rtlphy.swChnlInprogress) return 0
    if (rtlphy.setBwmodeInprogress) return 0
    if (rtlphy.currentChannel > 14) {
        Rtl8192cuLog.w("rtl8192c-common: WIRELESS_MODE_G but channel>14")
    }
    rtlphy.swChnlInprogress = true
    rtlphy.swChnlStage = 0
    rtlphy.swChnlStep = 0
    if (!isHalStop(priv.rtlhal)) {
        rtl92cPhySwChnlCallback(priv)
        rtlphy.swChnlInprogress = false
    } else {
        rtlphy.swChnlInprogress = false
    }
    return 1
}

/** phy_common.c:733. */
private fun rtl92cPhySwRfSeting(priv: Rtl8192cuPriv, channel: Int) {
    if (is81xxcVendorUmcBCut(priv.rtlhal.version)) {
        if (channel == 6 && priv.phy.currentChanBw == HT_CHANNEL_WIDTH_20) {
            rtlSetRfReg(priv, RF90_PATH_A, RF_RX_G1, MASKDWORD, 0x00255)
        } else {
            val backuprf0x1a = rtlGetRfReg(priv, RF90_PATH_A, RF_RX_G1, RFREG_OFFSET_MASK)
            rtlSetRfReg(priv, RF90_PATH_A, RF_RX_G1, MASKDWORD, backuprf0x1a)
        }
    }
}

private data class SwChnlCmd(val cmdid: Int, val para1: Int, val para2: Int, val msdelay: Int)

/** phy_common.c:777; advances rtlphy->sw_chnl_stage/step and returns (done, delay). */
private fun rtl92cPhySwChnlStepByStep(priv: Rtl8192cuPriv, channel: Int): Pair<Boolean, Int> {
    val rtlphy = priv.phy
    val io = priv.io
    val precommoncmd = listOf(
        SwChnlCmd(CMDID_SET_TXPOWEROWER_LEVEL, 0, 0, 0),
        SwChnlCmd(CMDID_END, 0, 0, 0)
    )
    val postcommoncmd = listOf(SwChnlCmd(CMDID_END, 0, 0, 0))
    if (channel < 1 || channel > 14) {
        Rtl8192cuLog.w("rtl8192c-common: illegal channel for Zebra: $channel")
    }
    val rfdependcmd = listOf(
        SwChnlCmd(CMDID_RF_WRITEREG, RF_CHNLBW, channel, 10),
        SwChnlCmd(CMDID_END, 0, 0, 0)
    )

    var msdelay = 0
    while (true) {
        val currentcmd: SwChnlCmd = when (rtlphy.swChnlStage) {
            0 -> precommoncmd[rtlphy.swChnlStep]
            1 -> rfdependcmd[rtlphy.swChnlStep]
            2 -> postcommoncmd[rtlphy.swChnlStep]
            else -> {
                Rtl8192cuLog.e("Invalid 'stage' = ${rtlphy.swChnlStage}, Check it!")
                return Pair(true, 0)
            }
        }
        val cmdid = currentcmd.cmdid
        val para1 = currentcmd.para1
        val para2 = currentcmd.para2
        msdelay = currentcmd.msdelay
        if (cmdid == CMDID_END) {
            if (rtlphy.swChnlStage == 2) return Pair(true, 0)
            rtlphy.swChnlStage += 1
            rtlphy.swChnlStep = 0
            continue
        }
        when (cmdid) {
            CMDID_SET_TXPOWEROWER_LEVEL -> rtl92cPhySetTxpowerLevel(priv, channel)
            CMDID_WRITEPORT_ULONG -> io.write32(para1, para2)
            CMDID_WRITEPORT_USHORT -> io.write16(para1, para2 and 0xFFFF)
            CMDID_WRITEPORT_UCHAR -> io.write8(para1, para2 and 0xFF)
            CMDID_RF_WRITEREG -> {
                for (rfpath in 0 until rtlphy.numTotalRfpath) {
                    rtlphy.rfregChnlval[rfpath] =
                        (rtlphy.rfregChnlval[rfpath] and 0xfffffc00.toInt()) or para2
                    rtlSetRfReg(priv, rfpath, para1, RFREG_OFFSET_MASK, rtlphy.rfregChnlval[rfpath])
                }
                rtl92cPhySwRfSeting(priv, channel)
            }
            else -> Rtl8192cuLog.d("switch case %#x not processed".format(cmdid))
        }
        break
    }
    rtlphy.swChnlStep += 1
    return Pair(false, msdelay)
}

// ---- IQK ----

/** phy_common.c:895. */
private fun rtl92cPhyPathAIqk(priv: Rtl8192cuPriv, configPathb: Boolean): Int {
    rtlSetBbReg(priv, 0xe30, MASKDWORD, 0x10008c1f)
    rtlSetBbReg(priv, 0xe34, MASKDWORD, 0x10008c1f)
    rtlSetBbReg(priv, 0xe38, MASKDWORD, 0x82140102.toInt())
    rtlSetBbReg(priv, 0xe3c, MASKDWORD, if (configPathb) 0x28160202 else 0x28160502)
    if (configPathb) {
        rtlSetBbReg(priv, 0xe50, MASKDWORD, 0x10008c22)
        rtlSetBbReg(priv, 0xe54, MASKDWORD, 0x10008c22)
        rtlSetBbReg(priv, 0xe58, MASKDWORD, 0x82140102.toInt())
        rtlSetBbReg(priv, 0xe5c, MASKDWORD, 0x28160202)
    }
    rtlSetBbReg(priv, 0xe4c, MASKDWORD, 0x001028d1)
    rtlSetBbReg(priv, 0xe48, MASKDWORD, 0xf9000000.toInt())
    rtlSetBbReg(priv, 0xe48, MASKDWORD, 0xf8000000.toInt())
    sleepMs(IQK_DELAY_TIME)

    val regEac = rtlGetBbReg(priv, 0xeac, MASKDWORD)
    val regE94 = rtlGetBbReg(priv, 0xe94, MASKDWORD)
    val regE9c = rtlGetBbReg(priv, 0xe9c, MASKDWORD)
    val regEa4 = rtlGetBbReg(priv, 0xea4, MASKDWORD)

    var result = 0x00
    if ((regEac and BIT(28)) == 0 && ((regE94 and 0x03FF0000) ushr 16) != 0x142 &&
        ((regE9c and 0x03FF0000) ushr 16) != 0x42
    ) {
        result = result or 0x01
    } else {
        return result
    }
    if ((regEac and BIT(27)) == 0 && ((regEa4 and 0x03FF0000) ushr 16) != 0x132 &&
        ((regEac and 0x03FF0000) ushr 16) != 0x36
    ) {
        result = result or 0x02
    }
    return result
}

/** phy_common.c:938. */
private fun rtl92cPhyPathBIqk(priv: Rtl8192cuPriv): Int {
    rtlSetBbReg(priv, 0xe60, MASKDWORD, 0x00000002)
    rtlSetBbReg(priv, 0xe60, MASKDWORD, 0x00000000)
    sleepMs(IQK_DELAY_TIME)
    val regEac = rtlGetBbReg(priv, 0xeac, MASKDWORD)
    val regEb4 = rtlGetBbReg(priv, 0xeb4, MASKDWORD)
    val regEbc = rtlGetBbReg(priv, 0xebc, MASKDWORD)
    val regEc4 = rtlGetBbReg(priv, 0xec4, MASKDWORD)
    val regEcc = rtlGetBbReg(priv, 0xecc, MASKDWORD)

    var result = 0x00
    if ((regEac and BIT(31)) == 0 && ((regEb4 and 0x03FF0000) ushr 16) != 0x142 &&
        ((regEbc and 0x03FF0000) ushr 16) != 0x42
    ) {
        result = result or 0x01
    } else {
        return result
    }
    if ((regEac and BIT(30)) == 0 && ((regEc4 and 0x03FF0000) ushr 16) != 0x132 &&
        ((regEcc and 0x03FF0000) ushr 16) != 0x36
    ) {
        result = result or 0x02
    }
    return result
}

/** phy_common.c:965. `x` is u32 and `y` is long; only their low bits reach the registers. */
private fun rtl92cPhyPathAFillIqkMatrix(
    priv: Rtl8192cuPriv,
    bIqkOk: Boolean,
    result: Array<IntArray>,
    finalCandidate: Int,
    btxonly: Boolean
) {
    if (finalCandidate == 0xFF) return
    if (!bIqkOk) return
    val oldval0 = (rtlGetBbReg(priv, ROFDM0_XATXIQIMBALANCE, MASKDWORD) ushr 22) and 0x3FF
    var x = result[finalCandidate][0]
    if ((x and 0x00000200) != 0) x = x or 0xFFFFFC00.toInt()
    val prodX = x * oldval0
    val tx0a = prodX ushr 8
    rtlSetBbReg(priv, ROFDM0_XATXIQIMBALANCE, 0x3FF, tx0a)
    rtlSetBbReg(priv, ROFDM0_ECCATHRESHOLD, BIT(31), (prodX ushr 7) and 0x1)
    var y = result[finalCandidate][1]
    if ((y and 0x00000200) != 0) y = y or 0xFFFFFC00.toInt()
    val prodY = y * oldval0
    val tx0c = prodY ushr 8
    rtlSetBbReg(priv, ROFDM0_XCTXAFE, MASKH4BITS, (tx0c and 0x3C0) ushr 6)
    rtlSetBbReg(priv, ROFDM0_XATXIQIMBALANCE, 0x003F0000, tx0c and 0x3F)
    rtlSetBbReg(priv, ROFDM0_ECCATHRESHOLD, BIT(29), (prodY ushr 7) and 0x1)
    if (btxonly) return
    var reg = result[finalCandidate][2]
    rtlSetBbReg(priv, ROFDM0_XARXIQIMBALANCE, 0x3FF, reg)
    reg = result[finalCandidate][3] and 0x3F
    rtlSetBbReg(priv, ROFDM0_XARXIQIMBALANCE, 0xFC00, reg)
    reg = (result[finalCandidate][3] ushr 6) and 0xF
    rtlSetBbReg(priv, 0xca0, MASKH4BITS, reg)
}

/** phy_common.c:1005. */
private fun rtl92cPhyPathBFillIqkMatrix(
    priv: Rtl8192cuPriv,
    bIqkOk: Boolean,
    result: Array<IntArray>,
    finalCandidate: Int,
    btxonly: Boolean
) {
    if (finalCandidate == 0xFF) return
    if (!bIqkOk) return
    val oldval1 = (rtlGetBbReg(priv, ROFDM0_XBTXIQIMBALANCE, MASKDWORD) ushr 22) and 0x3FF
    var x = result[finalCandidate][4]
    if ((x and 0x00000200) != 0) x = x or 0xFFFFFC00.toInt()
    val prodX = x * oldval1
    val tx1a = prodX ushr 8
    rtlSetBbReg(priv, ROFDM0_XBTXIQIMBALANCE, 0x3FF, tx1a)
    rtlSetBbReg(priv, ROFDM0_ECCATHRESHOLD, BIT(27), (prodX ushr 7) and 0x1)
    var y = result[finalCandidate][5]
    if ((y and 0x00000200) != 0) y = y or 0xFFFFFC00.toInt()
    val prodY = y * oldval1
    val tx1c = prodY ushr 8
    rtlSetBbReg(priv, ROFDM0_XDTXAFE, MASKH4BITS, (tx1c and 0x3C0) ushr 6)
    rtlSetBbReg(priv, ROFDM0_XBTXIQIMBALANCE, 0x003F0000, tx1c and 0x3F)
    rtlSetBbReg(priv, ROFDM0_ECCATHRESHOLD, BIT(25), (prodY ushr 7) and 0x1)
    if (btxonly) return
    var reg = result[finalCandidate][6]
    rtlSetBbReg(priv, ROFDM0_XBRXIQIMBALANCE, 0x3FF, reg)
    reg = result[finalCandidate][7] and 0x3F
    rtlSetBbReg(priv, ROFDM0_XBRXIQIMBALANCE, 0xFC00, reg)
    reg = (result[finalCandidate][7] ushr 6) and 0xF
    rtlSetBbReg(priv, ROFDM0_AGCRSSITABLE, 0x0000F000, reg)
}

private fun rtl92cPhySaveAddaRegisters(
    priv: Rtl8192cuPriv,
    addareg: IntArray,
    addabackup: IntArray,
    registernum: Int
) {
    for (i in 0 until registernum) {
        addabackup[i] = rtlGetBbReg(priv, addareg[i], MASKDWORD)
    }
}

/** phy_common.c:1055: bytes, then the last register as a dword. */
private fun rtl92cPhySaveMacRegisters(priv: Rtl8192cuPriv, macreg: IntArray, macbackup: IntArray) {
    val io = priv.io
    for (i in 0 until IQK_MAC_REG_NUM - 1) {
        macbackup[i] = io.read8(macreg[i])
    }
    val last = IQK_MAC_REG_NUM - 1
    macbackup[last] = io.read32(macreg[last])
}

private fun rtl92cPhyReloadAddaRegisters(
    priv: Rtl8192cuPriv,
    addareg: IntArray,
    addabackup: IntArray,
    regiesternum: Int
) {
    for (i in 0 until regiesternum) {
        rtlSetBbReg(priv, addareg[i], MASKDWORD, addabackup[i])
    }
}

private fun rtl92cPhyReloadMacRegisters(priv: Rtl8192cuPriv, macreg: IntArray, macbackup: IntArray) {
    val io = priv.io
    for (i in 0 until IQK_MAC_REG_NUM - 1) {
        io.write8(macreg[i], macbackup[i] and 0xFF)
    }
    val last = IQK_MAC_REG_NUM - 1
    io.write32(macreg[last], macbackup[last])
}

/** phy_common.c:1087. */
private fun rtl92cPhyPathAddaOn(priv: Rtl8192cuPriv, addareg: IntArray, isPathaOn: Boolean, is2t: Boolean) {
    var pathon = if (isPathaOn) 0x04db25a4 else 0x0b1b25a4
    if (!is2t) {
        pathon = 0x0bdb25a0.toInt()
        rtlSetBbReg(priv, addareg[0], MASKDWORD, 0x0b1b25a0)
    } else {
        rtlSetBbReg(priv, addareg[0], MASKDWORD, pathon)
    }
    for (i in 1 until IQK_ADDA_REG_NUM) {
        rtlSetBbReg(priv, addareg[i], MASKDWORD, pathon)
    }
}

/** phy_common.c:1105. */
private fun rtl92cPhyMacSettingCalibration(priv: Rtl8192cuPriv, macreg: IntArray, macbackup: IntArray) {
    val io = priv.io
    io.write8(macreg[0], 0x3F)
    for (i in 1 until IQK_MAC_REG_NUM - 1) {
        io.write8(macreg[i], macbackup[i] and BIT(3).inv() and 0xFF)
    }
    val last = IQK_MAC_REG_NUM - 1
    io.write8(macreg[last], macbackup[last] and BIT(5).inv() and 0xFF)
}

private fun rtl92cPhyPathAStandby(priv: Rtl8192cuPriv) {
    rtlSetBbReg(priv, 0xe28, MASKDWORD, 0x0)
    rtlSetBbReg(priv, 0x840, MASKDWORD, 0x00010000)
    rtlSetBbReg(priv, 0xe28, MASKDWORD, 0x80800000.toInt())
}

private fun rtl92cPhyPiModeSwitch(priv: Rtl8192cuPriv, piMode: Boolean) {
    val mode = if (piMode) 0x01000100 else 0x01000000
    rtlSetBbReg(priv, 0x820, MASKDWORD, mode)
    rtlSetBbReg(priv, 0x828, MASKDWORD, mode)
}

/** phy_common.c:1135. */
internal fun rtl92cPhySimularityCompare(priv: Rtl8192cuPriv, result: Array<IntArray>, c1: Int, c2: Int): Boolean {
    val finalCandidate = intArrayOf(0xFF, 0xFF)
    var bresult = true
    val is2t = is92cSerial(priv.rtlhal.version)
    val bound = if (is2t) 8 else 4
    var simularityBitmap = 0

    for (i in 0 until bound) {
        val diff = kotlin.math.abs(result[c1][i] - result[c2][i])
        if (diff > MAX_TOLERANCE) {
            if ((i == 2 || i == 6) && simularityBitmap == 0) {
                if (result[c1][i] + result[c1][i + 1] == 0) {
                    finalCandidate[i / 4] = c2
                } else if (result[c2][i] + result[c2][i + 1] == 0) {
                    finalCandidate[i / 4] = c1
                } else {
                    simularityBitmap = simularityBitmap or (1 shl i)
                }
            } else {
                simularityBitmap = simularityBitmap or (1 shl i)
            }
        }
    }

    if (simularityBitmap == 0) {
        for (i in 0 until bound / 4) {
            if (finalCandidate[i] != 0xFF) {
                for (j in i * 4 until (i + 1) * 4 - 2) {
                    result[3][j] = result[finalCandidate[i]][j]
                }
                bresult = false
            }
        }
        return bresult
    }
    if ((simularityBitmap and 0x0F) == 0) {
        for (i in 0 until 4) result[3][i] = result[c1][i]
        return false
    }
    if ((simularityBitmap and 0xF0) == 0 && is2t) {
        for (i in 4 until 8) result[3][i] = result[c1][i]
        return false
    }
    return false
}

private fun iqkResult(priv: Rtl8192cuPriv, reg: Int): Int =
    (rtlGetBbReg(priv, reg, MASKDWORD) and 0x3FF0000) ushr 16

/** phy_common.c:1194. The path-A retry loop re-reads 0xe9c on every pass that does not break. */
private fun rtl92cPhyIqCalibrate(priv: Rtl8192cuPriv, result: Array<IntArray>, t: Int, is2t: Boolean) {
    val rtlphy = priv.phy
    val addaReg = intArrayOf(
        0x85c, 0xe6c, 0xe70, 0xe74,
        0xe78, 0xe7c, 0xe80, 0xe84,
        0xe88, 0xe8c, 0xed0, 0xed4,
        0xed8, 0xedc, 0xee0, 0xeec
    )
    val iqkMacReg = intArrayOf(0x522, 0x550, 0x551, 0x040)
    val retrycount = 2

    if (t == 0) {
        rtlGetBbReg(priv, 0x800, MASKDWORD)
        rtl92cPhySaveAddaRegisters(priv, addaReg, rtlphy.addaBackup, 16)
        rtl92cPhySaveMacRegisters(priv, iqkMacReg, rtlphy.iqkMacBackup)
    }
    rtl92cPhyPathAddaOn(priv, addaReg, true, is2t)
    if (t == 0) {
        rtlphy.rfpiEnable = rtlGetBbReg(priv, RFPGA0_XA_HSSIPARAMETER1, BIT(8)) and 0xFF
    }
    if (rtlphy.rfpiEnable == 0) {
        rtl92cPhyPiModeSwitch(priv, true)
    }
    if (t == 0) {
        rtlphy.regC04 = rtlGetBbReg(priv, 0xc04, MASKDWORD)
        rtlphy.regC08 = rtlGetBbReg(priv, 0xc08, MASKDWORD)
        rtlphy.reg874 = rtlGetBbReg(priv, 0x874, MASKDWORD)
    }
    rtlSetBbReg(priv, 0xc04, MASKDWORD, 0x03a05600)
    rtlSetBbReg(priv, 0xc08, MASKDWORD, 0x000800e4)
    rtlSetBbReg(priv, 0x874, MASKDWORD, 0x22204000)
    if (is2t) {
        rtlSetBbReg(priv, 0x840, MASKDWORD, 0x00010000)
        rtlSetBbReg(priv, 0x844, MASKDWORD, 0x00010000)
    }
    rtl92cPhyMacSettingCalibration(priv, iqkMacReg, rtlphy.iqkMacBackup)
    rtlSetBbReg(priv, 0xb68, MASKDWORD, 0x00080000)
    if (is2t) {
        rtlSetBbReg(priv, 0xb6c, MASKDWORD, 0x00080000)
    }
    rtlSetBbReg(priv, 0xe28, MASKDWORD, 0x80800000.toInt())
    rtlSetBbReg(priv, 0xe40, MASKDWORD, 0x01007c00)
    rtlSetBbReg(priv, 0xe44, MASKDWORD, 0x01004800)
    for (i in 0 until retrycount) {
        val pathaOk = rtl92cPhyPathAIqk(priv, is2t)
        if (pathaOk == 0x03) {
            result[t][0] = iqkResult(priv, 0xe94)
            result[t][1] = iqkResult(priv, 0xe9c)
            result[t][2] = iqkResult(priv, 0xea4)
            result[t][3] = iqkResult(priv, 0xeac)
            break
        } else if (i == retrycount - 1 && pathaOk == 0x01) {
            result[t][0] = iqkResult(priv, 0xe94)
        }
        result[t][1] = iqkResult(priv, 0xe9c)
    }

    if (is2t) {
        rtl92cPhyPathAStandby(priv)
        rtl92cPhyPathAddaOn(priv, addaReg, false, is2t)
        for (i in 0 until retrycount) {
            val pathbOk = rtl92cPhyPathBIqk(priv)
            if (pathbOk == 0x03) {
                result[t][4] = iqkResult(priv, 0xeb4)
                result[t][5] = iqkResult(priv, 0xebc)
                result[t][6] = iqkResult(priv, 0xec4)
                result[t][7] = iqkResult(priv, 0xecc)
                break
            } else if (i == retrycount - 1 && pathbOk == 0x01) {
                result[t][4] = iqkResult(priv, 0xeb4)
            }
            result[t][5] = iqkResult(priv, 0xebc)
        }
    }
    rtlSetBbReg(priv, 0xc04, MASKDWORD, rtlphy.regC04)
    rtlSetBbReg(priv, 0x874, MASKDWORD, rtlphy.reg874)
    rtlSetBbReg(priv, 0xc08, MASKDWORD, rtlphy.regC08)
    rtlSetBbReg(priv, 0xe28, MASKDWORD, 0)
    rtlSetBbReg(priv, 0x840, MASKDWORD, 0x00032ed3)
    if (is2t) {
        rtlSetBbReg(priv, 0x844, MASKDWORD, 0x00032ed3)
    }
    if (t != 0) {
        if (rtlphy.rfpiEnable == 0) {
            rtl92cPhyPiModeSwitch(priv, false)
        }
        rtl92cPhyReloadAddaRegisters(priv, addaReg, rtlphy.addaBackup, 16)
        rtl92cPhyReloadMacRegisters(priv, iqkMacReg, rtlphy.iqkMacBackup)
    }
}

/** phy_common.c:1323. */
private fun rtl92cPhySetRfpathSwitchInternal(priv: Rtl8192cuPriv, bmain: Boolean, is2t: Boolean) {
    if (isHalStop(priv.rtlhal)) {
        rtlSetBbReg(priv, REG_LEDCFG0, BIT(23), 0x01)
        rtlSetBbReg(priv, RFPGA0_XAB_RFPARAMETER, BIT(13), 0x01)
    }
    if (is2t) {
        rtlSetBbReg(priv, RFPGA0_XB_RFINTERFACEOE, BIT(5) or BIT(6), if (bmain) 0x1 else 0x2)
    } else {
        rtlSetBbReg(priv, RFPGA0_XA_RFINTERFACEOE, 0x300, if (bmain) 0x2 else 0x1)
    }
}

val IQK_BB_REG: IntArray = intArrayOf(
    ROFDM0_XARXIQIMBALANCE,
    ROFDM0_XBRXIQIMBALANCE,
    ROFDM0_ECCATHRESHOLD,
    ROFDM0_AGCRSSITABLE,
    ROFDM0_XATXIQIMBALANCE,
    ROFDM0_XBTXIQIMBALANCE,
    ROFDM0_XCTXIQIMBALANCE,
    ROFDM0_XCTXAFE,
    ROFDM0_XDTXAFE,
    ROFDM0_RXIQEXTANTA
)

/** phy_common.c:1350. */
fun rtl92cPhyIqCalibrate(priv: Rtl8192cuPriv, bRecovery: Boolean) {
    val rtlphy = priv.phy
    val is92c = is92cSerial(priv.rtlhal.version)
    if (bRecovery) {
        rtl92cPhyReloadAddaRegisters(priv, IQK_BB_REG, rtlphy.iqkBbBackup, 10)
        return
    }
    val result = Array(4) { IntArray(8) }
    var finalCandidate = 0xff
    var bPathaOk = false
    var bPathbOk = false
    for (i in 0 until 3) {
        rtl92cPhyIqCalibrate(priv, result, i, is92c)
        if (i == 1) {
            if (rtl92cPhySimularityCompare(priv, result, 0, 1)) {
                finalCandidate = 0
                break
            }
        }
        if (i == 2) {
            if (rtl92cPhySimularityCompare(priv, result, 0, 2)) {
                finalCandidate = 0
                break
            }
            if (rtl92cPhySimularityCompare(priv, result, 1, 2)) {
                finalCandidate = 1
            } else {
                val regTmp = result[3].sum()
                finalCandidate = if (regTmp != 0) 3 else 0xFF
            }
        }
    }

    var regE94 = result[3][0]
    var regEa4 = result[3][2]
    var regEb4 = result[3][4]
    var regEc4 = result[3][6]
    if (finalCandidate != 0xff) {
        rtlphy.regE94 = result[finalCandidate][0]
        regE94 = result[finalCandidate][0]
        rtlphy.regE9c = result[finalCandidate][1]
        regEa4 = result[finalCandidate][2]
        rtlphy.regEb4 = result[finalCandidate][4]
        regEb4 = result[finalCandidate][4]
        rtlphy.regEbc = result[finalCandidate][5]
        regEc4 = result[finalCandidate][6]
        bPathaOk = true
        bPathbOk = true
    } else {
        rtlphy.regE94 = 0x100
        rtlphy.regEb4 = 0x100
        rtlphy.regE9c = 0
        rtlphy.regEbc = 0
    }
    if (regE94 != 0) {
        rtl92cPhyPathAFillIqkMatrix(priv, bPathaOk, result, finalCandidate, regEa4 == 0)
    }
    if (is92c) {
        if (regEb4 != 0) {
            rtl92cPhyPathBFillIqkMatrix(priv, bPathbOk, result, finalCandidate, regEc4 == 0)
        }
    }
    rtl92cPhySaveAddaRegisters(priv, IQK_BB_REG, rtlphy.iqkBbBackup, 10)
}

/** phy_common.c:1318: empty in the source. */
private fun rtl92cPhyApCalibrate(priv: Rtl8192cuPriv, delta: Int, is2t: Boolean) {
}

fun rtl92cPhyApCalibrate(priv: Rtl8192cuPriv, delta: Int) {
    rtl92cPhyApCalibrate(priv, delta, is92cSerial(priv.rtlhal.version))
}

fun rtl92cPhyLcCalibrate(priv: Rtl8192cuPriv) {
    priv.ops.phyLcCalibrate(priv, is92cSerial(priv.rtlhal.version))
}

fun rtl92cPhySetRfpathSwitch(priv: Rtl8192cuPriv, bmain: Boolean) {
    rtl92cPhySetRfpathSwitchInternal(priv, bmain, is92cSerial(priv.rtlhal.version))
}
