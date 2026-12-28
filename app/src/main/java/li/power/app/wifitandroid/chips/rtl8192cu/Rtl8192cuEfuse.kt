package li.power.app.wifitandroid.chips.rtl8192cu

/**
 * rtlwifi efuse.c: EFUSE power switch, shadow-map read, rtl_get_hwinfo, and the rtl8192cu
 * EEPROM/EFUSE parse (hw.c rtl92cu_read_eeprom_info + hw.c:98/300/319/371).
 */

fun efusePowerSwitch(priv: Rtl8192cuPriv, write: Boolean, pwrstate: Boolean) {
    val io = priv.io
    val hwType = priv.rtlhal.hwType
    if (pwrstate && hwType != HARDWARE_TYPE_RTL8192SE) {
        if (hwType != HARDWARE_TYPE_RTL8192CE && hwType != HARDWARE_TYPE_RTL8192DE) {
            io.write8(HalCfgMaps.EFUSE_ACCESS, 0x69)
        } else {
            var tmpv16 = io.read16(HalCfgMaps.SYS_ISO_CTRL)
            if ((tmpv16 and HalCfgMaps.EFUSE_PWC_EV12V) == 0) {
                tmpv16 = tmpv16 or HalCfgMaps.EFUSE_PWC_EV12V
                io.write16(HalCfgMaps.SYS_ISO_CTRL, tmpv16)
            }
        }
        var tmpv16 = io.read16(HalCfgMaps.SYS_FUNC_EN)
        if ((tmpv16 and HalCfgMaps.EFUSE_FEN_ELDR) == 0) {
            tmpv16 = tmpv16 or HalCfgMaps.EFUSE_FEN_ELDR
            io.write16(HalCfgMaps.SYS_FUNC_EN, tmpv16)
        }
        tmpv16 = io.read16(HalCfgMaps.SYS_CLK)
        if ((tmpv16 and HalCfgMaps.EFUSE_LOADER_CLK_EN) == 0 || (tmpv16 and HalCfgMaps.EFUSE_ANA8M) == 0) {
            tmpv16 = tmpv16 or HalCfgMaps.EFUSE_LOADER_CLK_EN or HalCfgMaps.EFUSE_ANA8M
            io.write16(HalCfgMaps.SYS_CLK, tmpv16)
        }
    }
    if (pwrstate) {
        if (write) {
            var tempval = io.read8(HalCfgMaps.EFUSE_TEST + 3)
            if (hwType == HARDWARE_TYPE_RTL8812AE) {
                tempval = tempval and (BIT(3) or BIT(4) or BIT(5) or BIT(6)).inv() and 0xFF
                tempval = tempval or (VOLTAGE_V25 shl 3)
            } else if (hwType != HARDWARE_TYPE_RTL8192SE) {
                tempval = tempval and 0x0F
                tempval = tempval or (VOLTAGE_V25 shl 4)
            }
            io.write8(HalCfgMaps.EFUSE_TEST + 3, tempval or 0x80)
        }
        if (hwType == HARDWARE_TYPE_RTL8192SE) {
            io.write8(HalCfgMaps.EFUSE_CLK, 0x03)
        }
    } else {
        if (hwType != HARDWARE_TYPE_RTL8192CE && hwType != HARDWARE_TYPE_RTL8192DE) {
            io.write8(HalCfgMaps.EFUSE_ACCESS, 0)
        }
        if (write) {
            val tempval = io.read8(HalCfgMaps.EFUSE_TEST + 3)
            io.write8(HalCfgMaps.EFUSE_TEST + 3, tempval and 0x7F)
        }
        if (hwType == HARDWARE_TYPE_RTL8192SE) {
            io.write8(HalCfgMaps.EFUSE_CLK, 0x02)
        }
    }
}

