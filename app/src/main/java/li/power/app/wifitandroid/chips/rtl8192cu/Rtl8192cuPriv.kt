package li.power.app.wifitandroid.chips.rtl8192cu

/**
 * State slices of struct rtl_priv / rtl_usb / dig_t / rtl_stats from wifi.h and usb.h, as used
 * by the rtlwifi rtl8192cu port (wifit3 chips/rtl8192cu/priv.py).
 */

interface Rtl8192cuRegisterIo {
    fun read8(addr: Int): Int
    fun read16(addr: Int): Int
    fun read32(addr: Int): Int
    fun write8(addr: Int, value: Int)
    fun write16(addr: Int, value: Int)
    fun write32(addr: Int, value: Int)
    fun writeChunk(addr: Int, data: ByteArray)
}

/** struct rtl_hal_ops: the cfg->ops entries the ported code dispatches through. */
interface Rtl8192cuHalOps {
    fun hwInit(priv: Rtl8192cuPriv): Int
    fun setNetworkType(priv: Rtl8192cuPriv, type: Int): Int
    fun setChkBssid(priv: Rtl8192cuPriv, checkBssid: Boolean)
    fun getHwReg(priv: Rtl8192cuPriv, variable: Int): Int
    fun setHwReg(priv: Rtl8192cuPriv, variable: Int, value: Int)
    fun setHwRegBytes(priv: Rtl8192cuPriv, variable: Int, value: ByteArray)
    fun setChannelAccess(priv: Rtl8192cuPriv)
    fun setBwMode(priv: Rtl8192cuPriv, channelType: Int)
    fun switchChannel(priv: Rtl8192cuPriv): Int
    fun dmWatchdog(priv: Rtl8192cuPriv)
    fun getBbReg(priv: Rtl8192cuPriv, regaddr: Int, bitmask: Int): Int
    fun setBbReg(priv: Rtl8192cuPriv, regaddr: Int, bitmask: Int, data: Int)
    fun getRfReg(priv: Rtl8192cuPriv, rfpath: Int, regaddr: Int, bitmask: Int): Int
    fun setRfReg(priv: Rtl8192cuPriv, rfpath: Int, regaddr: Int, bitmask: Int, data: Int)
    fun phyRf6052Config(priv: Rtl8192cuPriv): Boolean
    fun phyRf6052SetCckTxpower(priv: Rtl8192cuPriv, powerlevel: IntArray)
    fun phyRf6052SetOfdmTxpower(priv: Rtl8192cuPriv, powerlevel: IntArray, channel: Int)
    fun configBbWithHeaderfile(priv: Rtl8192cuPriv, configtype: Int): Boolean
    fun configBbWithPgHeaderfile(priv: Rtl8192cuPriv, configtype: Int): Boolean
    fun phyLcCalibrate(priv: Rtl8192cuPriv, is2t: Boolean)
    fun phySetBwModeCallback(priv: Rtl8192cuPriv)
    fun hwDisable(priv: Rtl8192cuPriv)
}

class Rtl8192cuHal {
    var version: Int = VERSION_UNKNOWN
    var hwType: Int = HARDWARE_TYPE_RTL8192E
    val interfaceType: Int = INTF_USB
    var state: Int = _HAL_STATE_STOP
    var oemId: Int = RT_CID_DEFAULT
    var boardType: Int = 0
    var fwReady: Boolean = false
    var fwName: String = ""
    var pfirmware: ByteArray? = null
    var fwsize: Int = 0
    var fwVersion: Int = 0
    var fwSubversion: Int = 0
    var lastHmeboxnum: Int = 0
}

/** struct bb_reg_def (wifi.h:388). */
class BbRegDef {
    var rfintfs: Int = 0
    var rfintfi: Int = 0
    var rfintfo: Int = 0
    var rfintfe: Int = 0
    var rf3wireOffset: Int = 0
    var rflssiSelect: Int = 0
    var rftxgainStage: Int = 0
    var rfhssiPara1: Int = 0
    var rfhssiPara2: Int = 0
    var rfswCtrl: Int = 0
    var rfagcControl1: Int = 0
    var rfagcControl2: Int = 0
    var rfrxiqImbal: Int = 0
    var rfrxAfe: Int = 0
    var rftxiqImbal: Int = 0
    var rftxAfe: Int = 0
    var rfRb: Int = 0
    var rfRbpi: Int = 0
}

