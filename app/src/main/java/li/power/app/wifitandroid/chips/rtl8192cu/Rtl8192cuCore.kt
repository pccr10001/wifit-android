package li.power.app.wifitandroid.chips.rtl8192cu

/**
 * rtlwifi base.c + core.c + cam.c: RX config init, TX rate/tcb helpers, action-frame filter,
 * the 2 s watchdog callback, mac80211 ops (filter, config, add/remove interface), and CAM reset.
 */

val rtlRatetable2gHwValue: IntArray = intArrayOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0a, 0x0b)
/** rtl_ratetable_2g[].hw_value (base.c:85): 1, 2, 5.5, 11, 6, 9, 12, 18, 24, 36, 48, 54 Mbps. */

fun ieee80211IsData(fc: Int): Boolean = (fc and IEEE80211_FCTL_FTYPE) == IEEE80211_FTYPE_DATA

fun ieee80211IsMgmt(fc: Int): Boolean = (fc and IEEE80211_FCTL_FTYPE) == IEEE80211_FTYPE_MGMT

fun ieee80211IsCtl(fc: Int): Boolean = (fc and IEEE80211_FCTL_FTYPE) == IEEE80211_FTYPE_CTL

fun ieee80211IsDataQos(fc: Int): Boolean {
    val mask = IEEE80211_FCTL_FTYPE or IEEE80211_STYPE_QOS_DATA
    return (fc and mask) == (IEEE80211_FTYPE_DATA or IEEE80211_STYPE_QOS_DATA)
}

private fun isFtypeStype(fc: Int, ftype: Int, stype: Int): Boolean =
    (fc and (IEEE80211_FCTL_FTYPE or IEEE80211_FCTL_STYPE)) == (ftype or stype)

fun ieee80211IsAction(fc: Int): Boolean = isFtypeStype(fc, IEEE80211_FTYPE_MGMT, IEEE80211_STYPE_ACTION)

fun ieee80211IsNullfunc(fc: Int): Boolean = isFtypeStype(fc, IEEE80211_FTYPE_DATA, IEEE80211_STYPE_NULLFUNC)

fun ieee80211HasPm(fc: Int): Boolean = (fc and IEEE80211_FCTL_PM) != 0

/** include/linux/ieee80211.h: addr3 for a ToDS frame, else addr1. */
fun ieee80211GetDA(hdr: ByteArray): ByteArray {
    val fc = u16LeAt(hdr, 0)
    return if ((fc and IEEE80211_FCTL_TODS) != 0) byteSlice(hdr, 16, 22) else byteSlice(hdr, 4, 10)
}

/** base.c:590. */
fun rtlInitRxConfig(priv: Rtl8192cuPriv) {
    priv.mac80211.rxConf = priv.ops.getHwReg(priv, HW_VAR_RCR)
}

/** base.c:604. */
private fun rtlQureyShortpreambleMode(tcbDesc: Rtl8192cuTcbDesc, info: Ieee80211TxInfo) {
    tcbDesc.useShortpreamble = false
    if (tcbDesc.hwRate == HalCfgMaps.RTL_RC_CCK_RATE1M) return
    if ((info.rateFlags and IEEE80211_TX_RC_USE_SHORT_PREAMBLE) != 0) {
        tcbDesc.useShortpreamble = true
    }
}

/** base.c:622 with no STA: short GI stays off. */
private fun rtlQueryShortgi(tcbDesc: Rtl8192cuTcbDesc) {
    tcbDesc.useShortgi = false
}

