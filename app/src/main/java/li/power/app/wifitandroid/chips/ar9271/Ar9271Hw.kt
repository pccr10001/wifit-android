package li.power.app.wifitandroid.chips.ar9271

import li.power.app.wifitandroid.dot11.*

import li.power.app.wifitandroid.chips.Ar9271Reg as R
import li.power.app.wifitandroid.chips.common.*

class Ar9271TxQueueInfo(
    var tqiType: Int = R.TXQ_INACTIVE,
    var tqiSubtype: Int = 0,
    var tqiQflags: Int = 0,
    var tqiAifs: Int = R.INIT_AIFS,
    var tqiCwmin: Int = R.TXQ_USEDEFAULT,
    var tqiCwmax: Int = R.INIT_CWMAX,
    var tqiShretry: Int = R.INIT_SH_RETRY,
    var tqiLgretry: Int = R.INIT_LG_RETRY,
    var tqiCbrPeriod: Int = 0,
    var tqiCbrOverflowLimit: Int = 0,
    var tqiBurstTime: Int = 0,
    var tqiReadyTime: Int = 0,
    var tqiIntFlags: Int = 0,
    var tqiPhysCompBuf: Int = 0
)

class Ar9271FilterFlags(
    var probeReq: Boolean = false, var control: Boolean = false, var pspoll: Boolean = false,
    var bcnPrbrespPromisc: Boolean = false, var otherBss: Boolean = false, var mcastAction: Boolean = false
)

class AthHw(val wmi: Ar9271Wmi) {
    var macVersion = 0
    var macRev = 0
    var resetPowerOn = false
    var waRegVal = 0
    var phyRev = 0
    var analog5GhzRev = 0
    var chipFullsleep = false
    var needAnTop2Fixup = false
    var rxchainmask = 1
    var txchainmask = 1
    var eeprom = ByteArray(0)
    var saveDefAntenna = 0
    var macStaId1 = 0
    var saveLedState = 0
    var tsf = 0L
    var tsf2Enabled = false
    var gpioMask = 0
    var htcResetInit = true
    var curchan: Channel? = null
    var chanMaxPower = 20
    var regPowerLimit = 254
    var maxPowerLevel = 0
    var macaddr = ByteArray(6)
    var bssidmask = ByteArray(6) { 0xFF.toByte() }
    var curbssid = ByteArray(6)
    var curaid = 0
    var opmode = R.IFTYPE_STATION
    var isMonitoring = false
    var nvifs = 1
    var confIsHt = false
    var rxfilterFlags: Ar9271FilterFlags? = null
    var staId1Defaults = R.AR_STA_ID1_DEFAULTS
    var swMgmtCryptoTx = true
    var swMgmtCryptoRx = true
    var txq = ArrayList<Ar9271TxQueueInfo>()
    var txokInterruptMask = 0
    var txerrInterruptMask = 0
    var txdescInterruptMask = 0
    var txeolInterruptMask = 0
    var txurnInterruptMask = 0
    var imrs2Reg = 0
    var intrTxqs = 0
    var swBeaconResponseTime = 6
    var dmaBeaconResponseTime = 1
    var rxIntrMitigation = true
    var txIntrMitigation = false
    var clockrate = R.ATH9K_CLOCK_RATE_2GHZ_OFDM
    var slottime = 9
    var coverageClass = 0
    var globalTxTimeout = -1
    var miscMode = R.AR_PCU_MIC_NEW_LOC_ENA
    var dynackEnabled = false
    var txTrigLevel = R.AR_FTRIG_256B ushr R.AR_FTRIG_S
    var rimtLast = 250
    var rimtFirst = 700
    var dynackAckto = 0

    fun is9271() = macVersion == R.AR_SREV_VERSION_9271
    fun is9100() = macVersion == 0x14
    fun is9340() = macVersion == 0x300
    fun is9300OrLater() = macVersion >= 0x1c0
    fun is9280OrLater() = macVersion >= 0x80
    fun is9285_12OrLater() = macVersion >= R.AR_SREV_VERSION_9285

    fun read(reg: Int): Int = wmi.regRead(reg)
    fun multiRead(addrs: List<Int>): IntArray = wmi.multiRegRead(addrs)
    fun write(reg: Int, value: Int) = wmi.regWrite(reg, value)
    fun rmw(reg: Int, setBits: Int, clrBits: Int) = wmi.regRmw(reg, setBits, clrBits)
    fun rmwField(reg: Int, mask: Int, value: Int) = rmw(reg, sm(value, mask), mask)
    fun enableWriteBuffer() = wmi.enableWriteBuffer()
    fun writeFlush() = wmi.writeFlush()
    fun enableRmwBuffer() = wmi.enableRmwBuffer()
    fun rmwBufferFlush() = wmi.rmwFlush()