/** efuse.c:162; max_attempts is 10 on USB (efuse.c:176). */
fun readEfuseByte(priv: Rtl8192cuPriv, offset: Int): Int {
    val io = priv.io
    val maxAttempts = 10
    io.write8(HalCfgMaps.EFUSE_CTRL + 1, offset and 0xFF)
    var readbyte = io.read8(HalCfgMaps.EFUSE_CTRL + 2)
    io.write8(HalCfgMaps.EFUSE_CTRL + 2, ((offset ushr 8) and 0x03) or (readbyte and 0xFC))

    readbyte = io.read8(HalCfgMaps.EFUSE_CTRL + 3)
    io.write8(HalCfgMaps.EFUSE_CTRL + 3, readbyte and 0x7F)

    var retry = 0
    var value32 = io.read32(HalCfgMaps.EFUSE_CTRL)
    while (((value32 ushr 24) and 0x80) == 0 && retry < maxAttempts) {
        value32 = io.read32(HalCfgMaps.EFUSE_CTRL)
        retry += 1
    }

    sleepUs(50)
    value32 = io.read32(HalCfgMaps.EFUSE_CTRL)
    return value32 and 0xFF
}

/** efuse.c:203. */
fun readEfuse(priv: Rtl8192cuPriv, offset: Int, sizeByte: Int, pbuf: ByteArray) {
    val rtlefuse = priv.efuse
    val efuseMaxSection = HalCfgMaps.EFUSE_MAX_SECTION_MAP
    val efuseLen = HalCfgMaps.EFUSE_REAL_CONTENT_SIZE
    if (offset + sizeByte > HalCfgMaps.EFUSE_HWSET_MAX_SIZE) return

    val efuseTbl = ByteArray(HalCfgMaps.EFUSE_HWSET_MAX_SIZE)
    val efuseWord = Array(EFUSE_MAX_WORD_UNIT) { IntArray(efuseMaxSection) { 0xFFFF } }
    var efuseAddr = 0
    var efuseUtilized = 0
    var u1temp = 0

    var rtemp8 = readEfuseByte(priv, efuseAddr)
    if (rtemp8 != 0xFF) {
        efuseUtilized += 1
        efuseAddr += 1
    }

    while (rtemp8 != 0xFF && efuseAddr < efuseLen) {
        var offsetInt: Int
        var wren: Int
        if ((rtemp8 and 0x1F) == 0x0F) {
            u1temp = (rtemp8 and 0xE0) ushr 5
            rtemp8 = readEfuseByte(priv, efuseAddr)
            if ((rtemp8 and 0x0F) == 0x0F) {
                efuseAddr += 1
                rtemp8 = readEfuseByte(priv, efuseAddr)
                if (rtemp8 != 0xFF && efuseAddr < efuseLen) {
                    efuseAddr += 1
                }
                continue
            }
            offsetInt = ((rtemp8 and 0xF0) ushr 1) or u1temp
            wren = rtemp8 and 0x0F
            efuseAddr += 1
        } else {
            offsetInt = (rtemp8 ushr 4) and 0x0F
            wren = rtemp8 and 0x0F
        }

        if (offsetInt < efuseMaxSection) {
            for (i in 0 until EFUSE_MAX_WORD_UNIT) {
                if ((wren and 0x01) == 0) {
                    rtemp8 = readEfuseByte(priv, efuseAddr)
                    efuseAddr += 1
                    efuseUtilized += 1
                    efuseWord[i][offsetInt] = rtemp8 and 0xFF
                    if (efuseAddr >= efuseLen) break
                    rtemp8 = readEfuseByte(priv, efuseAddr)
                    efuseAddr += 1
                    efuseUtilized += 1
                    efuseWord[i][offsetInt] = efuseWord[i][offsetInt] or ((rtemp8 shl 8) and 0xFF00)
                    if (efuseAddr >= efuseLen) break
                }
                wren = wren ushr 1
            }
        }

        rtemp8 = readEfuseByte(priv, efuseAddr)
        if (rtemp8 != 0xFF && efuseAddr < efuseLen) {
            efuseUtilized += 1
            efuseAddr += 1
        }
    }

    for (i in 0 until efuseMaxSection) {
        for (j in 0 until EFUSE_MAX_WORD_UNIT) {
            efuseTbl[i * 8 + j * 2] = (efuseWord[j][i] and 0xFF).toByte()
            efuseTbl[i * 8 + j * 2 + 1] = ((efuseWord[j][i] ushr 8) and 0xFF).toByte()
        }
    }

    for (i in 0 until sizeByte) {
        pbuf[i] = efuseTbl[offset + i]
    }

    rtlefuse.efuseUsedbytes = efuseUtilized
    rtlefuse.efuseUsedpercentage = ((efuseUtilized * 100) / efuseLen) and 0xFF
}