/** base.c:674. */
private fun rtlQueryProtectionMode(tcbDesc: Rtl8192cuTcbDesc, info: Ieee80211TxInfo) {
    tcbDesc.rtsStbc = false
    tcbDesc.ctsEnable = false
    tcbDesc.rtsSc = 0
    tcbDesc.rtsBw = false
    tcbDesc.rtsUseShortpreamble = false
    tcbDesc.rtsUseShortgi = false
    if ((info.rateFlags and IEEE80211_TX_RC_USE_CTS_PROTECT) != 0) {
        tcbDesc.rtsEnable = true
        tcbDesc.ctsEnable = true
        tcbDesc.rtsRate = HalCfgMaps.RTL_RC_OFDM_RATE24M
    } else if ((info.rateFlags and IEEE80211_TX_RC_USE_RTS_CTS) != 0) {
        tcbDesc.rtsEnable = true
        tcbDesc.rtsRate = HalCfgMaps.RTL_RC_OFDM_RATE24M
    }
}

/** base.c:773 with no STA. rtl8192cu sets no RTL_SPEC_NEW_RATEID, so SET_RATE_ID is the identity. */
private fun rtlTxrateSelectmode(priv: Rtl8192cuPriv, tcbDesc: Rtl8192cuTcbDesc) {
    val mac = priv.mac80211
    val ratrIndex = RATR_INX_WIRELESS_MC
    if (!tcbDesc.disableRatefallback || !tcbDesc.useDriverRate) {
        if (mac.opmode == NL80211_IFTYPE_STATION) {
            tcbDesc.ratrIndex = 0
        } else if (mac.opmode == NL80211_IFTYPE_ADHOC || mac.opmode == NL80211_IFTYPE_MESH_POINT) {
            if (tcbDesc.multicast || tcbDesc.broadcast) {
                tcbDesc.hwRate = HalCfgMaps.RTL_RC_CCK_RATE2M
                tcbDesc.useDriverRate = true
                tcbDesc.ratrIndex = RATR_INX_WIRELESS_MC
            } else {
                tcbDesc.ratrIndex = ratrIndex
            }
        } else if (mac.opmode == NL80211_IFTYPE_AP) {
            tcbDesc.ratrIndex = ratrIndex
        }
    }
    if (priv.dm.useramask) {
        tcbDesc.ratrIndex = ratrIndex
        if (mac.opmode == NL80211_IFTYPE_STATION || mac.opmode == NL80211_IFTYPE_MESH_POINT) {
            tcbDesc.macId = 0
            when {
                mac.mode == WIRELESS_MODE_AC_5G -> tcbDesc.ratrIndex = RATR_INX_WIRELESS_AC_5N
                mac.mode == WIRELESS_MODE_AC_24G -> tcbDesc.ratrIndex = RATR_INX_WIRELESS_AC_24N
                mac.mode == WIRELESS_MODE_N_24G -> tcbDesc.ratrIndex = RATR_INX_WIRELESS_NGB
                mac.mode == WIRELESS_MODE_N_5G -> tcbDesc.ratrIndex = RATR_INX_WIRELESS_NG
                (mac.mode and WIRELESS_MODE_G) != 0 -> tcbDesc.ratrIndex = RATR_INX_WIRELESS_GB
                (mac.mode and WIRELESS_MODE_B) != 0 -> tcbDesc.ratrIndex = RATR_INX_WIRELESS_B
                (mac.mode and WIRELESS_MODE_A) != 0 -> tcbDesc.ratrIndex = RATR_INX_WIRELESS_G
            }
        } else if (mac.opmode == NL80211_IFTYPE_AP || mac.opmode == NL80211_IFTYPE_ADHOC) {
            tcbDesc.macId = 0
        }
    }
}

/** base.c:860 with no STA: 20 MHz. */
private fun rtlQueryBandwidthMode(tcbDesc: Rtl8192cuTcbDesc) {
    tcbDesc.packetBw = 0
}

/** base.c:1192. rtl8192cu never leaves BAND_ON_2_4G, so the 5 GHz floor does not apply. */
private fun rtlGetTxHwRate(info: Ieee80211TxInfo): Int {
    if ((info.rateFlags and IEEE80211_TX_RC_MCS) != 0) {
        return HalCfgMaps.RTL_RC_HT_RATEMCS15 - 15 + info.rateIdx
    }
    if (info.rateIdx in rtlRatetable2gHwValue.indices) {
        return rtlRatetable2gHwValue[info.rateIdx]
    }
    return 0x0
}

