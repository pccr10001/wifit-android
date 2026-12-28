package li.power.app.wifitandroid.chips.rtl8192cu

/**
 * rtlwifi usb.c: probe, adapter start/stop, the bulk-IN completion path and the bulk-OUT TX path.
 */

data class UsbEndpointDescriptor(val bEndpointAddress: Int, val bmAttributes: Int)

private const val USB_DIR_IN = 0x80
private const val USB_ENDPOINT_NUMBER_MASK = 0x0F
private const val USB_ENDPOINT_XFERTYPE_MASK = 0x03
private const val USB_ENDPOINT_XFER_BULK = 2

/** usb.c:171. */
private fun rtlUsbInitTx(priv: Rtl8192cuPriv, isHighSpeed: Boolean): Int {
    val rtlusb = priv.usb
    rtlusb.maxBulkOutSize = if (isHighSpeed) USB_HIGH_SPEED_BULK_SIZE else USB_FULL_SPEED_BULK_SIZE
    for (epNum in rtlusb.epMapping) {
        if (epNum == 0) return -22 // -EINVAL
    }
    return 0
}

/** usb.c:213. */
private fun rtlUsbInitRx(priv: Rtl8192cuPriv): Int {
    priv.usb.rxMaxSize = RTL92C_SIZE_MAX_RX_BUFFER
    priv.usb.rxUrbNum = RTL92C_NUM_RX_URBS
    return 0
}

/** usb.c:236. Counts every OUT endpoint but records only bulk ones, as the source does. */
private fun rtlUsbInit(priv: Rtl8192cuPriv, endpoints: List<UsbEndpointDescriptor>, isHighSpeed: Boolean): Int {
    val rtlusb = priv.usb
    rtlusb.outEpNums = 0
    rtlusb.inEpNums = 0
    for (pepDesc in endpoints) {
        val isBulk = (pepDesc.bmAttributes and USB_ENDPOINT_XFERTYPE_MASK) == USB_ENDPOINT_XFER_BULK
        if ((pepDesc.bEndpointAddress and USB_DIR_IN) != 0) {
            if (isBulk && rtlusb.inEpNums == 0) {
                rtlusb.inEp = pepDesc.bEndpointAddress and USB_ENDPOINT_NUMBER_MASK
            }
            rtlusb.inEpNums += 1
        } else {
            if (rtlusb.outEpNums < RTL_USB_MAX_BULKOUT_NUM && isBulk) {
                rtlusb.outEps[rtlusb.outEpNums] = pepDesc.bEndpointAddress and USB_ENDPOINT_NUMBER_MASK
            }
            rtlusb.outEpNums += 1
        }
    }

    if (rtlusb.outEpNums == 0) return -22 // -EINVAL
    var err = rtl8192cuEndpointMapping(priv)
    if (err != 0) return err
    err = rtlUsbInitTx(priv, isHighSpeed)
    if (err != 0) return err
    return rtlUsbInitRx(priv)
}

/** usb.c:310. */
fun rtlUsbInitSw(priv: Rtl8192cuPriv) {
    val mac = priv.mac80211
    val ppsc = priv.psc
    val rtlusb = priv.usb
    ppsc.inactiveps = false
    ppsc.leisurePs = false
    ppsc.fwctrlLps = false
    ppsc.regFwctrlLps = 3
    ppsc.regMaxLpsAwakeintvl = 5
    ppsc.fwctrlPsmode = FW_PS_DTIM_MODE
    mac.beaconInterval = 100
    mac.minSpaceCfg = 0
    mac.maxMssDensity = 0
    mac.currentAmpduDensity = 7
    mac.currentAmpduFactor = 3
    rtlusb.acmMethod = EACMWAY2_SW
    rtlusb.irqMask[0] = -1
    rtlusb.irqMask[1] = -1
    rtlusb.disablehwsm = true
}

/**
 * usb.c:951: chip version, EFUSE, endpoint config, sw state, firmware load.
 * Returns 0 or the negative errno the kernel would return.
 */
fun rtlUsbProbe(
    priv: Rtl8192cuPriv,
    endpoints: List<UsbEndpointDescriptor>,
    isHighSpeed: Boolean,
    firmwareProvider: (String) -> ByteArray
): Int {
    rtl92cReadChipVersion(priv)
    rtl92cuReadEepromInfo(priv)
    val err = rtlUsbInit(priv, endpoints, isHighSpeed)
    if (err != 0) {
        Rtl8192cuLog.e("_rtl_usb_init failed ($err)")
        return err
    }
    rtlUsbInitSw(priv)
    if (rtl92cuInitSwVars(priv, firmwareProvider) != 0) {
        Rtl8192cuLog.e("Can't init_sw_vars")
        return -19 // -ENODEV
    }
    priv.status = priv.status or BIT(RTL_STATUS_INTERFACE_START)
    return 0
}

/** usb.c:681. `usbReceive` starts the bulk-IN reader (the driver owns the USB handle). */
fun rtlUsbStart(priv: Rtl8192cuPriv, usbReceive: () -> Int): Int {
    var err = priv.ops.hwInit(priv)
    if (err == 0) {
        rtlInitRxConfig(priv)
        priv.usb.state = USB_STATE_START
        setHalStart(priv.rtlhal)
        err = usbReceive()
    }
    return err
}