class Rtl8192cuPhy {
    val phyregDef: Array<BbRegDef> = Array(4) { BbRegDef() }
    var rfMode: Int = RF_OP_BY_SW_3WIRE
    var rfType: Int = RF_1T1R
    var numTotalRfpath: Int = 0
    var currentChannel: Int = 0
    var currentChanBw: Int = HT_CHANNEL_WIDTH_20
    var setBwmodeInprogress: Boolean = false
    var swChnlInprogress: Boolean = false
    var swChnlStage: Int = 0
    var swChnlStep: Int = 0
    var curCckTxpwridx: Int = 0
    var curOfdm24gTxpwridx: Int = 0
    var cckHighPower: Boolean = false
    var pwrgroupCnt: Int = 0
    val mcsTxpwrlevelOrigoffset: Array<IntArray> = Array(MAX_PG_GROUP) { IntArray(16) }
    val mcsOffset: Array<IntArray> = Array(MAX_PG_GROUP) { IntArray(16) }
    val hwparamTables: Array<IntArray> = Array(MAX_TAB) { IntArray(0) }
    val rfregChnlval: IntArray = IntArray(2)
    var iqkInitialized: Boolean = false
    var rfpiEnable: Int = 0
    var regC04: Int = 0
    var regC08: Int = 0
    var reg874: Int = 0
    var regE94: Int = 0
    var regE9c: Int = 0
    var regEb4: Int = 0
    var regEbc: Int = 0
    val addaBackup: IntArray = IntArray(16)
    val iqkMacBackup: IntArray = IntArray(IQK_MAC_REG_NUM)
    val iqkBbBackup: IntArray = IntArray(10)
}

class Rtl8192cuDm {
    val rfpathRxenable: BooleanArray = BooleanArray(4)
    var dmInitialgainEnable: Boolean = false
    var dmFlag: Int = 0
    var dmType: Int = 0
    var disableFramebursting: Boolean = false
    var thermalvalue: Int = 0
    var undecSmPwdb: Int = 0
    var undecSmCck: Int = 0
    var entryMinUndecSmPwdb: Int = 0
    var entryMaxUndecSmPwdb: Int = 0
    var dynamicTxpowerEnable: Boolean = false
    var lastDtpLvl: Int = 0
    var dynamicTxhighpowerLvl: Int = 0
    val powerindexBackup: IntArray = IntArray(6)
    var currentTurboEdca: Boolean = false
    var isAnyNonbepkts: Boolean = false
    var isCurRdlstate: Boolean = false
    var useramask: Boolean = false
    var txpowerTracking: Boolean = false
    var txpowerTrackControl: Boolean = false
    var thermalvalueLck: Int = 0
    var thermalvalueIqk: Int = 0
    val ofdmIndex: IntArray = IntArray(MAX_RF_PATH)
    var cckIndex: Int = 0
    var cckInch14: Boolean = false
    var txpowerTrackinginit: Boolean = false
    var tmTrigger: Int = 0
    var ofdmPktCnt: Int = 0
    var dmRssiSel: Int = 0
    var lastTxokCnt: Int = 0
    var lastRxokCnt: Int = 0
    var lastBtEdcaUl: Int = 0
    var lastBtEdcaDl: Int = 0
    var initialGainMultiStaInitialized: Boolean = false
}

/** struct dig_t (wifi.h), the fields rtl_dm_diginit sets. */
class Rtl8192cuDigTable {
    var digEnableFlag: Boolean = false
    var digExtPortStage: Int = 0
    var curIgvalue: Int = 0
    var preIgvalue: Int = 0
    var curstaCstate: Int = 0
    var rssiValMin: Int = 0
    var curStaCstate: Int = 0
    var prestaCstate: Int = 0
    var curmultistaCstate: Int = 0
    var rssiLowthresh: Int = 0
    var rssiHighthresh: Int = 0
    var faLowthresh: Int = 0
    var faHighthresh: Int = 0
    var rxGainMax: Int = 0
    var rxGainMin: Int = 0
    var backVal: Int = 0
    var backRangeMax: Int = 0
    var backRangeMin: Int = 0
    var preCckCcaThres: Int = 0
    var curCckCcaThres: Int = 0
    var forbiddenIgi: Int = 0
    var largeFaHit: Int = 0
    var recoverCnt: Int = 0
    var digMin0: Int = 0
    var digMin1: Int = 0
    var mediaConnect0: Boolean = false
    var mediaConnect1: Boolean = false
    var bt30CurIgi: Int = 0
    var preCckPdState: Int = 0
    var curCckPdState: Int = 0
    var preCckFaState: Int = 0
    var curCckFaState: Int = 0
}