/** base.c:1228 with no STA (injected frames have none), so the HT/VHT highest-rate picks are skipped. */
fun rtlGetTcbDesc(
    priv: Rtl8192cuPriv,
    info: Ieee80211TxInfo,
    hdr: ByteArray,
    tcbDesc: Rtl8192cuTcbDesc
) {
    val mac = priv.mac80211
    val fc = u16LeAt(hdr, 0)
    tcbDesc.hwRate = rtlGetTxHwRate(info)
    if (ieee80211IsData(fc)) {
        if (info.rateIdx == 0 || ieee80211IsNullfunc(fc)) {
            tcbDesc.useDriverRate = true
            tcbDesc.ratrIndex = RATR_INX_WIRELESS_MC
            tcbDesc.disableRatefallback = true
        } else if (mac.mode == WIRELESS_MODE_B) {
            tcbDesc.hwRate = HalCfgMaps.RTL_RC_CCK_RATE11M
        } else {
            tcbDesc.hwRate = HalCfgMaps.RTL_RC_OFDM_RATE54M
        }
        val addr1 = byteSlice(hdr, 4, 10)
        if (isMulticastEtherAddr(addr1)) {
            tcbDesc.multicast = true
        } else if (isBroadcastEtherAddr(addr1)) {
            tcbDesc.broadcast = true
        }
        rtlTxrateSelectmode(priv, tcbDesc)
        rtlQueryBandwidthMode(tcbDesc)
        rtlQureyShortpreambleMode(tcbDesc, info)
        rtlQueryShortgi(tcbDesc)
        rtlQueryProtectionMode(tcbDesc, info)
    } else {
        tcbDesc.useDriverRate = true
        tcbDesc.ratrIndex = RATR_INX_WIRELESS_MC
        tcbDesc.disableRatefallback = true
        tcbDesc.macId = 0
        tcbDesc.packetBw = 0
    }
}

/** base.c:986 for the 2.4 GHz band, the only one rtl8192cu tunes; rtl92cu passes isvht false. */
fun rtlwifiRateMapping(isht: Boolean, descRate: Int): Int {
    if (!isht) {
        return if (descRate in DESC_RATE1M..DESC_RATE54M) descRate - DESC_RATE1M else 0
    }
    return if (descRate in DESC_RATEMCS0..DESC_RATEMCS15) descRate - DESC_RATEMCS0 else 0
}

/**
 * base.c:1367. A received ADDBA request finds no STA (this port keeps no station table) and passes.
 */
fun rtlActionProc(priv: Rtl8192cuPriv, skb: ByteArray, isTx: Boolean): Boolean {
    val fc = u16LeAt(skb, 0)
    if (!ieee80211IsAction(fc)) return true
    val act = byteSlice(skb, MAC80211_3ADDR_LEN, MAC80211_3ADDR_LEN + 2)
    if (act.size < 2) return true
    if ((act[0].toInt() and 0xFF) == ACT_CAT_BA && (act[1].toInt() and 0xFF) == ACT_ADDBAREQ &&
        priv.mac80211.actScanning
    ) {
        return false
    }
    return true
}

/**
 * base.c:2036, the steps a non-linked (monitor) interface runs. The linked traffic/LPS and
 * roaming blocks are STA-only; the scan-list and ack-queue expiry touch no register.
 */
fun rtlWatchdogWqCallback(priv: Rtl8192cuPriv) {
    if (isHalStop(priv.rtlhal)) return
    if (!Rtl8192cuModParams.DISABLE_WATCHDOG) {
        priv.ops.dmWatchdog(priv)
    }
}

// ---- core.c ----

