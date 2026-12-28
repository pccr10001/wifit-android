package li.power.app.wifitandroid.chips.rtl8192cu

/** wifi.h static inline helpers: cfg->ops register dispatch and HAL state. */

fun rtlGetBbReg(priv: Rtl8192cuPriv, regaddr: Int, bitmask: Int): Int =
    priv.ops.getBbReg(priv, regaddr, bitmask)

fun rtlSetBbReg(priv: Rtl8192cuPriv, regaddr: Int, bitmask: Int, data: Int) =
    priv.ops.setBbReg(priv, regaddr, bitmask, data)

fun rtlGetRfReg(priv: Rtl8192cuPriv, rfpath: Int, regaddr: Int, bitmask: Int): Int =
    priv.ops.getRfReg(priv, rfpath, regaddr, bitmask)

fun rtlSetRfReg(priv: Rtl8192cuPriv, rfpath: Int, regaddr: Int, bitmask: Int, data: Int) =
    priv.ops.setRfReg(priv, rfpath, regaddr, bitmask, data)

fun isHalStop(hal: Rtl8192cuHal): Boolean = hal.state == _HAL_STATE_STOP

fun setHalStart(hal: Rtl8192cuHal) {
    hal.state = _HAL_STATE_START
}

fun setHalStop(hal: Rtl8192cuHal) {
    hal.state = _HAL_STATE_STOP
}

/** sw.rtl8192cu_hal_ops: the cfg->ops table wiring the ported modules together. */
object Rtl8192cuHalOpsImpl : Rtl8192cuHalOps {
    override fun hwInit(priv: Rtl8192cuPriv): Int = rtl92cuHwInit(priv)
    override fun setNetworkType(priv: Rtl8192cuPriv, type: Int): Int = rtl92cuSetNetworkType(priv, type)
    override fun setChkBssid(priv: Rtl8192cuPriv, checkBssid: Boolean) =
        rtl92cuSetCheckBssid(priv, checkBssid)
    override fun getHwReg(priv: Rtl8192cuPriv, variable: Int): Int = rtl92cuGetHwReg(priv, variable)
    override fun setHwReg(priv: Rtl8192cuPriv, variable: Int, value: Int) =
        rtl92cuSetHwReg(priv, variable, value)
    override fun setHwRegBytes(priv: Rtl8192cuPriv, variable: Int, value: ByteArray) =
        rtl92cuSetHwRegBytes(priv, variable, value)
    override fun setChannelAccess(priv: Rtl8192cuPriv) = rtl92cuUpdateChannelAccessSetting(priv)
    override fun setBwMode(priv: Rtl8192cuPriv, channelType: Int) = rtl92cPhySetBwMode(priv, channelType)
    override fun switchChannel(priv: Rtl8192cuPriv): Int = rtl92cPhySwChnl(priv)
    override fun dmWatchdog(priv: Rtl8192cuPriv) = rtl92cDmWatchdog(priv)
    override fun getBbReg(priv: Rtl8192cuPriv, regaddr: Int, bitmask: Int): Int =
        rtl92cPhyQueryBbReg(priv, regaddr, bitmask)
    override fun setBbReg(priv: Rtl8192cuPriv, regaddr: Int, bitmask: Int, data: Int) =
        rtl92cPhySetBbReg(priv, regaddr, bitmask, data)
    override fun getRfReg(priv: Rtl8192cuPriv, rfpath: Int, regaddr: Int, bitmask: Int): Int =
        rtl92cuPhyQueryRfReg(priv, rfpath, regaddr, bitmask)
    override fun setRfReg(priv: Rtl8192cuPriv, rfpath: Int, regaddr: Int, bitmask: Int, data: Int) =
        rtl92cuPhySetRfReg(priv, rfpath, regaddr, bitmask, data)
    override fun phyRf6052Config(priv: Rtl8192cuPriv): Boolean = rtl92cuPhyRf6052Config(priv)
    override fun phyRf6052SetCckTxpower(priv: Rtl8192cuPriv, powerlevel: IntArray) =
        rtl92cuPhyRf6052SetCckTxpower(priv, powerlevel)
    override fun phyRf6052SetOfdmTxpower(priv: Rtl8192cuPriv, powerlevel: IntArray, channel: Int) =
        rtl92cuPhyRf6052SetOfdmTxpower(priv, powerlevel, channel)
    override fun configBbWithHeaderfile(priv: Rtl8192cuPriv, configtype: Int): Boolean =
        rtl92cuPhyConfigBbWithHeaderfile(priv, configtype)
    override fun configBbWithPgHeaderfile(priv: Rtl8192cuPriv, configtype: Int): Boolean =
        rtl92cuPhyConfigBbWithPgheaderfile(priv, configtype)
    override fun phyLcCalibrate(priv: Rtl8192cuPriv, is2t: Boolean) = rtl92cuPhyLcCalibrate(priv, is2t)
    override fun phySetBwModeCallback(priv: Rtl8192cuPriv) = rtl92cuPhySetBwModeCallback(priv)
    override fun hwDisable(priv: Rtl8192cuPriv) = rtl92cuCardDisable(priv)
}