    fun wait(reg: Int, mask: Int, value: Int, timeout: Int = R.AH_WAIT_TIMEOUT): Boolean {
        repeat(timeout / R.AH_TIME_QUANTUM) {
            if ((read(reg) and mask) == value) return true
        }
        return false
    }

    fun readRevisions(): Boolean {
        val srev = read(R.AR_SREV)
        if (srev == -1) return false
        val v = srev and R.AR_SREV_ID
        if (v == 0xFF) {
            macVersion = (srev and R.AR_SREV_VERSION2) ushr R.AR_SREV_TYPE2_S
            macRev = (srev and R.AR_SREV_REVISION2) ushr R.AR_SREV_REVISION2_S
        } else {
            macVersion = (v and R.AR_SREV_VERSION) ushr R.AR_SREV_VERSION_S
            macRev = v and R.AR_SREV_REVISION
        }
        return true
    }

    fun setResetReg(resetTypeIn: Int): Boolean {
        var resetType = resetTypeIn
        if (is9300OrLater()) write(R.AR_WA, waRegVal)
        write(R.AR_RTC_FORCE_WAKE, R.AR_RTC_FORCE_WAKE_EN or R.AR_RTC_FORCE_WAKE_ON_INT)
        if (!resetPowerOn) resetType = R.ATH9K_RESET_POWER_ON
        if (resetType == R.ATH9K_RESET_POWER_ON) {
            val ok = setResetPowerOn()
            if (ok) resetPowerOn = true
            return ok
        }
        return setReset(resetType)
    }

    fun setResetPowerOn(): Boolean {
        enableWriteBuffer()
        if (is9300OrLater()) write(R.AR_WA, waRegVal)
        write(R.AR_RTC_FORCE_WAKE, R.AR_RTC_FORCE_WAKE_EN or R.AR_RTC_FORCE_WAKE_ON_INT)
        if (!is9100() && !is9300OrLater()) write(R.AR_RC, R.AR_RC_AHB)
        write(R.AR_RTC_RESET, 0)
        writeFlush()
        if (!is9100() && !is9300OrLater()) write(R.AR_RC, 0)
        write(R.AR_RTC_RESET, R.AR_RTC_RESET_EN)
        if (!wait(R.AR_RTC_STATUS, R.AR_RTC_STATUS_M, R.AR_RTC_STATUS_ON)) return false
        return setReset(R.ATH9K_RESET_WARM)
    }

    fun setReset(resetType: Int): Boolean {
        enableWriteBuffer()
        if (is9300OrLater()) write(R.AR_WA, waRegVal)
        write(R.AR_RTC_FORCE_WAKE, R.AR_RTC_FORCE_WAKE_EN or R.AR_RTC_FORCE_WAKE_ON_INT)
        val rstFlags: Int
        if (is9100()) {
            rstFlags = R.AR_RTC_RC_MAC_WARM or R.AR_RTC_RC_MAC_COLD
        } else {
            var tmp = read(R.AR_INTR_SYNC_CAUSE)
            tmp = tmp and (R.AR_INTR_SYNC_LOCAL_TIMEOUT or R.AR_INTR_SYNC_RADM_CPL_TIMEOUT)
            if (tmp != 0) {
                write(R.AR_INTR_SYNC_ENABLE, 0)
                var v = R.AR_RC_HOSTIF
                if (!is9300OrLater()) v = v or R.AR_RC_AHB
                write(R.AR_RC, v)
            } else if (!is9300OrLater()) {
                write(R.AR_RC, R.AR_RC_AHB)
            }
            rstFlags = R.AR_RTC_RC_MAC_WARM or (if (resetType == R.ATH9K_RESET_COLD) R.AR_RTC_RC_MAC_COLD else 0)
        }
        write(R.AR_RTC_RC, rstFlags)
        writeFlush()
        write(R.AR_RTC_RC, 0)
        if (!wait(R.AR_RTC_RC, R.AR_RTC_RC_M, 0)) return false
        if (!is9100()) write(R.AR_RC, 0)
        return true
    }

    fun initPll(chan: Channel?) {
        val pll = Ar9271Phy.computePllControl(this, chan)
        write(R.AR_RTC_PLL_CONTROL, pll)
        write(R.AR9271_CORE_CLOCK, R.AR9271_CORE_CLOCK_VAL)
        write(R.AR_RTC_SLEEP_CLK, R.AR_RTC_FORCE_DERIVED_CLK)
    }