/** efuse.c:652. */
fun efuseReadAllMap(priv: Rtl8192cuPriv, efuse: ByteArray) {
    efusePowerSwitch(priv, false, true)
    readEfuse(priv, 0, HalCfgMaps.EFUSE_HWSET_MAX_SIZE, efuse)
    efusePowerSwitch(priv, false, false)
}

/** efuse.c:494. */
fun rtlEfuseShadowMapUpdate(priv: Rtl8192cuPriv) {
    val rtlefuse = priv.efuse
    val initMap = rtlefuse.efuseMap[EFUSE_INIT_MAP]
    if (rtlefuse.autoloadFailflag) {
        initMap.fill(0xFF.toByte(), 0, HalCfgMaps.EFUSE_HWSET_MAX_SIZE)
    } else {
        efuseReadAllMap(priv, initMap)
    }
    System.arraycopy(
        initMap, 0, rtlefuse.efuseMap[EFUSE_MODIFY_MAP], 0, HalCfgMaps.EFUSE_HWSET_MAX_SIZE
    )
}

/**
 * efuse.c:1222. Returns 1 when the map is unusable (no EFUSE boot, or bad EEPROM ID).
 * `params` is the rtl8192cu layout: id, vid, did, svid, smid, mac, channelplan, version, oemid, plan.
 */
fun rtlGetHwinfo(priv: Rtl8192cuPriv, maxSize: Int, hwinfo: ByteArray, params: IntArray): Int {
    val rtlefuse = priv.efuse
    if (rtlefuse.epromtype == EEPROM_BOOT_EFUSE) {
        rtlEfuseShadowMapUpdate(priv)
    } else {
        return 1
    }

    System.arraycopy(rtlefuse.efuseMap[EFUSE_INIT_MAP], 0, hwinfo, 0, maxSize)

    val eepromId = u16LeAt(hwinfo, 0)
    rtlefuse.autoloadFailflag = eepromId != params[0]
    if (rtlefuse.autoloadFailflag) return 1

    rtlefuse.eepromVid = u16LeAt(hwinfo, params[1])
    rtlefuse.eepromDid = u16LeAt(hwinfo, params[2])
    rtlefuse.eepromSvid = u16LeAt(hwinfo, params[3])
    rtlefuse.eepromSmid = u16LeAt(hwinfo, params[4])
    rtlefuse.devAddr = byteSlice(hwinfo, params[5], params[5] + 6).copyOf(6)
    rtlefuse.eepromChannelplan = hwinfo[params[6]].toInt() and 0xFF
    rtlefuse.eepromVersion = u16LeAt(hwinfo, params[7]) and 0xFF
    rtlefuse.txpwrFromeprom = true
    rtlefuse.eepromOemid = hwinfo[params[8]].toInt() and 0xFF
    rtlefuse.channelPlan = params[9]
    return 0
}

/** efuse.c:70. */
fun efuseRead1byte(priv: Rtl8192cuPriv, address: Int): Int {
    val io = priv.io
    io.write8(HalCfgMaps.EFUSE_CTRL + 1, address and 0xFF)
    var bytetemp = io.read8(HalCfgMaps.EFUSE_CTRL + 2)
    io.write8(HalCfgMaps.EFUSE_CTRL + 2, ((address ushr 8) and 0x03) or (bytetemp and 0xFC))

    bytetemp = io.read8(HalCfgMaps.EFUSE_CTRL + 3)
    io.write8(HalCfgMaps.EFUSE_CTRL + 3, bytetemp and 0x7F)

    bytetemp = io.read8(HalCfgMaps.EFUSE_CTRL + 3)
    var k = 0
    while ((bytetemp and 0x80) == 0) {
        bytetemp = io.read8(HalCfgMaps.EFUSE_CTRL + 3)
        k += 1
        if (k == 1000) break
    }
    return io.read8(HalCfgMaps.EFUSE_CTRL)
}