/** usb.c:737. `usbKillAnchoredUrbs` idles the bulk-IN reader before the power-off. */
fun rtlUsbStop(priv: Rtl8192cuPriv, usbKillAnchoredUrbs: () -> Unit) {
    setHalStop(priv.rtlhal)
    priv.usb.state = USB_STATE_STOP
    usbKillAnchoredUrbs()
    priv.ops.hwDisable(priv)
}

/** usb.c:539: the bulk-IN buffer queued for _rtl_rx_work, or null when it is dropped. */
fun rtlRxCompleted(priv: Rtl8192cuPriv, transfer: ByteArray): ByteArray? {
    if (priv.usb.state == USB_STATE_STOP) return null
    // ACK control frames are only 10 bytes + FCS; allow them through for the TX-ACK tally
    // (RTL8192CU hw_init filters control frames unless REG_RXFLTMAP1 ACK is enabled).
    if (transfer.size < RTL_RX_DESC_SIZE + 10) {
        Rtl8192cuLog.e("Too short packet from bulk IN! (len: ${transfer.size})")
        return null
    }
    return transfer
}

/**
 * usb.c:411: the MPDU (FCS still attached) and rx_status ieee80211_rx gets, or null when freed.
 * rtl_beacon_statistic counts only a linked STATION's beacons; led_control writes nothing.
 */
fun rtlUsbRxProcessNoagg(priv: Rtl8192cuPriv, skb: ByteArray): Pair<ByteArray, Ieee80211RxStatus>? {
    val rxdesc = byteSlice(skb, 0, RTL_RX_DESC_SIZE)
    val stats = Rtl8192cuStats()
    val rxStatus = Ieee80211RxStatus()
    var data = byteSliceFrom(skb, RTL_RX_DESC_SIZE)
    if (data.size < 10) return null
    rtl92cuRxQueryDesc(priv, stats, rxStatus, rxdesc, data)
    data = byteSliceFrom(data, stats.rxDrvinfoSize + stats.rxBufshift)
    if (data.size < 10) return null
    if (stats.crc != 0) return null
    val fc = u16LeAt(data, 0)
    val addr1 = byteSlice(data, 4, 10)
    var unicast = false
    if (!isBroadcastEtherAddr(addr1) && !isMulticastEtherAddr(addr1)) {
        unicast = true
        priv.stats.rxbytesunicast += data.size.toLong()
    }
    if (ieee80211IsData(fc) && unicast) {
        priv.linkInfo.numRxInperiod += 1
    }
    if (rtlActionProc(priv, data, false)) {
        return Pair(data, rxStatus)
    }
    return null
}

/**
 * usb.c:480. rtl92cu_interface_cfg sets no usb_rx_segregate_hdl and hw_init enables no RX
 * aggregation, so each bulk-IN transfer carries one frame.
 */
fun rtlRxWork(priv: Rtl8192cuPriv, skb: ByteArray): Pair<ByteArray, Ieee80211RxStatus>? {
    if (priv.usb.state == USB_STATE_STOP) return null
    return rtlUsbRxProcessNoagg(priv, skb)
}

/** usb.c:867; returns the skb with the TX descriptor pushed in front. */
fun rtlUsbTxPreprocess(
    priv: Rtl8192cuPriv,
    skb: ByteArray,
    info: Ieee80211TxInfo,
    hwQueue: Int
): ByteArray {
    val tcbDesc = Rtl8192cuTcbDesc()
    val hdr = skb.copyOf()
    val fc = u16LeAt(hdr, 0)
    val pdaAddr = byteSlice(hdr, 4, 10)
    if (priv.psc.swPsEnabled) {
        if (ieee80211IsData(fc) && !ieee80211IsNullfunc(fc) && !ieee80211HasPm(fc)) {
            val newFc = fc or IEEE80211_FCTL_PM
            if (hdr.size >= 2) {
                hdr[0] = (newFc and 0xFF).toByte()
                hdr[1] = ((newFc ushr 8) and 0xFF).toByte()
            }
        }
    }
    rtlActionProc(priv, hdr, true)
    if (isMulticastEtherAddr(pdaAddr)) {
        priv.stats.txbytesmulticast += hdr.size.toLong()
    } else if (isBroadcastEtherAddr(pdaAddr)) {
        priv.stats.txbytesbroadcast += hdr.size.toLong()
    } else {
        priv.stats.txbytesunicast += hdr.size.toLong()
    }
    return rtl92cuTxFillDesc(priv, hdr, info, tcbDesc)
}

/** usb.c:844: the bulk-OUT endpoint and URB payload, or null when the skb is dropped. */
private fun rtlUsbTransmit(priv: Rtl8192cuPriv, skb: ByteArray, qnum: Int): Pair<Int, ByteArray>? {
    if (priv.usb.state == USB_STATE_STOP) {
        Rtl8192cuLog.e("USB device is stopping...")
        return null
    }
    val epNum = priv.usb.epMapping[qnum]
    return Pair(epNum, skb)
}

/** usb.c:904 (rtl_usb_tx_chk_waitq_insert is always false). */
fun rtlUsbTx(priv: Rtl8192cuPriv, skb: ByteArray, info: Ieee80211TxInfo): Pair<Int, ByteArray>? {
    if (isHalStop(priv.rtlhal)) return null
    val fc = u16LeAt(skb, 0)
    val hwQueue = rtl8192cuMqToHwq(fc, info.queueMapping)
    val out = rtlUsbTxPreprocess(priv, skb, info, hwQueue)
    return rtlUsbTransmit(priv, out, hwQueue)
}