    fun setPowerAwake(): Boolean {
        if (is9300OrLater()) write(R.AR_WA, waRegVal)
        if ((read(R.AR_RTC_STATUS) and R.AR_RTC_STATUS_M) == R.AR_RTC_STATUS_SHUTDOWN) {
            if (!setResetReg(R.ATH9K_RESET_POWER_ON)) return false
        }
        if (is9100()) rmw(R.AR_RTC_RESET, R.AR_RTC_RESET_EN, 0)
        rmw(R.AR_RTC_FORCE_WAKE, R.AR_RTC_FORCE_WAKE_EN, 0)
        var ok = false
        for (i in 0 until R.POWER_UP_TIME / 50) {
            if ((read(R.AR_RTC_STATUS) and R.AR_RTC_STATUS_M) == R.AR_RTC_STATUS_ON) { ok = true; break }
            rmw(R.AR_RTC_FORCE_WAKE, R.AR_RTC_FORCE_WAKE_EN, 0)
        }
        if (!ok) return false
        rmw(R.AR_STA_ID1, 0, R.AR_STA_ID1_PWR_SAV)
        return true
    }

    fun gettsf64(): Long {
        var upper1 = read(R.AR_TSF_U32)
        var lower = 0
        for (i in 0 until 16) {
            lower = read(R.AR_TSF_L32)
            val upper2 = read(R.AR_TSF_U32)
            if (upper2 == upper1) break
            upper1 = upper2
        }
        return ((upper1.toLong() and 0xFFFFFFFFL) shl 32) or (lower.toLong() and 0xFFFFFFFFL)
    }

    fun markPhyInactive() { write(R.AR_PHY_ACTIVE, R.AR_PHY_ACTIVE_DIS) }

    fun settsf64(tsf: Long) {
        write(R.AR_TSF_L32, (tsf and 0xFFFFFFFFL).toInt())
        write(R.AR_TSF_U32, ((tsf ushr 32) and 0xFFFFFFFFL).toInt())
    }

    fun chipReset(chan: Channel?): Boolean {
        var resetType = R.ATH9K_RESET_WARM
        if (chipFullsleep || read(R.AR_Q_TXE) != 0 || (read(R.AR_CR) and R.AR_CR_RXE) != 0) resetType = R.ATH9K_RESET_COLD
        if (!setResetReg(resetType)) return false
        chipFullsleep = false
        initPll(chan)
        return true
    }

    fun resetBegin(chan: Channel): Int {
        saveDefAntenna = read(R.AR_DEF_ANTENNA).let { if (it == 0) 1 else it }
        macStaId1 = read(R.AR_STA_ID1) and R.AR_STA_ID1_BASE_RATE_11B
        tsf = gettsf64()
        saveLedState = read(R.AR_CFG_LED) and R.AR_CFG_LED_SAVE_MASK
        markPhyInactive()
        val first = is9271() && htcResetInit
        if (first) write(R.AR9271_RESET_POWER_DOWN_CONTROL, R.AR9271_RADIO_RF_RST)
        if (!chipReset(chan)) return -22
        if (first) {
            htcResetInit = false
            write(R.AR9271_RESET_POWER_DOWN_CONTROL, R.AR9271_GATE_MAC_CTL)
        }
        settsf64(tsf)
        if (is9280OrLater()) rmw(R.AR_GPIO_INPUT_EN_VAL, R.AR_GPIO_JTAG_DISABLE, 0)
        return 0
    }

    fun getnf(chan: Channel): Boolean {
        if ((read(R.AR_PHY_AGC_CONTROL) and R.AR_PHY_AGC_CONTROL_NF) != 0) return false
        val cca = read(R.AR_PHY_CCA)
        read(R.AR_PHY_EXT_CCA)
        var nf = ms(cca, R.AR9280_PHY_MINCCA_PWR)
        if ((nf and 0x100) != 0) nf -= 0x200
        val threshold = Map4k(eeprom).noiseFloorThreshCh0
        return true
    }

    private fun setBssidMask() {
        write(R.AR_STA_ID0, u32le(macaddr, 0))
        var id1 = read(R.AR_STA_ID1) and R.AR_STA_ID1_SADH_MASK.inv()
        id1 = id1 or u16le(macaddr, 4)
        write(R.AR_STA_ID1, id1)
        write(R.AR_BSSMSKL, u32le(bssidmask, 0))
        write(R.AR_BSSMSKU, u16le(bssidmask, 4))
    }

    private fun writeAssocid() {
        write(R.AR_BSS_ID0, u32le(curbssid, 0))
        write(R.AR_BSS_ID1, u16le(curbssid, 4) or ((curaid and 0x3fff) shl R.AR_BSS_ID1_AID_S))
    }