/** core.c:32. */
fun rtlAddrDelay(addr: Int) {
    when (addr) {
        0xfe -> sleepMs(50)
        0xfd -> sleepMs(5)
        0xfc -> sleepMs(1)
        0xfb -> sleepUs(50)
        0xfa -> sleepUs(5)
        0xf9 -> sleepUs(1)
    }
}

/** core.c:49. */
fun rtlRfregDelay(priv: Rtl8192cuPriv, rfpath: Int, addr: Int, mask: Int, data: Int) {
    if (addr in 0xf9..0xfe) {
        rtlAddrDelay(addr)
    } else {
        rtlSetRfReg(priv, rfpath, addr, mask, data)
        sleepUs(1)
    }
}

/** core.c:1932. */
fun rtlDmDiginit(priv: Rtl8192cuPriv, curIgvalue: Int) {
    val dmDigtable = priv.dmDigtable
    dmDigtable.digEnableFlag = true
    dmDigtable.digExtPortStage = DIG_EXT_PORT_STAGE_MAX
    dmDigtable.curIgvalue = curIgvalue
    dmDigtable.preIgvalue = 0
    dmDigtable.curStaCstate = DIG_STA_DISCONNECT
    dmDigtable.prestaCstate = DIG_STA_DISCONNECT
    dmDigtable.curmultistaCstate = DIG_MULTISTA_DISCONNECT
    dmDigtable.rssiLowthresh = DM_DIG_THRESH_LOW
    dmDigtable.rssiHighthresh = DM_DIG_THRESH_HIGH
    dmDigtable.faLowthresh = DM_FALSEALARM_THRESH_LOW
    dmDigtable.faHighthresh = DM_FALSEALARM_THRESH_HIGH
    dmDigtable.rxGainMax = DM_DIG_MAX
    dmDigtable.rxGainMin = DM_DIG_MIN
    dmDigtable.backVal = DM_DIG_BACKOFF_DEFAULT
    dmDigtable.backRangeMax = DM_DIG_BACKOFF_MAX
    dmDigtable.backRangeMin = DM_DIG_BACKOFF_MIN
    dmDigtable.preCckCcaThres = 0xff
    dmDigtable.curCckCcaThres = 0x83
    dmDigtable.forbiddenIgi = DM_DIG_MIN
    dmDigtable.largeFaHit = 0
    dmDigtable.recoverCnt = 0
    dmDigtable.digMin0 = 0x25
    dmDigtable.digMin1 = 0x25
    dmDigtable.mediaConnect0 = false
    dmDigtable.mediaConnect1 = false
    priv.dm.dmInitialgainEnable = true
    dmDigtable.bt30CurIgi = 0x32
    dmDigtable.preCckPdState = CCK_PD_STAGE_MAX
    dmDigtable.curCckPdState = CCK_PD_STAGE_LOWRSSI
    dmDigtable.preCckFaState = 0
    dmDigtable.curCckFaState = 0
}

/** net/wireless/util.c, NL80211_BAND_2GHZ. */
fun ieee80211ChannelToFrequency(chan: Int): Int {
    if (chan == 14) return 2484
    return 2407 + chan * 5
}

/** include/net/cfg80211.h. */
fun cfg80211GetChandefType(chandef: Rtl8192cuChanDef): Int {
    if (chandef.width == NL80211_CHAN_WIDTH_20_NOHT) return NL80211_CHAN_NO_HT
    if (chandef.width == NL80211_CHAN_WIDTH_20) return NL80211_CHAN_HT20
    if (chandef.width == NL80211_CHAN_WIDTH_40) {
        return if (chandef.centerFreq1 > chandef.centerFreq) NL80211_CHAN_HT40PLUS
        else NL80211_CHAN_HT40MINUS
    }
    Rtl8192cuLog.w("cfg80211_get_chandef_type: width ${chandef.width} has no channel type")
    return NL80211_CHAN_NO_HT
}