/** struct false_alarm_statistics (wifi.h). */
class Rtl8192cuFalseAlarmStatistics {
    var cntParityFail: Int = 0
    var cntRateIllegal: Int = 0
    var cntCrc8Fail: Int = 0
    var cntMcsFail: Int = 0
    var cntFastFsyncFail: Int = 0
    var cntSbSearchFail: Int = 0
    var cntOfdmFail: Int = 0
    var cntCckFail: Int = 0
    var cntAll: Int = 0
}

class Rtl8192cuRateAdaptive {
    var ratrState: Int = 0
    var preRatrState: Int = 0
}

/** struct ps_t (wifi.h): rtlpriv->dm_pstable. */
class Rtl8192cuPsTable {
    var preCcastate: Int = 0
    var curCcasate: Int = 0
    var preRfstate: Int = 0
    var curRfstate: Int = 0
    var rssiValMin: Int = 0
}

/** struct rtl_qos_parameters (wifi.h:1057). */
class Rtl8192cuQosParameters {
    var cwMin: Int = 0
    var cwMax: Int = 0
    var aifs: Int = 0
    var flag: Int = 0
    var txOp: Int = 0
}

class Rtl8192cuMac {
    var macAddr: ByteArray = ByteArray(6)
    var bssid: ByteArray = ByteArray(6)
    var vendor: Int = 0
    var vif: ByteArray? = null
    var linkState: Int = MAC80211_NOLINK
    var opmode: Int = NL80211_IFTYPE_UNSPECIFIED
    var actScanning: Boolean = false
    var htEnable: Boolean = false
    var mode: Int = 0
    var slotTime: Int = 0
    var retryLong: Int = 0
    var retryShort: Int = 0
    var bw40: Boolean = false
    var bw80: Boolean = false
    var cur80PrimeSc: Int = 0
    val ac: Array<Rtl8192cuQosParameters> = Array(AC_MAX) { Rtl8192cuQosParameters() }
    var rxConf: Int = 0
    var rxMgtFilter: Int = 0
    var rxCtrlFilter: Int = 0
    var rxDataFilter: Int = 0
    var cur40PrimeSc: Int = HAL_PRIME_CHNL_OFFSET_DONT_CARE
    var beaconInterval: Int = 0
    var minSpaceCfg: Int = 0
    var maxMssDensity: Int = 0
    var currentAmpduDensity: Int = 0
    var currentAmpduFactor: Int = 0
    var rdgEn: Boolean = false
}

class Rtl8192cuPsCtl {
    var rfpwrState: Int = ERFON
    var rfchangeInprogress: Boolean = false
    var fwCurrentInpsmode: Boolean = false
    var p2pPsMode: Int = 0
    var inactiveps: Boolean = false
    var leisurePs: Boolean = false
    var fwctrlLps: Boolean = false
    var regFwctrlLps: Int = 0
    var regMaxLpsAwakeintvl: Int = 0
    var fwctrlPsmode: Int = 0
    var swPsEnabled: Boolean = false
    var curPsLevel: Int = 0
}

class Rtl8192cuSecurity {
    var useSwSec: Boolean = false
    var useDefaultkey: Boolean = false
    var pairwiseEncAlgorithm: Int = NO_ENCRYPTION
    var groupEncAlgorithm: Int = NO_ENCRYPTION
}

/** struct bt_coexist_info (wifi.h): never set by rtl8192cu. */
class Rtl8192cuBtCoexist {
    var btCoexistence: Boolean = false
    var btCoexistType: Int = 0
    var btEdcaUl: Int = 0
    var btEdcaDl: Int = 0
}

/** struct rt_smooth_data (wifi.h). */
class Rtl8192cuSmoothData {
    val elements: IntArray = IntArray(PHY_RSSI_SLID_WIN_MAX)
    var index: Int = 0
    var totalNum: Int = 0
    var totalVal: Int = 0
}