/** efuse.c:1299: 64-byte chunks, then 8-byte, then 1-byte. */
private fun fwBlockWriteUsb(priv: Rtl8192cuPriv, buffer: ByteArray) {
    var start = START_ADDRESS
    var offset = 0
    var size = buffer.size
    while (size > 0) {
        val n = when {
            size >= 64 -> 64
            size >= 8 -> 8
            else -> 1
        }
        priv.io.writeChunk(start, buffer.copyOfRange(offset, offset + n))
        start += n
        offset += n
        size -= n
    }
}

/** efuse.c:1321. */
fun rtlFwBlockWrite(priv: Rtl8192cuPriv, buffer: ByteArray) {
    if (priv.rtlhal.interfaceType == INTF_PCI) {
        for (i in buffer.indices) {
            priv.io.write8(START_ADDRESS + i, buffer[i].toInt() and 0xFF)
        }
    } else if (priv.rtlhal.interfaceType == INTF_USB) {
        fwBlockWriteUsb(priv, buffer)
    }
}

/** efuse.c:1336. */
fun rtlFwPageWrite(priv: Rtl8192cuPriv, page: Int, buffer: ByteArray) {
    val u8page = page and 0x07
    val value8 = (priv.io.read8(REG_MCUFWDL + 2) and 0xF8) or u8page
    priv.io.write8(REG_MCUFWDL + 2, value8)
    rtlFwBlockWrite(priv, buffer)
}

/** efuse.c:1350: zero-pad to a 4-byte multiple. */
fun rtlFillDummy(pfwbuf: ByteArray): ByteArray {
    val remain = pfwbuf.size % 4
    if (remain == 0) return pfwbuf.copyOf()
    return pfwbuf.copyOf(pfwbuf.size + (4 - remain))
}

// ---- rtl8192cu EEPROM/EFUSE info parse ----

/** rtl8192ce/hw.h:7. */
fun rtl92cGetChnlGroup(chnl: Int): Int {
    if (chnl < 3) return 0
    if (chnl < 9) return 1
    return 2
}

fun isHightPa(boardtype: Int): Boolean = boardtype == BOARD_USB_HIGH_PA