/** core.c:210, the STATION case. rtl_ips_nic_on is a no-op: usb.c:318 clears inactiveps. */
fun rtlOpAddInterface(priv: Rtl8192cuPriv, vifType: Int, vifAddr: ByteArray): Int {
    val mac = priv.mac80211
    if (mac.vif != null) {
        Rtl8192cuLog.w("vif has been set!! mac->vif = ${mac.vif!!.joinToString(":") { "%02x".format(it.toInt() and 0xFF) }}")
        return -95 // -EOPNOTSUPP
    }
    val retryLimit = 0x30
    if (vifType != NL80211_IFTYPE_STATION) {
        Rtl8192cuLog.e("operation mode $vifType is not supported!")
        return -95
    }
    mac.vif = vifAddr.copyOf()
    mac.opmode = vifType
    priv.ops.setNetworkType(priv, vifType)
    mac.macAddr = vifAddr.copyOf()
    priv.ops.setHwRegBytes(priv, HW_VAR_ETHER_ADDR, mac.macAddr)
    mac.retryLong = retryLimit
    mac.retryShort = retryLimit
    priv.ops.setHwReg(priv, HW_VAR_RETRY_LIMIT, retryLimit)
    return 0
}

/** core.c:319; the AP/ADHOC/MESH beacon teardown is not ported. */
fun rtlOpRemoveInterface(priv: Rtl8192cuPriv) {
    val mac = priv.mac80211
    mac.vif = null
    mac.linkState = MAC80211_NOLINK
    mac.opmode = NL80211_IFTYPE_UNSPECIFIED
    priv.ops.setNetworkType(priv, mac.opmode)
}

/**
 * core.c:580. IDLE runs rtl_ips_nic_off/on, which do nothing on USB outside STATION
 * (inactiveps is cleared, usb.c:318); PS needs swctrl_lps, never set here.
 */
fun rtlOpConfig(priv: Rtl8192cuPriv, changed: Int, chandef: Rtl8192cuChanDef): Int {
    val rtlphy = priv.phy
    val mac = priv.mac80211
    if ((changed and IEEE80211_CONF_CHANGE_CHANNEL) != 0) {
        val width = chandef.width
        var channelType = NL80211_CHAN_NO_HT
        var wideChan = chandef.hwValue
        if (width < NL80211_CHAN_WIDTH_80) {
            channelType = cfg80211GetChandefType(chandef)
        }
        if (width >= NL80211_CHAN_WIDTH_80) {
            if (width == NL80211_CHAN_WIDTH_80) {
                val center = chandef.centerFreq1
                val primary = chandef.centerFreq
                rtlphy.currentChanBw = HT_CHANNEL_WIDTH_80
                mac.bw80 = true
                mac.bw40 = true
                if (center > primary) {
                    mac.cur80PrimeSc = PRIME_CHNL_OFFSET_LOWER
                    if (center - primary == 10) {
                        mac.cur40PrimeSc = PRIME_CHNL_OFFSET_UPPER
                        wideChan += 2
                    } else if (center - primary == 30) {
                        mac.cur40PrimeSc = PRIME_CHNL_OFFSET_LOWER
                        wideChan += 6
                    }
                } else {
                    mac.cur80PrimeSc = PRIME_CHNL_OFFSET_UPPER
                    if (primary - center == 10) {
                        mac.cur40PrimeSc = PRIME_CHNL_OFFSET_LOWER
                        wideChan -= 2
                    } else if (primary - center == 30) {
                        mac.cur40PrimeSc = PRIME_CHNL_OFFSET_UPPER
                        wideChan -= 6
                    }
                }
            }
        } else if (channelType == NL80211_CHAN_HT20 || channelType == NL80211_CHAN_NO_HT) {
            mac.cur40PrimeSc = PRIME_CHNL_OFFSET_DONT_CARE
            rtlphy.currentChanBw = HT_CHANNEL_WIDTH_20
            mac.bw40 = false
            mac.bw80 = false
        } else if (channelType == NL80211_CHAN_HT40MINUS) {
            mac.cur40PrimeSc = PRIME_CHNL_OFFSET_UPPER
            rtlphy.currentChanBw = HT_CHANNEL_WIDTH_20_40
            mac.bw40 = true
            mac.bw80 = false
            wideChan -= 2
        } else if (channelType == NL80211_CHAN_HT40PLUS) {
            mac.cur40PrimeSc = PRIME_CHNL_OFFSET_LOWER
            rtlphy.currentChanBw = HT_CHANNEL_WIDTH_20_40
            mac.bw40 = true
            mac.bw80 = false
            wideChan += 2
        } else {
            mac.bw40 = false
            mac.bw80 = false
            Rtl8192cuLog.e("switch case %#x not processed".format(channelType))
        }
        if (wideChan <= 0) wideChan = 1
        rtlphy.currentChannel = wideChan and 0xFF
        priv.ops.switchChannel(priv)
        priv.ops.setChannelAccess(priv)
        priv.ops.setBwMode(priv, channelType)
    }
    return 0
}