/** struct wireless_stats (wifi.h): rtlpriv->stats. */
class Rtl8192cuWirelessStats {
    var txbytesunicast: Long = 0
    var txbytesmulticast: Long = 0
    var txbytesbroadcast: Long = 0
    var rxbytesunicast: Long = 0
    val rxSnrDb: IntArray = IntArray(4)
    var recvSignalPower: Int = 0
    var signalQuality: Int = 0
    var lastSigstrengthInpercent: Int = 0
    var rssiCalculateCnt: Int = 0
    var pwdbAllCnt: Int = 0
    var signalStrength: Int = 0
    val rxRssiPercentage: IntArray = IntArray(4)
    val rxEvmDbm: IntArray = IntArray(4)
    val rxEvmPercentage: IntArray = IntArray(2)
    val rxCfoShort: IntArray = IntArray(4)
    val rxCfoTail: IntArray = IntArray(4)
    val uiRssi: Rtl8192cuSmoothData = Rtl8192cuSmoothData()
    val uiLinkQuality: Rtl8192cuSmoothData = Rtl8192cuSmoothData()
}

/** struct rtl_stats (wifi.h:2018): one received packet's descriptor and PHY-status fields. */
class Rtl8192cuStats {
    var length: Int = 0
    var rxDrvinfoSize: Int = 0
    var rxBufshift: Int = 0
    var icv: Int = 0
    var crc: Int = 0
    var hwerror: Int = 0
    var decrypted: Boolean = false
    var rate: Int = 0
    var shortpreamble: Int = 0
    var isampdu: Boolean = false
    var isfirstAmpdu: Boolean = false
    var timestampLow: Int = 0
    var rxIs40mhzpacket: Boolean = false
    var isHt: Boolean = false
    var rssi: Int = 0
    var signalquality: Int = 0
    var recvsignalpower: Int = 0
    var rxpower: Int = 0
    var signalstrength: Int = 0
    var rxPwdbAll: Int = 0
    val rxMimoSignalstrength: IntArray = IntArray(4)
    val rxMimoEvmDbm: IntArray = IntArray(4)
    val cfoShort: IntArray = IntArray(4)
    val cfoTail: IntArray = IntArray(4)
    val rxMimoSigQual: IntArray = IntArray(4)
    val rxSnr: IntArray = IntArray(4)
    var packetMatchbssid: Boolean = false
    var isCck: Boolean = false
    var packetToself: Boolean = false
    var packetBeacon: Boolean = false
}

/** struct rtl_tcb_desc (wifi.h:2110). */
class Rtl8192cuTcbDesc {
    var packetBw: Int = 0
    var multicast: Boolean = false
    var broadcast: Boolean = false
    var rtsStbc: Boolean = false
    var rtsEnable: Boolean = false
    var ctsEnable: Boolean = false
    var rtsUseShortpreamble: Boolean = false
    var rtsUseShortgi: Boolean = false
    var rtsSc: Int = 0
    var rtsBw: Boolean = false
    var rtsRate: Int = 0
    var useShortgi: Boolean = false
    var useShortpreamble: Boolean = false
    var useDriverRate: Boolean = false
    var disableRatefallback: Boolean = false
    var ratrIndex: Int = 0
    var macId: Int = 0
    var hwRate: Int = 0
}

/**
 * struct ieee80211_tx_info fields rtlwifi's TX path reads: control.rates[0] and the queue
 * mapping. Injected frames carry no STA and no hw_key.
 */
data class Ieee80211TxInfo(
    val rateIdx: Int = 0,
    val rateFlags: Int = 0,
    val queueMapping: Int = IEEE80211_AC_BE
)

/** struct ieee80211_rx_status (include/net/mac80211.h), as rtl92cu_rx_query_desc fills it. */
class Ieee80211RxStatus {
    var freq: Int = 0
    var failedFcsCrc: Boolean = false
    var decrypted: Boolean = false
    var bw: Int = RATE_INFO_BW_20
    var encoding: Int = RX_ENC_LEGACY
    var rateIdx: Int = 0
    var mactime: Int = 0
    var signal: Int = 0
}

/** struct rt_link_detect (wifi.h): counters the RX path bumps. */
class Rtl8192cuLinkDetect {
    var numRxInperiod: Int = 0
}

class Rtl8192cuLedCtl {
    var ledOpendrain: Boolean = false
}