    fun setOperatingMode(opmodeIn: Int) {
        val mask = R.AR_STA_ID1_STA_AP or R.AR_STA_ID1_ADHOC
        var bitSet = R.AR_STA_ID1_KSRCH_MODE
        enableRmwBuffer()
        if (opmodeIn == R.IFTYPE_STATION) rmw(R.AR_CFG, 0, R.AR_CFG_AP_ADHOC_INDICATION)
        else if (!isMonitoring) bitSet = 0
        rmw(R.AR_STA_ID1, bitSet, mask)
        rmwBufferFlush()
    }

    fun resetOpmode(macStaId1In: Int, saveDefAntennaIn: Int) {
        enableWriteBuffer()
        rmw(R.AR_STA_ID1, macStaId1In or R.AR_STA_ID1_RTS_USE_DEF or staId1Defaults, R.AR_STA_ID1_SADH_MASK.inv())
        setBssidMask()
        write(R.AR_DEF_ANTENNA, saveDefAntennaIn)
        writeAssocid()
        write(R.AR_ISR, -1)
        write(R.AR_RSSI_THR, R.INIT_RSSI_THR)
        writeFlush()
        setOperatingMode(opmode)
    }

    fun initInterruptMasks() {
        var imrReg = R.AR_IMR_TXERR or R.AR_IMR_TXURN or R.AR_IMR_RXERR or R.AR_IMR_RXORN or R.AR_IMR_BCNMISC
        imrReg = imrReg or if (rxIntrMitigation) (R.AR_IMR_RXINTM or R.AR_IMR_RXMINTR) else R.AR_IMR_RXOK
        imrReg = imrReg or if (txIntrMitigation) (R.AR_IMR_TXINTM or R.AR_IMR_TXMINTR) else R.AR_IMR_TXOK
        enableWriteBuffer()
        write(R.AR_IMR, imrReg)
        imrs2Reg = imrs2Reg or R.AR_IMR_S2_GTT
        write(R.AR_IMR_S2, imrs2Reg)
        write(R.AR_INTR_SYNC_CAUSE, -1)
        write(R.AR_INTR_SYNC_ENABLE, R.AR_INTR_SYNC_DEFAULT)
        write(R.AR_INTR_SYNC_MASK, 0)
        writeFlush()
    }

    fun aniCacheIniRegs() {
        for (reg in intArrayOf(R.AR_PHY_SFCORR, R.AR_PHY_SFCORR_LOW, R.AR_PHY_SFCORR_EXT,
                R.AR_PHY_FIND_SIG, R.AR_PHY_FIND_SIG_LOW, R.AR_PHY_TIMING5, R.AR_PHY_EXT_CCA)) read(reg)
    }

    fun initQos() {
        enableWriteBuffer()
        write(R.AR_MIC_QOS_CONTROL, 0x100AA)
        write(R.AR_MIC_QOS_SELECT, 0x3210)
        write(R.AR_QOS_NO_ACK, sm(2, R.AR_QOS_NO_ACK_TWO_BIT) or sm(5, R.AR_QOS_NO_ACK_BIT_OFF) or sm(0, R.AR_QOS_NO_ACK_BYTE_OFF))
        write(R.AR_TXOP_X, R.AR_TXOP_X_VAL)
        for (reg in intArrayOf(R.AR_TXOP_0_3, R.AR_TXOP_4_7, R.AR_TXOP_8_11, R.AR_TXOP_12_15)) write(reg, -1)
        writeFlush()
    }

    private fun macToClks(usecs: Int): Int = usecs * clockrate

    fun initGlobalSettings(chan: Channel) {
        if (miscMode != 0) rmw(R.AR_PCU_MISC, miscMode, 0)
        val sifstime = 10
        val eifs = read(R.AR_D_GBL_IFS_EIFS) / clockrate
        val reg = read(R.AR_USEC)
        val rxLat = ms(reg, R.AR_USEC_RX_LAT)
        val txLat = ms(reg, R.AR_USEC_TX_LAT)
        var slottime = this.slottime
        slottime += 3 * coverageClass
        var acktimeout = slottime + sifstime
        var ctstimeout = acktimeout
        acktimeout += 64 - sifstime - this.slottime
        ctstimeout += 48 - sifstime - this.slottime
        if (dynackEnabled) {
            acktimeout = dynackAckto; ctstimeout = dynackAckto; slottime = (acktimeout - 3) / 2
        }
        write(R.AR_D_GBL_IFS_SIFS, minOf(macToClks(sifstime - 2), 0xFFFF))
        write(R.AR_D_GBL_IFS_SLOT, minOf(macToClks(slottime), 0xFFFF))
        rmwField(R.AR_TIME_OUT, R.AR_TIME_OUT_ACK, minOf(macToClks(acktimeout), ms(-1, R.AR_TIME_OUT_ACK)))
        rmwField(R.AR_TIME_OUT, R.AR_TIME_OUT_CTS, minOf(macToClks(ctstimeout), ms(-1, R.AR_TIME_OUT_CTS)))
        write(R.AR_D_GBL_IFS_EIFS, macToClks(eifs))
        rmw(R.AR_USEC, (clockrate - 1) or sm(rxLat, R.AR_USEC_RX_LAT) or sm(txLat, R.AR_USEC_TX_LAT),
            R.AR_USEC_TX_LAT or R.AR_USEC_RX_LAT or R.AR_USEC_USEC)
    }