/** core.c:775; returns *new_flags masked to RTL_SUPPORTED_FILTERS. */
fun rtlOpConfigureFilter(priv: Rtl8192cuPriv, changedFlags: Int, newFlagsIn: Int): Int {
    val mac = priv.mac80211
    var updateRcr = false
    var newFlags = newFlagsIn and RTL_SUPPORTED_FILTERS
    if (changedFlags == 0) return newFlags
    if ((changedFlags and FIF_ALLMULTI) != 0) {
        if ((newFlags and FIF_ALLMULTI) != 0) {
            mac.rxConf = mac.rxConf or HalCfgMaps.MAC_RCR_AM or HalCfgMaps.MAC_RCR_AB
        } else {
            mac.rxConf = mac.rxConf and (HalCfgMaps.MAC_RCR_AM or HalCfgMaps.MAC_RCR_AB).inv()
        }
        updateRcr = true
    }
    if ((changedFlags and FIF_FCSFAIL) != 0) {
        if ((newFlags and FIF_FCSFAIL) != 0) {
            mac.rxConf = mac.rxConf or HalCfgMaps.MAC_RCR_ACRC32
        } else {
            mac.rxConf = mac.rxConf and HalCfgMaps.MAC_RCR_ACRC32.inv()
        }
        updateRcr = true
    }
    if ((changedFlags and FIF_BCN_PRBRESP_PROMISC) != 0 && mac.linkState >= MAC80211_LINKED) {
        if (mac.opmode != NL80211_IFTYPE_AP && mac.opmode != NL80211_IFTYPE_MESH_POINT) {
            priv.ops.setChkBssid(priv, (newFlags and FIF_BCN_PRBRESP_PROMISC) == 0)
            updateRcr = false
        }
    }
    if ((changedFlags and FIF_CONTROL) != 0) {
        if ((newFlags and FIF_CONTROL) != 0) {
            mac.rxConf = mac.rxConf or HalCfgMaps.MAC_RCR_ACF
        } else {
            mac.rxConf = mac.rxConf and HalCfgMaps.MAC_RCR_ACF.inv()
        }
        updateRcr = true
    }
    if ((changedFlags and FIF_OTHER_BSS) != 0) {
        if ((newFlags and FIF_OTHER_BSS) != 0) {
            mac.rxConf = mac.rxConf or HalCfgMaps.MAC_RCR_AAP
        } else {
            mac.rxConf = mac.rxConf and HalCfgMaps.MAC_RCR_AAP.inv()
        }
        updateRcr = true
    }
    if (updateRcr) {
        priv.ops.setHwReg(priv, HW_VAR_RCR, mac.rxConf)
    }
    return newFlags
}