class Rtl8192cuEfuse {
    var autoloadFailflag: Boolean = false
    var epromtype: Int = EEPROM_93C46
    val efuseMap: Array<ByteArray> = Array(2) { ByteArray(EFUSE_MAX_LOGICAL_SIZE) }
    var efuseUsedbytes: Int = 0
    var efuseUsedpercentage: Int = 0
    var eepromVid: Int = 0
    var eepromDid: Int = 0
    var eepromSvid: Int = 0
    var eepromSmid: Int = 0
    var eepromOemid: Int = 0
    var eepromChannelplan: Int = 0
    var eepromVersion: Int = 0
    var channelPlan: Int = 0
    var boardType: Int = 0
    var externalPa: Int = 0
    var devAddr: ByteArray = ByteArray(6)
    var txpwrFromeprom: Boolean = false
    val eepromTssi: IntArray = IntArray(2)
    val eepromPwrlimitHt20: IntArray = IntArray(CHANNEL_GROUP_MAX)
    val eepromPwrlimitHt40: IntArray = IntArray(CHANNEL_GROUP_MAX)
    val eepromChnlareaTxpwrCck: Array<IntArray> = Array(2) { IntArray(CHANNEL_GROUP_MAX) }
    val eepromChnlareaTxpwrHt40_1s: Array<IntArray> = Array(2) { IntArray(CHANNEL_GROUP_MAX) }
    val epromChnlTxpwrHt40_2sdf: Array<IntArray> = Array(2) { IntArray(CHANNEL_GROUP_MAX) }
    val pwrgroupHt20: Array<IntArray> = Array(2) { IntArray(CHANNEL_MAX_NUMBER_2G) }
    val pwrgroupHt40: Array<IntArray> = Array(2) { IntArray(CHANNEL_MAX_NUMBER_2G) }
    val txpwrlevelCck: Array<IntArray> = Array(2) { IntArray(CHANNEL_MAX_NUMBER_2G) }
    val txpwrlevelHt40_1s: Array<IntArray> = Array(2) { IntArray(CHANNEL_MAX_NUMBER_2G) }
    val txpwrlevelHt40_2s: Array<IntArray> = Array(2) { IntArray(CHANNEL_MAX_NUMBER_2G) }
    val txpwrHt20diff: Array<IntArray> = Array(2) { IntArray(CHANNEL_MAX_NUMBER_2G) }
    val txpwrLegacyhtdiff: Array<IntArray> = Array(2) { IntArray(CHANNEL_MAX_NUMBER_2G) }
    var legacyHtTxpowerdiff: Int = 0
    var eepromRegulatory: Int = 0
    var eepromThermalmeter: Int = 0
    val thermalmeter: IntArray = IntArray(2)
    var apkThermalmeterignore: Boolean = false
}

class Rtl8192cuUsb {
    var inEp: Int = 0
    var inEpNums: Int = 0
    var outEpNums: Int = 0
    val outEps: IntArray = IntArray(RTL_USB_MAX_BULKOUT_NUM)
    var outQueueSel: Int = 0
    val epMapping: IntArray = IntArray(RTL_TXQ_NUM)
    var maxBulkOutSize: Int = 0
    var rxMaxSize: Int = 0
    var rxUrbNum: Int = 0
    var acmMethod: Int = 0
    val irqMask: IntArray = IntArray(2)
    var disablehwsm: Boolean = false
    var state: Int = USB_STATE_STOP
    var regBcnCtrlVal: Int = 0
}

data class Rtl8192cuChanDef(
    val hwValue: Int,
    val centerFreq: Int,
    val width: Int = NL80211_CHAN_WIDTH_20_NOHT,
    val centerFreq1: Int = 0
)

