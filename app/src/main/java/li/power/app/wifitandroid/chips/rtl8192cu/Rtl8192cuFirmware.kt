package li.power.app.wifitandroid.chips.rtl8192cu

/**
 * rtlwifi rtl8192c/fw_common.c: firmware download; sw.c:31 rtl92cu_init_sw_vars, firmware
 * selection and rtl_fw_do_work.
 */

const val RTL8192CU_FW_TMSC = "rtl8192cufw_TMSC.bin"
const val RTL8192CU_FW_A = "rtl8192cufw_A.bin"
const val RTL8192CU_FW_B = "rtl8192cufw_B.bin"
const val RTL8192CU_FW_ALT = "rtl8192cufw.bin"

/** sw.c:48: UMC A-cut 1T -> _A, UMC B-cut -> _B, else _TMSC. */
fun selectFirmwareName(version: Int): String {
    return when {
        isVendorUmcACut(version) && !is92cSerial(version) -> RTL8192CU_FW_A
        is81xxcVendorUmcBCut(version) -> RTL8192CU_FW_B
        else -> RTL8192CU_FW_TMSC
    }
}

fun isFwHeaderExist(pfwheader: ByteArray): Boolean {
    val signature = u16LeAt(pfwheader, 0)
    return (signature and 0xFFF0) == 0x92C0 || (signature and 0xFFF0) == 0x88C0
}

/** fw_common.c:14. */
private fun rtl92cEnableFwDownload(priv: Rtl8192cuPriv, enable: Boolean) {
    val io = priv.io
    if (priv.rtlhal.hwType == HARDWARE_TYPE_RTL8192CU) {
        var value32 = io.read32(REG_MCUFWDL)
        if (enable) {
            value32 = value32 or MCUFWDL_EN
        } else {
            value32 = value32 and MCUFWDL_EN.inv()
        }
        io.write32(REG_MCUFWDL, value32)
    } else if (priv.rtlhal.hwType == HARDWARE_TYPE_RTL8192CE) {
        if (enable) {
            var tmp = io.read8(REG_SYS_FUNC_EN + 1)
            io.write8(REG_SYS_FUNC_EN + 1, tmp or 0x04)
            tmp = io.read8(REG_MCUFWDL)
            io.write8(REG_MCUFWDL, tmp or 0x01)
            tmp = io.read8(REG_MCUFWDL + 2)
            io.write8(REG_MCUFWDL + 2, tmp and 0xf7)
        } else {
            var tmp = io.read8(REG_MCUFWDL)
            io.write8(REG_MCUFWDL, tmp and 0xfe)
            io.write8(REG_MCUFWDL + 1, 0x00)
        }
    }
}

/** fw_common.c:49. */
private fun rtl92cWriteFw(priv: Rtl8192cuPriv, version: Int, buffer: ByteArray) {
    val isVersionB = isNormalChip(version)
    if (isVersionB) {
        var buf = buffer
        if (priv.rtlhal.hwType == HARDWARE_TYPE_RTL8192CE) {
            buf = rtlFillDummy(buf)
        }
        val size = buf.size
        val pagenums = size / FW_8192C_PAGE_SIZE
        val remainsize = size % FW_8192C_PAGE_SIZE
        if (pagenums > 4) {
            Rtl8192cuLog.e("Page numbers should not greater then 4")
        }
        for (page in 0 until pagenums) {
            val offset = page * FW_8192C_PAGE_SIZE
            rtlFwPageWrite(priv, page, buf.copyOfRange(offset, offset + FW_8192C_PAGE_SIZE))
        }
        if (remainsize != 0) {
            val offset = pagenums * FW_8192C_PAGE_SIZE
            rtlFwPageWrite(priv, pagenums, buf.copyOfRange(offset, offset + remainsize))
        }
    } else {
        rtlFwBlockWrite(priv, buffer)
    }
}