/** rtl8192cu/hw.c:98. */
private fun readTxpowerInfoFromHwpg(priv: Rtl8192cuPriv, autoloadFail: Boolean, hwinfo: ByteArray) {
    val rtlefuse = priv.efuse
    for (rfPath in 0 until 2) {
        for (i in 0 until 3) {
            if (!autoloadFail) {
                rtlefuse.eepromChnlareaTxpwrCck[rfPath][i] = hwinfo[EEPROM_TXPOWERCCK + rfPath * 3 + i].toInt() and 0xFF
                rtlefuse.eepromChnlareaTxpwrHt40_1s[rfPath][i] =
                    hwinfo[EEPROM_TXPOWERHT40_1S + rfPath * 3 + i].toInt() and 0xFF
            } else {
                rtlefuse.eepromChnlareaTxpwrCck[rfPath][i] = EEPROM_DEFAULT_TXPOWERLEVEL
                rtlefuse.eepromChnlareaTxpwrHt40_1s[rfPath][i] = EEPROM_DEFAULT_TXPOWERLEVEL
            }
        }
    }
    for (i in 0 until 3) {
        val tempval = if (!autoloadFail) hwinfo[EEPROM_TXPOWERHT40_2SDIFF + i].toInt() and 0xFF else EEPROM_DEFAULT_HT40_2SDIFF
        rtlefuse.epromChnlTxpwrHt40_2sdf[RF90_PATH_A][i] = tempval and 0xF
        rtlefuse.epromChnlTxpwrHt40_2sdf[RF90_PATH_B][i] = (tempval and 0xF0) ushr 4
    }
    for (rfPath in 0 until 2) {
        for (i in 0 until 14) {
            val index = rtl92cGetChnlGroup(i)
            rtlefuse.txpwrlevelCck[rfPath][i] = rtlefuse.eepromChnlareaTxpwrCck[rfPath][index]
            rtlefuse.txpwrlevelHt40_1s[rfPath][i] = rtlefuse.eepromChnlareaTxpwrHt40_1s[rfPath][index]
            val ht40_2s = rtlefuse.eepromChnlareaTxpwrHt40_1s[rfPath][index] -
                rtlefuse.epromChnlTxpwrHt40_2sdf[rfPath][index]
            rtlefuse.txpwrlevelHt40_2s[rfPath][i] = if (ht40_2s > 0) ht40_2s else 0
        }
    }
    for (i in 0 until 3) {
        if (!autoloadFail) {
            rtlefuse.eepromPwrlimitHt40[i] = hwinfo[EEPROM_TXPWR_GROUP + i].toInt() and 0xFF
            rtlefuse.eepromPwrlimitHt20[i] = hwinfo[EEPROM_TXPWR_GROUP + 3 + i].toInt() and 0xFF
        } else {
            rtlefuse.eepromPwrlimitHt40[i] = 0
            rtlefuse.eepromPwrlimitHt20[i] = 0
        }
    }
    for (rfPath in 0 until 2) {
        for (i in 0 until 14) {
            val index = rtl92cGetChnlGroup(i)
            if (rfPath == RF90_PATH_A) {
                rtlefuse.pwrgroupHt20[rfPath][i] = rtlefuse.eepromPwrlimitHt20[index] and 0xF
                rtlefuse.pwrgroupHt40[rfPath][i] = rtlefuse.eepromPwrlimitHt40[index] and 0xF
            } else if (rfPath == RF90_PATH_B) {
                rtlefuse.pwrgroupHt20[rfPath][i] = (rtlefuse.eepromPwrlimitHt20[index] and 0xF0) ushr 4
                rtlefuse.pwrgroupHt40[rfPath][i] = (rtlefuse.eepromPwrlimitHt40[index] and 0xF0) ushr 4
            }
        }
    }
    for (i in 0 until 14) {
        val index = rtl92cGetChnlGroup(i)
        var tempval = if (!autoloadFail) hwinfo[EEPROM_TXPOWERHT20DIFF + index].toInt() and 0xFF else EEPROM_DEFAULT_HT20_DIFF
        var ht20diffA = tempval and 0xF
        var ht20diffB = (tempval ushr 4) and 0xF
        if ((ht20diffA and BIT(3)) != 0) ht20diffA = ht20diffA or 0xF0
        if ((ht20diffB and BIT(3)) != 0) ht20diffB = ht20diffB or 0xF0
        rtlefuse.txpwrHt20diff[RF90_PATH_A][i] = s8(ht20diffA)
        rtlefuse.txpwrHt20diff[RF90_PATH_B][i] = s8(ht20diffB)
        tempval = if (!autoloadFail) hwinfo[EEPROM_TXPOWER_OFDMDIFF + index].toInt() and 0xFF
        else EEPROM_DEFAULT_LEGACYHTTXPOWERDIFF
        rtlefuse.txpwrLegacyhtdiff[RF90_PATH_A][i] = tempval and 0xF
        rtlefuse.txpwrLegacyhtdiff[RF90_PATH_B][i] = (tempval ushr 4) and 0xF
    }
    rtlefuse.legacyHtTxpowerdiff = rtlefuse.txpwrLegacyhtdiff[RF90_PATH_A][7] and 0xFF
    rtlefuse.eepromRegulatory = if (!autoloadFail) hwinfo[RF_OPTION1].toInt() and 0x7 else 0
    if (!autoloadFail) {
        rtlefuse.eepromTssi[RF90_PATH_A] = hwinfo[EEPROM_TSSI_A].toInt() and 0xFF
        rtlefuse.eepromTssi[RF90_PATH_B] = hwinfo[EEPROM_TSSI_B].toInt() and 0xFF
    } else {
        rtlefuse.eepromTssi[RF90_PATH_A] = EEPROM_DEFAULT_TSSI
        rtlefuse.eepromTssi[RF90_PATH_B] = EEPROM_DEFAULT_TSSI
    }
    val tempval = if (!autoloadFail) hwinfo[EEPROM_THERMAL_METER].toInt() and 0xFF else EEPROM_DEFAULT_THERMALMETER
    rtlefuse.eepromThermalmeter = tempval and 0x1F
    if (rtlefuse.eepromThermalmeter < 0x06 || rtlefuse.eepromThermalmeter > 0x1C) {
        rtlefuse.eepromThermalmeter = 0x12
    }
    if (rtlefuse.eepromThermalmeter == 0x1F || autoloadFail) {
        rtlefuse.apkThermalmeterignore = true
    }
    rtlefuse.thermalmeter[0] = rtlefuse.eepromThermalmeter
}