/**
 * net/mac80211/wme.c: the AC an injected frame is queued on (rtlwifi sets hw->queues = AC_MAX).
 * A QoS frame too short for its QoS control gets 0, as ieee80211_monitor_select_queue returns.
 */
fun ieee80211SelectQueue80211(skb: ByteArray): Int {
    val fc = u16LeAt(skb, 0)
    val priority: Int
    if (!ieee80211IsData(fc)) {
        priority = 7
    } else if (!ieee80211IsDataQos(fc)) {
        priority = 0
    } else {
        val hasA4 = (fc and IEEE80211_FCTL_TODS) != 0 && (fc and IEEE80211_FCTL_FROMDS) != 0
        val qosCtl = if (hasA4) 30 else 24
        if (skb.size <= qosCtl) return 0
        priority = skb[qosCtl].toInt() and IEEE80211_QOS_CTL_TAG1D_MASK
    }
    return IEEE802_1D_TO_AC[priority]
}

/**
 * core.c:147. HAL_DEF_WOWLAN reads false; rtl_ips_nic_on is a no-op on USB (inactiveps is
 * cleared, usb.c:318). rtl_deinit_deferred_work is the driver cancelling its watchdog first.
 */
fun rtlOpStop(priv: Rtl8192cuPriv, adapterStop: () -> Unit) {
    val mac = priv.mac80211
    if (isHalStop(priv.rtlhal)) return
    val supportRemoteWakeup = priv.ops.getHwReg(priv, HAL_DEF_WOWLAN)
    if (supportRemoteWakeup == 0) {
        mac.linkState = MAC80211_NOLINK
        mac.bssid = ByteArray(6)
        mac.vendor = PEER_UNKNOWN
        rtlCamResetSecInfo(priv)
    }
    adapterStop()
}

/**
 * core.c:185: the bulk-OUT endpoint and payload adapter_tx (rtl_usb_tx) built, or null
 * when the frame is dropped.
 */
fun rtlOpTx(
    priv: Rtl8192cuPriv,
    skb: ByteArray,
    info: Ieee80211TxInfo,
    adapterTx: (Rtl8192cuPriv, ByteArray, Ieee80211TxInfo) -> Pair<Int, ByteArray>?
): Pair<Int, ByteArray>? {
    if (isHalStop(priv.rtlhal) || priv.psc.rfpwrState != ERFON) return null
    if ((priv.status and BIT(RTL_STATUS_INTERFACE_START)) == 0) return null
    return adapterTx(priv, skb, info)
}

// ---- cam.c ----

/**
 * REG_RXFLTMAP1 is a per-subtype accept map; hw_init clears it (hw.c:717), so ACKs never reach
 * RX despite RCR_ACF. The driver folds wifit3's separate _enable_rx_acks() into active monitor
 * because the app's WifiDriver has no enable_rx_acks hook.
 */
fun rtl92cuSetAckFilter(priv: Rtl8192cuPriv, admit: Boolean) {
    val ack = BIT(IEEE80211_STYPE_ACK shr 4)
    val ctrlFilter = priv.ops.getHwReg(priv, HW_VAR_CTRL_FILTER)
    priv.ops.setHwReg(
        priv, HW_VAR_CTRL_FILTER,
        if (admit) ctrlFilter or ack else ctrlFilter and ack.inv()
    )
}

/** cam.c:155: CAM_POLLINIG | clear-all. */
fun rtlCamResetAllEntry(priv: Rtl8192cuPriv) {
    val ulCommand = BIT(31) or BIT(30)
    priv.io.write32(HalCfgMaps.RWCAM, ulCommand)
}

/** cam.c:8. key_buf, key_len and pairwise_key belong to set_key (STA/AP), not kept here. */
fun rtlCamResetSecInfo(priv: Rtl8192cuPriv) {
    priv.sec.useDefaultkey = false
    priv.sec.pairwiseEncAlgorithm = NO_ENCRYPTION
    priv.sec.groupEncAlgorithm = NO_ENCRYPTION
}