/** fw_common.c:89. Returns 0 once the 8051 reports WINTINI_RDY, else -EIO. */
private fun rtl92cFwFreeToGo(priv: Rtl8192cuPriv): Int {
    val io = priv.io
    var counter = 0
    var value32: Int
    while (true) {
        value32 = io.read32(REG_MCUFWDL)
        val polling = counter < FW_8192C_POLLING_TIMEOUT_COUNT
        counter += 1
        if (!polling || (value32 and FWDL_CHKSUM_RPT) != 0) break
    }
    if (counter >= FW_8192C_POLLING_TIMEOUT_COUNT) {
        Rtl8192cuLog.e("chksum report fail! REG_MCUFWDL:0x%08x .".format(value32))
        return -5 // -EIO
    }
    value32 = io.read32(REG_MCUFWDL)
    value32 = value32 or MCUFWDL_RDY
    value32 = value32 and WINTINI_RDY.inv()
    io.write32(REG_MCUFWDL, value32)

    counter = 0
    while (true) {
        value32 = io.read32(REG_MCUFWDL)
        if ((value32 and WINTINI_RDY) != 0) return 0
        sleepMs(FW_8192C_POLLING_DELAY)
        val polling = counter < FW_8192C_POLLING_TIMEOUT_COUNT
        counter += 1
        if (!polling) break
    }
    Rtl8192cuLog.e("Polling FW ready fail! REG_MCUFWDL:0x%08x.".format(value32))
    return -5 // -EIO
}

/** fw_common.c:129. A failed free-to-go is logged, not returned, as in the source. */
fun rtl92cDownloadFw(priv: Rtl8192cuPriv): Int {
    val rtlhal = priv.rtlhal
    val version = rtlhal.version
    val fw = rtlhal.pfirmware ?: return 1
    val end = if (rtlhal.fwsize <= 0) 0 else minOf(rtlhal.fwsize, fw.size)
    var pfwdata = fw.copyOfRange(0, end)
    if (isFwHeaderExist(fw)) {
        rtlhal.fwVersion = u16LeAt(fw, 4)
        rtlhal.fwSubversion = if (fw.size > 6) fw[6].toInt() and 0xFF else 0
        pfwdata = if (pfwdata.size > FW_HEADER_SIZE) {
            pfwdata.copyOfRange(FW_HEADER_SIZE, pfwdata.size)
        } else {
            ByteArray(0)
        }
    }

    rtl92cEnableFwDownload(priv, true)
    rtl92cWriteFw(priv, version, pfwdata)
    rtl92cEnableFwDownload(priv, false)

    if (rtl92cFwFreeToGo(priv) != 0) {
        Rtl8192cuLog.e("Firmware is not ready to run!")
    }
    return 0
}

/** core.c:72 rtl_fw_do_work (not WoWLAN). */
fun rtlFwCb(
    priv: Rtl8192cuPriv,
    firmware: ByteArray?,
    firmwareProvider: ((String) -> ByteArray)? = null
) {
    var fw = firmware
    if (fw == null) {
        Rtl8192cuLog.i("Loading alternative firmware $RTL8192CU_FW_ALT")
        fw = firmwareProvider?.let { tryLoadFirmware(it, RTL8192CU_FW_ALT) }
        if (fw == null) {
            Rtl8192cuLog.e("Selected firmware is not available")
            priv.maxFwSize = 0
            return
        }
    }
    if (fw.size > priv.maxFwSize) {
        Rtl8192cuLog.e("Firmware is too big!")
        return
    }
    priv.rtlhal.pfirmware = fw.copyOf()
    priv.rtlhal.fwsize = fw.size
}

private fun tryLoadFirmware(provider: (String) -> ByteArray, name: String): ByteArray? =
    try {
        provider(name)
    } catch (e: Exception) {
        Rtl8192cuLog.w("firmware $name not available: ${e.message}")
        null
    }

/** sw.c:31. request_firmware_nowait's callback runs inline here. */
fun rtl92cuInitSwVars(priv: Rtl8192cuPriv, firmwareProvider: (String) -> ByteArray): Int {
    priv.dm.dmInitialgainEnable = true
    priv.dm.dmFlag = 0
    priv.dm.disableFramebursting = false
    priv.dm.thermalvalue = 0
    priv.rtlhal.pfirmware = ByteArray(MAX_FW_SIZE)
    val version = priv.rtlhal.version
    val fwName = selectFirmwareName(version)
    priv.rtlhal.fwName = fwName
    Rtl8192cuLog.i("Loading firmware $fwName")
    priv.maxFwSize = MAX_FW_SIZE
    val loaded = tryLoadFirmware(firmwareProvider, fwName)
    rtlFwCb(priv, loaded, firmwareProvider)
    return 0
}