/** rtl8192cu/hw.c:300. */
private fun readBoardType(priv: Rtl8192cuPriv, contents: ByteArray) {
    val rtlefuse = priv.efuse
    val boardtype = if (isNormalChip(priv.rtlhal.version)) {
        ((contents[EEPROM_RF_OPT1].toInt() and 0xFF) and BOARD_TYPE_NORMAL_MASK) ushr 5
    } else {
        contents[EEPROM_RF_OPT4].toInt() and BOARD_TYPE_TEST_MASK
    }
    rtlefuse.boardType = boardtype
    if (isHightPa(rtlefuse.boardType)) {
        rtlefuse.externalPa = 1
    }
}

/** rtl8192cu/hw.c:319. */
private fun readAdapterInfo(priv: Rtl8192cuPriv) {
    val rtlefuse = priv.efuse
    val rtlhal = priv.rtlhal
    val params = intArrayOf(
        RTL8190_EEPROM_ID, EEPROM_VID, EEPROM_DID, EEPROM_SVID, EEPROM_SMID,
        EEPROM_MAC_ADDR, EEPROM_CHANNELPLAN, EEPROM_VERSION, EEPROM_CUSTOMER_ID, 0
    )
    val hwinfo = ByteArray(HWSET_MAX_SIZE)

    if (rtlGetHwinfo(priv, HWSET_MAX_SIZE, hwinfo, params) != 0) return

    readTxpowerInfoFromHwpg(priv, rtlefuse.autoloadFailflag, hwinfo)
    readBoardType(priv, hwinfo)

    rtlefuse.txpwrFromeprom = true
    if (rtlhal.oemId == RT_CID_DEFAULT) {
        when {
            rtlefuse.eepromOemid == EEPROM_CID_DEFAULT -> {
                rtlhal.oemId = if (rtlefuse.eepromDid == 0x8176 && rtlefuse.eepromSvid == 0x103C &&
                    rtlefuse.eepromSmid == 0x1629
                ) RT_CID_819X_HP else RT_CID_DEFAULT
            }
            rtlefuse.eepromOemid == EEPROM_CID_TOSHIBA -> rtlhal.oemId = RT_CID_TOSHIBA
            rtlefuse.eepromOemid == EEPROM_CID_QMI -> rtlhal.oemId = RT_CID_819X_QMI
            else -> rtlhal.oemId = RT_CID_DEFAULT
        }
    }
}

/** rtl8192cu/hw.c:371. */
private fun halCustomizedBehavior(priv: Rtl8192cuPriv) {
    if (priv.rtlhal.oemId == RT_CID_819X_HP) {
        priv.ledctl.ledOpendrain = true
    }
}

/** rtl8192cu/hw.c:393. A test chip skips the EFUSE read entirely. */
fun rtl92cuReadEepromInfo(priv: Rtl8192cuPriv) {
    val rtlefuse = priv.efuse
    if (!isNormalChip(priv.rtlhal.version)) return
    val tmpU1b = priv.io.read8(REG_9346CR)
    rtlefuse.epromtype = if ((tmpU1b and BOOT_FROM_EEPROM) != 0) EEPROM_93C46 else EEPROM_BOOT_EFUSE
    rtlefuse.autoloadFailflag = (tmpU1b and EEPROM_EN) == 0
    readAdapterInfo(priv)
    halCustomizedBehavior(priv)
}