    fun setDma() {
        enableWriteBuffer()
        rmw(R.AR_AHB_MODE, R.AR_AHB_PREFETCH_RD_EN, 0)
        rmw(R.AR_TXCFG, R.AR_TXCFG_DMASZ_128B, R.AR_TXCFG_DMASZ_MASK)
        writeFlush()
        rmwField(R.AR_TXCFG, R.AR_FTRIG, txTrigLevel)
        enableWriteBuffer()
        rmw(R.AR_RXCFG, R.AR_RXCFG_DMASZ_128B, R.AR_RXCFG_DMASZ_MASK)
        write(R.AR_RXFIFO_CFG, 0x200)
        writeFlush()
    }

    fun resetDmaAndIntr() {
        rmw(R.AR_STA_ID1, R.AR_STA_ID1_PRESERVE_SEQNUM, 0)
        setDma()
        write(R.AR_OBS, 8)
        enableRmwBuffer()
        if (rxIntrMitigation) {
            rmwField(R.AR_RIMT, R.AR_RIMT_LAST, rimtLast)
            rmwField(R.AR_RIMT, R.AR_RIMT_FIRST, rimtFirst)
        }
        rmwBufferFlush()
    }

    fun resetTail() {
        enableWriteBuffer()
        write(R.AR_CFG_LED, saveLedState or R.AR_CFG_SCLK_32KHZ)
        writeFlush()
        genTimerStartTsf2()
        initDesc()
        applyGpioOverride()
    }

    fun genTimerStartTsf2() {
        if (tsf2Enabled) {
            rmw(R.AR_DIRECT_CONNECT, R.AR_DC_AP_STA_EN, 0)
            rmw(R.AR_RESET_TSF, R.AR_RESET_TSF2_ONCE, 0)
        }
    }

    fun initDesc() { write(R.AR_CFG, R.AR_CFG_SWRB or R.AR_CFG_SWTB) }

    fun applyGpioOverride() {
        if (gpioMask != 0) throw NotImplementedError("GPIO override not ported")
    }

    fun initMfp() {
        if (is9280OrLater()) {
            rmwField(R.AR_AES_MUTE_MASK1, R.AR_AES_MUTE_MASK1_FC_MGMT, R.AR_AES_MUTE_MASK1_FC_MGMT_VAL)
            swMgmtCryptoTx = is9271()
            swMgmtCryptoRx = false
        } else {
            swMgmtCryptoTx = true; swMgmtCryptoRx = true
        }
    }

    fun checkAlive(): Boolean {
        if (read(R.AR_CFG) == -0x21524111) return false // 0xdeadbeef
        if (is9300OrLater()) throw NotImplementedError("9300 check_alive not ported")
        if (is9285_12OrLater()) return true
        throw NotImplementedError("pre-9285 check_alive not ported")
    }

    fun numtxpending(q: Int): Int {
        var npend = read(arQsts(q)) and R.AR_Q_STS_PEND_FR_CNT
        if (npend == 0 && (read(R.AR_Q_TXE) and (1 shl q)) != 0) npend = 1
        return npend
    }

    fun setClockrate() { clockrate = R.ATH9K_CLOCK_RATE_2GHZ_OFDM }

    companion object {
        fun initReset(wmi: Ar9271Wmi): AthHw {
            val hw = AthHw(wmi)
            if (!hw.readRevisions()) throw RuntimeException("read_revisions failed")
            if (!hw.setResetReg(R.ATH9K_RESET_POWER_ON)) throw RuntimeException("chip power-on reset failed")
            if (!hw.setPowerAwake()) throw RuntimeException("failed to wake chip")
            hw.phyRev = hw.read(R.AR_PHY_CHIP_ID)
            return hw
        }
    }
}