/** struct rtl_priv: the per-device state the ported rtlwifi code reads and writes. */
class Rtl8192cuPriv(val io: Rtl8192cuRegisterIo) {
    val ops: Rtl8192cuHalOps = Rtl8192cuHalOpsImpl
    val rtlhal: Rtl8192cuHal = Rtl8192cuHal()
    val phy: Rtl8192cuPhy = Rtl8192cuPhy()
    val dm: Rtl8192cuDm = Rtl8192cuDm()
    val dmDigtable: Rtl8192cuDigTable = Rtl8192cuDigTable()
    val dmPstable: Rtl8192cuPsTable = Rtl8192cuPsTable()
    val falsealmCnt: Rtl8192cuFalseAlarmStatistics = Rtl8192cuFalseAlarmStatistics()
    val btcoexist: Rtl8192cuBtCoexist = Rtl8192cuBtCoexist()
    val stats: Rtl8192cuWirelessStats = Rtl8192cuWirelessStats()
    val linkInfo: Rtl8192cuLinkDetect = Rtl8192cuLinkDetect()
    val ra: Rtl8192cuRateAdaptive = Rtl8192cuRateAdaptive()
    val mac80211: Rtl8192cuMac = Rtl8192cuMac()
    val psc: Rtl8192cuPsCtl = Rtl8192cuPsCtl()
    val sec: Rtl8192cuSecurity = Rtl8192cuSecurity()
    val ledctl: Rtl8192cuLedCtl = Rtl8192cuLedCtl()
    val efuse: Rtl8192cuEfuse = Rtl8192cuEfuse()
    val usb: Rtl8192cuUsb = Rtl8192cuUsb()
    var maxFwSize: Int = 0
    var status: Int = 0
    /** hw->conf.chandef.chan->center_freq: mac80211's current channel, set before each config. */
    var confCenterFreq: Int = 0
    var regInit: Boolean = false
    var reg874: Int = 0
    var regC70: Int = 0
    var reg85c: Int = 0
    var regA74: Int = 0
}

/** struct rtl_mod_params: sw_crypto / disable_watchdog (sw.c, defaults false). */
object Rtl8192cuModParams {
    const val SW_CRYPTO = false
    const val DISABLE_WATCHDOG = false
}

// ---- shared byte helpers ----

internal fun BIT(n: Int): Int = 1 shl n

internal fun GENMASK(high: Int, low: Int): Int {
    val width = high - low + 1
    val mask = if (width >= 32) -1 else (1 shl width) - 1
    return mask shl low
}

internal fun u8(v: Int): Int = v and 0xFF

internal fun s8(v: Int): Int {
    val x = v and 0xFF
    return if (x and 0x80 != 0) x - 0x100 else x
}

internal fun u16LeAt(buf: ByteArray, off: Int): Int {
    val lo = if (off in buf.indices) buf[off].toInt() and 0xFF else 0
    val hi = if (off + 1 in buf.indices) buf[off + 1].toInt() and 0xFF else 0
    return lo or (hi shl 8)
}

internal fun u32LeAt(buf: ByteArray, off: Int): Int {
    var v = 0
    for (i in 0 until 4) {
        val b = if (off + i in buf.indices) buf[off + i].toInt() and 0xFF else 0
        v = v or (b shl (i * 8))
    }
    return v
}

internal fun putU32Le(buf: ByteArray, off: Int, value: Int) {
    for (i in 0 until 4) buf[off + i] = ((value ushr (i * 8)) and 0xFF).toByte()
}

/** Python-style byte slice with clamped bounds. */
internal fun byteSlice(buf: ByteArray, from: Int, to: Int = buf.size): ByteArray {
    if (from >= buf.size) return ByteArray(0)
    val start = if (from < 0) 0 else from
    val end = minOf(maxOf(to, start), buf.size)
    return buf.copyOfRange(start, end)
}

internal fun byteSliceFrom(buf: ByteArray, from: Int): ByteArray {
    if (from >= buf.size) return ByteArray(0)
    val start = if (from < 0) 0 else from
    return buf.copyOfRange(start, buf.size)
}

internal fun isBroadcastEtherAddr(addr: ByteArray): Boolean {
    if (addr.size != 6) return false
    for (b in addr) if ((b.toInt() and 0xFF) != 0xFF) return false
    return true
}

internal fun isMulticastEtherAddr(addr: ByteArray): Boolean =
    addr.isNotEmpty() && ((addr[0].toInt() and 0xFF) and 0x01) != 0

internal fun sleepMs(ms: Int) {
    if (ms <= 0) return
    try {
        Thread.sleep(ms.toLong())
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
    }
}

internal fun sleepUs(us: Int) {
    if (us <= 0) return
    try {
        if (us >= 1000) {
            Thread.sleep((us / 1000).toLong(), ((us % 1000) * 1_000_000).toInt())
        } else {
            Thread.sleep(0, us * 1000)
        }
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
    }
}
